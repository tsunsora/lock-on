//! Keep Slint image handles on the UI thread. Workers only produce pixel buffers.
use fast_image_resize::{
    FilterType, PixelType, ResizeAlg, ResizeOptions, Resizer,
    images::{Image as Destination, ImageRef},
};
use rayon::prelude::*;
use slint::{Image, Rgba8Pixel, SharedPixelBuffer};
use std::{
    collections::{HashMap, HashSet},
    fs,
    path::Path,
    thread,
};

type Pixels = SharedPixelBuffer<Rgba8Pixel>;
const PREVIEW_WIDTH: u32 = 256;
const BUDGET: usize = 36 * 1024 * 1024;
// Six full-size covers plus 64 previews fit the budget at the official card size.
const MAX_BATCH: usize = 70;
pub type Pending = std::sync::mpsc::Receiver<(String, bool, Pixels)>;

fn decode(dir: &Path, key: &str, full: bool) -> Option<Pixels> {
    let data = fs::read(dir.join(key)).ok()?;
    // libwebp uses native SIMD for the catalog's static WebP files.
    let decoded = if data.get(8..12) == Some(b"WEBP") {
        webp::Decoder::new(&data).decode().map(|v| v.to_image())
    } else {
        None
    }
    .or_else(|| image::load_from_memory(&data).ok())?
    .into_rgba8();
    let (w, h) = decoded.dimensions();
    if full || w <= PREVIEW_WIDTH {
        return Some(Pixels::clone_from_slice(decoded.as_raw(), w, h));
    }
    let height =
        ((u64::from(h) * u64::from(PREVIEW_WIDTH) + u64::from(w / 2)) / u64::from(w)).max(1) as u32;
    let mut buffer = Pixels::new(PREVIEW_WIDTH, height);
    let src = ImageRef::new(w, h, decoded.as_raw(), PixelType::U8x4).ok()?;
    let mut dst = Destination::from_slice_u8(
        PREVIEW_WIDTH,
        height,
        buffer.make_mut_bytes(),
        PixelType::U8x4,
    )
    .ok()?;
    let opts = ResizeOptions::new().resize_alg(ResizeAlg::Convolution(FilterType::Bilinear));
    Resizer::new().resize(&src, &mut dst, &opts).ok()?;
    Some(buffer)
}

struct Entry {
    image: Image,
    bytes: usize,
    last: u64,
    full: bool,
}

#[derive(Default)]
pub struct Cache {
    entries: HashMap<String, Entry>,
    bytes: usize,
    clock: u64,
    workers: Option<rayon::ThreadPool>,
}
impl Cache {
    pub fn clear(&mut self) {
        self.entries.clear();
        self.bytes = 0;
    }
    pub fn drain(&mut self, pending: &Pending) -> bool {
        loop {
            match pending.try_recv() {
                Ok((key, full, pixels)) => self.accept(&key, full, pixels),
                Err(std::sync::mpsc::TryRecvError::Empty) => return false,
                Err(std::sync::mpsc::TryRecvError::Disconnected) => return true,
            }
        }
    }
    // A user may have opened the full image while its preview was decoding.
    // Never replace that image with the late, lower-resolution result.
    fn accept(&mut self, key: &str, full: bool, pixels: Pixels) {
        if self
            .entries
            .get(key)
            .is_none_or(|entry| full && !entry.full)
        {
            self.insert(key, full, pixels);
        }
    }
    pub fn cached(&mut self, key: &str, full: bool) -> Option<Image> {
        let e = self.entries.get_mut(key)?;
        if full && !e.full {
            return None;
        }
        self.clock += 1;
        e.last = self.clock;
        Some(e.image.clone())
    }
    fn insert(&mut self, key: &str, full: bool, pixels: Pixels) -> Image {
        let bytes = pixels.as_bytes().len();
        let image = Image::from_rgba8(pixels);
        if bytes > BUDGET {
            return image;
        }
        if let Some(old) = self.entries.remove(key) {
            self.bytes -= old.bytes
        }
        while self.bytes + bytes > BUDGET {
            let Some(oldest) = self
                .entries
                .iter()
                .min_by_key(|(_, v)| v.last)
                .map(|(k, _)| k.clone())
            else {
                break;
            };
            self.bytes -= self.entries.remove(&oldest).unwrap().bytes;
        }
        self.clock += 1;
        self.bytes += bytes;
        self.entries.insert(
            key.into(),
            Entry {
                image: image.clone(),
                bytes,
                last: self.clock,
                full,
            },
        );
        image
    }
    pub fn get(&mut self, dir: &Path, key: &str, full: bool) -> Image {
        if let Some(hit) = self.cached(key, full) {
            return hit;
        }
        decode(dir, key, full)
            .map(|buf| self.insert(key, full, buf))
            .unwrap_or_default()
    }
    pub fn request<'a>(
        &mut self,
        dir: &Path,
        keys: impl Iterator<Item = (&'a String, bool)>,
    ) -> Pending {
        let (tx, rx) = std::sync::mpsc::channel();
        let mut seen = HashSet::new();
        // The caller requests covers first so a full-size job supersedes a preview.
        let missing: Vec<_> = keys
            .filter(|(key, full)| seen.insert(*key) && self.cached(key, *full).is_none())
            .take(MAX_BATCH)
            .map(|(key, full)| (key.clone(), full))
            .collect();
        if missing.is_empty() {
            return rx;
        }
        if self.workers.is_none() {
            let count = thread::available_parallelism().map_or(2, |v| v.get().clamp(1, 4));
            self.workers = rayon::ThreadPoolBuilder::new()
                .num_threads(count)
                .thread_name(|n| format!("card-art-{n}"))
                .build()
                .ok();
        }
        if let Some(pool) = &self.workers {
            let dir = dir.to_owned();
            pool.spawn(move || {
                // Dropping a viewport disconnects its receiver. Stop scheduling
                // unneeded work as soon as a worker observes the disconnect.
                let _ = missing.into_par_iter().try_for_each(|(key, full)| {
                    if let Some(buf) = decode(&dir, &key, full) {
                        tx.send((key, full, buf)).map_err(|_| ())?;
                    }
                    Ok::<_, ()>(())
                });
            });
        }
        rx
    }
    pub fn complete(&mut self, pending: Pending) {
        for (key, full, pixels) in pending {
            self.accept(&key, full, pixels);
        }
    }
    pub fn prime<'a>(&mut self, dir: &Path, keys: impl Iterator<Item = &'a String>, full: bool) {
        let pending = self.request(dir, keys.map(|k| (k, full)));
        self.complete(pending);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn late_thumbnail_cannot_replace_full_artwork() {
        let mut cache = Cache::default();
        let (tx, rx) = std::sync::mpsc::channel();
        tx.send(("key".to_string(), false, Pixels::new(16, 24)))
            .unwrap();
        drop(tx);
        cache.insert("key", true, Pixels::new(64, 96));
        cache.complete(rx);
        assert_eq!(cache.cached("key", true).unwrap().size().width, 64);
        assert_eq!(cache.bytes, 64 * 96 * 4);
    }
    #[test]
    fn previews_keep_aspect_ratio_and_detail_keeps_original() {
        let dir = std::env::temp_dir().join(crate::store::id());
        fs::create_dir(&dir).unwrap();
        let key = "test.png".to_string();
        image::RgbaImage::new(600, 838)
            .save(dir.join(&key))
            .unwrap();
        let mut cache = Cache::default();
        cache.prime(&dir, [&key, &key].into_iter(), false);
        assert_eq!(cache.entries.len(), 1);
        assert_eq!(cache.get(&dir, &key, false).size().height, 358);
        assert_eq!(cache.get(&dir, &key, true).size().height, 838);
        assert_eq!(cache.bytes, 600 * 838 * 4);
        cache.clear();
        assert_eq!(cache.bytes, 0);
        fs::remove_file(dir.join(key)).unwrap();
        fs::remove_dir(dir).unwrap();
    }
    #[test]
    fn eviction_retains_recent_entries() {
        let mut cache = Cache::default();
        let p = Pixels::new(1024, 1024);
        for i in 0..9 {
            cache.insert(&i.to_string(), true, p.clone());
        }
        assert!(cache.cached("0", false).is_some());
        cache.insert("new", true, p);
        assert!(cache.cached("0", false).is_some() && !cache.entries.contains_key("1"));
        assert!(cache.bytes <= BUDGET);
    }
}

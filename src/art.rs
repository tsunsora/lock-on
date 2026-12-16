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
const SMALL_WIDTH: u32 = 72;
const BUDGET: usize = 36 * 1024 * 1024;
// A viewport's previews, including the small variants, fit within the budget.
const MAX_BATCH: usize = 70;
pub type Pending = std::sync::mpsc::Receiver<(String, Decoded)>;

pub(super) struct Decoded {
    preview: Pixels,
    small: Pixels,
    full: Option<Pixels>,
}

fn decode(dir: &Path, key: &str, full: bool) -> Option<Decoded> {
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
    let source = || Pixels::clone_from_slice(decoded.as_raw(), w, h);
    // Skia samples only adjacent texels. Filter before shrinking to avoid
    // broken strokes in small cards, even after the full artwork was viewed.
    let mut resizer = Resizer::new();
    let mut resize = |w: u32, h: u32, data: &[u8], width: u32| {
        let height =
            ((u64::from(h) * u64::from(width) + u64::from(w / 2)) / u64::from(w)).max(1) as u32;
        let mut buffer = Pixels::new(width, height);
        let src = ImageRef::new(w, h, data, PixelType::U8x4).ok()?;
        let mut dst =
            Destination::from_slice_u8(width, height, buffer.make_mut_bytes(), PixelType::U8x4)
                .ok()?;
        let opts = ResizeOptions::new().resize_alg(ResizeAlg::Convolution(FilterType::CatmullRom));
        resizer.resize(&src, &mut dst, &opts).ok()?;
        Some(buffer)
    };
    let preview = if w <= PREVIEW_WIDTH {
        source()
    } else {
        resize(w, h, decoded.as_raw(), PREVIEW_WIDTH)?
    };
    let small = if w <= SMALL_WIDTH {
        preview.clone()
    } else {
        resize(
            preview.width(),
            preview.height(),
            preview.as_bytes(),
            SMALL_WIDTH,
        )?
    };
    let full = full.then(|| {
        if w <= PREVIEW_WIDTH {
            preview.clone()
        } else {
            source()
        }
    });
    Some(Decoded {
        preview,
        small,
        full,
    })
}

struct Entry {
    preview: Image,
    small: Image,
    full: Option<Image>,
    bytes: usize,
    last: u64,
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
                Ok((key, pixels)) => self.accept(&key, pixels),
                Err(std::sync::mpsc::TryRecvError::Empty) => return false,
                Err(std::sync::mpsc::TryRecvError::Disconnected) => return true,
            }
        }
    }
    // A user may have opened the full image while its preview was decoding.
    // Never replace that image with the late, lower-resolution result.
    fn accept(&mut self, key: &str, pixels: Decoded) {
        if self
            .entries
            .get(key)
            .is_none_or(|entry| pixels.full.is_some() && entry.full.is_none())
        {
            self.insert(key, pixels);
        }
    }
    fn touch(&mut self, key: &str) -> Option<&Entry> {
        let e = self.entries.get_mut(key)?;
        self.clock += 1;
        e.last = self.clock;
        Some(e)
    }
    pub fn cached(&mut self, key: &str, full: bool) -> Option<Image> {
        let entry = self.touch(key)?;
        if full {
            entry.full.clone()
        } else {
            Some(entry.preview.clone())
        }
    }
    pub fn thumbnail(&mut self, key: &str, physical_width: f32) -> Option<Image> {
        let entry = self.touch(key)?;
        Some(if physical_width <= SMALL_WIDTH as f32 {
            entry.small.clone()
        } else {
            entry.preview.clone()
        })
    }
    fn insert(&mut self, key: &str, pixels: Decoded) -> Image {
        let Decoded {
            preview,
            small,
            full,
        } = pixels;
        // Smaller source files share buffers across matching sizes.
        let mut bytes = preview.as_bytes().len();
        if small.width() != preview.width() {
            bytes += small.as_bytes().len();
        }
        if let Some(full) = &full
            && full.width() != preview.width()
        {
            bytes += full.as_bytes().len();
        }
        let preview = Image::from_rgba8(preview);
        let full = full.map(Image::from_rgba8);
        let image = full.as_ref().unwrap_or(&preview).clone();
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
                preview,
                small: Image::from_rgba8(small),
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
            .map(|buf| self.insert(key, buf))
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
                        tx.send((key, buf)).map_err(|_| ())?;
                    }
                    Ok::<_, ()>(())
                });
            });
        }
        rx
    }
    #[cfg(test)]
    fn complete(&mut self, pending: Pending) {
        for (key, pixels) in pending {
            self.accept(&key, pixels);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    fn fixture(pixels: Pixels, full: Option<Pixels>) -> Decoded {
        Decoded {
            small: pixels.clone(),
            preview: pixels,
            full,
        }
    }
    #[test]
    fn late_thumbnail_cannot_replace_full_artwork() {
        let mut cache = Cache::default();
        let (tx, rx) = std::sync::mpsc::channel();
        tx.send(("key".to_string(), fixture(Pixels::new(16, 24), None)))
            .unwrap();
        drop(tx);
        cache.insert(
            "key",
            fixture(Pixels::new(32, 48), Some(Pixels::new(64, 96))),
        );
        cache.complete(rx);
        assert_eq!(cache.cached("key", true).unwrap().size().width, 64);
        assert_eq!(cache.cached("key", false).unwrap().size().width, 32);
        assert_eq!(cache.bytes, (64 * 96 + 32 * 48) * 4);
    }
    #[test]
    fn previews_keep_aspect_ratio_and_detail_keeps_original() {
        let dir = std::env::temp_dir().join(crate::store::id());
        fs::create_dir(&dir).unwrap();
        let key = "test.png".to_string();
        // Fine stripes should be averaged, not picked at arbitrary intervals.
        image::RgbaImage::from_fn(600, 838, |x, _| {
            let value = if x % 2 == 0 { 255 } else { 0 };
            image::Rgba([value, value, value, 255])
        })
        .save(dir.join(&key))
        .unwrap();
        let mut cache = Cache::default();
        let work = cache.request(&dir, [(&key, false), (&key, false)].into_iter());
        cache.complete(work);
        assert_eq!(cache.entries.len(), 1);
        assert_eq!(cache.get(&dir, &key, false).size().height, 358);
        let small = cache.thumbnail(&key, 48.).unwrap().to_rgba8().unwrap();
        assert_eq!((small.width(), small.height()), (72, 101));
        assert!(
            small.as_slice()[2..70]
                .iter()
                .all(|p| (122..=133).contains(&p.r))
        );
        assert_eq!(cache.get(&dir, &key, true).size().height, 838);
        assert_eq!(cache.cached(&key, false).unwrap().size().height, 358);
        assert_eq!(
            cache
                .thumbnail(&key, 48.)
                .unwrap()
                .to_rgba8()
                .unwrap()
                .as_bytes(),
            small.as_bytes()
        );
        assert_eq!(cache.bytes, (600 * 838 + 256 * 358 + 72 * 101) * 4);
        cache.clear();
        assert_eq!(cache.bytes, 0);
        assert!(cache.thumbnail(&key, 48.).is_none());
        fs::remove_file(dir.join(key)).unwrap();
        fs::remove_dir(dir).unwrap();
    }
    #[test]
    fn eviction_retains_recent_entries() {
        let mut cache = Cache::default();
        let p = Pixels::new(1024, 1024);
        for i in 0..9 {
            cache.insert(&i.to_string(), fixture(p.clone(), None));
        }
        assert!(cache.cached("0", false).is_some());
        cache.insert("new", fixture(p, None));
        assert!(cache.cached("0", false).is_some() && !cache.entries.contains_key("1"));
        assert!(cache.bytes <= BUDGET);
    }
}

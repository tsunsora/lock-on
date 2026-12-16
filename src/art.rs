//! Keep Slint image handles on the UI thread. Workers only produce pixel buffers.
use fast_image_resize::{
    FilterType, PixelType, ResizeAlg, ResizeOptions, Resizer,
    images::{Image as Destination, ImageRef},
};
use rayon::prelude::*;
use slint::{Image, Rgba8Pixel, SharedPixelBuffer};
use std::{
    borrow::Cow,
    collections::{HashMap, HashSet},
    fs,
    path::Path,
    sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
        mpsc,
    },
    thread,
};

type Pixels = SharedPixelBuffer<Rgba8Pixel>;
const PREVIEW_WIDTH: u32 = 256;
const SMALL_WIDTH: u32 = 72;
const BUDGET: usize = 36 * 1024 * 1024;
// A viewport's previews, including the small variants, fit within the budget.
const MAX_BATCH: usize = 70;
pub struct Pending {
    results: mpsc::Receiver<(String, Decoded)>,
    cancelled: Arc<AtomicBool>,
}

impl Pending {
    fn channel() -> (mpsc::Sender<(String, Decoded)>, Self) {
        let (sender, results) = mpsc::channel();
        (
            sender,
            Self {
                results,
                cancelled: Arc::default(),
            },
        )
    }
}

impl Drop for Pending {
    fn drop(&mut self) {
        self.cancelled.store(true, Ordering::Relaxed);
    }
}

pub(super) struct Decoded {
    preview: Pixels,
    small: Pixels,
    full: Option<Pixels>,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Kind {
    Preview,
    Full,
    Cover,
}

impl Kind {
    // A cover and a playable card can share a file but never a texture.
    fn cache_key(self, key: &str) -> Cow<'_, str> {
        match self {
            Self::Cover => format!("cover:{key}").into(),
            _ => key.into(),
        }
    }
}

// The subject can be anywhere from the top to the middle of the card.
// Sample the illustration on a half-percent grid, excluding the printed
// frame, cost and rules. Score the busiest of four regions on each line
// so a small subject can stand out against a plain background.
pub(super) fn cover_center(image: &image::RgbaImage) -> f64 {
    let (w, h) = image.dimensions();
    if w < 200 || h < 200 {
        return 0.30;
    }
    const RADIUS: usize = 18;
    const FIRST: usize = 18;
    const LAST: usize = 42;
    let mut detail = [0u32; LAST * 2 + RADIUS];
    for row in (FIRST * 2 - RADIUS + 1)..(LAST * 2 + RADIUS) {
        let y = row as u32 * h / 200;
        let mut regions = [0u32; 4];
        for col in 36..164 {
            let x = col * w / 200;
            let p = image.get_pixel(x, y);
            let right = image.get_pixel(x + 1, y);
            let below = image.get_pixel(x, y + 1);
            for c in 0..3 {
                regions[((col - 36) / 32) as usize] +=
                    u32::from(p[c].abs_diff(right[c])) + u32::from(p[c].abs_diff(below[c]));
            }
        }
        detail[row] = *regions.iter().max().unwrap();
    }
    // Favor detail near the middle of the visible strip, with a slight
    // preference for upper subjects over dense backgrounds below them.
    let (mut best, mut center) = (0, 30);
    for percent in FIRST..=LAST {
        let mid = percent * 2;
        let score = (mid - RADIUS + 1..mid + RADIUS)
            .map(|i| detail[i] * (RADIUS - i.abs_diff(mid)) as u32)
            .sum::<u32>()
            * (100 - (percent - FIRST)) as u32;
        if score > best {
            (best, center) = (score, percent);
        }
    }
    center as f64 / 100.
}

pub(super) fn load(dir: &Path, key: &str) -> Option<image::RgbaImage> {
    if key.is_empty() {
        return None;
    }
    let data = fs::read(dir.join(key)).ok()?;
    // libwebp uses native SIMD for the catalog's static WebP files.
    let decoded = if data.get(8..12) == Some(b"WEBP") {
        webp::Decoder::new(&data).decode().map(|v| v.to_image())
    } else {
        None
    }
    .or_else(|| image::load_from_memory(&data).ok())?
    .into_rgba8();
    Some(decoded)
}

fn decode(dir: &Path, key: &str, kind: Kind) -> Option<Decoded> {
    let decoded = load(dir, key)?;
    let (w, h) = decoded.dimensions();
    let source = || Pixels::clone_from_slice(decoded.as_raw(), w, h);
    // Skia samples only adjacent texels. Filter before shrinking to avoid
    // broken strokes in small cards, even after the full artwork was viewed.
    let mut resizer = Resizer::new();
    let opts = ResizeOptions::new().resize_alg(ResizeAlg::Convolution(FilterType::CatmullRom));
    if kind == Kind::Cover {
        // Keep the crop clear of the cost box and side rails, then let
        // the tile trim to its aspect.
        let (w, h) = (w as f64, h as f64);
        let (cw, ch) = (w * 0.76, h * 0.26);
        let top = h * cover_center(&decoded) - ch / 2.;
        let scale = (512. / cw).min(256. / ch).min(1.);
        let width = (cw * scale).round().max(1.) as u32;
        let height = (ch * scale).round().max(1.) as u32;
        let mut strip = Pixels::new(width, height);
        let src = ImageRef::new(
            decoded.width(),
            decoded.height(),
            decoded.as_raw(),
            PixelType::U8x4,
        )
        .ok()?;
        let mut dst =
            Destination::from_slice_u8(width, height, strip.make_mut_bytes(), PixelType::U8x4)
                .ok()?;
        resizer
            .resize(&src, &mut dst, &opts.crop(w * 0.17, top, cw, ch))
            .ok()?;
        return Some(Decoded {
            preview: strip.clone(),
            small: strip,
            full: None,
        });
    }
    let mut resize = |w: u32, h: u32, data: &[u8], width: u32| {
        let height =
            ((u64::from(h) * u64::from(width) + u64::from(w / 2)) / u64::from(w)).max(1) as u32;
        let mut buffer = Pixels::new(width, height);
        let src = ImageRef::new(w, h, data, PixelType::U8x4).ok()?;
        let mut dst =
            Destination::from_slice_u8(width, height, buffer.make_mut_bytes(), PixelType::U8x4)
                .ok()?;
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
    let full = (kind == Kind::Full).then(|| {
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
            match pending.results.try_recv() {
                Ok((key, pixels)) => self.accept(&key, pixels),
                Err(mpsc::TryRecvError::Empty) => return false,
                Err(mpsc::TryRecvError::Disconnected) => return true,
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
    pub fn cached(&mut self, key: &str, kind: Kind) -> Option<Image> {
        let entry = self.touch(&kind.cache_key(key))?;
        if kind == Kind::Full {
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
        let kind = if full { Kind::Full } else { Kind::Preview };
        if let Some(hit) = self.cached(key, kind) {
            return hit;
        }
        decode(dir, key, kind)
            .map(|buf| self.insert(key, buf))
            .unwrap_or_default()
    }
    pub fn request<'a>(
        &mut self,
        dir: &Path,
        keys: impl Iterator<Item = (&'a String, Kind)>,
    ) -> Pending {
        let (tx, rx) = Pending::channel();
        let mut seen = HashSet::new();
        // The selected full card precedes its preview. Gallery strips are
        // independent and share the same bounded cache and worker pool.
        let missing: Vec<_> = keys
            .filter(|(key, kind)| {
                seen.insert((*key, *kind == Kind::Cover)) && self.cached(key, *kind).is_none()
            })
            .take(MAX_BATCH)
            .map(|(key, kind)| (key.clone(), kind))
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
            let cancelled = rx.cancelled.clone();
            pool.spawn(move || {
                // Claim work from the front so all visible jobs start before
                // overscan. Splitting the slice can start workers at its tail.
                let _ = missing
                    .into_iter()
                    .par_bridge()
                    .try_for_each(|(key, kind)| {
                        // Check before every disk read, even after a missing file
                        // where there was no send to detect a dropped receiver.
                        if cancelled.load(Ordering::Relaxed) {
                            return Err(());
                        }
                        if let Some(buf) = decode(&dir, &key, kind) {
                            tx.send((kind.cache_key(&key).into_owned(), buf))
                                .map_err(|_| ())?;
                        }
                        Ok::<_, ()>(())
                    });
            });
        }
        rx
    }
    #[cfg(test)]
    fn complete(&mut self, pending: Pending) {
        for (key, pixels) in &pending.results {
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
    fn switching_viewports_only_cancels_the_discarded_batch() {
        let (_tx, old) = Pending::channel();
        let (_tx, current) = Pending::channel();
        let worker = old.cancelled.clone();
        drop(old);
        assert!(worker.load(Ordering::Relaxed));
        assert!(!current.cancelled.load(Ordering::Relaxed));
    }
    #[test]
    fn late_thumbnail_cannot_replace_full_artwork() {
        let mut cache = Cache::default();
        let (tx, rx) = Pending::channel();
        tx.send(("key".to_string(), fixture(Pixels::new(16, 24), None)))
            .unwrap();
        drop(tx);
        cache.insert(
            "key",
            fixture(Pixels::new(32, 48), Some(Pixels::new(64, 96))),
        );
        cache.complete(rx);
        assert_eq!(cache.cached("key", Kind::Full).unwrap().size().width, 64);
        assert_eq!(cache.cached("key", Kind::Preview).unwrap().size().width, 32);
        assert_eq!(cache.bytes, (64 * 96 + 32 * 48) * 4);
    }
    #[test]
    fn cover_tracks_detail_within_the_illustration() {
        assert_eq!(cover_center(&image::RgbaImage::new(1, 1)), 0.30);
        for center in [0.20, 0.39] {
            let image = image::RgbaImage::from_fn(400, 600, |x, y| {
                let subject = (200..260).contains(&x) && y.abs_diff((center * 600.) as u32) < 24;
                let frame = x < 64 || y < 48 || y > 320;
                let value = if (subject || frame) && x % 2 == 0 {
                    255
                } else {
                    0
                };
                image::Rgba([value, value, value, 255])
            });
            assert!((cover_center(&image) - center).abs() < 0.02);
        }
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
        let work = cache.request(
            &dir,
            [(&key, Kind::Preview), (&key, Kind::Preview)].into_iter(),
        );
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
        assert_eq!(
            cache.cached(&key, Kind::Preview).unwrap().size().height,
            358
        );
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
        let work = cache.request(
            &dir,
            [(&key, Kind::Cover), (&key, Kind::Preview)].into_iter(),
        );
        cache.complete(work);
        let cover = cache.cached(&key, Kind::Cover).unwrap().size();
        assert_eq!((cover.width, cover.height), (456, 218));
        assert_eq!(cache.cached(&key, Kind::Full).unwrap().size().height, 838);
        assert_eq!(
            cache.cached(&key, Kind::Preview).unwrap().size().height,
            358
        );
        assert_eq!(
            cache.bytes,
            (600 * 838 + 256 * 358 + 72 * 101 + 456 * 218) * 4
        );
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
        assert!(cache.cached("0", Kind::Preview).is_some());
        cache.insert("new", fixture(p, None));
        assert!(cache.cached("0", Kind::Preview).is_some() && !cache.entries.contains_key("1"));
        assert!(cache.bytes <= BUDGET);
    }
}

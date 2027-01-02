//! The saved PNG is also the source of the fit preview and zoom viewer.
use super::{
    LISTS,
    poster_data::{self, Face, Poster},
    qr,
};
use crate::{
    art,
    model::{Catalog, Deck},
    store::{Result, err},
};
use ab_glyph::{Font, FontArc, ScaleFont, point};
use fast_image_resize::{
    FilterType, PixelType, ResizeAlg, ResizeOptions, Resizer,
    images::{Image as Destination, ImageRef},
};
use image::{Rgba, RgbaImage, imageops};
use std::{fs, path::Path};

const WIDTH: u32 = 2160;
const HEADER: u32 = 428;
const BANNER: u32 = 376;
const ROW: u32 = 646;
const FOOTER: u32 = 464;
const QR: u32 = 392;
const MARGIN: u32 = 72;
const CARD: u32 = 380;
const STEP: u32 = 409;
const TITLE_WIDTH: u32 = 1050;
type Ink = Rgba<u8>;
const fn rgb(value: u32) -> Ink {
    let [_, r, g, b] = value.to_be_bytes();
    Rgba([r, g, b, 255])
}
const BG: Ink = rgb(0x0c1019);
const PANEL: Ink = rgb(0x1d2738);
const WHITE: Ink = rgb(0xf6f9ff);
const MUTED: Ink = rgb(0xb0bdd2);
const RULE: Ink = rgb(0x3c4a61);

fn blend(mut base: Ink, color: Ink, opacity: f32) -> Ink {
    for i in 0..3 {
        base[i] = (base[i] as f32 + (color[i] as f32 - base[i] as f32) * opacity).round() as u8;
    }
    base
}

fn block(img: &mut RgbaImage, x: u32, y: u32, w: u32, h: u32, r: u32, color: Ink) {
    let r = r.min(w / 2).min(h / 2);
    for j in 0..h {
        let dy = r.saturating_sub(j.min(h - 1 - j));
        // Fill the solid span together. Only the two curved edges need
        // antialiasing, and each pair of pixels shares its coverage.
        let edge = if dy == 0 { 0 } else { r };
        let start = ((y + j) * img.width() + x + edge) as usize * 4;
        let end = start + (w - edge * 2) as usize * 4;
        for px in img.as_mut()[start..end].chunks_exact_mut(4) {
            px.copy_from_slice(&color.0);
        }
        for i in 0..edge {
            let distance = ((r - i) as f32 - 0.5).hypot(dy as f32 - 0.5);
            let coverage = (r as f32 + 0.5 - distance).clamp(0., 1.);
            for col in [x + i, x + w - 1 - i] {
                let px = img.get_pixel_mut(col, y + j);
                *px = blend(*px, color, coverage);
            }
        }
    }
}

struct Lettering {
    title: FontArc,
    label: FontArc,
}

impl Lettering {
    fn new() -> Result<Self> {
        let title =
            FontArc::try_from_slice(include_bytes!("../assets/quicksand-bold.ttf")).map_err(err)?;
        let windows = std::env::var_os("WINDIR").unwrap_or_else(|| "C:/Windows".into());
        let label = fs::read(Path::new(&windows).join("Fonts/segoeuib.ttf"))
            .ok()
            .and_then(|b| FontArc::try_from_vec(b).ok())
            .unwrap_or_else(|| title.clone());
        Ok(Self { title, label })
    }
}

fn cap_unit(font: &FontArc) -> f32 {
    font.outline_glyph(font.as_scaled(100.).scaled_glyph('H'))
        .map_or(50., |g| g.px_bounds().height())
}

fn ellipsize(text: &str, width: f32, advance: impl Fn(char) -> f32) -> (String, f32) {
    let mut measured = advance('…');
    let mut label = String::new();
    for c in text.chars() {
        let next = measured + advance(c);
        if next > width {
            break;
        }
        label.push(c);
        measured = next;
    }
    label.push('…');
    (label, measured)
}

// Position labels by cap height instead of the font's em box. Fit long
// printings and deck names before truncating at a character boundary.
fn line(
    img: &mut RgbaImage,
    font: &FontArc,
    text: &str,
    pos: (u32, u32),
    width: u32,
    cap: u32,
    ink: Ink,
    center: bool,
) -> u32 {
    let cap_unit = cap_unit(font);
    let scale = cap as f32 * 100. / cap_unit;
    let face = font.as_scaled(scale);
    let natural: f32 = text.chars().map(|c| face.h_advance(face.glyph_id(c))).sum();
    let fit = (width as f32 / natural.max(1.)).clamp(0.4, 1.);
    let scale = scale * fit;
    let face = font.as_scaled(scale);
    let mut label = text;
    let mut measured = natural * fit;
    let shortened;
    if measured > width as f32 + 0.5 {
        (shortened, measured) = ellipsize(text, width as f32, |c| face.h_advance(font.glyph_id(c)));
        label = &shortened;
    }
    let mut x = pos.0 as f32 - if center { measured / 2. } else { 0. };
    let y = pos.1 as f32 + scale * cap_unit / 200.;
    for c in label.chars() {
        let mut glyph = face.scaled_glyph(c);
        glyph.position = point(x, y);
        x += face.h_advance(glyph.id);
        if let Some(path) = font.outline_glyph(glyph) {
            let bounds = path.px_bounds();
            path.draw(|i, j, a| {
                if let Some(p) = img.get_pixel_mut_checked(
                    (bounds.min.x as i32 + i as i32) as u32,
                    (bounds.min.y as i32 + j as i32) as u32,
                ) {
                    *p = blend(*p, ink, a);
                }
            });
        }
    }
    measured.round() as u32
}

fn resize(src: &RgbaImage, w: u32, h: u32, options: ResizeOptions) -> Result<RgbaImage> {
    let src =
        ImageRef::new(src.width(), src.height(), src.as_raw(), PixelType::U8x4).map_err(err)?;
    let mut out = RgbaImage::new(w, h);
    let mut dst = Destination::from_slice_u8(w, h, &mut out, PixelType::U8x4).map_err(err)?;
    Resizer::new()
        .resize(&src, &mut dst, &options)
        .map_err(err)?;
    Ok(out)
}

fn smooth() -> ResizeOptions {
    ResizeOptions::new().resize_alg(ResizeAlg::Convolution(FilterType::CatmullRom))
}

// Pre-filter the full-window fit at physical display resolution. The export
// dialog can use the same buffer, but zoom always has the original pixels.
pub fn thumbnail(img: &RgbaImage, bounds: (u32, u32)) -> Result<RgbaImage> {
    let factor = (bounds.0 as f32 / img.width() as f32)
        .min(bounds.1 as f32 / img.height() as f32)
        .min(1.);
    let size = |v: u32| (v as f32 * factor).round().max(1.) as u32;
    resize(img, size(img.width()), size(img.height()), smooth())
}

fn reticle(img: &mut RgbaImage, x: u32, y: u32, r: u32, ink: Ink) {
    let background = *img.get_pixel(x, y);
    let tick = r * 3 / 28;
    block(img, x - r, y - tick, r * 2, tick * 2, 0, ink);
    block(img, x - tick, y - r, tick * 2, r * 2, 0, ink);
    for (radius, color) in [(21, ink), (15, background), (6, ink)] {
        let s = r * radius / 28;
        block(img, x - s, y - s, 2 * s, 2 * s, s, color);
    }
}

fn banner(img: &mut RgbaImage, data: &Poster, dir: &Path) -> Result<()> {
    // Crop only the illustration, retaining the library's focal point. The
    // diagonal is outside the text area even for a full two-line title.
    const LEFT: u32 = 1120;
    const TOP: u32 = 1304;
    const W: u32 = WIDTH - LEFT;
    let cover = art::load(dir, data.cover)
        .map(|src| {
            let (w, h) = (src.width() as f64, src.height() as f64);
            let cw = w * 0.76;
            let ch = (cw * BANNER as f64 / W as f64).min(h);
            let top = (h * art::cover_center(&src) - ch / 2.).clamp(0., h - ch);
            resize(&src, W, BANNER, smooth().crop(w * 0.17, top, cw, ch))
        })
        .transpose()?;
    let primary = rgb(data.rgb);
    let secondary = rgb(data.secondary);
    let fallback = blend(rgb(0x101725), primary, 24. / 255.);
    let gradient: Vec<_> = (0..=TOP)
        .map(|x| blend(rgb(0x182337), rgb(0x101725), x as f32 / TOP as f32))
        .collect();
    for (y, row) in img.rows_mut().take(BANNER as usize).enumerate() {
        let edge = TOP as f32 - (y as f32 + 0.5) * (TOP - LEFT) as f32 / BANNER as f32;
        for (x, ink) in row.enumerate() {
            let dx = x as f32 - edge;
            let base = gradient[x.min(TOP as usize)];
            *ink = if dx > -1. {
                let pixel = cover
                    .as_ref()
                    .map_or(fallback, |src| *src.get_pixel(x as u32 - LEFT, y as u32));
                blend(base, pixel, (dx + 1.).min(1.))
            } else if dx > -51. && dx < -10. {
                // Use the covered fraction of the pixel at each slanted edge.
                let stripe = |a: f32, b: f32| (dx + 1. - a).min(b - dx).clamp(0., 1.);
                blend(
                    blend(base, secondary, stripe(-50., -40.)),
                    primary,
                    stripe(-32., -10.),
                )
            } else {
                base
            };
        }
    }
    if cover.is_none() {
        reticle(img, 1686, BANNER / 2, 138, RULE);
    }
    block(img, 0, BANNER, WIDTH, 3, 0, RULE);
    Ok(())
}

// Measure at the smallest readable title size, then grow both lines together.
// Prefer whole words, falling back to character boundaries for unbroken names.
fn title_lines<'a>(font: &FontArc, name: &'a str) -> (&'a str, String, u32) {
    const MIN: f32 = 36.;
    let width = TITLE_WIDTH as f32;
    let face = font.as_scaled(MIN * 100. / cap_unit(font));
    let advance = |c| face.h_advance(face.glyph_id(c));
    let measure = |s: &str| s.chars().map(advance).sum::<f32>();
    let length = measure(name);
    if length * 64. <= width * MIN {
        return (name, String::new(), 96);
    }
    let target = (length / 2.).min(width);
    let mut measured = 0.;
    let mut word = None;
    let mut fallback = 0;
    let mut gap = f32::INFINITY;
    for (i, c) in name.char_indices() {
        if c.is_whitespace() && (measured - target).abs() < gap {
            word = Some(i);
            gap = (measured - target).abs();
        }
        measured += advance(c);
        if measured > width {
            break;
        }
        if measured <= target {
            fallback = i + c.len_utf8();
        }
    }
    if word.is_none() && length * 49. <= width * MIN {
        return (name, String::new(), 96);
    }
    let split = word.filter(|_| gap < target * 0.5).unwrap_or(fallback);
    let first = name[..split].trim_end();
    let rest = name[split..].trim_start();
    let rest_width = measure(rest);
    let widest = measure(first).max(rest_width);
    let cap = (MIN * width / widest).clamp(MIN, 49.) as u32;
    let second = if rest_width > width {
        ellipsize(rest, width, advance).0
    } else {
        rest.to_owned()
    };
    (first, second, cap)
}

fn header(img: &mut RgbaImage, fonts: &Lettering, data: &Poster, dir: &Path) -> Result<()> {
    banner(img, data, dir)?;
    let font = &fonts.label;
    reticle(img, 101, 72, 28, rgb(data.rgb));
    let split = 150 + line(img, font, "LOCK ON", (150, 72), 260, 31, WHITE, false) + 30;
    block(img, split, 53, 3, 38, 0, RULE);
    line(
        img,
        font,
        "DECK LIST",
        (split + 33, 72),
        300,
        27,
        MUTED,
        false,
    );
    let name = data.name.replace(['\n', '\r'], " ");
    let title = if name.chars().all(|c| fonts.title.glyph_id(c).0 != 0) {
        &fonts.title
    } else {
        font
    };
    let (first, second, cap) = title_lines(title, &name);
    if second.is_empty() {
        line(
            img,
            title,
            first,
            (MARGIN, 185),
            TITLE_WIDTH,
            cap,
            WHITE,
            false,
        );
    } else {
        line(
            img,
            title,
            first,
            (MARGIN, 144),
            TITLE_WIDTH,
            cap,
            WHITE,
            false,
        );
        line(
            img,
            title,
            &second,
            (MARGIN, 218),
            TITLE_WIDTH,
            cap,
            WHITE,
            false,
        );
    }
    let mut x = MARGIN;
    for swatch in &data.colors {
        block(img, x, 283, 50, 50, 25, rgb(swatch.rgb));
        let initial = swatch.name.chars().next().unwrap_or('?').to_string();
        line(img, font, &initial, (x + 25, 308), 37, 25, rgb(0), true);
        x += 62;
    }
    if !data.colors.is_empty() {
        x += 18;
    }
    let total = format!(
        "{} {}",
        data.total,
        if data.total == 1 { "card" } else { "cards" }
    );
    x += line(img, font, &total, (x, 308), 300, 36, WHITE, false);
    block(img, x + 29, 285, 3, 46, 0, RULE);
    line(
        img,
        font,
        &format!("{} unique", data.cards.len()),
        (x + 60, 308),
        300,
        34,
        MUTED,
        false,
    );
    Ok(())
}

fn card(
    img: &mut RgbaImage,
    font: &FontArc,
    face: &Face,
    dir: &Path,
    x: u32,
    y: u32,
) -> Result<()> {
    if let Some(src) = art::load(dir, face.art) {
        // Filter with alpha, then composite. Dropping alpha exposes the raw
        // colors stored under the transparent corners of the WebP.
        let front = resize(&src, CARD, 531, smooth())?;
        imageops::overlay(img, &front, x.into(), y.into());
    } else {
        block(img, x, y, CARD, 531, 18, RULE);
        block(img, x + 3, y + 3, CARD - 6, 525, 15, PANEL);
        block(img, x + 156, y + 57, 68, 7, 3, rgb(face.rgb));
        let mut lines = vec![String::new()];
        for word in face.name.split_whitespace() {
            let current = lines.last_mut().unwrap();
            if !current.is_empty() && current.chars().count() + word.chars().count() > 13 {
                lines.push(word.to_owned());
            } else {
                if !current.is_empty() {
                    current.push(' ');
                }
                current.push_str(word);
            }
        }
        if lines.len() > 6 {
            lines.truncate(6);
            lines[5].push('…');
        }
        let mut cy = y + 265 - (lines.len() as u32 - 1) * 30;
        for name in lines {
            line(img, font, &name, (x + 190, cy), 332, 33, WHITE, true);
            cy += 60;
        }
    }
    block(img, x, y + 543, CARD, 72, 12, PANEL);
    let accent = rgb(face.rgb);
    block(img, x, y + 543, 94, 72, 12, accent);
    for j in 0..72 {
        let edge = 120. - (j as f32 + 0.5) * 26. / 72.;
        for i in 82..120 {
            img.put_pixel(
                x + i,
                y + 543 + j,
                blend(PANEL, accent, (edge - i as f32).clamp(0., 1.)),
            );
        }
    }
    line(
        img,
        font,
        &format!("{}×", face.qty),
        (x + 53, y + 579),
        84,
        41,
        BG,
        true,
    );
    line(
        img,
        font,
        face.printing,
        (x + 242, y + 579),
        246,
        33,
        WHITE,
        true,
    );
    Ok(())
}

fn composition(img: &mut RgbaImage, font: &FontArc, data: &Poster, y: u32) {
    use std::f32::consts::TAU;
    let mut slices = Vec::with_capacity(data.types.len());
    let mut start = 0.;
    let spacing = 280 / data.types.len() as u32;
    for (i, kind) in data.types.iter().enumerate() {
        let cy = y + 270 + i as u32 * spacing - (data.types.len() as u32 - 1) * spacing / 2;
        let mut color = RULE;
        if kind.count > 0 {
            color = rgb(kind.rgb);
            let angle = TAU * kind.count as f32 / data.total as f32;
            let gap = if kind.count == data.total {
                0.
            } else {
                (TAU / 360.).min(angle / 4.)
            };
            slices.push((start, start + angle, gap, color));
            start += angle;
        }
        let ink = if kind.count == 0 { MUTED } else { WHITE };
        block(img, 383, cy - 13, 26, 26, 13, color);
        line(img, font, kind.label, (429, cy), 227, 30, ink, false);
        line(
            img,
            font,
            &kind.count.to_string(),
            (700, cy),
            83,
            33,
            ink,
            true,
        );
    }
    // Antialias both edges of the ring and leave a narrow, proportional
    // gap between categories. A one-type deck has no seam at twelve o'clock.
    for row in 0..264 {
        for col in 0..264 {
            let dx = col as f32 - 131.5;
            let dy = row as f32 - 131.5;
            let radius = dx.hypot(dy);
            let alpha = 17.5 - (radius - 115.).abs();
            if alpha <= 0. {
                continue;
            }
            let angle = dx.atan2(-dy).rem_euclid(TAU);
            if let Some(&(from, to, gap, ink)) = slices.iter().find(|s| angle <= s.1) {
                let edge = if gap == 0. {
                    1.
                } else {
                    ((angle - from).min(to - angle) - gap) * radius + 0.5
                };
                img.put_pixel(
                    73 + col,
                    y + 138 + row,
                    blend(BG, ink, alpha.min(edge).clamp(0., 1.)),
                );
            }
        }
    }
    line(
        img,
        font,
        &data.total.to_string(),
        (205, y + 248),
        170,
        50,
        WHITE,
        true,
    );
    line(
        img,
        font,
        if data.total == 1 { "card" } else { "cards" },
        (205, y + 314),
        145,
        25,
        MUTED,
        true,
    );
}

fn curve(img: &mut RgbaImage, font: &FontArc, data: &Poster, y: u32) {
    let Some(peak) = data.levels.iter().map(|(_, n)| *n).max() else {
        line(
            img,
            font,
            "No level data",
            (1214, y + 270),
            808,
            36,
            MUTED,
            true,
        );
        return;
    };
    let base = y + 341;
    let step = 808. / data.levels.len() as f32;
    let width = (step * 0.58).min(83.).round() as u32;
    let accent = rgb(data.rgb);
    block(img, 810, base, 808, 3, 0, RULE);
    // Keep every bar, thinning only the labels for dense custom levels.
    let stride = (40. / step).ceil() as usize;
    let label = (step * stride as f32) as u32 - 8;
    for (i, (level, count)) in data.levels.iter().enumerate() {
        let cx = 810 + ((i as f32 + 0.5) * step).round() as u32;
        let height = (162. * *count as f32 / peak.max(1) as f32).round().max(2.) as u32;
        let top = base - height;
        if *count > 0 {
            let r = 10.min(height / 2).min(width / 2);
            block(img, cx - width / 2, top, width, height, r, accent);
            block(img, cx - width / 2, base - r, width, r, 0, accent);
        }
        if i % stride == 0 {
            if *count > 0 {
                line(
                    img,
                    font,
                    &count.to_string(),
                    (cx, top - 36),
                    label,
                    34,
                    WHITE,
                    true,
                );
            }
            line(
                img,
                font,
                &level.to_string(),
                (cx, y + 392),
                label,
                31,
                MUTED,
                true,
            );
        }
    }
}

fn footer(img: &mut RgbaImage, font: &FontArc, data: &Poster, y: u32, code: &image::RgbImage) {
    block(img, MARGIN, y + 4, WIDTH - 2 * MARGIN, 3, 0, RULE);
    block(img, 770, y + 60, 3, 346, 0, RULE);
    line(
        img,
        font,
        "Card types",
        (MARGIN, y + 82),
        645,
        42,
        WHITE,
        false,
    );
    line(
        img,
        font,
        "Level curve",
        (810, y + 82),
        808,
        42,
        WHITE,
        false,
    );
    composition(img, font, data, y);
    curve(img, font, data, y);

    // Round only the outside of the white mat, never resample QR modules.
    let left = WIDTH - MARGIN - QR;
    block(img, left, y + 38, QR, QR, 18, Rgba([255; 4]));
    for (x, dy, pixel) in code.enumerate_pixels() {
        if pixel[0] == 0 {
            img.put_pixel(left + x, y + 38 + dy, Rgba([0, 0, 0, 255]));
        }
    }
}

pub fn poster(d: &Deck, c: &Catalog, order: i32, dir: &Path) -> Result<RgbaImage> {
    let data = poster_data::layout(&LISTS, d, c, order)?;
    let code = qr(&LISTS.text(d, c, order, true), QR)?;
    let fonts = Lettering::new()?;
    let bottom = HEADER + data.cards.len().div_ceil(5) as u32 * ROW;
    let mut img = RgbaImage::from_pixel(WIDTH, bottom + FOOTER, BG);
    header(&mut img, &fonts, &data, dir)?;
    for (row, group) in data.cards.chunks(5).enumerate() {
        let left = MARGIN + (5 - group.len() as u32) * STEP / 2;
        for (col, face) in group.iter().enumerate() {
            card(
                &mut img,
                &fonts.label,
                face,
                dir,
                left + col as u32 * STEP,
                HEADER + row as u32 * ROW,
            )?;
        }
    }
    footer(&mut img, &fonts.label, &data, bottom, &code);
    Ok(img)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cover_titles_balance_and_only_shorten_at_the_readability_limit() {
        let font = Lettering::new().unwrap().title;
        assert_eq!(title_lines(&font, "Orbit"), ("Orbit", String::new(), 96));
        let name =
            "Celestial Being · The last stand of a much longer than usual deck title 1234567";
        let (first, second, cap) = title_lines(&font, name);
        assert_eq!(format!("{first} {second}"), name);
        assert!((36..=49).contains(&cap));
        let name = "É".repeat(200);
        let (first, second, cap) = title_lines(&font, &name);
        assert!(!first.is_empty() && second.ends_with('…'));
        assert_eq!(cap, 36);
    }

    #[test]
    fn offline_export_centers_last_row_and_preserves_every_qr_module() {
        let cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let deck: Deck = serde_json::from_value(serde_json::json!({
            "name":"Wings of light ".repeat(8),
            "entries":[
                {"cardNumber":"SMP-001","quantity":2},
                {"cardNumber":"SMP-002","quantity":1},
                {"cardNumber":"SMP-005","quantity":4},
                {"cardNumber":"SMP-006","quantity":2},
                {"cardNumber":"SMP-007","quantity":1},
                {"cardNumber":"SMP-008","quantity":3},
                {"cardNumber":"SMP-019","section":"RESOURCE","quantity":10}
            ]
        }))
        .unwrap();
        let img = poster(&deck, &cat, 0, Path::new("")).unwrap();
        let bottom = HEADER + 2 * ROW;
        assert_eq!(img.dimensions(), (WIDTH, bottom + FOOTER));
        assert_eq!(*img.get_pixel(MARGIN + 20, HEADER + ROW + 40), BG);
        assert_eq!(*img.get_pixel(WIDTH / 2, HEADER + ROW + 40), PANEL);
        let data = poster_data::layout(&LISTS, &deck, &cat, 0).unwrap();
        assert_eq!(
            *img.get_pixel(MARGIN + 10, HEADER + 575),
            rgb(data.cards[0].rgb)
        );
        assert_eq!(*img.get_pixel(396, bottom + 165), rgb(data.types[0].rgb));
        assert_eq!(*img.get_pixel(262, bottom + 170), rgb(data.types[0].rgb));
        let qr = qr(&LISTS.text(&deck, &cat, 0, true), QR).unwrap();
        for (x, y, expected) in qr.enumerate_pixels() {
            if (18..QR - 18).contains(&x) || (18..QR - 18).contains(&y) {
                assert_eq!(
                    img.get_pixel(WIDTH - MARGIN - QR + x, bottom + 38 + y)[0],
                    expected[0]
                );
            }
        }
        let preview = thumbnail(&img, (1080, 780)).unwrap();
        assert_eq!(preview.height(), 780);
        assert_eq!(
            preview.width(),
            (780. * WIDTH as f32 / img.height() as f32).round() as u32
        );
    }
}

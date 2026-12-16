//! The saved PNG is also the source of the fit preview and zoom viewer.
use super::{
    poster_data::{self, Face, Poster},
    qr, text,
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
const ROW: u32 = 646;
const FOOTER: u32 = 464;
const QR: u32 = 392;
const MARGIN: u32 = 72;
const CARD: u32 = 380;
const STEP: u32 = 409;
type Ink = Rgba<u8>;
const BG: Ink = Rgba([13, 19, 30, 255]);
const PANEL: Ink = Rgba([30, 44, 64, 255]);
const ACCENT: Ink = Rgba([150, 205, 255, 255]);
const WHITE: Ink = Rgba([247, 250, 255, 255]);
const MUTED: Ink = Rgba([182, 200, 223, 255]);
const RULE: Ink = Rgba([84, 101, 123, 255]);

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
        for i in 0..w {
            let dx = r.saturating_sub(i.min(w - 1 - i));
            let px = img.get_pixel_mut(x + i, y + j);
            *px = if dx == 0 || dy == 0 {
                color
            } else {
                let distance = (dx as f32 - 0.5).hypot(dy as f32 - 0.5);
                blend(*px, color, (r as f32 + 0.5 - distance).clamp(0., 1.))
            };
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
    let cap_unit = font
        .outline_glyph(font.as_scaled(100.).scaled_glyph('H'))
        .map_or(50., |g| g.px_bounds().height());
    let scale = cap as f32 * 100. / cap_unit;
    let face = font.as_scaled(scale);
    let natural: f32 = text.chars().map(|c| face.h_advance(face.glyph_id(c))).sum();
    let fit = (width as f32 / natural.max(1.)).clamp(0.4, 1.);
    let scale = scale * fit;
    let face = font.as_scaled(scale);
    let mut label = text;
    let mut measured = natural * fit;
    let mut shortened = String::new();
    if measured > width as f32 + 0.5 {
        measured = face.h_advance(font.glyph_id('…'));
        for c in text.chars() {
            let next = measured + face.h_advance(font.glyph_id(c));
            if next > width as f32 {
                break;
            }
            shortened.push(c);
            measured = next;
        }
        shortened.push('…');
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

fn header(img: &mut RgbaImage, fonts: &Lettering, data: &Poster, dir: &Path) -> Result<()> {
    // Match the library artwork crop, keeping printed stats and side rails out.
    let cover = art::load(dir, data.cover)
        .map(|src| {
            let (w, h) = (src.width() as f64, src.height() as f64);
            let cw = w * 0.76;
            let ch = (cw * HEADER as f64 / 1480.).min(h);
            let top = (h * art::cover_center(&src) - ch / 2.).clamp(0., h - ch);
            resize(&src, 1480, HEADER, smooth().crop(w * 0.17, top, cw, ch))
        })
        .transpose()?;
    for y in 0..HEADER {
        let fade = ((HEADER - y) as f32 / 338.).min(1.);
        let base = blend(BG, Rgba([23, 37, 56, 255]), fade);
        for x in 0..WIDTH {
            let color = if let Some(src) = &cover
                && x >= 680
            {
                let mix = if x <= 1480 {
                    0.45 * (x - 680) as f32 / 800.
                } else {
                    0.45 + 0.55 * ((x - 1480) as f32 / 340.).min(1.)
                };
                let alpha = mix * fade;
                blend(base, *src.get_pixel(x - 680, y), alpha)
            } else {
                base
            };
            img.put_pixel(x, y, color);
        }
    }
    let font = &fonts.label;
    block(img, 72, 89, 60, 7, 2, ACCENT);
    block(img, 99, 62, 7, 60, 2, ACCENT);
    block(img, 80, 70, 44, 44, 22, ACCENT);
    block(img, 87, 77, 30, 30, 15, Rgba([23, 37, 56, 255]));
    block(img, 95, 85, 14, 14, 7, ACCENT);
    let split = 154 + line(img, font, "LOCK ON", (154, 92), 260, 34, ACCENT, false) + 32;
    block(img, split, 72, 3, 40, 0, RULE);
    line(
        img,
        font,
        "DECK LIST",
        (split + 35, 92),
        300,
        34,
        MUTED,
        false,
    );
    let name = data.name.replace(['\n', '\r'], " ");
    let title = if name.chars().all(|c| fonts.title.glyph_id(c).0 != 0) {
        &fonts.title
    } else {
        font
    };
    line(img, title, &name, (72, 209), 1400, 108, WHITE, false);
    let mut x = MARGIN;
    for color in &data.colors {
        let tint = crate::tint(color);
        let (r, g, b) = (tint.red(), tint.green(), tint.blue());
        block(img, x, 312, 44, 44, 22, Rgba([r, g, b, 255]));
        x += 58;
    }
    if !data.colors.is_empty() {
        x += 16;
    }
    let total = format!(
        "{} {}",
        data.total,
        if data.total == 1 { "card" } else { "cards" }
    );
    x += line(img, font, &total, (x, 334), 300, 38, WHITE, false);
    block(img, x + 32, 309, 3, 50, 0, RULE);
    x += 67;
    line(
        img,
        font,
        &data.types.join("   "),
        (x, 334),
        1650 - x,
        38,
        Rgba([213, 229, 247, 255]),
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
        block(img, x, y, CARD, 531, 18, PANEL);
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
    block(img, x, y + 543, CARD, 72, 14, PANEL);
    block(img, x, y + 543, 98, 72, 14, ACCENT);
    line(
        img,
        font,
        &format!("{}×", face.qty),
        (x + 49, y + 579),
        84,
        42,
        BG,
        true,
    );
    line(
        img,
        font,
        face.printing,
        (x + 239, y + 579),
        258,
        33,
        WHITE,
        true,
    );
    Ok(())
}

fn footer(img: &mut RgbaImage, font: &FontArc, data: &Poster, y: u32, code: &image::RgbImage) {
    block(
        img,
        MARGIN,
        y + 4,
        WIDTH - 2 * MARGIN,
        3,
        0,
        Rgba([52, 67, 88, 255]),
    );
    // Round only the outside of the white mat, never resample QR modules.
    let left = WIDTH - MARGIN - QR;
    block(img, left, y + 38, QR, QR, 18, Rgba([255; 4]));
    for (x, dy, pixel) in code.enumerate_pixels() {
        if pixel[0] == 0 {
            img.put_pixel(left + x, y + 38 + dy, Rgba([0, 0, 0, 255]));
        }
    }
    if data.levels.is_empty() {
        line(
            img,
            font,
            "Main deck",
            (72, y + 101),
            1200,
            46,
            WHITE,
            false,
        );
        line(
            img,
            font,
            "Level data unavailable",
            (72, y + 208),
            1200,
            38,
            MUTED,
            false,
        );
        return;
    }
    line(
        img,
        font,
        "Level curve",
        (72, y + 101),
        1200,
        46,
        WHITE,
        false,
    );
    let peak = data.levels.iter().map(|(_, n)| *n).max().unwrap().max(1) as f32;
    let step = 1528. / data.levels.len() as f32;
    block(img, MARGIN, y + 340, 1528, 3, 0, RULE);
    let width = (step * 0.6).min(114.).round() as u32;
    for (i, (level, n)) in data.levels.iter().enumerate() {
        let cx = MARGIN + ((i as f32 + 0.5) * step).round() as u32;
        if *n > 0 {
            let h = (128. * *n as f32 / peak).round().max(2.) as u32;
            let top = y + 340 - h;
            let r = 10.min(h / 2);
            block(img, cx - width / 2, top, width, h, r, ACCENT);
            block(img, cx - width / 2, y + 340 - r, width, r, 0, ACCENT);
            line(
                img,
                font,
                &n.to_string(),
                (cx, top - 36),
                step as u32 - 8,
                34,
                WHITE,
                true,
            );
        }
        line(
            img,
            font,
            &format!("Lv. {level}"),
            (cx, y + 390),
            step as u32 - 8,
            30,
            MUTED,
            true,
        );
    }
}

pub fn poster(d: &Deck, c: &Catalog, order: i32, dir: &Path) -> Result<RgbaImage> {
    let data = poster_data::layout(d, c, order)?;
    let code = qr(&text(d, c, order, true), QR)?;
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
        let qr = qr(&text(&deck, &cat, 0, true), QR).unwrap();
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

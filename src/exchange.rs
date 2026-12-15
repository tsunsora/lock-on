use crate::TYPES;
use crate::{
    model::{Catalog, Deck},
    store::{Library, Result, err, now, validate},
    transfer,
};
use ab_glyph::{Font, FontArc, ScaleFont, point};
#[cfg(test)]
use base64::{Engine, engine::general_purpose::STANDARD};
use image::{Rgb, RgbImage, imageops};
use qrcode::QrCode;
#[cfg(test)]
use serde_json::Value;
use std::{fs, io::Write, path::Path};
#[path = "lists.rs"]
mod lists;
pub use lists::{edit_list, import, import_with_origin, sheet, sorted, text};
pub fn backup(lib: &Library) -> Result<String> {
    if lib.decks.iter().any(|r| r.conflict) {
        return Err("Resolve deck conflicts before exporting a backup.".into());
    }
    let decks: Vec<_> = lib
        .decks
        .iter()
        .map(|r| (r.id.clone(), r.deck.clone()))
        .collect();
    transfer::encode(&decks, now())
}
pub fn save_backup(path: &Path, lib: &Library) -> Result<()> {
    let data = backup(lib)?;
    let mut file = fs::File::create_new(path).map_err(|e| {
        if e.kind() == std::io::ErrorKind::AlreadyExists {
            "That file already exists. Choose a new backup name.".to_owned()
        } else {
            err(e)
        }
    })?;
    file.write_all(data.as_bytes())
        .and_then(|_| file.sync_all())
        .map_err(err)
}
pub fn qr(s: &str, size: u32) -> Result<RgbImage> {
    let code = QrCode::new(s).map_err(err)?;
    let n = code.width() as u32;
    let scale = size / (n + 8);
    if scale == 0 {
        return Err("QR is too large".into());
    }
    let inset = (size - n * scale) / 2;
    Ok(RgbImage::from_fn(size, size, |x, y| {
        let dark = x >= inset
            && y >= inset
            && x < inset + n * scale
            && y < inset + n * scale
            && code[(
                ((x - inset) / scale) as usize,
                ((y - inset) / scale) as usize,
            )] == qrcode::Color::Dark;
        Rgb([if dark { 0 } else { 255 }; 3])
    }))
}
pub fn poster(d: &Deck, c: &Catalog, order: i32, dir: &Path) -> Result<RgbImage> {
    let cards: Vec<_> = sorted(d, c, order)
        .into_iter()
        .filter(|e| e.section == "MAIN")
        .collect();
    if cards.len() > 80 {
        return Err("Use a text file for decks larger than 80 unique cards.".into());
    }
    let mut img = RgbImage::from_pixel(
        2160,
        460 + cards.len().div_ceil(5) as u32 * 632,
        Rgb([14, 21, 34]),
    );
    let font = FontArc::try_from_vec(
        fs::read(
            Path::new(&std::env::var("WINDIR").unwrap_or_else(|_| "C:/Windows".into()))
                .join("Fonts/segoeuib.ttf"),
        )
        .map_err(err)?,
    )
    .map_err(err)?;
    let write = |buf: &mut RgbImage, txt: &str, x: i32, y: i32, size: f32, width: i32| {
        let face = font.as_scaled(size);
        let mut cursor = x as f32;
        for ch in txt.chars() {
            let glyph = face.scaled_glyph(ch);
            let step = face.h_advance(glyph.id);
            if cursor + step > (x + width) as f32 {
                break;
            }
            let mut glyph = glyph;
            glyph.position = point(cursor, y as f32);
            if let Some(path) = font.outline_glyph(glyph) {
                let rect = path.px_bounds();
                path.draw(|xx, yy, a| {
                    if let Some(px) = buf.get_pixel_mut_checked(
                        (rect.min.x as i32 + xx as i32) as u32,
                        (rect.min.y as i32 + yy as i32) as u32,
                    ) {
                        for p in &mut px.0 {
                            *p = (*p as f32 * (1. - a) + 248. * a) as u8
                        }
                    }
                })
            }
            cursor += step
        }
    };
    let stats = crate::rules::Analysis::new(c, d);
    write(&mut img, "LOCK ON     /     DECK LIST", 60, 85, 42., 1610);
    write(&mut img, &d.name, 60, 173, 82., 1610);
    let types = stats
        .types
        .iter()
        .map(|(k, v)| format!("{k} {v}"))
        .collect::<Vec<_>>()
        .join("    ");
    write(&mut img, &types, 60, 253, 43., 1610);
    let curve = stats
        .levels
        .iter()
        .map(|(k, v)| format!("Lv{k}  ×{v}"))
        .collect::<Vec<_>>()
        .join("    ");
    write(&mut img, &curve, 60, 327, 39., 1610);
    imageops::replace(&mut img, &qr(&text(d, c, order, true), 364)?, 1740, 36);
    for (i, e) in cards.iter().enumerate() {
        let (x, y) = (52 + 414 * (i % 5) as i32, 437 + 632 * (i / 5) as i32);
        if let Some(card) = c.card(&e.card_number) {
            let art = card
                .variants
                .iter()
                .find(|p| Some(&p.0) == e.printing_id.as_ref())
                .map(|v| &v.1)
                .or(card.art.as_ref());
            if let Some(src) = art
                .and_then(|f| fs::read(dir.join(f)).ok())
                .and_then(|b| image::load_from_memory(&b).ok())
            {
                let src = src
                    .resize_exact(398, 556, imageops::FilterType::Triangle)
                    .to_rgb8();
                imageops::replace(&mut img, &src, x as i64, y as i64);
            } else {
                write(&mut img, &card.name, x, y + 275, 34., 398);
            }
        }
        write(
            &mut img,
            &format!("{}×    {}", e.quantity, e.card_number),
            x + 20,
            y + 602,
            39.,
            377,
        );
    }
    Ok(img)
}
#[cfg(test)]
mod tests {
    use super::*;
    use crate::store::{Store, id};
    use serde_json::json;

    #[test]
    fn backup_detection_distinguishes_deck_lists_from_backup_metadata() {
        let c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let mut data: Value =
            serde_json::from_str(include_str!("../fixtures/kotlin-backup.json")).unwrap();
        data["decks"].as_array_mut().unwrap().truncate(1);
        let (decks, backup) = import_with_origin(&data.to_string(), &c, "Other").unwrap();
        assert!(backup);
        assert_eq!(decks.len(), 1);
        assert_eq!(json!(decks[0]), data["decks"][0]["snapshot"]);
        let (decks, backup) = import_with_origin("4 SMP-001", &c, "Other").unwrap();
        assert!(!backup);
        assert_eq!(decks[0].name, "Other");
    }

    #[test]
    fn backup_import_is_additive_and_round_trips_all_snapshot_fields() {
        let dir = std::env::temp_dir().join(id());
        let c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let db = Store::open(
            &dir,
            &[Deck {
                name: "Original".into(),
                ..Default::default()
            }],
            None,
        )
        .unwrap();
        let original = db.library().unwrap().decks.remove(0);
        let mut incoming: Value =
            serde_json::from_str(include_str!("../fixtures/kotlin-backup.json")).unwrap();
        // A source ID matching a local deck must never grant overwrite semantics.
        incoming["decks"][1]["deckId"] = json!(original.id);
        let decks = import(&format!("\u{feff}  {incoming}"), &c, "").unwrap();
        assert_eq!(decks.len(), 2);
        db.import(&decks).unwrap();
        db.import(&decks).unwrap();
        drop(db);
        let lib = Store::open(&dir, &[], None).unwrap().library().unwrap();
        assert_eq!(lib.decks.len(), 5);
        let old = lib.decks.iter().find(|r| r.id == original.id).unwrap();
        assert_eq!(old.head, original.head);
        assert_eq!(old.deck.name, "Original");
        assert!(lib.folders.iter().any(|f| f == "League"));
        let path = dir.join("backup.json");
        save_backup(&path, &lib).unwrap();
        let text = fs::read_to_string(&path).unwrap();
        assert!(save_backup(&path, &lib).is_err());
        assert_eq!(fs::read_to_string(&path).unwrap(), text);
        let restored = transfer::decode(&text).unwrap();
        assert_eq!(restored.len(), 5);
        for source in incoming["decks"].as_array().unwrap() {
            assert_eq!(
                restored
                    .iter()
                    .filter(|(_, d)| json!(d) == source["snapshot"])
                    .count(),
                2
            );
        }
    }

    #[test]
    fn invalid_backups_cannot_be_reinterpreted_as_loose_text() {
        let c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let text = r#"{"format":"lock-on-backup","formatVersion":1,"exportedAt":1,"decks":[{"deckId":"a","snapshot":{"name":"SMP-001"}}]}"#;
        assert!(edit_list(text, &c, "").is_err());
        assert!(import(&text[..text.len() - 1], &c, "").is_err());
        assert!(import(&text.replace("lock-on-backup", "unknown"), &c, "").is_err());
        assert_eq!(
            import("[Side deck]\n1 SMP-001", &c, "").unwrap()[0].count("CONSIDERING"),
            1
        );
    }

    #[test]
    fn quantities_are_not_silently_replaced_by_one() {
        let c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        for bad in [
            "-2 SMP-001",
            "2.5 SMP-001",
            r#"{"main":{"SMP-001":-2}}"#,
            r#"[{"cardNumber":"SMP-001","copies":"oops"}]"#,
            r#"["SMP-001",{"qty":2}]"#,
        ] {
            assert!(import(bad, &c, "").is_err(), "{bad}");
        }
        for good in ["3xSMP-001", "3 × SMP-001", r#"{"main":{"SMP-001":"3"}}"#] {
            assert_eq!(
                import(good, &c, "").unwrap()[0].copies("SMP-001", "MAIN"),
                3
            );
        }
    }
    #[test]
    fn import_codes() {
        let c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let data = r#"{"d":{"deck":{"SMP-001":3},"extra":{"SMP-002":2}}}"#;
        let bare = STANDARD.encode(data);
        for s in [data, bare.trim_end_matches('=')] {
            let d = import(s, &c, "").unwrap().remove(0);
            assert_eq!(d.count("MAIN"), 3);
            assert_eq!(d.count("CONSIDERING"), 2);
        }
    }
    #[test]
    fn import_external_formats() {
        let mut c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let number = c.cards[0].card_number.clone();
        c.cards[0]
            .variants
            .push((format!("{number}_p1"), String::new()));
        let rows =
            format!("{number};{number}, {number}\n1 {number}-p1\n=== Side Deck ===\n2 {number}_P9");
        let d = import(&rows, &c, "").unwrap().remove(0);
        assert_eq!(d.name, "Imported deck");
        assert_eq!(d.entries.len(), 2);
        assert_eq!(d.entries[0].quantity, 4);
        assert_eq!(d.entries[0].printing_id, Some(format!("{number}_p1")));
        assert_eq!(d.copies(&number, "CONSIDERING"), 2);
        assert!(import(&format!("99999999999999 {number}"), &c, "").is_err());
        for card in &mut c.cards {
            card.name = "Zaku Ⅱ".into();
        }
        assert!(
            import("4 Zaku II", &c, "")
                .err()
                .unwrap()
                .contains("Use a card number")
        );
    }
    #[test]
    fn roundtrip() {
        let c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let d = import(
            "# Alpha\n4 x SMP-001\n// Side deck\n2 SMP-001",
            &c,
            "Example",
        )
        .unwrap()
        .remove(0);
        assert_eq!(d.count("MAIN"), 4);
        assert_eq!(d.count("CONSIDERING"), 2);
        let t = text(&d, &c, 0, false);
        assert_eq!(import(&t, &c, "Test").unwrap()[0].entries, d.entries);
        assert_eq!(qr(&t, 400).unwrap().width(), 400);
        let x = import(
            r#"{"slots":[["SMP-001",{"count":3}]],"sideboardSlots":["SMP-002"]}"#,
            &c,
            "Imported",
        )
        .unwrap();
        assert_eq!(x[0].count("MAIN"), 3);
        assert_eq!(x[0].count("CONSIDERING"), 1);
    }
}

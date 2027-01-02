use crate::TYPES;
use crate::{
    store::{Library, Result, err, now, validate},
    transfer,
};
#[cfg(test)]
use base64::{Engine, engine::general_purpose::STANDARD};
pub use deck_core::lists::example;
use deck_core::{lists::Lists, poster_data};
use image::{Rgb, RgbImage};
use qrcode::QrCode;
#[cfg(test)]
use serde_json::Value;
use std::{fs, io::Write, path::Path};

pub const LISTS: Lists = Lists {
    types: &TYPES,
    validate,
};

pub fn backup(lib: &Library) -> Result<String> {
    if lib.decks.iter().any(|r| r.conflict) {
        return Err("Resolve deck conflicts before exporting a backup.".into());
    }
    transfer::encode_refs(lib.decks.iter().map(|r| (r.id.as_str(), &r.deck)), now())
}
pub fn save_backup(path: &Path, lib: &Library) -> Result<()> {
    save_new(path, &backup(lib)?)
}
pub fn save_new(path: &Path, data: &str) -> Result<()> {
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
#[path = "poster.rs"]
mod poster;
pub use poster::{poster, thumbnail};

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::{Catalog, Deck};
    use crate::store::{Store, id};
    use serde_json::json;

    #[test]
    fn list_order_for_token_and_extra_card_types() {
        let mut cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        cat.cards[0].kind = "EX_BASE".into();
        cat.cards[1].kind = "UNIT_TOKEN".into();
        cat.prepare();
        let d: Deck = serde_json::from_value(serde_json::json!({
            "name":"Trial","entries":[
                {"cardNumber":"SMP-001","quantity":1},
                {"cardNumber":"SMP-002","quantity":1}
            ]
        }))
        .unwrap();
        assert_eq!(LISTS.sorted(&d, &cat, 2)[0].card_number, "SMP-002");
    }

    #[test]
    fn list_import_checks_the_existing_size_boundary() {
        let cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        // Each NUL expands to six bytes in a JSON backup.
        let title = "\0".repeat(transfer::MAX_BYTES / 6);
        let result = LISTS.import("1 SMP-001", &cat, &title);
        assert!(result.is_ok());
    }

    #[test]
    fn lists_accept_counts_after_the_card_and_names_that_look_like_numbers() {
        let mut c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        c.cards[0].name = "Gundam NT-1".into();
        c.cards[1].name = "Side 7".into();
        c.cards[2].name = "0 Gundam".into();
        c.prepare();
        let ids: Vec<_> = c.cards[..3].iter().map(|v| v.card_number.clone()).collect();
        let read = |text: &str| {
            let deck = LISTS.import(text, &c, "").unwrap().remove(0);
            deck.entries
                .iter()
                .map(|e| (e.card_number.clone(), e.quantity))
                .collect::<Vec<_>>()
        };
        let (a, b, z) = (&ids[0], &ids[1], &ids[2]);
        for line in [
            format!("4 {a}"),
            format!("x4 {a}"),
            format!("{a} 4"),
            format!("{a} x4"),
            format!("{a}x4"),
            format!("{a} x 4"),
            format!("{a},4"),
            format!("{a}\t4"),
            format!("{a} Gundam NT-1 x4"),
            format!("{a} Gundam NT-1 4"),
            format!("4 Gundam NT-1 ({a})"),
            "4 Gundam NT-1".into(),
            "Gundam NT-1 x4".into(),
        ] {
            assert_eq!(read(&line), [(a.clone(), 4)], "{line}");
        }
        assert_eq!(read(&format!("{a} Gundam NT-1")), [(a.clone(), 1)]);
        assert_eq!(read("Side 7"), [(b.clone(), 1)]);
        assert_eq!(read("3 Side 7"), [(b.clone(), 3)]);
        assert_eq!(read("Side 7 x3"), [(b.clone(), 3)]);
        assert_eq!(read(&format!("{b} Side 7")), [(b.clone(), 1)]);
        assert_eq!(read("0 Gundam"), [(z.clone(), 1)]);
        assert_eq!(read("2 0 Gundam"), [(z.clone(), 2)]);
        assert_eq!(read(&format!("{a}, {b}")), [(a.clone(), 1), (b.clone(), 1)]);
        // Cards from a newer catalog stay in the list.
        assert_eq!(read("GD99-001 x2"), [("GD99-001".into(), 2)]);
        assert!(LISTS.import(&format!("{a} x0"), &c, "").is_err());
    }

    #[test]
    fn backup_detection_distinguishes_deck_lists_from_backup_metadata() {
        let c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let mut data: Value =
            serde_json::from_str(include_str!("../fixtures/kotlin-backup.json")).unwrap();
        data["decks"].as_array_mut().unwrap().truncate(1);
        let (decks, backup) = LISTS
            .import_with_origin(&data.to_string(), &c, "Other")
            .unwrap();
        assert!(backup);
        assert_eq!(decks.len(), 1);
        assert_eq!(json!(decks[0]), data["decks"][0]["snapshot"]);
        let (decks, backup) = LISTS.import_with_origin("4 SMP-001", &c, "Other").unwrap();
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
        let decks = LISTS
            .import(&format!("\u{feff}  {incoming}"), &c, "")
            .unwrap();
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
        assert!(save_new(&path, "private archive").is_err());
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
        assert!(LISTS.edit_list(text, &c, "").is_err());
        assert!(LISTS.import(&text[..text.len() - 1], &c, "").is_err());
        assert!(
            LISTS
                .import(&text.replace("lock-on-backup", "unknown"), &c, "")
                .is_err()
        );
        assert_eq!(
            LISTS.import("[Side deck]\n1 SMP-001", &c, "").unwrap()[0].count("CONSIDERING"),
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
            assert!(LISTS.import(bad, &c, "").is_err(), "{bad}");
        }
        for good in ["3xSMP-001", "3 × SMP-001", r#"{"main":{"SMP-001":"3"}}"#] {
            assert_eq!(
                LISTS.import(good, &c, "").unwrap()[0].copies("SMP-001", "MAIN"),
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
            let d = LISTS.import(s, &c, "").unwrap().remove(0);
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
        let d = LISTS.import(&rows, &c, "").unwrap().remove(0);
        assert_eq!(d.name, "Imported deck");
        assert_eq!(d.entries.len(), 2);
        assert_eq!(d.entries[0].quantity, 4);
        assert_eq!(d.entries[0].printing_id, Some(format!("{number}_p1")));
        assert_eq!(d.copies(&number, "CONSIDERING"), 2);
        assert!(
            LISTS
                .import(&format!("99999999999999 {number}"), &c, "")
                .is_err()
        );
        for card in &mut c.cards {
            card.name = "Zaku Ⅱ".into();
        }
        c.prepare();
        assert!(
            LISTS
                .import("4 Zaku II", &c, "")
                .err()
                .unwrap()
                .contains("Use a card number")
        );
    }
    #[test]
    fn roundtrip() {
        let c: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let d = LISTS
            .import(
                "# Alpha\n4 x SMP-001\n// Side deck\n2 SMP-001",
                &c,
                "Example",
            )
            .unwrap()
            .remove(0);
        assert_eq!(d.count("MAIN"), 4);
        assert_eq!(d.count("CONSIDERING"), 2);
        let t = LISTS.text(&d, &c, 0, false);
        assert_eq!(LISTS.import(&t, &c, "Test").unwrap()[0].entries, d.entries);
        assert_eq!(qr(&t, 400).unwrap().width(), 400);
        let x = LISTS
            .import(
                r#"{"slots":[["SMP-001",{"count":3}]],"sideboardSlots":["SMP-002"]}"#,
                &c,
                "Imported",
            )
            .unwrap();
        assert_eq!(x[0].count("MAIN"), 3);
        assert_eq!(x[0].count("CONSIDERING"), 1);
    }
}

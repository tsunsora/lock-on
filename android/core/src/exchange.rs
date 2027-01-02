use crate::{
    model::{Catalog, Deck},
    transfer,
};
use qrcode::{Color, QrCode};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};

type Result<T> = std::result::Result<T, String>;
const TYPES: [&str; 6] = ["*", "UNIT", "PILOT", "COMMAND", "BASE", "RESOURCE"];

fn err(e: impl ToString) -> String {
    e.to_string()
}
fn validate(d: &Deck) -> Result<()> {
    transfer::encode_refs([("check", d)], 0).map(|_| ())
}

use deck_core::{lists::Lists, poster_data};

pub(crate) const LISTS: Lists = Lists {
    types: &TYPES,
    validate,
};

// Android draws the grid at an integer scale, with a four-module quiet zone.
fn qr(text: &str) -> Result<String> {
    let qr = QrCode::new(text)
        .map_err(|_| "This deck is too large for one QR code. Share the text instead.")?;
    Ok(qr
        .to_colors()
        .into_iter()
        .map(|pixel| if pixel == Color::Dark { '1' } else { '0' })
        .collect())
}

fn preview(cat: &Catalog, input: &str) -> Result<String> {
    if input.len() > 1024 * 1024 {
        return Err("Use Import backup for files larger than 1 MiB".into());
    }
    let decks = LISTS.import(input, cat, "")?;
    let mut summary = Vec::new();
    let mut copies = Vec::new();
    for d in decks {
        let unknown = d
            .entries
            .iter()
            .filter(|e| cat.card(&e.card_number).is_none())
            .count();
        let mut line = format!(
            "{}\n{} main · {} resources · {} side",
            d.name,
            d.count("MAIN"),
            d.count("RESOURCE"),
            d.count("CONSIDERING")
        );
        if unknown != 0 {
            line.push_str(&format!("\n{unknown} unknown entries · read-only"));
        }
        summary.push(line);
        copies.push((format!("lab-{:032x}", rand::random::<u128>()), d));
    }
    let backup = transfer::encode(&copies, 0)?;
    Ok(json!({"summary":summary.join("\n\n"),"backup":backup}).to_string())
}

fn snapshot_key(d: &Deck) -> Result<String> {
    Ok(format!(
        "{:x}",
        Sha256::digest(serde_json::to_vec(d).map_err(err)?)
    ))
}

pub(super) fn replace_list(cat: &Catalog, deck: &mut Deck, arg: &str) -> Result<()> {
    let form: Value = serde_json::from_str(arg).map_err(err)?;
    if form["source"] != snapshot_key(deck)? {
        return Err("The deck changed. Reopen the text editor first.".into());
    }
    let text = form["text"].as_str().ok_or("Missing card list")?;
    let mut parsed = LISTS.edit_list(text, cat, &deck.name)?;
    if parsed.len() != 1 {
        return Err("Use Import to add multiple decks.".into());
    }
    let mut target = parsed.remove(0);
    if !crate::can_edit(cat, &target) {
        return Err("Check card numbers and sections before replacing the list.".into());
    }
    // Preserve the printing when an unchanged line uses a base card number.
    for e in &mut target.entries {
        if e.printing_id.is_none() {
            e.printing_id = deck
                .entries
                .iter()
                .find(|old| old.card_number == e.card_number && old.section == e.section)
                .and_then(|old| old.printing_id.clone());
        }
    }
    deck.entries = target.entries;
    deck.name = target.name;
    deck.tags = target.tags;
    Ok(())
}

pub(super) fn request(cat: &Catalog, deck: &Deck, arg: &str, n: i32) -> Result<String> {
    if n == 5 {
        return preview(cat, arg);
    }
    if n == 6 {
        let mut candidate = deck.clone();
        replace_list(cat, &mut candidate, arg)?;
        return Ok(json!({"preview":LISTS.text(&candidate,cat,0,false)}).to_string());
    }
    if !(0..=4).contains(&n) {
        return Err("Unknown list order".into());
    }
    match arg {
        "example" => Ok(json!({"text":deck_core::lists::example(cat)}).to_string()),
        "text" => Ok(
            json!({"text":LISTS.text(deck,cat,n,false), "source":snapshot_key(deck)?}).to_string(),
        ),
        "sheet" => Ok(json!({"html":LISTS.sheet(deck,cat,n)}).to_string()),
        "qr" | "poster" => {
            let compact = LISTS.text(deck, cat, n, true);
            let grid = qr(&compact);
            if arg == "qr" {
                return Ok(json!({"grid":grid?,"text":compact}).to_string());
            }
            let mut poster =
                serde_json::to_value(poster_data::layout(&LISTS, deck, cat, n)?).map_err(err)?;
            poster["grid"] = grid.unwrap_or_default().into();
            Ok(poster.to_string())
        }
        _ => Err("Unknown export format".into()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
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
        assert_eq!(LISTS.sorted(&d, &cat, 2)[0].card_number, "SMP-001");
    }

    #[test]
    fn list_import_checks_the_existing_size_boundary() {
        let cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        // Each NUL expands to six bytes in a JSON backup.
        let title = "\0".repeat(transfer::MAX_BYTES / 6);
        let result = LISTS.import("1 SMP-001", &cat, &title);
        assert_eq!(result.err().unwrap(), "Backup exceeds 32 MiB");
    }

    #[test]
    fn import_hint_uses_valid_numbers_and_active_copy_limits() {
        let mut cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        cat.cards[0].card_number = "LOCAL_ALPHA".into();
        cat.rules.max_copies = 1;
        cat.prepare();
        let deck = Deck::default();
        let hint: Value =
            serde_json::from_str(&request(&cat, &deck, "example", 0).unwrap()).unwrap();
        let text = hint["text"].as_str().unwrap();
        assert!(!text.contains("LOCAL_ALPHA"));
        assert!(text.lines().all(|line| line.starts_with("1 ")));
        assert!(request(&cat, &deck, text, 5).is_ok());
    }

    #[test]
    fn phone_exchange_uses_the_desktop_formats() {
        let mut cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        cat.prepare();
        let deck = Deck::default();
        let source = "# Unit <Test>\n4 SMP-001\n// Side deck\n1 SMP-001";
        let v: Value = serde_json::from_str(&request(&cat, &deck, source, 5).unwrap()).unwrap();
        let imported = transfer::decode(v["backup"].as_str().unwrap())
            .unwrap()
            .remove(0)
            .1;
        assert_eq!(imported.count("MAIN"), 4);
        assert_eq!(imported.count("CONSIDERING"), 1);
        for order in 0..5 {
            let v: Value =
                serde_json::from_str(&request(&cat, &imported, "text", order).unwrap()).unwrap();
            let parsed = LISTS
                .import(v["text"].as_str().unwrap(), &cat, "")
                .unwrap()
                .remove(0);
            assert_eq!(parsed.entries, imported.entries);
        }
        let poster: Value =
            serde_json::from_str(&request(&cat, &imported, "poster", 0).unwrap()).unwrap();
        assert_eq!(poster["cards"].as_array().unwrap().len(), 1);
        assert_eq!(poster["cards"][0]["qty"], 4);
        assert_eq!(poster["cards"][0]["printing"], "SMP-001");
        assert_eq!(poster["total"], 4);
        assert_eq!(
            poster["grid"],
            qr(&LISTS.text(&imported, &cat, 0, true)).unwrap()
        );
        assert!(
            request(&cat, &imported, "sheet", 0)
                .unwrap()
                .contains("&lt;Test&gt;")
        );
        assert!(request(&cat, &deck, "no such card", 5).is_err());
        assert!(request(&cat, &deck, "poster", 0).is_err());
        let mut edited = imported.clone();
        edited.notes = "Keep these notes".into();
        let change =
            json!({"source":snapshot_key(&edited).unwrap(),"text":"# Beta\n2 SMP-001"}).to_string();
        assert!(request(&cat, &edited, &change, 6).is_ok());
        replace_list(&cat, &mut edited, &change).unwrap();
        assert_eq!(edited.notes, "Keep these notes");
        assert_eq!(edited.count("MAIN"), 2);
        assert!(replace_list(&cat, &mut edited, &change).is_err());
    }
}

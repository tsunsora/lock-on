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
    transfer::encode(&[("check".into(), d.clone())], 0).map(|_| ())
}

#[path = "../../../src/lists.rs"]
#[allow(dead_code)]
mod lists;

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
    if let Ok(v) = serde_json::from_str::<Value>(input.trim_start_matches('\u{feff}'))
        && v["format"] == "lock-on-archive"
    {
        return Err(
            "Use Settings → Backups & migration → Import private archive to keep your history."
                .into(),
        );
    }
    let decks = lists::import(input, cat, "")?;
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
    let mut parsed = lists::edit_list(text, cat, &deck.name)?;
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
        return Ok(json!({"preview":lists::text(&candidate,cat,0,false)}).to_string());
    }
    if !(0..=4).contains(&n) {
        return Err("Unknown list order".into());
    }
    match arg {
        "text" => Ok(
            json!({"text":lists::text(deck,cat,n,false), "source":snapshot_key(deck)?}).to_string(),
        ),
        "sheet" => Ok(json!({"html":lists::sheet(deck,cat,n)}).to_string()),
        "qr" | "poster" => {
            let compact = lists::text(deck, cat, n, true);
            let grid = qr(&compact);
            if arg == "qr" {
                return Ok(json!({"grid":grid?}).to_string());
            }
            let cards: Vec<_> = lists::sorted(deck, cat, n).into_iter()
                .filter(|e| e.section == "MAIN")
                .map(|e| {
                    let c = cat.card(&e.card_number);
                    let key = c.and_then(|card| {
                        card.variants.iter().find(|(id,_)| Some(id) == e.printing_id.as_ref())
                            .map(|(_,key)| key).or(card.art.as_ref())
                    });
                    json!({
                        "id": e.card_number, "printing": e.printing_id.as_ref().unwrap_or(&e.card_number),
                        "qty": e.quantity, "art": key.map_or("", String::as_str), "name": c.map_or("", |c| c.name.as_str())
                    })
                }).collect();
            if cards.len() > 80 {
                return Err("Use a list for more than 80 distinct main deck cards.".into());
            }
            if cards.is_empty() {
                return Err("Add main deck cards before making an image.".into());
            }
            let stats = crate::rules::Analysis::new(cat, deck);
            let types = stats
                .types
                .iter()
                .map(|(k, v)| format!("{k} {v}"))
                .collect::<Vec<_>>()
                .join("   ·   ");
            let levels = stats
                .levels
                .iter()
                .map(|(k, v)| format!("Lv{k} ×{v}"))
                .collect::<Vec<_>>()
                .join("   ");
            Ok(json!({"grid":grid.unwrap_or_default(),"cards":cards, "name":deck.name, "total":deck.count("MAIN"),"types":types,"levels":levels}).to_string())
        }
        _ => Err("Unknown export format".into()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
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
            let parsed = lists::import(v["text"].as_str().unwrap(), &cat, "")
                .unwrap()
                .remove(0);
            assert_eq!(parsed.entries, imported.entries);
        }
        let poster: Value =
            serde_json::from_str(&request(&cat, &imported, "poster", 0).unwrap()).unwrap();
        assert_eq!(poster["cards"].as_array().unwrap().len(), 1);
        assert!(poster["grid"].as_str().unwrap().len() >= 21 * 21);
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

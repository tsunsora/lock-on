use crate::model::Deck;
use serde::{Deserialize, Serialize};
use std::collections::HashSet;

pub const MAX_BYTES: usize = 32 * 1024 * 1024;
pub const MAX_COPIES: i32 = 1000;
pub const MAX_ENTRIES: usize = 5000;
const FORMAT: &str = "lock-on-backup";

#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Backup<T, Id = String> {
    format: String,
    format_version: u32,
    exported_at: i64,
    decks: Vec<Item<T, Id>>,
}
#[derive(Deserialize, Serialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
struct Item<T, Id> {
    deck_id: Id,
    snapshot: T,
}

// Validate separately from gameplay. Incomplete, over-limit and out-of-catalog
// cards must travel intact, even when this installation cannot play them.
fn validate(id: &str, d: &Deck) -> Result<(), String> {
    if id.trim().is_empty() || d.deleted {
        return Err("Expected a named, active deck with an ID".into());
    }
    validate_snapshot(d)
}

// A tombstone is valid in revision history but never in an active-deck backup.
pub(crate) fn validate_snapshot(d: &Deck) -> Result<(), String> {
    if d.name.trim().is_empty() {
        return Err("Expected a deck name".into());
    }
    if d.entries.len() > MAX_ENTRIES || d.matches.len() > 100000 {
        return Err(format!("Deck too large: {}", d.name));
    }
    if d.other.get("format").is_some_and(|v| !v.is_string()) {
        return Err("Invalid deck format".into());
    }
    let mut seen = HashSet::with_capacity(d.entries.len());
    for e in &d.entries {
        if e.card_number.trim().is_empty()
            || !(1..=MAX_COPIES).contains(&e.quantity)
            || !matches!(e.section.as_str(), "MAIN" | "RESOURCE" | "CONSIDERING")
            || !seen.insert((&e.section, &e.card_number))
        {
            return Err(format!("Invalid or duplicate entry in {}", d.name));
        }
    }
    let mut games = HashSet::with_capacity(d.matches.len());
    for g in &d.matches {
        if g.id.trim().is_empty()
            || !games.insert(&g.id)
            || !matches!(g.result.as_str(), "WIN" | "LOSS" | "DRAW")
        {
            return Err(format!("Invalid or duplicate match in {}", d.name));
        }
    }
    Ok(())
}

pub fn decode(text: &str) -> Result<Vec<(String, Deck)>, String> {
    if text.len() > MAX_BYTES {
        return Err("Backup exceeds 32 MiB".into());
    }
    let b: Backup<serde_json::Value> = serde_json::from_str(text.trim_start_matches('\u{feff}'))
        .map_err(|_| "Expected a Lock On backup with version and export time")?;
    if b.format != FORMAT || b.format_version != 1 {
        return Err("Unsupported Lock On backup format or version".into());
    }
    let mut ids = HashSet::new();
    let mut out = Vec::new();
    for item in b.decks {
        if !ids.insert(item.deck_id.clone()) {
            return Err("Duplicate deck ID".into());
        }
        // Reject new nested fields rather than discarding them on the next save.
        // Deck-level extensions are already retained by Deck.other.
        if let Some(entries) = item.snapshot["entries"].as_array() {
            for e in entries {
                if e.as_object().is_some_and(|obj| {
                    obj.keys().any(|k| {
                        !matches!(
                            k.as_str(),
                            "cardNumber" | "section" | "quantity" | "printingId"
                        )
                    })
                }) {
                    return Err("Unsupported card entry fields".into());
                }
            }
        }
        if let Some(games) = item.snapshot["matches"].as_array() {
            for g in games {
                if g["playedAt"].as_i64().is_none()
                    || g.as_object().is_some_and(|obj| {
                        obj.keys().any(|k| {
                            !matches!(
                                k.as_str(),
                                "id" | "playedAt" | "result" | "opponent" | "wentFirst" | "notes"
                            )
                        })
                    })
                {
                    return Err("Missing timestamp or unsupported match fields".into());
                }
            }
        }
        let d: Deck = serde_json::from_value(item.snapshot)
            .map_err(|_| "Invalid deck contents or unsupported entry or match fields")?;
        validate(&item.deck_id, &d)?;
        out.push((item.deck_id, d));
    }
    Ok(out)
}

#[allow(dead_code)] // Android supplies an owned library. Windows passes borrowed records.
pub fn encode(decks: &[(String, Deck)], exported_at: i64) -> Result<String, String> {
    encode_refs(
        decks.iter().map(|(id, deck)| (id.as_str(), deck)),
        exported_at,
    )
}

pub fn encode_refs<'a>(
    decks: impl IntoIterator<Item = (&'a str, &'a Deck)>,
    exported_at: i64,
) -> Result<String, String> {
    let mut ids = HashSet::new();
    let mut items = Vec::new();
    for (id, deck) in decks {
        validate(id, deck)?;
        if !ids.insert(id) {
            return Err("Duplicate deck ID".into());
        }
        items.push(Item {
            deck_id: id,
            snapshot: deck,
        });
    }
    let text = serde_json::to_string(&Backup {
        format: FORMAT.into(),
        format_version: 1,
        exported_at,
        decks: items,
    })
    .map_err(|e| e.to_string())?;
    if text.len() > MAX_BYTES {
        return Err("Backup exceeds 32 MiB".into());
    }
    Ok(text)
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Archive {
    format: String,
    format_version: u32,
    pub revisions: Vec<serde_json::Value>,
    pub kept_folders: Vec<String>,
    pub settings: std::collections::BTreeMap<String, String>,
    pub catalog: serde_json::Value,
}

pub fn archive(text: &str) -> Result<Archive, String> {
    if text.len() > MAX_BYTES {
        return Err("Archive exceeds 32 MiB".into());
    }
    let a: Archive = serde_json::from_str(text.trim_start_matches('\u{feff}'))
        .map_err(|_| "Invalid private archive")?;
    if a.format != "lock-on-archive" || a.format_version != 1 || !a.catalog["cards"].is_array() {
        return Err("Unsupported private archive".into());
    }
    let mut seen = std::collections::HashMap::new();
    for r in &a.revisions {
        let field = |k: &str| {
            r[k].as_str()
                .filter(|s| !s.trim().is_empty())
                .ok_or("Missing revision field")
        };
        let id = field("revisionId")?;
        let deck = field("deckId")?;
        field("originDeviceId")?;
        if r["dataFormatVersion"] != 3 || r["createdAt"].as_i64().is_none() || seen.contains_key(id)
        {
            return Err("Invalid or incompatible revision".into());
        }
        let mut unique = HashSet::new();
        for p in r["parents"].as_array().ok_or("Missing parents")? {
            let parent = p.as_str().ok_or("Invalid parent")?;
            if seen.get(parent) != Some(&deck) || !unique.insert(parent) {
                return Err("Missing, duplicate or unrelated parent revision".into());
            }
        }
        seen.insert(id, deck);
        let d = Deck::deserialize(&r["snapshot"]).map_err(|_| "Invalid archived deck")?;
        if serde_json::json!(d) != r["snapshot"] {
            return Err("Incomplete or unsupported archived snapshot".into());
        }
        validate_snapshot(&d)?;
    }
    Ok(a)
}

// A snapshot-only destination cannot safely choose between conflicting versions.
#[allow(dead_code)]
pub fn active_from_archive(text: &str) -> Result<Vec<(String, Deck)>, String> {
    let a = archive(text)?;
    let parents: HashSet<_> = a
        .revisions
        .iter()
        .flat_map(|r| r["parents"].as_array().unwrap())
        .filter_map(|v| v.as_str())
        .collect();
    let mut ids = HashSet::new();
    let mut decks = Vec::new();
    for r in &a.revisions {
        if parents.contains(r["revisionId"].as_str().unwrap()) {
            continue;
        }
        let id = r["deckId"].as_str().unwrap();
        if !ids.insert(id) {
            return Err("Resolve conflicting versions in Lock On before mobile import".into());
        }
        if r["snapshot"]["deleted"] != true {
            decks.push((
                id.to_owned(),
                Deck::deserialize(&r["snapshot"]).map_err(|_| "Invalid snapshot")?,
            ));
        }
    }
    Ok(decks)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::{Value, json};
    const BACKUP: &str = include_str!("../fixtures/kotlin-backup.json");
    const ARCHIVE: &str = include_str!("../fixtures/kotlin-archive.json");
    #[test]
    fn extension_numbers_survive_repeated_serialization() {
        let mut decks = decode(BACKUP).unwrap();
        let number: Value = serde_json::from_str("1.123456789123457345").unwrap();
        decks[0].1.other.insert("weight".into(), number);
        let exported = encode(&decks, 0).unwrap();
        assert_eq!(decode(&exported).unwrap()[0].1.other, decks[0].1.other);
    }
    #[test]
    fn production_kotlin_roundtrip() {
        let original: Value = serde_json::from_str(BACKUP).unwrap();
        let decks = decode(BACKUP).unwrap();
        let returned = encode(&decks, original["exportedAt"].as_i64().unwrap()).unwrap();
        assert_eq!(original, serde_json::from_str::<Value>(&returned).unwrap());
        let active = active_from_archive(ARCHIVE).unwrap();
        assert_eq!(active.len(), 2);
        for (id, d) in &decks {
            assert_eq!(
                json!(d),
                json!(active.iter().find(|(key, _)| key == id).unwrap().1)
            );
        }
    }
    #[test]
    fn reject_bad_input_before_import() {
        let b: Value = serde_json::from_str(BACKUP).unwrap();
        for (path, value) in [
            ("/formatVersion", json!(2)),
            ("/decks/1/deckId", json!("second")),
            ("/decks/1/snapshot/matches/0/result", json!("BAD")),
            ("/decks/1/snapshot/entries/0/quantity", json!(0)),
            ("/decks/1/snapshot/deleted", json!(true)),
        ] {
            let mut invalid = b.clone();
            *invalid.pointer_mut(path).unwrap() = value;
            assert!(decode(&invalid.to_string()).is_err());
        }
        let mut a: Value = serde_json::from_str(ARCHIVE).unwrap();
        a["revisions"][1]["parents"] = json!([]);
        assert!(active_from_archive(&a.to_string()).is_err());
        a["revisions"][1]["parents"] = json!(["missing"]);
        assert!(archive(&a.to_string()).is_err());
    }
}

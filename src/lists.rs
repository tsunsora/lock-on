// Portable deck-list formats shared by Windows and Android.
// Native storage, image rendering and file pickers stay with each platform.
use crate::{
    model::{Catalog, Deck, Entry, list_id},
    transfer,
};
use base64::{Engine, engine::general_purpose::STANDARD};
use regex::Regex;
use serde_json::Value;
use std::{collections::HashMap, sync::LazyLock};

type Result<T> = std::result::Result<T, String>;
fn err(e: impl ToString) -> String {
    e.to_string()
}

/// Keep the caller's type order and validation boundary for all list formats.
pub struct Lists {
    pub types: &'static [&'static str],
    pub validate: fn(&Deck) -> Result<()>,
}

#[cfg(test)]
pub(crate) const TEST_LISTS: Lists = Lists {
    types: &crate::model::TYPES,
    // Check both import boundaries on every successful test parse.
    validate: |deck| {
        transfer::validate_snapshot(deck)?;
        transfer::encode_refs([("check", deck)], 0).map(|_| ())
    },
};

static CARD: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)\b[A-Z]{1,6}\d*-\d+[a-z0-9_]*(?:-p\d+)?\b").unwrap());

impl Lists {
    pub fn sorted<'a>(&self, d: &'a Deck, c: &'a Catalog, order: i32) -> Vec<&'a Entry> {
        let mut entries: Vec<_> = d.entries.iter().collect();
        entries.sort_by_cached_key(|e| {
            let card = c.card(&e.card_number);
            let group = match e.section.as_str() {
                "RESOURCE" => 1,
                "CONSIDERING" => 2,
                _ => 0,
            };
            let kind = self
                .types
                .iter()
                .position(|t| card.is_some_and(|v| v.kind == **t))
                .unwrap_or(9);
            let l = card.and_then(|v| v.level).unwrap_or(99);
            let k = card.and_then(|v| v.cost).unwrap_or(99);
            let sort = match order {
                1 => (k, l, ""),
                2 => (0, 0, ""),
                3 => (0, 0, card.map_or("", |v| v.name.as_str())),
                4 => (-e.quantity, l, ""),
                _ => (l, k, ""),
            };
            (group, kind, sort, e.card_number.as_str())
        });
        entries
    }
    pub fn text(&self, d: &Deck, c: &Catalog, order: i32, compact: bool) -> String {
        let mut t = format!("# {}\n", d.name.replace(['\r', '\n'], " "));
        if !compact && !d.tags.is_empty() {
            t += &format!(
                "// Tags: {}\n",
                d.tags.join(", ").replace(['\r', '\n'], " ")
            )
        }
        let entries = self.sorted(d, c, order);
        for (zone, heading) in [
            ("MAIN", "Main deck"),
            ("RESOURCE", "Resource deck"),
            ("CONSIDERING", "Side deck"),
        ] {
            let count = d.count(zone);
            if count == 0 || compact && zone == "CONSIDERING" {
                continue;
            }
            t += &format!("// {heading} ({count})\n");
            let mut kind = "";
            for e in entries.iter().filter(|e| e.section == zone) {
                let card = c.card(&e.card_number);
                if !compact
                    && zone == "MAIN"
                    && let Some(v) = card
                    && kind != v.kind
                {
                    kind = &v.kind;
                    t += &format!("// {}\n", kind.replace(['\r', '\n'], " "))
                }
                // A backup may name an unknown printing or a printing that now
                // belongs to another card. Never export it as a different card.
                let id = e
                    .printing_id
                    .as_deref()
                    .filter(|id| {
                        CARD.find(id).is_some_and(|m| m.as_str() == *id)
                            && c.list_entry(id).is_some_and(|(card, printing)| {
                                card.card_number == e.card_number && printing == Some(*id)
                            })
                    })
                    .unwrap_or(&e.card_number)
                    .split(['\r', '\n'])
                    .next()
                    .unwrap_or_default();
                t += &format!("{} {id}", e.quantity);
                if !compact && let Some(v) = card {
                    t.push(' ');
                    t += &v.name.replace(['\r', '\n'], " ")
                }
                t.push('\n');
            }
        }
        t
    }
}

fn lz(input: &str) -> Option<String> {
    if input.len() > 200000 {
        return None;
    }
    let bytes = input
        .bytes()
        .map(|b| {
            b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+-$"
                .iter()
                .position(|c| *c == b)
        })
        .collect::<Option<Vec<_>>>()?;
    let mut pos = 0;
    let mut read = |n: usize| {
        let mut val = 0usize;
        for i in 0..n {
            val |= ((bytes.get(pos / 6)? >> (5 - pos % 6)) & 1) << i;
            pos += 1
        }
        Some(val)
    };
    let first = match read(2)? {
        0 => read(8)?,
        1 => read(16)?,
        _ => return None,
    };
    let mut prev = vec![first as u16];
    let mut dict = vec![vec![], vec![], vec![], prev.clone()];
    let mut result = prev.clone();
    let (mut bits, mut left) = (3, 4);
    while result.len() < 200000 {
        let mut n = read(bits)?;
        if n == 2 {
            return String::from_utf16(&result).ok();
        }
        if n < 2 {
            dict.push(vec![read(if n == 0 { 8 } else { 16 })? as u16]);
            n = dict.len() - 1;
            left -= 1
        }
        if left == 0 {
            left = 1 << bits;
            bits += 1
        }
        let next = if n == dict.len() {
            let mut a = prev.clone();
            a.push(a[0]);
            a
        } else {
            dict.get(n)?.clone()
        };
        prev.push(*next.first()?);
        dict.push(prev);
        result.extend_from_slice(&next);
        prev = next;
        left -= 1;
        if left == 0 {
            left = 1 << bits;
            bits += 1
        }
    }
    None
}
fn json_list(v: &Value) -> Result<String> {
    let mut out = format!(
        "# {}\n",
        ["name", "deckName", "n"]
            .iter()
            .find_map(|k| v[*k].as_str())
            .unwrap_or("Imported deck")
            .replace(['\r', '\n'], " ")
    );
    fn qty(v: &Value) -> Result<i64> {
        let value = if v.is_object() {
            let Some(value) = ["count", "qty", "amount", "quantity", "copies"]
                .iter()
                .find_map(|k| v.get(k))
            else {
                return Ok(1);
            };
            value
        } else {
            v
        };
        value
            .as_i64()
            .or_else(|| value.as_str()?.parse().ok())
            .filter(|n| (1..=1000).contains(n))
            .ok_or_else(|| "Invalid copy count".into())
    }
    let mut add = |zone: &str, items: &Value| -> Result<()> {
        out += &format!("// {zone} deck\n");
        let mut line = |key: &str, n: i64| -> Result<()> {
            if key.trim().is_empty() || key.contains(['\r', '\n']) {
                return Err("Missing or invalid card number".into());
            }
            out += &format!("{n} {key}\n");
            Ok(())
        };
        if let Some(pairs) = items.as_object() {
            for (key, value) in pairs {
                line(key, qty(value)?)?;
            }
        }
        if let Some(list) = items.as_array() {
            for item in list {
                let (key, n) = match item {
                    Value::Array(_) => (item[0].as_str(), item.get(1).map_or(Ok(1), qty)?),
                    Value::Object(_) => (
                        [
                            "id",
                            "cardno",
                            "cardNo",
                            "cardNumber",
                            "cardId",
                            "code",
                            "number",
                        ]
                        .iter()
                        .find_map(|k| item[*k].as_str()),
                        qty(item)?,
                    ),
                    _ => (item.as_str(), 1),
                };
                line(key.ok_or("Missing card number")?, n)?;
            }
        }
        Ok(())
    };
    if v.is_array() {
        add("Main", v)?
    }
    let nested = v["d"]
        .as_object()
        .is_some_and(|m| m.values().any(|x| x.is_object() || x.is_array()));
    let root = if nested { &v["d"] } else { v };
    if let Some(map) = root.as_object() {
        for (key, val) in map {
            match key.to_lowercase().replace(['-', '_'], "").as_str() {
                "d" | "slots" | "mainslots" | "main" | "deck" | "maindeck" | "list" | "cards" => {
                    add("Main", val)?
                }
                "resources" | "resource" | "resourcedeck" | "resourceslots" => {
                    add("Resource", val)?
                }
                "s" | "side" | "sideboard" | "sideboardslots" | "sidedeck" | "sideslots"
                | "maybeboard" => add("Side", val)?,
                _ if nested => add("Side", val)?,
                _ => (),
            }
        }
    }
    Ok(out)
}
impl Lists {
    pub fn import(&self, input: &str, c: &Catalog, name: &str) -> Result<Vec<Deck>> {
        self.import_with_origin(input, c, name)
            .map(|(decks, _)| decks)
    }
    pub fn edit_list(&self, input: &str, c: &Catalog, name: &str) -> Result<Vec<Deck>> {
        parse(self.validate, input, c, name, false).map(|(decks, _)| decks)
    }
    /// Preserve backup metadata even when a backup contains just one active deck.
    pub fn import_with_origin(
        &self,
        input: &str,
        c: &Catalog,
        name: &str,
    ) -> Result<(Vec<Deck>, bool)> {
        parse(self.validate, input, c, name, true)
    }
}
pub fn example(c: &Catalog) -> String {
    c.cards
        .iter()
        .filter(|card| {
            card.playable()
                && card.kind != "RESOURCE"
                && c.rules.limit(card, false) > 0
                && CARD
                    .find(&card.card_number)
                    .is_some_and(|m| m.as_str() == card.card_number)
        })
        .take(2)
        .map(|card| format!("{} {}", c.rules.limit(card, false).min(4), card.card_number))
        .collect::<Vec<_>>()
        .join("\n")
}

fn parse(
    validate: fn(&Deck) -> Result<()>,
    input: &str,
    c: &Catalog,
    name: &str,
    allow_backup: bool,
) -> Result<(Vec<Deck>, bool)> {
    if input.len() > transfer::MAX_BYTES {
        return Err("Import too large".into());
    }
    let original = input;
    let input = input
        .trim_start()
        .trim_start_matches('\u{feff}')
        .trim_start();
    let skipped = original[..original.len() - input.len()]
        .matches('\n')
        .count();
    let input = input.trim_end();
    let code = input
        .split_once('?')
        .map_or(input, |(_, t)| t.split(['&', '#']).next().unwrap_or(""));
    let plain = if !input.starts_with(['{', '['])
        && !input.contains(char::is_whitespace)
        && code.len() >= 12
    {
        lz(code).filter(|v| v.starts_with(['{', '['])).or_else(|| {
            STANDARD
                .decode(code)
                .or_else(|_| base64::engine::general_purpose::STANDARD_NO_PAD.decode(code))
                .ok()
                .and_then(|b| String::from_utf8(b).ok())
                .filter(|s| s.starts_with(['{', '[']))
        })
    } else {
        None
    };
    let raw = plain.as_deref().unwrap_or(input);
    let list;
    // Bracketed headings such as [Side deck] are valid in plain lists.
    let array = raw
        .strip_prefix('[')
        .is_some_and(|s| s.trim_start().starts_with(['"', '[', '{', ']']));
    let raw = if raw.starts_with('{') || array {
        // Check the envelope without building a second tree of every snapshot.
        // Still decode the original bytes so duplicate backup fields are rejected.
        if raw.starts_with('{')
            && serde_json::from_str::<HashMap<String, serde::de::IgnoredAny>>(raw)
                .map_err(err)?
                .contains_key("decks")
        {
            if !allow_backup {
                return Err("Use Import to restore a backup as new decks.".into());
            }
            let decks = transfer::decode(raw)?;
            if decks.is_empty() {
                return Err("This backup contains no active decks.".into());
            }
            return Ok((decks.into_iter().map(|(_, deck)| deck).collect(), true));
        }
        let v: Value = serde_json::from_str(raw).map_err(err)?;
        if v["format"] == "lock-on-archive" {
            return Err(
                "This is a private archive. Restore it from the backup options in Settings.".into(),
            );
        }
        if v["format"] == "lock-on-backup" {
            return Err("This backup is missing its decks.".into());
        }
        list = json_list(&v)?;
        &list
    } else {
        raw
    };
    let mut d = Deck {
        name: if name.trim().is_empty() {
            "Imported deck".into()
        } else {
            name.trim().into()
        },
        ..Default::default()
    };
    static COUNT: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"^([+-]?\d+(?:\.\d+)?)(?:\s*[xX×]\s+|[xX×]|\s+)").unwrap());
    static MARKED: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"^[xX×]\s*([+-]?\d+(?:\.\d+)?)\s+").unwrap());
    // A count can follow the card. A plain number only counts after its ID or
    // full name, because names such as "Side 7" also end in a number.
    static AFTER_ID: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(r"(?i)^([A-Z]{1,6}\d*-\d+(?:[_-]p\d+)?)(?:\s*[x×]\s*|\s*[,;:]\s*|\s+)([+-]?\d+(?:\.\d+)?)\s*[x×]?$")
            .unwrap()
    });
    static AFTER: LazyLock<Regex> = LazyLock::new(|| {
        Regex::new(r"^(.+?)\s+([xX×]?\s*)([+-]?\d+(?:\.\d+)?)\s*([xX×]?)$").unwrap()
    });
    fn find_ids(text: &str) -> Vec<&str> {
        CARD.find_iter(text).map(|m| m.as_str()).collect()
    }
    let mut zone = "MAIN";
    let mut positions = HashMap::<(String, &str), usize>::new();
    for (index, raw) in raw.lines().enumerate() {
        let number = skipped + index + 1;
        let line = raw.trim();
        if line.is_empty() {
            continue;
        }
        if let Some(title) = line.strip_prefix('#')
            && !title.trim().is_empty()
        {
            d.name = title.trim().into();
            continue;
        }
        let lower = line
            .trim_start_matches(['/', '#', '[', '=', '-'])
            .trim()
            .to_lowercase();
        // "Side 7" is a card, while a lone "Resource" is a heading.
        let named = line.contains(' ') && c.cards_named(line).next().is_some();
        let after = (!named).then(|| AFTER.captures(line)).flatten();
        let counted_name = after
            .as_ref()
            .is_some_and(|m| c.cards_named(&m[1]).next().is_some());
        let card = named || counted_name;
        if lower.starts_with("tags:") {
            d.tags = line
                .split_once(':')
                .unwrap()
                .1
                .split(',')
                .map(|v| v.trim().into())
                .collect();
            continue;
        }
        if !card
            && (lower.starts_with("side")
                || lower.starts_with("considering")
                || lower.starts_with("maybe"))
        {
            zone = "CONSIDERING";
            continue;
        }
        if !card && lower.starts_with("resource") {
            zone = "RESOURCE";
            continue;
        }
        if !card && (lower.starts_with("main") || lower.starts_with("deck")) {
            zone = "MAIN";
            continue;
        }
        if line.starts_with("//") || line.starts_with('#') {
            continue;
        }
        let leading = if card {
            None
        } else {
            COUNT.captures(line).or_else(|| MARKED.captures(line))
        };
        let (mut label, mut count) = match &leading {
            Some(m) => (&line[m[0].len()..], m.get(1).map(|v| v.as_str())),
            None => (line, None),
        };
        if count.is_none() && !named {
            if let Some(m) = AFTER_ID.captures(line) {
                label = m.get(1).unwrap().as_str();
                count = m.get(2).map(|v| v.as_str());
            } else if let Some(m) = after {
                let head = m.get(1).unwrap().as_str();
                // Only trust a bare number when "ID name" is already complete.
                let complete = || {
                    let (id, name) = head.split_once(char::is_whitespace)?;
                    let (card, _) = c.list_entry(find_ids(id).first()?)?;
                    (crate::model::fold(name.trim()) == crate::model::fold(&card.name))
                        .then_some(())
                };
                if !m[2].trim().is_empty()
                    || !m[4].is_empty()
                    || counted_name
                    || complete().is_some()
                {
                    label = head;
                    count = m.get(3).map(|v| v.as_str());
                }
            }
        }
        let n = count
            .map_or(Ok(1), str::parse::<i32>)
            .ok()
            .filter(|n| (1..=transfer::MAX_COPIES).contains(n))
            .ok_or_else(|| {
                format!(
                    "Line {number} needs a whole number from 1 to {}.",
                    transfer::MAX_COPIES
                )
            })?;
        let mut ids = find_ids(label);
        // Names such as "Gundam NT-1" contain text shaped like a card number.
        // Prefer a known number, then a name, then keep a number this catalog lacks.
        if let Some(index) = ids.iter().position(|id| c.list_entry(id).is_some()) {
            if count.is_some() {
                ids.swap(0, index);
            }
        } else {
            let mut matches = c.cards_named(label.trim());
            match (matches.next(), matches.next()) {
                (Some(card), None) => ids = vec![&card.card_number],
                (Some(card), Some(other)) => {
                    return Err(format!(
                        "Line {number} matches {} and {} for {}. Use a card number.",
                        card.card_number, other.card_number, card.name
                    ));
                }
                _ if ids.is_empty() => {
                    let hint = example(c);
                    let mut error = format!("Line {number} needs a card name or number.");
                    if let Some(first) = hint.lines().next() {
                        error.push_str(&format!(" Try {first}."));
                    }
                    return Err(error);
                }
                _ => (),
            }
        }
        if ids.len() > 1
            && (count.is_some()
                || !CARD
                    .replace_all(line, "")
                    .chars()
                    .all(|c| c.is_whitespace() || matches!(c, ',' | ';')))
        {
            ids.truncate(1)
        }
        for id in ids {
            let found = c.list_entry(id);
            let section =
                if zone == "MAIN" && found.is_some_and(|(card, _)| card.kind == "RESOURCE") {
                    "RESOURCE"
                } else {
                    zone
                };
            let (card_number, printing) = match found {
                Some((card, printing)) => (card.card_number.clone(), printing.map(str::to_owned)),
                None => (list_id(id).into_owned(), None),
            };
            let key = (card_number, section);
            if let Some(&index) = positions.get(&key) {
                let e = &mut d.entries[index];
                if e.printing_id.is_none() {
                    e.printing_id = printing;
                }
                e.quantity += n;
                if e.quantity > transfer::MAX_COPIES {
                    return Err(format!(
                        "Line {number} exceeds {} copies of {}.",
                        transfer::MAX_COPIES,
                        e.card_number
                    ));
                }
            } else {
                if d.entries.len() >= transfer::MAX_ENTRIES {
                    return Err(format!("Deck too large: {}", d.name));
                }
                d.entries.push(Entry {
                    card_number: key.0.clone(),
                    section: section.into(),
                    quantity: n,
                    printing_id: printing,
                });
                positions.insert(key, d.entries.len() - 1);
            }
        }
    }
    if d.entries.is_empty() {
        return Err("Enter a list of cards".into());
    }
    validate(&d)?;
    Ok((vec![d], false))
}
impl Lists {
    pub fn sheet(&self, d: &Deck, c: &Catalog, order: i32) -> String {
        fn esc(s: &str) -> String {
            s.replace('&', "&amp;")
                .replace('<', "&lt;")
                .replace('>', "&gt;")
        }
        let mut t = format!(
            "<!doctype html><html lang=en><meta charset=utf-8><title>{}</title><style>body{{font:14px system-ui;max-width:800px;margin:2em auto}}table{{width:100%;border-collapse:collapse}}td,th{{text-align:left;padding:5px;border-bottom:1px solid #aaa}}@media print{{button{{display:none}}}}</style><button onclick='print()'>Print</button><h1>{}</h1><p>Player ____________________ &nbsp; Event ____________________ &nbsp; Date __________</p><p>Main {} · Resources {} · Side {}</p><table><thead><tr><th>Section<th>Copies<th>Number<th>Card</thead>",
            esc(&d.name),
            esc(&d.name),
            d.count("MAIN"),
            d.count("RESOURCE"),
            d.count("CONSIDERING")
        );
        for e in self.sorted(d, c, order) {
            t += &format!(
                "<tr><td>{}<td>{}<td>{}<td>{}</tr>",
                if e.section == "CONSIDERING" {
                    "SIDE"
                } else {
                    &e.section
                },
                e.quantity,
                esc(&e.card_number),
                esc(c.card(&e.card_number).map_or("", |v| &v.name))
            )
        }
        t + "</table></html>"
    }
}
#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hints_use_the_installed_catalog_and_count_blank_lines() {
        let mut cat: Catalog = serde_json::from_str(crate::SAMPLE).unwrap();
        cat.cards[0].card_number = "LOCAL-012".into();
        cat.prepare();
        let hint = example(&cat);
        assert!(hint.contains("LOCAL-012"));
        let decks = TEST_LISTS.import(&hint, &cat, "").unwrap();
        assert_eq!(decks[0].entries.len(), 2);
        assert!(
            decks[0]
                .entries
                .iter()
                .all(|e| cat.card(&e.card_number).is_some())
        );
        let problem = TEST_LISTS
            .import("\u{feff}\r\n\r\n# Trial\r\nmystery", &cat, "")
            .err()
            .unwrap();
        assert!(
            problem.contains("Line 4") && problem.contains("LOCAL-012"),
            "{problem}"
        );
        assert!(
            TEST_LISTS
                .import("1 LOCAL-012\n0 LOCAL-012", &cat, "")
                .err()
                .unwrap()
                .contains("Line 2")
        );
    }

    #[test]
    fn suffix_counts_are_checked_before_loose_card_matching() {
        let mut cat: Catalog = serde_json::from_str(crate::SAMPLE).unwrap();
        cat.cards[0].name = "Side 7".into();
        cat.prepare();
        for line in [
            "SMP-001 -2",
            "SMP-001 2.5",
            "SMP-001 x-1",
            "SMP-001 x1.5",
            "x2.5 SMP-001",
            "Side 7 x -2",
            "Side 7 0",
            "SMP-001 Side 7 1.5",
        ] {
            assert!(TEST_LISTS.import(line, &cat, "").is_err(), "{line}");
        }
        for line in ["Side 7 x 3", "Side 7 3", "SMP-001 3x", "SMP-001 Side 7 × 3"] {
            let d = TEST_LISTS.import(line, &cat, "").unwrap().remove(0);
            assert_eq!(d.copies("SMP-001", "MAIN"), 3, "{line}");
        }
        let list = "2 SMP-002\nSide 7\nSMP-002 3x\n[Side deck]\nSMP-002 x 1";
        let d = TEST_LISTS.import(list, &cat, "").unwrap().remove(0);
        assert_eq!(d.entries.len(), 3);
        assert_eq!(d.entries[0].quantity, 5);
        assert_eq!(d.entries[1].card_number, "SMP-001");
        assert_eq!(d.count("CONSIDERING"), 1);
        assert!(
            TEST_LISTS
                .import("1000 SMP-002\n1 SMP-002", &cat, "")
                .is_err()
        );
    }

    #[test]
    fn structured_fields_cannot_inject_extra_cards_or_sections() {
        let cat: Catalog = serde_json::from_str(crate::SAMPLE).unwrap();
        let input = r#"{"name":"Test\n2 SMP-002","main":["SMP-001"]}"#;
        let d = TEST_LISTS.import(input, &cat, "").unwrap().remove(0);
        assert_eq!(d.name, "Test 2 SMP-002");
        assert_eq!(d.count("MAIN"), 1);
        for bad in [
            r#"{"main":["SMP-001\n1 SMP-002"]}"#,
            r#"{"main":{"SMP-001\r\n// Side deck":1}}"#,
            r#"{"format":"lock-on-backup","main":["SMP-001"]}"#,
            r#"{"format":"lock-on-backup","formatVersion":1,"exportedAt":0,"decks":[],"decks":[]}"#,
        ] {
            assert!(TEST_LISTS.import(bad, &cat, "").is_err(), "{bad}");
        }
    }

    #[test]
    fn text_and_qr_never_substitute_an_unrelated_printing() {
        let mut cat: Catalog = serde_json::from_str(crate::SAMPLE).unwrap();
        cat.prepare();
        let mut d = TEST_LISTS
            .import("2 SMP-001", &cat, "Test")
            .unwrap()
            .remove(0);
        for printing in ["SMP-002", "SMP-002\n4 SMP-003"] {
            d.entries[0].printing_id = Some(printing.into());
            for compact in [false, true] {
                let exported = TEST_LISTS.text(&d, &cat, 0, compact);
                let parsed = TEST_LISTS.edit_list(&exported, &cat, "").unwrap().remove(0);
                assert_eq!(parsed.entries.len(), 1);
                assert_eq!(parsed.copies("SMP-001", "MAIN"), 2);
            }
        }
    }

    #[test]
    fn installed_catalogs_resolve_exact_parallel_spelling_before_aliases() {
        for (number, printing, artwork) in [
            ("ABC-123-P1", "ABC-123_P1", Some("https://example.org/a")),
            ("abc-123_p1", "ABC-123-P1", Some("https://example.org/a")),
            ("ABC-123-P1", "ABC-123_P1", None),
        ] {
            let mut file: Value = serde_json::from_str(crate::SAMPLE).unwrap();
            file["cards"][0]["cardNumber"] = number.into();
            file["printings"] = serde_json::json!([{"cardNumber":"SMP-002","printingId":printing,"artworkUrl":artwork}]);
            // Already installed catalogs load directly, bypassing new-install validation.
            let mut cat: Catalog = serde_json::from_value(file).unwrap();
            cat.prepare();
            let raw = format!(
                "2 {}\n3 {}",
                number.to_ascii_uppercase(),
                printing.to_ascii_lowercase()
            );
            let d = TEST_LISTS.import(&raw, &cat, "Test").unwrap().remove(0);
            assert_eq!(d.copies(number, "MAIN"), 2);
            assert_eq!(d.entries[0].printing_id, None);
            assert_eq!(d.copies("SMP-002", "MAIN"), 3);
            assert_eq!(d.entries[1].printing_id.as_deref(), Some(printing));
            for compact in [false, true] {
                let exported = TEST_LISTS.text(&d, &cat, 0, compact);
                let parsed = TEST_LISTS.edit_list(&exported, &cat, "").unwrap().remove(0);
                assert_eq!(parsed.entries, d.entries, "{exported}");
            }
        }
    }

    #[test]
    fn parallel_aliases_still_work_for_unambiguous_and_missing_ids() {
        let mut file: Value = serde_json::from_str(crate::SAMPLE).unwrap();
        file["cards"][0]["cardNumber"] = "ABC-123-P1".into();
        file["cards"][2]["cardNumber"] = "smp-003".into();
        file["printings"] = serde_json::json!([{"cardNumber":"SMP-002","printingId":"SMP-002_p2","artworkUrl":"https://example.org/a"}]);
        let mut cat = Catalog::checked(&file, true).unwrap();
        cat.prepare();
        let d = TEST_LISTS
            .import(
                "abc-123_p1\nsmp-002-P2\nsmp-003-p8\nxyz-789-p1",
                &cat,
                "Test",
            )
            .unwrap()
            .remove(0);
        assert_eq!(d.copies("ABC-123-P1", "MAIN"), 1);
        assert_eq!(d.entries[1].printing_id.as_deref(), Some("SMP-002_p2"));
        assert_eq!(d.copies("smp-003", "MAIN"), 1);
        assert_eq!(d.copies("XYZ-789_P1", "MAIN"), 1);
    }

    #[test]
    fn alternate_printing_tokens_use_the_same_lookup_on_export_and_import() {
        let mut file: Value = serde_json::from_str(crate::SAMPLE).unwrap();
        for (id, keep) in [
            ("SMP-002-P1", true),
            ("SMP-001-p1", true),
            ("SMP-002 foil", false),
            ("foil", false),
        ] {
            file["printings"] = serde_json::json!([{"cardNumber":"SMP-001","printingId":id,"artworkUrl":"https://example.org/a"}]);
            let mut cat = Catalog::checked(&file, true).unwrap();
            cat.prepare();
            let mut d = TEST_LISTS
                .import("2 SMP-001", &cat, "Test")
                .unwrap()
                .remove(0);
            d.entries[0].printing_id = Some(id.into());
            for compact in [false, true] {
                let parsed = TEST_LISTS
                    .edit_list(&TEST_LISTS.text(&d, &cat, 0, compact), &cat, "")
                    .unwrap()
                    .remove(0);
                assert_eq!(parsed.copies("SMP-001", "MAIN"), 2, "{id}");
                assert_eq!(parsed.entries[0].printing_id.as_deref(), keep.then_some(id));
            }
        }
    }
}

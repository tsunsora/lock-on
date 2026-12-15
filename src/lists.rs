// Portable deck-list formats shared by Windows and Android.
// Native storage, image rendering and file pickers stay with each platform.
use super::{Result, err, validate};
use crate::{
    model::{Catalog, Deck, Entry},
    transfer,
};
use base64::{Engine, engine::general_purpose::STANDARD};
use regex::Regex;
use serde_json::Value;
use std::sync::LazyLock;
pub fn sorted<'a>(d: &'a Deck, c: &'a Catalog, order: i32) -> Vec<&'a Entry> {
    let mut entries: Vec<_> = d.entries.iter().collect();
    entries.sort_by_key(|e| {
        let card = c.card(&e.card_number);
        let group = match e.section.as_str() {
            "RESOURCE" => 1,
            "CONSIDERING" => 2,
            _ => 0,
        };
        let kind = super::TYPES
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
pub fn text(d: &Deck, c: &Catalog, order: i32, compact: bool) -> String {
    let mut t = format!("# {}\n", d.name.replace(['\r', '\n'], " "));
    if !compact && !d.tags.is_empty() {
        t += &format!("// Tags: {}\n", d.tags.join(", "))
    }
    let entries = sorted(d, c, order);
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
                t += &format!("// {kind}\n")
            }
            let id = e.printing_id.as_deref().unwrap_or(&e.card_number);
            t += &format!("{} {id}", e.quantity);
            if !compact && let Some(v) = card {
                t.push(' ');
                t += &v.name
            }
            t.push('\n');
        }
    }
    t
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
        if let Some(pairs) = items.as_object() {
            for (key, value) in pairs {
                out += &format!("{} {key}\n", qty(value)?)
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
                let k = key
                    .filter(|k| !k.trim().is_empty())
                    .ok_or("Missing card number")?;
                out += &format!("{n} {k}\n")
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
pub fn import(input: &str, c: &Catalog, name: &str) -> Result<Vec<Deck>> {
    import_with_origin(input, c, name).map(|(decks, _)| decks)
}
pub fn edit_list(input: &str, c: &Catalog, name: &str) -> Result<Vec<Deck>> {
    parse(input, c, name, false).map(|(decks, _)| decks)
}
/// Preserve backup metadata even when a backup contains just one active deck.
pub fn import_with_origin(input: &str, c: &Catalog, name: &str) -> Result<(Vec<Deck>, bool)> {
    parse(input, c, name, true)
}
fn parse(input: &str, c: &Catalog, name: &str, allow_backup: bool) -> Result<(Vec<Deck>, bool)> {
    if input.len() > transfer::MAX_BYTES {
        return Err("Import too large".into());
    }
    let input = input.trim().trim_start_matches('\u{feff}').trim_start();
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
        // A truncated backup must never fall through to loose card-number matching.
        let v: Value = serde_json::from_str(raw).map_err(err)?;
        if v["format"] == "lock-on-archive" {
            return Err(
                "Use --migrate with a new profile to restore this archive and its history.".into(),
            );
        }
        if v["format"] == "lock-on-backup" || v.get("decks").is_some() {
            if !allow_backup {
                return Err("Use Import to restore a backup as new decks.".into());
            }
            drop(v);
            let decks = transfer::decode(raw)?;
            if decks.is_empty() {
                return Err("This backup contains no active decks.".into());
            }
            return Ok((decks.into_iter().map(|(_, deck)| deck).collect(), true));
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
    static CARD: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"(?i)\b[A-Z]{1,6}\d*-\d+[a-z0-9_]*(?:-p\d+)?\b").unwrap());
    static COUNT: LazyLock<Regex> =
        LazyLock::new(|| Regex::new(r"^([+-]?\d+(?:\.\d+)?)(?:\s*[xX×]\s+|[xX×]|\s+)").unwrap());
    let mut zone = "MAIN";
    for raw in raw.lines() {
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
        if lower.starts_with("side")
            || lower.starts_with("considering")
            || lower.starts_with("maybe")
        {
            zone = "CONSIDERING";
            continue;
        }
        if lower.starts_with("resource") {
            zone = "RESOURCE";
            continue;
        }
        if lower.starts_with("main") || lower.starts_with("deck") {
            zone = "MAIN";
            continue;
        }
        if line.starts_with("//") || line.starts_with('#') {
            continue;
        }
        let quantity = COUNT.captures(line);
        let n = quantity
            .as_ref()
            .map_or(Ok(1), |v| v[1].parse::<i32>())
            .map_err(err)?;
        if !(1..=1000).contains(&n) {
            return Err("Invalid copy count".into());
        }
        let label = quantity.as_ref().map_or(line, |m| &line[m[0].len()..]);
        let mut ids: Vec<String> = CARD
            .find_iter(label)
            .map(|m| m.as_str().to_ascii_uppercase().replace("-P", "_P"))
            .collect();
        if ids.is_empty() {
            let key = crate::model::fold(label.trim());
            let mut choices = c
                .cards
                .iter()
                .filter(|v| v.playable() && crate::model::fold(&v.name) == key);
            let card = choices.next().ok_or_else(|| {
                format!(
                    "Unrecognized line: {}",
                    line.chars().take(55).collect::<String>()
                )
            })?;
            if let Some(other) = choices.next() {
                return Err(format!(
                    "{} matches {} and {}. Use a card number.",
                    card.name, card.card_number, other.card_number
                ));
            }
            ids.push(card.card_number.clone())
        } else if quantity.is_some()
            || !CARD
                .replace_all(line, "")
                .chars()
                .all(|c| c.is_whitespace() || matches!(c, ',' | ';'))
        {
            ids.truncate(1)
        }
        for id in ids {
            let (number, printing) = if c.card(&id).is_some() {
                (id, None)
            } else if let Some((card, p)) = c.cards.iter().find_map(|v| {
                v.variants
                    .iter()
                    .find(|p| p.0.eq_ignore_ascii_case(&id))
                    .map(|p| (v, p))
            }) {
                (card.card_number.clone(), Some(p.0.clone()))
            } else if let Some((base, _)) = id.split_once('_')
                && c.card(base).is_some()
            {
                (base.to_string(), None)
            } else {
                (id, None)
            };
            let section = if zone == "MAIN" && c.card(&number).is_some_and(|v| v.kind == "RESOURCE")
            {
                "RESOURCE"
            } else {
                zone
            };
            if let Some(e) = d
                .entries
                .iter_mut()
                .find(|e| e.section == section && e.card_number == number)
            {
                if e.printing_id.is_none() {
                    e.printing_id = printing;
                }
                e.quantity += n;
                if e.quantity > 1000 {
                    return Err("Too many copies".into());
                }
            } else {
                d.entries.push(Entry {
                    card_number: number,
                    section: section.into(),
                    quantity: n,
                    printing_id: printing,
                })
            }
        }
    }
    if d.entries.is_empty() {
        return Err("Enter a list of cards".into());
    }
    validate(&d)?;
    Ok((vec![d], false))
}
pub fn sheet(d: &Deck, c: &Catalog, order: i32) -> String {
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
    for e in sorted(d, c, order) {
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

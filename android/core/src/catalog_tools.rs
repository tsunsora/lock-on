use super::Session;
use crate::model::{Card, Catalog, Deck};
use serde::Deserialize;
use serde_json::{Value, json};
use std::{
    cmp::Reverse,
    collections::{BTreeSet, HashSet},
};
#[path = "../../../src/catalog_format.rs"]
mod common;
pub use common::release_rank;

#[derive(Default, Deserialize)]
#[serde(default)]
pub struct Filters {
    colors: Vec<String>,
    types: Vec<String>,
    sets: Vec<String>,
    rarities: Vec<String>,
    level: Vec<i32>,
    cost: Vec<i32>,
    ap: Vec<i32>,
    hp: Vec<i32>,
    traits: String,
    sort: usize,
    pub deck_colors: bool,
}
impl Filters {
    fn matches(&self, c: &Card, needle: &str) -> bool {
        let number = |values: &[i32], n: Option<i32>| {
            values.is_empty() || n.is_some_and(|v| values.contains(&v))
        };
        (self.colors.is_empty() || c.colors.iter().any(|v| self.colors.contains(v)))
            && (self.types.is_empty() || self.types.contains(&c.kind))
            && (self.sets.is_empty() || self.sets.contains(&c.set_code))
            && (self.rarities.is_empty() || self.rarities.contains(&c.rarity))
            && number(&self.level, c.level)
            && number(&self.cost, c.cost)
            && number(&self.ap, c.ap)
            && number(&self.hp, c.hp)
            && (needle.is_empty() || c.traits.iter().any(|v| v.to_lowercase().contains(needle)))
    }

    // A first or last copy can change which art is shown or which cards fit
    // the deck's colors. Only rebuild the page if a visible tile is affected.
    pub fn needs_refresh<'a>(
        &self,
        cat: &Catalog,
        query: &str,
        card: &Card,
        before: &'a Deck,
        after: &'a Deck,
        colors: &BTreeSet<&str>,
    ) -> bool {
        let entry = |d: &'a Deck, side| {
            d.entries
                .iter()
                .find(|e| e.card_number == card.card_number && e.section == card.section(side))
        };
        let old = entry(before, false);
        let new = entry(after, false);
        if old.is_some() == new.is_some() {
            return false;
        }
        let side = entry(after, true);
        let art_changed = crate::editor::artwork(card, old.or(side))
            != crate::editor::artwork(card, new.or(side));
        let previous = self.deck_colors.then(|| crate::rules::colors(before, cat));
        let changed = previous.as_ref().filter(|old| *old != colors);
        if !art_changed && changed.is_none() {
            return false;
        }
        let needle = self.traits.trim().to_lowercase();
        let affected = |c: &Card| {
            let hidden = self.deck_colors && crate::rules::outside(colors, cat, c);
            ((art_changed && c.card_number == card.card_number && !hidden)
                || changed.is_some_and(|old| hidden != crate::rules::outside(old, cat, c)))
                && self.matches(c, &needle)
        };
        if query.trim().is_empty() {
            cat.cards.iter().any(affected)
        } else {
            cat.search(query, "*", "*").into_iter().any(affected)
        }
    }
}

pub fn results<'a>(
    cat: &'a Catalog,
    query: &str,
    f: &Filters,
    colors: &BTreeSet<&str>,
    deck: Option<&crate::Entries<'_>>,
) -> Vec<&'a Card> {
    let needle = f.traits.trim().to_lowercase();
    let empty = query.trim().is_empty();
    let ordered = empty && f.sort == 0 && deck.is_none();
    let mut list = if let Some(entries) = deck
        && empty
    {
        // Deck and side share an index. Resolve only those cards and preserve
        // catalog order as the tiebreaker when sorting by name.
        let mut ids: Vec<_> = entries
            .keys()
            .filter_map(|id| cat.by_id.get(*id))
            .copied()
            .collect();
        if f.sort == 3 {
            ids.sort_unstable();
        }
        ids.into_iter().map(|i| &cat.cards[i]).collect()
    } else if ordered {
        cat.by_release.iter().map(|&i| &cat.cards[i]).collect()
    } else {
        let mut found = cat.search(query, "*", "*");
        if let Some(entries) = deck {
            found.retain(|c| entries.contains_key(c.card_number.as_str()));
        }
        found
    };
    list.retain(|c| {
        (!f.deck_colors || !crate::rules::outside(colors, cat, c)) && f.matches(c, &needle)
    });
    match f.sort {
        0 if ordered => (),
        1 => list.sort_by_key(|c| (c.level.unwrap_or(99), c.cost.unwrap_or(99), &c.card_number)),
        2 => list.sort_by_key(|c| (c.cost.unwrap_or(99), c.level.unwrap_or(99), &c.card_number)),
        3 => list.sort_by_cached_key(|c| c.name.to_lowercase()),
        4 | 5 => list.sort_by_key(|c| {
            (
                Reverse(if f.sort == 4 { c.ap } else { c.hp }),
                c.cost.unwrap_or(99),
                &c.card_number,
            )
        }),
        _ => {
            list.sort_by_cached_key(|c| (release_rank(&c.card_number, f.sort == 6), &c.card_number))
        }
    }
    list
}
fn checked(text: &str) -> Result<Catalog, String> {
    let raw: Value = serde_json::from_str(text).map_err(|_| "Invalid catalog JSON")?;
    if raw["catalogId"]
        .as_str()
        .is_none_or(|v| v.trim().is_empty())
        || raw["version"].as_u64().is_none()
        || raw.get("formatVersion").is_some_and(|v| v != 1)
        || raw.get("format").is_some_and(|v| v != "lock-on-catalog")
    {
        return Err("Unsupported card catalog or version".into());
    }
    let mut cat: Catalog = serde_json::from_str(text).map_err(|_| "Invalid cards or rules")?;
    let mut ids = HashSet::new();
    if cat.cards.is_empty()
        || cat.cards.iter().any(|c| {
            c.name.trim().is_empty()
                || c.card_number.trim().is_empty()
                || !ids.insert(c.card_number.as_str())
                || c.colors
                    .iter()
                    .any(|v| !["BLUE", "RED", "GREEN", "WHITE", "PURPLE"].contains(&v.as_str()))
        })
    {
        return Err("Empty catalog, invalid card, duplicate ID or unknown color".into());
    }
    let mut prints = HashSet::new();
    for p in raw["printings"].as_array().into_iter().flatten() {
        let id = p["printingId"].as_str().ok_or("Missing printing ID")?;
        if id.is_empty()
            || !prints.insert(id)
            || !ids.contains(p["cardNumber"].as_str().unwrap_or(""))
        {
            return Err("Duplicate or unlinked printing".into());
        }
    }
    let mut rules = HashSet::new();
    for r in raw["rulesets"]
        .as_array()
        .into_iter()
        .flatten()
        .chain(raw.get("rules"))
    {
        let parsed: crate::rules::Rules =
            serde_json::from_value(r.clone()).map_err(|_| "Invalid rules")?;
        if !(1..=5000).contains(&parsed.main_deck_size)
            || parsed.max_copies < 1
            || parsed.max_colors == 0
            || parsed.restricted.values().any(|&n| n < 0)
            || parsed.resource_max_copies.is_some_and(|n| n < 0)
        {
            return Err("Invalid ruleset limits".into());
        }
    }
    for r in raw["rulesets"].as_array().into_iter().flatten() {
        if !rules.insert(
            r["id"]
                .as_str()
                .filter(|v| !v.is_empty())
                .ok_or("Missing rule ID")?,
        ) {
            return Err("Duplicate rule ID".into());
        }
    }
    cat.prepare();
    Ok(cat)
}
pub fn handle(s: &mut Session, op: &str, arg: &str, n: i32) -> Result<Option<String>, String> {
    match op {
        "filters" => s.filters = serde_json::from_str(arg).map_err(|_| "Invalid filter")?,
        "catalogConvert" => {
            let raw = serde_json::from_str(arg).map_err(|_| "Invalid card feed")?;
            return Ok(Some(
                common::convert(&raw, n.try_into().map_err(|_| "Invalid version")?)?.to_string(),
            ));
        }
        "catalogCheck" | "catalogApply" => {
            let cat = checked(arg)?;
            let missing: BTreeSet<_> = s
                .library
                .iter()
                .flat_map(|(_, d)| &d.entries)
                .filter(|e| cat.card(&e.card_number).is_none())
                .map(|e| &e.card_number)
                .collect();
            let reply = json!({"missing":missing,"count":cat.cards.len()});
            if op == "catalogApply" {
                s.catalog = Some(cat);
            }
            return Ok(Some(reply.to_string()));
        }
        _ => (),
    }
    Ok(None)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn catalog_preview_does_not_mutate_rules_or_decks() {
        let mut s = Session::default();
        let source = crate::catalog::SAMPLE;
        s.request("init", source, 0).unwrap();
        s.request("step", "SMP-001", 1).unwrap();
        let mut custom: Value = serde_json::from_str(source).unwrap();
        custom["rules"] = json!({"name":"Trial","mainDeckSize":16,"maxCopies":1});
        custom["cards"]
            .as_array_mut()
            .unwrap()
            .retain(|c| c["cardNumber"] != "SMP-001");
        custom["printings"] = json!([]);
        let preview = s.request("catalogCheck", &custom.to_string(), 0).unwrap();
        assert_eq!(
            serde_json::from_str::<Value>(&preview).unwrap()["missing"],
            json!(["SMP-001"])
        );
        assert_eq!(s.catalog.as_ref().unwrap().rules.main_deck_size, 50);
        s.request("catalogApply", &custom.to_string(), 0).unwrap();
        let page = s
            .request("view", r#"{"filters":{"sort":1},"query":""}"#, 1)
            .unwrap();
        let v: Value = serde_json::from_str(&page).unwrap();
        assert_eq!(v["size"], 16);
        assert_eq!(v["total"], 1);
        assert_eq!(v["editable"], false);
        s.request("catalogApply", source, 0).unwrap();
        assert!(s.request("step", "SMP-001", 1).is_ok());
    }
    #[test]
    fn filters_and_validation() {
        let mut cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        cat.prepare();
        let f: Filters =
            serde_json::from_value(json!({"colors":["BLUE","RED"],"types":["UNIT"],"sort":4}))
                .unwrap();
        let matches = results(&cat, "", &f, &BTreeSet::new(), None);
        assert!(!matches.is_empty());
        assert!(
            matches
                .iter()
                .all(|c| c.kind == "UNIT" && c.colors.iter().any(|v| f.colors.contains(v)))
        );
        assert!(matches.windows(2).all(|pair| pair[0].ap >= pair[1].ap));
        let mut v: Value = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        assert!(checked(&v.to_string()).is_ok());
        v["cards"][1] = v["cards"][0].clone();
        assert!(checked(&v.to_string()).is_err());
    }
}

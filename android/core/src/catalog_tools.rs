use super::Session;
use crate::model::{Card, Catalog, Deck};
use serde::Deserialize;
use serde_json::{Value, json};
use std::{cmp::Reverse, collections::BTreeSet};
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
        entries.keys().filter_map(|id| cat.card(id)).collect()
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
    if deck.is_some() {
        list.sort_by_key(|c| crate::model::editor_key(Some(c), &c.card_number, false));
        return list;
    }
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
    let mut cat = Catalog::checked(&raw, true)?;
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
        "catalogRules" => {
            let rules: crate::rules::Rules =
                serde_json::from_str(arg).map_err(|_| "Invalid ruleset")?;
            rules.validate_limits()?;
            s.catalog.as_mut().ok_or("Load a catalog first")?.rules = rules;
            return Ok(Some("{}".into()));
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
    fn installed_legacy_catalog_can_change_rules_but_cannot_be_reinstalled() {
        let mut s = Session::default();
        let mut file: Value = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        file["cards"][0]["cardNumber"] = json!("ABC-123-P1");
        file["printings"] = json!([{
            "cardNumber":"SMP-002", "printingId":"ABC-123_P1", "artworkUrl":"https://example.org/foil"
        }]);
        file["rulesets"] = json!([{"id":"standard"},{"id":"trial","mainDeckSize":16}]);
        let legacy = file.to_string();
        s.request("prepare", &legacy, 0).unwrap();
        s.request("step", "ABC-123-P1", 1).unwrap();
        s.request("catalogRules", &file["rulesets"][1].to_string(), 0)
            .unwrap();
        for op in ["catalogCheck", "catalogApply"] {
            assert!(
                s.request(op, &legacy, 0)
                    .unwrap_err()
                    .contains("ABC-123-P1")
            );
        }
        assert!(s.request("catalogRules", r#"{"maxColors":0}"#, 0).is_err());
        let page = s.request("filters", "{}", 0).unwrap();
        let v: Value = serde_json::from_str(&page).unwrap();
        assert_eq!(v["size"], 16);
        assert_eq!(v["total"], 1);
        let cat = s.catalog.as_ref().unwrap();
        assert_eq!(
            cat.list_entry("ABC-123-P1").unwrap().0.card_number,
            "ABC-123-P1"
        );
        assert_eq!(
            cat.list_entry("ABC-123_P1").unwrap().0.card_number,
            "SMP-002"
        );
    }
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

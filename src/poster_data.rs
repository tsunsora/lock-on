//! One main-deck snapshot for the Windows rasterizer and Android Canvas.
use super::lists;
use crate::model::{Card, Catalog, Deck, Entry};
use serde::Serialize;
use std::collections::{BTreeMap, BTreeSet};

#[derive(Serialize)]
pub struct Poster<'a> {
    pub name: &'a str,
    pub cover: &'a str,
    pub total: i32,
    pub colors: Vec<&'a str>,
    pub types: Vec<String>,
    pub levels: Vec<(i32, i32)>,
    pub cards: Vec<Face<'a>>,
}

#[derive(Serialize)]
pub struct Face<'a> {
    pub name: &'a str,
    pub art: &'a str,
    pub printing: &'a str,
    pub qty: i32,
}

fn artwork<'a>(card: &'a Card, entry: &Entry) -> &'a str {
    card.variants
        .iter()
        .find(|(id, _)| Some(id) == entry.printing_id.as_ref())
        .map(|(_, key)| key.as_str())
        .or(card.art.as_deref())
        .unwrap_or_default()
}

pub fn layout<'a>(deck: &'a Deck, cat: &'a Catalog, order: i32) -> Result<Poster<'a>, String> {
    let mut cards = Vec::new();
    let mut colors = BTreeSet::new();
    let mut levels = BTreeMap::new();
    let mut counts = [0; 5];
    for e in lists::sorted(deck, cat, order)
        .into_iter()
        .filter(|e| e.section == "MAIN")
    {
        if cards.len() == 80 {
            return Err("Use a text list for more than 80 distinct main deck cards.".into());
        }
        let card = cat.card(&e.card_number);
        if let Some(c) = card {
            colors.extend(c.colors.iter().map(String::as_str));
            if let Some(level) = c.level {
                *levels.entry(level).or_insert(0) += e.quantity;
            }
        }
        let group = match card.map(|c| c.kind.as_str()) {
            Some("UNIT") => 0,
            Some("PILOT") => 1,
            Some("COMMAND") => 2,
            Some("BASE") => 3,
            _ => 4,
        };
        counts[group] += e.quantity;
        cards.push(Face {
            name: card.map_or("Unknown card", |c| c.name.as_str()),
            art: card.map_or("", |c| artwork(c, e)),
            printing: e.printing_id.as_deref().unwrap_or(&e.card_number),
            qty: e.quantity,
        });
    }
    if cards.is_empty() {
        return Err("Add main deck cards before making an image.".into());
    }
    // Use the library's cover priority, independent of the chosen list order.
    let cover = deck
        .entries
        .iter()
        .filter(|e| e.section == "MAIN")
        .filter_map(|e| Some((cat.card(&e.card_number)?, e)))
        .max_by_key(|(c, e)| {
            (
                Some(&e.card_number) == deck.cover_card.as_ref(),
                c.kind == "UNIT",
                c.level,
            )
        })
        .map_or("", |(c, e)| artwork(c, e));
    let types = counts
        .into_iter()
        .zip(["Unit", "Pilot", "Command", "Base", "Other"])
        .filter(|(n, _)| *n > 0)
        .map(|(n, label)| {
            let plural = if n == 1 || label == "Other" { "" } else { "s" };
            format!("{n} {label}{plural}")
        })
        .collect();
    // Show gaps on the regular curve without expanding arbitrary custom levels.
    if let Some(&last @ 1..=10) = levels.keys().last() {
        for level in 1..=last {
            levels.entry(level).or_insert(0);
        }
    }
    Ok(Poster {
        name: if deck.name.trim().is_empty() {
            "Untitled deck"
        } else {
            deck.name.trim()
        },
        cover,
        total: deck.count("MAIN"),
        colors: colors.into_iter().take(6).collect(),
        types,
        levels: levels.into_iter().collect(),
        cards,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn main_only_stats_and_selected_cover_survive_sorting() {
        let mut cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        cat.prepare();
        cat.cards
            .iter_mut()
            .find(|c| c.card_number == "SMP-001")
            .unwrap()
            .variants
            .push(("SMP-001_p1".into(), "alternate".into()));
        let deck: Deck = serde_json::from_value(serde_json::json!({
            "coverCard":"SMP-001", "entries":[
                {"cardNumber":"SMP-001","quantity":1,"printingId":"SMP-001_p1"},
                {"cardNumber":"SMP-002","quantity":4},
                {"cardNumber":"SMP-005","quantity":1},
                {"cardNumber":"SMP-019","section":"RESOURCE","quantity":10},
                {"cardNumber":"SMP-003","section":"CONSIDERING","quantity":2}
            ]
        }))
        .unwrap();
        for order in 0..=4 {
            let p = layout(&deck, &cat, order).unwrap();
            assert_eq!(p.cover, "alternate");
            assert_eq!(p.total, 6);
            assert_eq!(p.types, ["5 Units", "1 Pilot"]);
            assert_eq!(p.levels, [(1, 0), (2, 1), (3, 0), (4, 5)]);
            assert_eq!(p.cards.len(), 3);
            assert_eq!(
                p.cards
                    .iter()
                    .find(|f| f.art == "alternate")
                    .unwrap()
                    .printing,
                "SMP-001_p1"
            );
            if order == 4 {
                assert_eq!(p.cards[0].qty, 4);
            }
        }
    }
}

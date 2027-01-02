//! One main-deck snapshot for the Windows rasterizer and Android Canvas.
use super::lists::Lists;
use crate::model::{Card, Catalog, Deck, Entry};
use serde::Serialize;
use std::{cmp::Reverse, collections::BTreeMap};

#[derive(Serialize)]
pub struct Poster<'a> {
    pub name: &'a str,
    pub cover: &'a str,
    pub total: i32,
    pub colors: Vec<Swatch<'a>>,
    pub rgb: u32,
    pub secondary: u32,
    pub types: Vec<CardType>,
    pub levels: Vec<(i32, i32)>,
    pub cards: Vec<Face<'a>>,
}

// Both renderers use the same light inks, with dark lettering on the badges.
#[derive(Serialize)]
pub struct Swatch<'a> {
    pub name: &'a str,
    pub rgb: u32,
}

fn color(name: &str) -> u32 {
    match name {
        "GREEN" => 0x78dfac,
        "RED" => 0xff9289,
        "PURPLE" => 0xc4a3ff,
        "WHITE" => 0xe1e9f6,
        _ => 0x8bc1ff,
    }
}

#[derive(Serialize)]
pub struct CardType {
    pub label: &'static str,
    pub count: i32,
    pub rgb: u32,
}

#[derive(Serialize)]
pub struct Face<'a> {
    pub name: &'a str,
    pub art: &'a str,
    pub printing: &'a str,
    pub qty: i32,
    pub rgb: u32,
}

// Resolve the caption and artwork together. An old backup can refer to a
// printing that now belongs to a different card in the installed catalog.
fn printing<'a>(card: Option<&'a Card>, entry: &'a Entry) -> (&'a str, &'a str) {
    if let Some(card) = card
        && let Some(selected) = &entry.printing_id
        && let Some((id, key)) = card.variants.iter().find(|(id, _)| id == selected)
    {
        return (id, key);
    }
    (
        &entry.card_number,
        card.and_then(|c| c.art.as_deref()).unwrap_or_default(),
    )
}

pub fn layout<'a>(
    lists: &Lists,
    deck: &'a Deck,
    cat: &'a Catalog,
    order: i32,
) -> Result<Poster<'a>, String> {
    let mut cards = Vec::new();
    let mut colors = BTreeMap::<&str, i32>::new();
    let mut levels = BTreeMap::new();
    let mut counts = [0; 5];
    for e in lists
        .sorted(deck, cat, order)
        .into_iter()
        .filter(|e| e.section == "MAIN")
    {
        if cards.len() == 80 {
            return Err("Use a text list for more than 80 distinct main deck cards.".into());
        }
        let card = cat.card(&e.card_number);
        if let Some(c) = card {
            for name in &c.colors {
                *colors.entry(name).or_default() += e.quantity;
            }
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
        let (printing, art) = printing(card, e);
        cards.push(Face {
            name: card.map_or("Unknown card", |c| c.name.as_str()),
            art,
            printing,
            qty: e.quantity,
            rgb: card
                .and_then(|c| c.colors.first())
                .map_or(0xc4cfdf, |name| color(name)),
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
        .map_or("", |(c, e)| printing(Some(c), e).1);
    // Sort by copies with stable alphabetical ties. Changing the grid sort must
    // never change the banner or the order of the chart legend.
    let mut colors: Vec<_> = colors.into_iter().collect();
    colors.sort_by_key(|&(_, count)| Reverse(count));
    let colors: Vec<_> = colors
        .into_iter()
        .take(6)
        .map(|(name, _)| Swatch {
            name,
            rgb: color(name),
        })
        .collect();
    let types = counts
        .into_iter()
        .zip([
            ("Units", 0x8bc1ff),
            ("Pilots", 0xffcb72),
            ("Commands", 0x6cddc1),
            ("Bases", 0xc4a3ff),
            ("Other", 0xc4cfdf),
        ])
        .filter(|(n, (label, _))| *n > 0 || *label != "Other")
        .map(|(count, (label, rgb))| CardType { label, count, rgb })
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
        rgb: colors.first().map_or(0x8bc1ff, |c| c.rgb),
        secondary: colors.get(1).map_or(0x536784, |c| c.rgb),
        colors,
        types,
        levels: levels.into_iter().collect(),
        cards,
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::lists::TEST_LISTS;

    #[test]
    fn unavailable_printing_keeps_the_base_card_caption_and_art() {
        let mut cat: Catalog = serde_json::from_str(crate::SAMPLE).unwrap();
        cat.prepare();
        cat.cards[0].art = Some("lancer".into());
        let deck: Deck = serde_json::from_value(serde_json::json!({
            "entries":[{"cardNumber":"SMP-001","quantity":2,"printingId":"SMP-002"}]
        }))
        .unwrap();
        let p = layout(&TEST_LISTS, &deck, &cat, 0).unwrap();
        assert_eq!(p.cover, "lancer");
        assert_eq!(p.cards[0].art, "lancer");
        assert_eq!(p.cards[0].printing, "SMP-001");
        assert!(
            TEST_LISTS
                .text(&deck, &cat, 0, true)
                .contains("2 SMP-001\n")
        );
    }

    #[test]
    fn palette_and_legend_follow_main_copies_in_every_sort() {
        let mut cat: Catalog = serde_json::from_str(crate::SAMPLE).unwrap();
        cat.prepare();
        cat.cards
            .iter_mut()
            .find(|c| c.card_number == "SMP-002")
            .unwrap()
            .colors = vec!["RED".into()];
        let mut deck: Deck = serde_json::from_value(serde_json::json!({
            "entries":[
                {"cardNumber":"SMP-002","quantity":4},
                {"cardNumber":"SMP-001","quantity":2},
                {"cardNumber":"EXT-1979","quantity":1},
                {"cardNumber":"SMP-003","quantity":8,"section":"CONSIDERING"},
                {"cardNumber":"SMP-019","quantity":10,"section":"RESOURCE"}
            ]
        }))
        .unwrap();
        for order in 0..=4 {
            let p = layout(&TEST_LISTS, &deck, &cat, order).unwrap();
            assert_eq!((p.rgb, p.secondary), (color("RED"), color("BLUE")));
            assert_eq!(p.colors.len(), 2);
            let blue = p.cards.iter().find(|f| f.printing == "SMP-001").unwrap();
            assert_eq!(blue.rgb, color("BLUE"));
            let json = serde_json::to_value(&p).unwrap();
            assert_eq!(json["colors"][0]["name"], "RED");
            assert_eq!(json["colors"][0]["rgb"], p.rgb);
            assert_eq!(json["types"][4]["label"], "Other");
            assert_eq!(json["types"][4]["count"], 1);
            assert_eq!(p.types.iter().map(|t| t.count).sum::<i32>(), 7);
        }
        deck.entries[0].quantity = 2;
        assert_eq!(
            layout(&TEST_LISTS, &deck, &cat, 0).unwrap().rgb,
            color("BLUE")
        );
    }

    #[test]
    fn main_only_stats_and_selected_cover_survive_sorting() {
        let mut cat: Catalog = serde_json::from_str(crate::SAMPLE).unwrap();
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
            let p = layout(&TEST_LISTS, &deck, &cat, order).unwrap();
            assert_eq!(p.cover, "alternate");
            assert_eq!(p.total, 6);
            assert_eq!(
                p.types
                    .iter()
                    .map(|t| (t.label, t.count))
                    .collect::<Vec<_>>(),
                [("Units", 5), ("Pilots", 1), ("Commands", 0), ("Bases", 0)]
            );
            assert_eq!(p.types.iter().map(|t| t.count).sum::<i32>(), p.total);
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

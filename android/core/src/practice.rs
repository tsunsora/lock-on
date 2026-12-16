#[path = "../../../src/practice.rs"]
mod common;
use crate::model::{Catalog, Deck};
pub use common::Practice;
use serde_json::json;

pub fn request(p: &mut Practice, cat: &Catalog, deck: &Deck, arg: &str) -> Result<String, String> {
    match arg {
        "deal" => {
            if !(5..=5000).contains(&deck.count("MAIN")) {
                return Err("Practice needs 5 to 5,000 main cards.".into());
            }
            *p = Practice::deal(deck);
        }
        "keep" | "draw" | "mulligan" => p.play(arg),
        "resume" => (),
        _ => return Err("Unknown practice action".into()),
    }
    let face = |id: &String| {
        let card = cat.card(id);
        let printing = deck
            .entries
            .iter()
            .find(|e| e.card_number == *id && e.section == "MAIN")
            .and_then(|e| e.printing_id.as_ref());
        let art = card.and_then(|c| {
            c.variants
                .iter()
                .find(|(k, _)| Some(k) == printing)
                .map(|(_, a)| a)
                .or(c.art.as_ref())
        });
        json!({"name":card.map_or(id,|c|&c.name),"id":id,"art":art.map_or("",String::as_str),
            "burst":card.is_some_and(|c|c.display().to_lowercase().contains("burst】"))})
    };
    let hand: Vec<_> = p.hand.iter().map(face).collect();
    let shields: Vec<_> = p.shields.iter().map(face).collect();
    Ok(
        json!({"hand":hand,"shieldCards":shields,"shields":p.shields.len(),"left":p.pile.len(),"draws":p.draws,
        "redrawn":p.redrawn})
        .to_string(),
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn practice_does_not_change_the_deck() {
        let cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        let d: Deck =
            serde_json::from_value(json!({"entries":[{"cardNumber":"SMP-001","quantity":18},
            {"cardNumber":"X","quantity":3,"section":"CONSIDERING"}]}))
            .unwrap();
        let mut p = Practice::default();
        for action in ["deal", "mulligan", "mulligan", "keep", "keep", "draw"] {
            request(&mut p, &cat, &d, action).unwrap();
        }
        assert_eq!(
            (p.hand.len(), p.shields.len(), p.pile.len(), p.draws),
            (6, 6, 6, 1)
        );
        let view: serde_json::Value =
            serde_json::from_str(&request(&mut p, &cat, &d, "resume").unwrap()).unwrap();
        let shields = view["shieldCards"].as_array().unwrap();
        assert_eq!(shields.len(), 6);
        assert!(shields.iter().all(|c| c["id"] == "SMP-001"));
        assert!(p.hand.iter().all(|x| x == "SMP-001"));
        assert_eq!(d.count("MAIN"), 18);
    }
}

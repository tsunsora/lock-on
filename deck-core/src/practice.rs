use crate::model::Deck;
use rand::seq::SliceRandom;
use std::collections::VecDeque;

const MAX_MAIN: i32 = 5000;
#[derive(Default)]
pub struct Practice {
    pub hand: Vec<String>,
    pub shields: Vec<String>,
    pub pile: VecDeque<String>,
    pub draws: usize,
    pub redrawn: bool,
}
impl Practice {
    pub fn deal(d: &Deck) -> Result<Self, &'static str> {
        // A valid backup can have 5,000 distinct entries of 1,000 copies each.
        // Check before expanding it into an individually shuffled pile.
        if !(5..=MAX_MAIN).contains(&d.count("MAIN")) {
            return Err("Practice needs 5 to 5,000 main cards.");
        }
        let main = d.entries.iter().filter(|e| e.section == "MAIN");
        let mut remaining = crate::transfer::MAX_BYTES;
        for e in main.clone() {
            if !(1..=crate::transfer::MAX_COPIES).contains(&e.quantity) {
                return Err("Invalid number of copies for practice.");
            }
            let bytes = e.card_number.len().saturating_mul(e.quantity as usize);
            remaining = remaining
                .checked_sub(bytes)
                .ok_or("Card numbers are too large for practice.")?;
        }
        let mut pile: Vec<_> = main
            .flat_map(|e| std::iter::repeat_n(e.card_number.clone(), e.quantity as usize))
            .collect();
        pile.shuffle(&mut rand::rng());
        let hand = pile.drain(..pile.len().min(5)).collect();
        Ok(Self {
            pile: pile.into(),
            hand,
            ..Self::default()
        })
    }
    pub fn play(&mut self, cmd: &str) {
        match cmd {
            "mulligan" if !self.redrawn && self.shields.is_empty() && self.pile.len() >= 6 => {
                self.pile.extend(self.hand.drain(..));
                self.hand = self.pile.drain(..5).collect();
                self.redrawn = true;
            }
            "keep" if self.shields.is_empty() && self.pile.len() >= 6 => {
                self.shields = self.pile.drain(..6).collect()
            }
            "draw" if !self.shields.is_empty() && !self.pile.is_empty() => {
                self.hand.push(self.pile.pop_front().unwrap());
                self.draws += 1;
            }
            _ => (),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn practice_caps_expansion_without_modifying_an_oversized_import() {
        let mut d = Deck::default();
        for i in 0..5 {
            d.entries.push(crate::model::Entry {
                card_number: format!("TEST-{i}"),
                quantity: 1000,
                section: "MAIN".into(),
                printing_id: None,
            });
        }
        let mut p = Practice::deal(&d).unwrap();
        p.play("keep");
        for _ in 0..MAX_MAIN {
            p.play("draw");
        }
        assert_eq!((p.draws, p.pile.len(), p.hand.len()), (4989, 0, 4994));
        let mut extra = d.entries[0].clone();
        extra.card_number = "NEW".into();
        extra.quantity = 1;
        d.entries.push(extra);
        assert!(Practice::deal(&d).is_err());
        assert_eq!(d.count("MAIN"), 5001);
        d.entries.truncate(1);
        d.entries[0].card_number = "A".repeat(65536);
        assert!(Practice::deal(&d).is_err());
    }
}

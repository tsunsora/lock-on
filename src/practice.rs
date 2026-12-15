use crate::model::Deck;
use rand::seq::SliceRandom;
#[derive(Default)]
pub struct Practice {
    pub hand: Vec<String>,
    pub shields: Vec<String>,
    pub pile: Vec<String>,
    pub draws: usize,
    pub redrawn: bool,
}
impl Practice {
    pub fn deal(d: &Deck) -> Self {
        let mut pile: Vec<_> = d
            .entries
            .iter()
            .filter(|e| e.section == "MAIN")
            .flat_map(|e| {
                std::iter::repeat_n(e.card_number.clone(), e.quantity.clamp(0, 1000) as usize)
            })
            .collect();
        pile.shuffle(&mut rand::rng());
        let hand = pile.drain(..pile.len().min(5)).collect();
        Self {
            pile,
            hand,
            ..Self::default()
        }
    }
    pub fn play(&mut self, cmd: &str) {
        match cmd {
            "mulligan" if !self.redrawn && self.shields.is_empty() && self.pile.len() >= 6 => {
                self.pile.append(&mut self.hand);
                self.hand = self.pile.drain(..5).collect();
                self.redrawn = true;
            }
            "keep" if self.shields.is_empty() && self.pile.len() >= 6 => {
                self.shields = self.pile.drain(..6).collect()
            }
            "draw" if !self.shields.is_empty() && !self.pile.is_empty() => {
                self.hand.push(self.pile.remove(0));
                self.draws += 1;
            }
            _ => (),
        }
    }
}

use crate::model::{Card, Catalog, Deck, Game};
use serde::Deserialize;
use std::collections::{BTreeMap, BTreeSet, HashMap};

#[derive(Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct Rules {
    pub name: String,
    pub main_deck_size: i32,
    pub max_colors: usize,
    pub max_copies: i32,
    pub resource_max_copies: Option<i32>,
    pub banned: Vec<String>,
    pub restricted: HashMap<String, i32>,
    pub banned_combinations: Vec<Combo>,
}
impl Default for Rules {
    fn default() -> Self {
        Self {
            name: "Standard".into(),
            main_deck_size: 50,
            max_colors: 2,
            max_copies: 4,
            resource_max_copies: None,
            banned: vec![],
            restricted: HashMap::new(),
            banned_combinations: vec![],
        }
    }
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Combo {
    card_numbers: Vec<String>,
    #[serde(default)]
    reason: String,
}
impl Rules {
    pub fn validate_limits(&self) -> Result<(), String> {
        if !(1..=5000).contains(&self.main_deck_size)
            || self.max_copies < 1
            || self.max_colors == 0
            || self.restricted.values().any(|&n| n < 0)
            || self.resource_max_copies.is_some_and(|n| n < 0)
        {
            return Err("Invalid ruleset limits".into());
        }
        Ok(())
    }
    pub fn limit(&self, c: &Card, side: bool) -> i32 {
        if !c.playable() {
            return 0;
        }
        if side {
            return crate::transfer::MAX_COPIES;
        }
        self.restricted
            .get(&c.card_number)
            .copied()
            .unwrap_or(if c.kind == "RESOURCE" {
                self.resource_max_copies.unwrap_or(i32::MAX)
            } else {
                self.max_copies
            })
            .clamp(0, crate::transfer::MAX_COPIES)
    }
}
pub fn colors<'a>(d: &Deck, cat: &'a Catalog) -> BTreeSet<&'a str> {
    d.entries
        .iter()
        .filter(|e| e.section == "MAIN")
        .filter_map(|e| cat.card(&e.card_number))
        .flat_map(|c| c.colors.iter().map(String::as_str))
        .collect()
}
pub fn outside(current: &BTreeSet<&str>, cat: &Catalog, c: &Card) -> bool {
    let remaining = cat.rules.max_colors.saturating_sub(current.len());
    if c.colors.len() <= remaining {
        return false;
    }
    c.colors
        .iter()
        .enumerate()
        .filter(|(i, color)| !current.contains(color.as_str()) && !c.colors[..*i].contains(color))
        .count()
        > remaining
}
#[derive(Debug, PartialEq)]
pub struct Link {
    pub unit: String,
    pub condition: String,
    pub pilots: String,
}
impl std::fmt::Display for Link {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        let detail = if self.pilots.is_empty() {
            &self.condition
        } else {
            &self.pilots
        };
        write!(f, "{}   →   {detail}", self.unit)
    }
}
// Keep the Android analysis payload compatible with existing clients.
impl serde::Serialize for Link {
    fn serialize<S: serde::Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        serializer.collect_str(self)
    }
}

pub(crate) struct Pilot {
    label: String,
    names: Vec<String>,
    traits: Vec<String>,
}

impl Pilot {
    fn from_card(c: &Card) -> Option<Self> {
        let bracketed = |marker: &str| -> Vec<String> {
            c.display()
                .split(marker)
                .skip(1)
                .filter_map(|t| t.trim_start().strip_prefix('[')?.split_once(']'))
                .map(|(name, _)| name.trim().to_string())
                .collect()
        };
        let names = match c.kind.as_str() {
            "PILOT" => {
                let mut names = vec![c.name.clone()];
                names.extend(bracketed("name is also treated as"));
                names
            }
            "COMMAND" => bracketed("【Pilot】"),
            _ => return None,
        };
        Some(Self {
            label: names.first()?.clone(),
            names: names.iter().map(|n| n.to_lowercase()).collect(),
            traits: c.traits.iter().map(|t| t.to_lowercase()).collect(),
        })
    }
    fn matches(&self, link: &str) -> bool {
        link.split(" / ").any(|choice| {
            match choice
                .split_once("trait")
                .and_then(|(_, v)| v.trim().strip_prefix('('))
                .and_then(|v| v.split_once(')'))
            {
                Some((t, _)) => self.traits.iter().any(|v| v == t.trim()),
                None => self
                    .names
                    .iter()
                    .any(|n| !n.is_empty() && choice.trim().trim_matches(['[', ']']) == n),
            }
        })
    }
}

pub fn matching_pilots<'a>(cat: &'a Catalog, condition: &str) -> impl Iterator<Item = &'a Card> {
    let link = condition.to_lowercase();
    cat.pilot_index
        .get_or_init(|| {
            cat.cards
                .iter()
                .enumerate()
                .filter_map(|(i, card)| Pilot::from_card(card).map(|pilot| (i, pilot)))
                .collect()
        })
        .iter()
        .filter(move |(_, pilot)| pilot.matches(&link))
        .map(|(i, _)| &cat.cards[*i])
}

#[derive(Default)]
pub struct Analysis {
    pub errors: Vec<String>,
    pub warnings: Vec<String>,
    pub burst: i32,
    pub blocker: i32,
    pub levels: BTreeMap<i32, i32>,
    pub costs: BTreeMap<i32, i32>,
    pub types: BTreeMap<String, i32>,
    pub colors: BTreeMap<String, i32>,
    pub links: Vec<Link>,
    /// Units with a link condition that no pilot in the deck meets.
    pub unlinked: Vec<Link>,
}
impl Analysis {
    pub fn new(cat: &Catalog, d: &Deck) -> Self {
        Self::evaluate(cat, d, true)
    }
    /// Check the same rules and retain main-deck color counts for the editor
    /// and library. Only the full analysis needs distributions and pilot links.
    pub fn validation(cat: &Catalog, d: &Deck) -> Self {
        Self::evaluate(cat, d, false)
    }
    fn evaluate(cat: &Catalog, d: &Deck, detailed: bool) -> Self {
        let mut s = Self::default();
        let r = &cat.rules;
        let n = d.count("MAIN");
        if n != r.main_deck_size {
            s.errors
                .push(format!("Main deck has {n} of {} cards.", r.main_deck_size))
        }
        let mut playing = BTreeMap::new();
        for e in d.entries.iter().filter(|e| e.section != "CONSIDERING") {
            *playing
                .entry((&e.card_number, e.section.as_str()))
                .or_insert(0) += e.quantity;
        }
        let present = |id: &String| playing.keys().any(|(k, _)| *k == id);
        for id in &r.banned {
            if present(id) {
                s.errors.push(format!("{id} is banned."))
            }
        }
        for combo in &r.banned_combinations {
            if !combo.card_numbers.is_empty() && combo.card_numbers.iter().all(present) {
                s.errors.push(format!(
                    "{} cannot be combined. {}",
                    combo.card_numbers.join(" and "),
                    combo.reason
                ));
            }
        }
        let mut cards = Vec::new();
        for ((id, zone), q) in playing {
            let Some(c) = cat.card(id) else {
                s.warnings
                    .push(format!("{id} is missing from this catalog."));
                continue;
            };
            if !c.playable() {
                s.errors.push(format!("{} is a token.", c.name))
            }
            if c.section(false) != zone {
                s.errors.push(format!(
                    "{} belongs in the {} deck.",
                    c.name,
                    c.section(false)
                ))
            }
            let limit = r.limit(c, false);
            if q > limit {
                s.errors
                    .push(format!("{} has {q} copies. Limit {limit}.", c.name))
            }
            if detailed {
                *s.types.entry(c.kind.clone()).or_default() += q;
            }
            if zone != "MAIN" {
                continue;
            }
            for col in &c.colors {
                if let Some(count) = s.colors.get_mut(col) {
                    *count += q;
                } else {
                    s.colors.insert(col.clone(), q);
                }
            }
            if !detailed {
                continue;
            }
            cards.push(c);
            if let Some(l) = c.level {
                *s.levels.entry(l).or_default() += q
            }
            if let Some(l) = c.cost {
                *s.costs.entry(l).or_default() += q
            }
            let text = c.display().to_lowercase();
            if text.contains("burst】") {
                s.burst += q
            }
            if text.contains("<blocker>") {
                s.blocker += q
            }
        }
        if s.colors.len() > r.max_colors {
            s.errors.push(format!(
                "{} colors in the main deck. Limit {}.",
                s.colors.len(),
                r.max_colors
            ))
        }
        let pilots: Vec<_> = cards.iter().filter_map(|c| Pilot::from_card(c)).collect();
        for u in cards.iter().filter(|c| c.kind == "UNIT") {
            let Some(condition) = &u.link else { continue };
            let link = condition.to_lowercase();
            let mut matching = vec![];
            for pilot in &pilots {
                let label = pilot.label.as_str();
                if pilot.matches(&link) && !matching.contains(&label) {
                    matching.push(label);
                }
            }
            let row = Link {
                unit: u.name.clone(),
                condition: condition.clone(),
                pilots: matching.join(", "),
            };
            if row.pilots.is_empty() {
                if !s.unlinked.contains(&row) {
                    s.unlinked.push(row);
                }
            } else {
                s.links.push(row);
            }
        }
        s
    }
    pub fn legal(&self) -> bool {
        self.errors.is_empty()
    }
    pub fn lines(&self) -> Vec<String> {
        let mut lines = self.errors.clone();
        if self.legal() {
            lines.push("All deck construction checks passed".into())
        }
        lines.extend(self.warnings.clone());
        for (name, values) in [("Level", &self.levels), ("Cost", &self.costs)] {
            lines.push(format!("{name} curve"));
            if let (Some(lo), Some(hi)) = (values.keys().next(), values.keys().last()) {
                for i in *lo..=(*hi).min(lo.saturating_add(99)) {
                    let n = values.get(&i).copied().unwrap_or(0);
                    lines.push(format!(
                        "{name} {i}      {}   {n}",
                        "━".repeat(n.clamp(0, 26) as usize)
                    ));
                }
            }
        }
        lines.push(format!(
            "{} Burst     ·     {} Blocker",
            self.burst, self.blocker
        ));
        for (key, n) in self.types.iter().chain(&self.colors) {
            lines.push(format!("{key}    {n}"))
        }
        lines.push(format!("Unit and pilot links    {}", self.links.len()));
        lines.extend(self.links.iter().map(ToString::to_string));
        lines
    }
}
pub fn score<'a>(games: impl Iterator<Item = &'a Game>) -> String {
    let (mut w, mut l, mut d) = (0, 0, 0);
    for g in games {
        match g.result.as_str() {
            "WIN" => w += 1,
            "LOSS" => l += 1,
            _ => d += 1,
        }
    }
    if w + l + d == 0 {
        return "No games".into();
    }
    format!(
        "{w}W  {l}L  {d}D    ·    {}%",
        (w as f64 * 100.0 / (w + l + d) as f64).round() as i32
    )
}
// Both viewers use the same section/number order. Keep references to the
// printings so an art-only change is visible without copying either deck.
pub fn card_changes<'a>(
    from: &'a Deck,
    to: &'a Deck,
) -> impl Iterator<Item = (&'a str, &'a str, i32, i32)> {
    let mut cards = BTreeMap::new();
    for (i, deck) in [from, to].into_iter().enumerate() {
        for e in &deck.entries {
            let key = (e.section.as_str(), e.card_number.as_str());
            let pair = cards.entry(key).or_insert([(0, None); 2]);
            pair[i].0 += e.quantity;
            pair[i].1 = e.printing_id.as_deref();
        }
    }
    cards
        .into_iter()
        .filter_map(|((zone, id), [a, b])| (a != b).then_some((zone, id, a.0, b.0)))
}

pub fn changes(old: &Deck, now: &Deck) -> Vec<String> {
    let mut rows: Vec<_> = card_changes(now, old)
        .map(|(zone, id, a, b)| {
            let zone = if zone == "CONSIDERING" { "SIDE" } else { zone };
            if a == b {
                format!("{zone}   {id}      Art changed")
            } else {
                format!("{zone}   {id}      {a} → {b}")
            }
        })
        .collect();
    if rows.is_empty() {
        rows.push("Same card counts".into())
    }
    rows
}
#[cfg(test)]
mod test {
    use super::*;
    #[test]
    fn mixed_legacy_links_match_whole_names_and_real_traits_after_reindexing() {
        let mut cat: Catalog = serde_json::from_value(serde_json::json!({
            "catalogId":"gcg-api-en","cards":[
                {"cardNumber":"A","type":"UNIT","name":"One","link":"Pilot A"},
                {"cardNumber":"B","type":"UNIT","name":"Two","link":"Pilot with trait (Pilot A) / Pilot with trait (Group)"},
                {"cardNumber":"C","type":"PILOT","name":"Pilot"},
                {"cardNumber":"D","type":"COMMAND","name":"Dual","text":"【Pilot】[Pilot A]"},
                {"cardNumber":"E","type":"PILOT","name":"Other","traits":["Group"]}
            ]
        })).unwrap();
        cat.prepare();
        let condition = cat.card("B").unwrap().link.clone().unwrap();
        assert_eq!(condition, "Pilot A / Pilot with trait (Group)");
        let ids = |c: &Catalog| {
            matching_pilots(c, &condition)
                .map(|p| p.card_number.clone())
                .collect::<Vec<_>>()
        };
        assert_eq!(ids(&cat), ["D", "E"]);
        cat.cards[3].text.clear();
        cat.prepare();
        assert_eq!(ids(&cat), ["E"]);
    }
    #[test]
    fn version_changes_include_art_and_keep_sections_and_direction() {
        let current: Deck = serde_json::from_value(serde_json::json!({"entries":[
            {"cardNumber":"A","quantity":3},
            {"cardNumber":"B","quantity":2,"section":"RESOURCE"},
            {"cardNumber":"A","quantity":1,"section":"CONSIDERING","printingId":"alternate"}
        ]}))
        .unwrap();
        let mut prior = current.clone();
        prior.entries.reverse();
        assert_eq!(changes(&prior, &current), ["Same card counts"]);
        prior.entries[0].printing_id = None;
        assert_eq!(changes(&prior, &current), ["SIDE   A      Art changed"]);
        prior.entries.pop();
        prior.entries[1].quantity = 4;
        assert_eq!(
            changes(&prior, &current),
            [
                "SIDE   A      Art changed",
                "MAIN   A      3 → 0",
                "RESOURCE   B      2 → 4"
            ]
        );
    }

    #[test]
    fn quantity_controls_stop_at_the_storage_limit() {
        let mut cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        cat.rules.max_copies = 1500;
        let c = &cat.cards[0];
        for side in [false, true] {
            let limit = cat.rules.limit(c, side);
            let mut d = Deck {
                name: "Large".into(),
                ..Deck::default()
            };
            d.adjust(c, c.section(side), 1000, limit);
            d.adjust(c, c.section(side), 1, limit);
            assert_eq!(d.count(c.section(side)), 1000);
            crate::transfer::validate_snapshot(&d).unwrap();
        }
    }
    #[test]
    fn links_cover_every_trait_command_pilots_and_name_aliases() {
        let mut cat: Catalog = serde_json::from_str(crate::catalog::SAMPLE).unwrap();
        cat.cards.truncate(6);
        for (i, (name, kind, link, traits, text)) in [
            (
                "Two traits",
                "UNIT",
                Some("Pilot with trait (Teiwaz) / Pilot with trait (Tekkadan)"),
                "",
                "",
            ),
            ("By command", "UNIT", Some("Lowe Guele"), "", ""),
            ("By alias", "UNIT", Some("Char Aznable"), "", ""),
            ("Orga", "PILOT", None, "Tekkadan", ""),
            (
                "Red Frame",
                "COMMAND",
                None,
                "",
                "【Main】Draw 1.\n【Pilot】[Lowe Guele]",
            ),
            (
                "Quattro",
                "PILOT",
                None,
                "",
                "This card's name is also treated as [Char Aznable].\n",
            ),
        ]
        .into_iter()
        .enumerate()
        {
            let c = &mut cat.cards[i];
            c.name = name.into();
            c.kind = kind.into();
            c.link = link.map(Into::into);
            c.traits = traits.split_terminator(',').map(Into::into).collect();
            c.text = text.into();
            c.corrected_text = None;
        }
        cat.prepare();
        let d = Deck {
            entries: cat
                .cards
                .iter()
                .map(|c| crate::model::Entry {
                    card_number: c.card_number.clone(),
                    section: "MAIN".into(),
                    quantity: 1,
                    printing_id: None,
                })
                .collect(),
            ..Default::default()
        };
        let full = Analysis::new(&cat, &d);
        assert!(full.unlinked.is_empty());
        let mut alone = d.clone();
        alone.entries.truncate(3);
        let alone = Analysis::new(&cat, &alone);
        assert!(alone.links.is_empty());
        assert_eq!(alone.unlinked.len(), 3);
        for (row, expected) in alone.unlinked.iter().zip(["Orga", "Red Frame", "Quattro"]) {
            let results: Vec<_> = matching_pilots(&cat, &row.condition)
                .map(|c| c.name.as_str())
                .collect();
            assert_eq!(results, [expected]);
        }
        assert_eq!(
            serde_json::to_value(&alone.unlinked).unwrap()[1],
            "By command   →   Lowe Guele"
        );
        assert_eq!(
            full.links
                .iter()
                .map(ToString::to_string)
                .collect::<Vec<_>>(),
            [
                "Two traits   →   Orga",
                "By command   →   Lowe Guele",
                "By alias   →   Quattro"
            ]
        );
    }
    #[test]
    fn validation_keeps_rule_order_and_colors_without_building_charts() {
        let mut cat: Catalog =
            serde_json::from_str(include_str!("../assets/sample-catalog.json")).unwrap();
        cat.rules.main_deck_size = 3;
        let mut d = Deck::default();
        for i in [0, 1, 4] {
            d.adjust(&cat.cards[i], "MAIN", 1, 4);
        }
        d.adjust(&cat.cards[7], "CONSIDERING", 2, 4);
        let check = |cat: &Catalog, deck: &Deck| {
            let full = Analysis::new(cat, deck);
            let status = Analysis::validation(cat, deck);
            assert_eq!(status.errors, full.errors);
            assert_eq!(status.warnings, full.warnings);
            assert_eq!(status.colors, full.colors);
            assert!(!full.links.is_empty());
            assert!(full.blocker > 0 && full.burst > 0);
            assert!(status.links.is_empty() && status.types.is_empty());
            assert!(status.levels.is_empty() && status.costs.is_empty());
            assert_eq!((status.burst, status.blocker), (0, 0));
            status
        };
        assert!(check(&cat, &d).legal());

        cat.rules.max_colors = 1;
        cat.rules.banned.push("SMP-002".into());
        cat.rules.banned_combinations.push(Combo {
            card_numbers: vec!["SMP-001".into(), "SMP-005".into()],
            reason: "Test restriction".into(),
        });
        d.adjust(&cat.cards[7], "MAIN", 5, 5);
        d.adjust(&cat.cards[18], "MAIN", 1, 4);
        let mut missing = d.entries[0].clone();
        missing.card_number = "UNKNOWN".into();
        d.entries.push(missing);
        let invalid = check(&cat, &d);
        assert_eq!(invalid.errors.len(), 6);
        assert_eq!(invalid.warnings.len(), 1);
    }
    #[test]
    fn draft_and_side() {
        let mut cat: Catalog =
            serde_json::from_str(include_str!("../assets/sample-catalog.json")).unwrap();
        cat.rules.main_deck_size = 4;
        cat.rules.banned.push("SMP-002".into());
        let mut d = Deck::default();
        d.adjust(&cat.cards[0], "MAIN", 4, 4);
        d.adjust(&cat.cards[1], "CONSIDERING", 10, 99);
        assert!(Analysis::new(&cat, &d).legal());
        d.adjust(&cat.cards[1], "MAIN", 1, 4);
        assert!(!Analysis::new(&cat, &d).legal());
        cat.rules.restricted.insert("SMP-001".into(), 1);
        assert_eq!(cat.rules.limit(&cat.cards[0], false), 1);
        d.adjust(&cat.cards[0], "MAIN", -1, 1);
        assert_eq!(d.count("MAIN"), 4);
    }
}

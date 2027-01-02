use memchr::memmem::Finder;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{
    borrow::Cow,
    collections::{BTreeSet, HashMap, HashSet},
    fs,
    path::Path,
    sync::OnceLock,
    time::Instant,
};

pub const COLORS: [&str; 6] = ["*", "BLUE", "GREEN", "RED", "WHITE", "PURPLE"];
pub const TYPES: [&str; 10] = [
    "*",
    "UNIT",
    "PILOT",
    "COMMAND",
    "BASE",
    "RESOURCE",
    "UNIT_TOKEN",
    "BASE_TOKEN",
    "EX_BASE",
    "EX_RESOURCE",
];

// Both editors group Main by type. Side mixes all types at the same level.
pub fn editor_key<'a>(
    card: Option<&Card>,
    number: &'a str,
    side: bool,
) -> (usize, i32, i32, &'a str) {
    let group = if side {
        99
    } else {
        card.and_then(|c| TYPES.iter().position(|t| t == &c.kind))
            .unwrap_or(98)
    };
    let level = card.and_then(|c| c.level).unwrap_or(99);
    let cost = if side {
        0
    } else {
        card.and_then(|c| c.cost).unwrap_or(99)
    };
    (group, level, cost, number)
}

#[derive(Clone, Copy)]
enum ListPrinting {
    Artwork(usize),
    IdOnly(usize),
}

#[derive(Deserialize)]
pub struct Catalog {
    pub cards: Vec<Card>,
    #[serde(default, rename = "catalogId")]
    pub catalog_id: serde_json::Value,
    #[serde(default)]
    pub name: serde_json::Value,
    #[serde(default)]
    pub version: serde_json::Value,
    #[serde(skip)]
    pub(super) by_id: HashMap<String, usize>,
    #[serde(skip)]
    search_index: OnceLock<SearchIndex>,
    #[serde(skip)]
    pub(crate) pilot_index: OnceLock<Vec<(usize, crate::rules::Pilot)>>,
    #[serde(skip)]
    list_names: OnceLock<HashMap<String, Vec<usize>>>,
    #[serde(skip)]
    list_entries: OnceLock<HashMap<String, (usize, Option<ListPrinting>)>>,
    #[serde(skip)]
    printings_without_art: Vec<(String, String)>,
    #[serde(skip)]
    filter_options: [OnceLock<FilterOptions>; 2],
    #[serde(skip)]
    pub by_release: Vec<usize>,
    #[serde(default)]
    pub rulesets: Option<Vec<serde_json::Value>>,
    #[serde(default)]
    printings: Vec<Printing>,
    #[serde(skip)]
    pub printing_labels: HashMap<String, String>,
    #[serde(default)]
    pub rules: crate::rules::Rules,
    // Preserve type checks for older catalog fields. Display preferences
    // come from the active profile and never from an imported catalog.
    #[serde(default, rename = "theme")]
    _theme: String,
    #[serde(default, rename = "start")]
    _start: String,
    #[serde(default, rename = "black")]
    _black: bool,
    #[serde(default, rename = "art")]
    _art: bool,
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Printing {
    card_number: String,
    printing_id: String,
    #[serde(default)]
    label: String,
    artwork_url: Option<String>,
}
#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Card {
    pub card_number: String,
    pub name: String,
    #[serde(rename = "type")]
    pub kind: String,
    #[serde(default)]
    pub colors: Vec<String>,
    pub ap: Option<i32>,
    pub hp: Option<i32>,
    pub link: Option<String>,
    pub corrected_text: Option<String>,
    #[serde(default)]
    pub set_code: String,
    #[serde(default)]
    pub rarity: String,
    #[serde(skip)]
    pub variants: Vec<(String, String)>,
    pub level: Option<i32>,
    pub cost: Option<i32>,
    #[serde(default)]
    pub traits: Vec<String>,
    #[serde(default)]
    pub zones: Vec<String>,
    #[serde(default)]
    pub text: String,
    #[serde(skip)]
    pub art: Option<String>,
}

// Option lists depend on the catalog and the editor's playable-card restriction,
// never on the current query, the selected filters or the deck's quantities.
pub struct FilterOptions {
    pub kinds: Vec<String>,
    pub sets: Vec<String>,
    pub rarities: Vec<String>,
    pub stats: [Vec<String>; 4],
}

fn uppercase_id(id: &str) -> Cow<'_, str> {
    if id.bytes().any(|b| b.is_ascii_lowercase()) {
        Cow::Owned(id.to_ascii_uppercase())
    } else {
        Cow::Borrowed(id)
    }
}

// Only the final -P<number> or _P<number> is a parallel suffix.
fn parallel_separator(id: &str) -> Option<usize> {
    let (base, suffix) = id.rsplit_once(['-', '_'])?;
    let digits = suffix.strip_prefix('P')?;
    (!digits.is_empty() && digits.bytes().all(|b| b.is_ascii_digit())).then_some(base.len())
}

pub(crate) fn list_id(id: &str) -> Cow<'_, str> {
    let mut value = uppercase_id(id);
    if let Some(i) = parallel_separator(&value)
        && value.as_bytes()[i] == b'-'
    {
        value.to_mut().replace_range(i..=i, "_");
    }
    value
}

impl Catalog {
    /// Check new installs before prepare consumes the list of printings.
    /// Windows also accepts legacy lists with unused, unlinked printings.
    pub fn checked(
        file: &serde_json::Value,
        require_linked_printings: bool,
    ) -> Result<Self, String> {
        if file["catalogId"]
            .as_str()
            .is_none_or(|s| s.trim().is_empty())
            || file["version"].as_u64().is_none()
            || file.get("formatVersion").is_some_and(|v| v != 1)
            || file.get("format").is_some_and(|v| v != "lock-on-catalog")
        {
            return Err("Unsupported card catalog or version".into());
        }
        let cat = Self::deserialize(file).map_err(|e| e.to_string())?;
        let mut ids = HashMap::with_capacity(cat.cards.len());
        if cat.cards.is_empty() {
            return Err("Empty catalog".into());
        }
        for c in &cat.cards {
            if c.name.trim().is_empty()
                || c.card_number.trim().is_empty()
                || c.card_number.contains(['\r', '\n'])
                || c.colors.iter().any(|v| !COLORS[1..].contains(&v.as_str()))
            {
                return Err("Invalid card or unknown color".into());
            }
            if let Some(other) = ids.insert(list_id(&c.card_number), c.card_number.as_str()) {
                return Err(format!(
                    "Card number {:.60} conflicts with card {other:.60}",
                    c.card_number
                ));
            }
        }
        let mut prints = HashSet::with_capacity(cat.printings.len());
        for p in &cat.printings {
            let id = list_id(&p.printing_id);
            if id.trim().is_empty() || id.contains(['\r', '\n']) {
                return Err("Invalid printing ID".into());
            }
            if let Some(&card) = ids.get(id.as_ref())
                && card != p.card_number
            {
                return Err(format!(
                    "Printing ID {:.60} conflicts with card {card:.60}",
                    p.printing_id
                ));
            }
            if !prints.insert(id) {
                return Err(format!("Duplicate printing ID {:.60}", p.printing_id));
            }
            if require_linked_printings
                && ids.get(list_id(&p.card_number).as_ref()).copied()
                    != Some(p.card_number.as_str())
            {
                return Err(format!("Unlinked printing {:.60}", p.printing_id));
            }
        }
        cat.rules.validate_limits()?;
        let mut rules = HashSet::new();
        for r in cat.rulesets.iter().flatten() {
            let id = r["id"]
                .as_str()
                .filter(|id| !id.trim().is_empty())
                .ok_or("Missing rule ID")?;
            if !rules.insert(id) {
                return Err("Duplicate rule ID".into());
            }
            crate::rules::Rules::deserialize(r)
                .map_err(|e| e.to_string())?
                .validate_limits()?;
        }
        Ok(cat)
    }

    pub fn filter_options(&self, editing: bool) -> &FilterOptions {
        self.filter_options[usize::from(editing)].get_or_init(|| {
            let mut kinds = BTreeSet::new();
            let mut sets = BTreeSet::new();
            let mut rarities = BTreeSet::new();
            let mut stats: [BTreeSet<i32>; 4] = Default::default();
            for card in &self.cards {
                if editing && (!card.playable() || card.kind == "RESOURCE") {
                    continue;
                }
                kinds.insert(card.kind.as_str());
                if !card.set_code.is_empty() {
                    sets.insert(card.set_code.as_str());
                }
                if !card.rarity.is_empty() {
                    rarities.insert(card.rarity.as_str());
                }
                for (values, stat) in stats
                    .iter_mut()
                    .zip([card.level, card.cost, card.ap, card.hp])
                {
                    values.extend(stat);
                }
            }
            let mut sets: Vec<_> = sets.into_iter().map(str::to_owned).collect();
            sets.sort_by_key(|s| crate::release_rank(s, true));
            let stats = stats.map(|values| match (values.first(), values.last()) {
                (Some(&first), Some(&last)) if last.saturating_sub(first) < 32 => {
                    (first..=last).map(|n| n.to_string()).collect()
                }
                _ => values.into_iter().map(|n| n.to_string()).collect(),
            });
            FilterOptions {
                kinds: kinds.into_iter().map(str::to_owned).collect(),
                sets,
                rarities: rarities.into_iter().map(str::to_owned).collect(),
                stats,
            }
        })
    }
    pub fn read(file: &Path) -> Result<Self, Box<dyn std::error::Error>> {
        let mut catalog: Self = serde_json::from_slice(&fs::read(file)?)?;
        catalog.prepare();
        Ok(catalog)
    }
    pub fn prepare(&mut self) {
        self.search_index.take();
        self.pilot_index.take();
        if self.catalog_id == "gcg-api-en" {
            self.repair_mixed_links();
        }
        self.list_names.take();
        self.list_entries.take();
        self.filter_options = Default::default();
        self.by_id = self
            .cards
            .iter()
            .enumerate()
            .map(|(i, c)| (c.card_number.clone(), i))
            .collect();
        self.by_release = (0..self.cards.len()).collect();
        self.by_release.sort_by_cached_key(|&i| {
            let n = &self.cards[i].card_number;
            (crate::release_rank(n, false), n)
        });
        // Rebuilding the search indexes must not discard previously indexed printings.
        if self.printings.is_empty() {
            return;
        }
        self.printing_labels.clear();
        self.printings_without_art.clear();
        let mut urls = HashMap::<String, Vec<(String, String)>>::new();
        for p in std::mem::take(&mut self.printings) {
            if let Some(url) = p.artwork_url {
                self.printing_labels.insert(p.printing_id.clone(), p.label);
                urls.entry(p.card_number).or_default().push((
                    p.printing_id,
                    format!("{:x}", Sha256::digest(url.as_bytes())),
                ));
            } else if p.printing_id != p.card_number {
                // Printing IDs also occur in deck lists without a selectable image.
                self.printings_without_art
                    .push((p.printing_id, p.card_number));
            }
        }
        for c in &mut self.cards {
            c.variants = urls.remove(&c.card_number).unwrap_or_default();
            c.variants.sort_by(|(left, _), (right, _)| {
                (left != &c.card_number, left).cmp(&(right != &c.card_number, right))
            });
            c.art = c.variants.first().map(|(_, url)| url.clone());
        }
    }
    // Older gcg-api conversions tagged every alternative as a trait if
    // just one was a trait. Only repair names independently referenced as
    // pilots in the same catalog, and never reinterpret an actual trait.
    fn repair_mixed_links(&mut self) {
        let mut names: HashSet<_> = self
            .cards
            .iter()
            .filter_map(|c| c.link.as_deref())
            .filter(|s| !s.contains(" / ") && !s.starts_with("Pilot with trait ("))
            .map(str::to_owned)
            .collect();
        for t in self.cards.iter().flat_map(|c| &c.traits) {
            names.remove(t);
        }
        for link in self.cards.iter_mut().filter_map(|c| c.link.as_mut()) {
            if link.contains(" / ") && link.contains("Pilot with trait (") {
                *link = link
                    .split(" / ")
                    .map(|part| {
                        part.strip_prefix("Pilot with trait (")
                            .and_then(|s| s.strip_suffix(')'))
                            .filter(|s| names.contains(*s))
                            .unwrap_or(part)
                    })
                    .collect::<Vec<_>>()
                    .join(" / ");
            }
        }
    }
    pub fn card(&self, id: &str) -> Option<&Card> {
        if self.by_id.is_empty() {
            return self.cards.iter().find(|c| c.card_number == id);
        }
        self.by_id.get(id).map(|&i| &self.cards[i])
    }
    pub(crate) fn cards_named(&self, name: &str) -> impl Iterator<Item = &Card> {
        let names = self.list_names.get_or_init(|| {
            let mut names = HashMap::<String, Vec<usize>>::new();
            for (i, card) in self.cards.iter().enumerate() {
                if card.playable() {
                    names.entry(fold(&card.name)).or_default().push(i);
                }
            }
            names
        });
        names
            .get(&fold(name))
            .into_iter()
            .flatten()
            .map(|&i| &self.cards[i])
    }
    pub(crate) fn list_entry(&self, id: &str) -> Option<(&Card, Option<&str>)> {
        if let Some(card) = self.card(id) {
            return Some((card, None));
        }
        // Older catalogs can have a base card and a different printing with
        // the two parallel spellings. Try the supplied separator first.
        let entries = self.list_entries.get_or_init(|| {
            let mut entries = HashMap::with_capacity(self.cards.len() + self.printing_labels.len());
            for (i, card) in self.cards.iter().enumerate() {
                entries.insert(card.card_number.to_ascii_uppercase(), (i, None));
            }
            for (i, card) in self.cards.iter().enumerate() {
                for (j, (id, _)) in card.variants.iter().enumerate() {
                    // Older custom catalogs can repeat a printing. Keep the first match.
                    entries
                        .entry(id.to_ascii_uppercase())
                        .or_insert((i, Some(ListPrinting::Artwork(j))));
                }
            }
            for (j, (id, number)) in self.printings_without_art.iter().enumerate() {
                if let Some(&i) = self.by_id.get(number) {
                    entries
                        .entry(id.to_ascii_uppercase())
                        .or_insert((i, Some(ListPrinting::IdOnly(j))));
                }
            }
            entries
        });
        let mut key = uppercase_id(id);
        let &(i, j) = entries.get(key.as_ref()).or_else(|| {
            let parallel = parallel_separator(&key);
            let base_end = key.find('_').or(parallel)?;
            if let Some(i) = parallel {
                let other = if key.as_bytes()[i] == b'-' { "_" } else { "-" };
                key.to_mut().replace_range(i..=i, other);
                if let Some(entry) = entries.get(key.as_ref()) {
                    return Some(entry);
                }
            }
            // An unknown artwork suffix may still have a known base card.
            entries.get(&key[..base_end]).filter(|(_, j)| j.is_none())
        })?;
        let card = &self.cards[i];
        let printing = j.map(|source| match source {
            ListPrinting::Artwork(index) => card.variants[index].0.as_str(),
            ListPrinting::IdOnly(index) => self.printings_without_art[index].0.as_str(),
        });
        Some((card, printing))
    }
    pub fn search(&self, text: &str, color: &str, kind: &str) -> Vec<&Card> {
        let needle = fold(text.trim());
        let accepts = |card: &Card| {
            (kind == "*" || card.kind == kind)
                && (color == "*" || card.colors.iter().any(|c| c == color))
        };
        if needle.is_empty() {
            return self.cards.iter().filter(|card| accepts(card)).collect();
        }
        let compact: String = needle.chars().filter(|c| c.is_alphanumeric()).collect();
        let finder = Finder::new(needle.as_bytes());
        let use_compact = compact.chars().nth(1).is_some();
        let index = self
            .search_index
            .get_or_init(|| SearchIndex::new(&self.cards));
        let mut hits = Vec::new();
        for (block, masks) in index.blocks.iter().enumerate() {
            // Every real match contains these pairs once punctuation is removed.
            // Hash collisions can add candidates, never remove valid hits.
            let mut mask = u64::MAX;
            for pair in compact.as_bytes().windows(2) {
                mask &= masks[pair_slot(pair)];
                if mask == 0 {
                    break;
                }
            }
            if block + 1 == index.blocks.len() {
                mask &= u64::MAX >> (index.blocks.len() * 64 - self.cards.len());
            }
            while mask != 0 {
                let pos = block * 64 + mask.trailing_zeros() as usize;
                mask &= mask - 1;
                let card = &self.cards[pos];
                if !accepts(card) {
                    continue;
                }
                let idx = &index.text[pos];
                if finder.find(idx.all.as_bytes()).is_some()
                    || (use_compact
                        && idx
                            .starts
                            .iter()
                            .any(|&i| idx.joined[i..].starts_with(&compact)))
                {
                    hits.push(card)
                }
            }
        }
        hits
    }
}

fn pair_slot(pair: &[u8]) -> usize {
    (pair[0] as usize * 37 + pair[1] as usize) % 1024
}
struct SearchIndex {
    text: Vec<SearchText>,
    blocks: Vec<[u64; 1024]>,
}
impl SearchIndex {
    fn new(cards: &[Card]) -> Self {
        let mut blocks = vec![[0; 1024]; cards.len().div_ceil(64)];
        let text = cards
            .iter()
            .enumerate()
            .map(|(i, card)| {
                let index = SearchText::new(card);
                let chars: String = index.all.chars().filter(|c| c.is_alphanumeric()).collect();
                for pair in chars.as_bytes().windows(2) {
                    blocks[i / 64][pair_slot(pair)] |= 1u64 << (i % 64);
                }
                index
            })
            .collect();
        Self { text, blocks }
    }
}

pub(crate) fn fold(s: &str) -> String {
    if s.is_ascii() {
        return s.to_ascii_lowercase();
    }
    let mut out = String::with_capacity(s.len());
    for c in s.chars().flat_map(char::to_lowercase) {
        match c {
            'ä' | 'á' | 'à' | 'â' | 'ã' | 'å' | 'ā' | 'ă' | 'ą' => out.push('a'),
            'æ' => out.push_str("ae"),
            'ç' | 'ć' | 'ĉ' | 'ċ' | 'č' => out.push('c'),
            'ð' | 'ď' | 'đ' => out.push('d'),
            'ê' | 'ë' | 'é' | 'è' | 'ē' | 'ĕ' | 'ė' | 'ę' | 'ě' => out.push('e'),
            'ĝ' | 'ğ' | 'ġ' | 'ģ' => out.push('g'),
            'ĥ' | 'ħ' => out.push('h'),
            'ì' | 'í' | 'î' | 'ï' | 'ĩ' | 'ī' | 'ĭ' | 'į' | 'ı' => out.push('i'),
            'ĵ' => out.push('j'),
            'ķ' => out.push('k'),
            'ĺ' | 'ļ' | 'ľ' | 'ŀ' | 'ł' => out.push('l'),
            'ñ' | 'ń' | 'ņ' | 'ň' => out.push('n'),
            'ö' | 'ô' | 'ò' | 'ó' | 'ō' | 'ø' | 'õ' | 'ŏ' | 'ő' => out.push('o'),
            'œ' => out.push_str("oe"),
            'ŕ' | 'ŗ' | 'ř' => out.push('r'),
            'ś' | 'ŝ' | 'ş' | 'š' => out.push('s'),
            'ß' => out.push_str("ss"),
            'ţ' | 'ť' | 'ŧ' => out.push('t'),
            'þ' => out.push_str("th"),
            'ü' | 'ū' | 'ú' | 'ù' | 'û' | 'ũ' | 'ŭ' | 'ů' | 'ű' | 'ų' => out.push('u'),
            'ŵ' => out.push('w'),
            'ý' | 'ÿ' | 'ŷ' => out.push('y'),
            'ź' | 'ż' | 'ž' => out.push('z'),
            'ξ' => out.push_str("xi"),
            'ν' => out.push_str("nu"),
            '∀' => out.push_str("turn a"),
            'ⅰ'..='ⅻ' => out.push_str(
                [
                    "i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x", "xi", "xii",
                ][c as usize - 'ⅰ' as usize],
            ),
            '’' | '‘' | 'ʼ' => out.push('\''),
            '“' | '”' => out.push('"'),
            '‐' | '‑' | '–' | '—' => out.push('-'),
            '\u{200b}'..='\u{200d}' | '\u{ad}' | '\u{feff}' | '\u{0300}'..='\u{036f}' => (),
            _ => out.push(c),
        }
    }
    out
}

struct SearchText {
    all: String,
    joined: String,
    starts: Vec<usize>,
}
impl SearchText {
    fn new(card: &Card) -> Self {
        let fields = [
            fold(&card.name),
            fold(&card.card_number),
            fold(&card.traits.join(" ")),
        ];
        let all = format!("{}\n{}", fields.join("\n"), fold(card.display()));
        let mut joined = String::new();
        let mut starts = Vec::new();
        for f in fields {
            let mut boundary = true;
            for c in f.chars() {
                if c.is_alphanumeric() {
                    if boundary {
                        starts.push(joined.len())
                    }
                    joined.push(c);
                    boundary = false;
                } else {
                    boundary = c != '\''
                }
            }
            joined.push('\n');
        }
        Self {
            all,
            joined,
            starts,
        }
    }
}

#[derive(Clone, Default, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "camelCase")]
#[serde(default)]
pub struct Deck {
    pub deleted: bool,
    pub name: String,
    pub notes: String,
    pub tags: Vec<String>,
    pub folder: Option<String>,
    pub matches: Vec<Game>,
    pub entries: Vec<Entry>,
    #[serde(flatten)]
    pub other: HashMap<String, serde_json::Value>,
    pub cover_card: Option<String>,
}
#[derive(Clone, Serialize, Deserialize, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
#[serde(default)]
pub struct Game {
    pub id: String,
    pub played_at: i64,
    pub result: String,
    pub opponent: String,
    pub went_first: Option<bool>,
    pub notes: String,
}
#[derive(Clone, Serialize, Deserialize, PartialEq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Entry {
    pub printing_id: Option<String>,
    pub card_number: String,
    pub quantity: i32,
    #[serde(default = "main_section")]
    pub section: String,
}
fn main_section() -> String {
    "MAIN".into()
}
impl Deck {
    pub fn count(&self, section: &str) -> i32 {
        self.entries
            .iter()
            .filter(|e| e.section == section)
            .map(|e| e.quantity)
            .sum()
    }
    pub fn copies(&self, id: &str, section: &str) -> i32 {
        self.entries
            .iter()
            .filter(|e| e.card_number == id && e.section == section)
            .map(|e| e.quantity)
            .sum()
    }
    pub fn adjust(&mut self, card: &Card, section: &str, delta: i32, limit: i32) {
        if !card.playable() && delta > 0 {
            return;
        }
        let id = &card.card_number;
        let old = self.copies(id, section);
        let next = (old + delta).clamp(0, limit.max(old));
        if next == old {
            return;
        }
        if next == 0 {
            self.entries
                .retain(|e| e.card_number != *id || e.section != section);
        } else if let Some(e) = self
            .entries
            .iter_mut()
            .find(|e| e.card_number == *id && e.section == section)
        {
            e.quantity = next;
        } else {
            self.entries.push(Entry {
                card_number: id.clone(),
                quantity: next,
                section: section.into(),
                printing_id: None,
            });
        }
    }
}
impl Card {
    pub fn playable(&self) -> bool {
        matches!(
            self.kind.as_str(),
            "UNIT" | "PILOT" | "COMMAND" | "BASE" | "RESOURCE"
        )
    }
    pub fn section(&self, side: bool) -> &'static str {
        if side {
            "CONSIDERING"
        } else if self.kind == "RESOURCE" {
            "RESOURCE"
        } else {
            "MAIN"
        }
    }
    pub fn display(&self) -> &str {
        self.corrected_text.as_deref().unwrap_or(&self.text)
    }
}

pub fn benchmark(catalog: &Catalog, base: &Path) -> std::io::Result<()> {
    let cases: Vec<_> = include_str!("../fixtures/queries.txt").lines().collect();
    let run = |line: &str| {
        let mut fields = line.split('|');
        catalog.search(
            fields.next().unwrap(),
            fields.next().unwrap(),
            fields.next().unwrap(),
        )
    };
    let ids = cases
        .iter()
        .map(|line| {
            run(line)
                .iter()
                .map(|c| c.card_number.as_str())
                .collect::<Vec<_>>()
                .join(",")
        })
        .collect::<Vec<_>>()
        .join("\n");
    fs::write(base.join("rust-matches.txt"), &ids)?;
    if base.join("kotlin-matches.txt").exists()
        && ids != fs::read_to_string(base.join("kotlin-matches.txt"))?
    {
        return Err(std::io::Error::other("Search results diverged"));
    }
    let batch = |rounds: usize| {
        let mut n = 0;
        for _ in 0..rounds {
            for case in &cases {
                let hits = run(std::hint::black_box(case));
                n += hits.len() + hits.last().map_or(0, |c| c.card_number.len());
            }
        }
        std::hint::black_box(n)
    };
    batch(100);
    let mut samples = vec![];
    for _ in 0..31 {
        let start = Instant::now();
        batch(20);
        samples.push((start.elapsed().as_secs_f64() * 1e6 / (20 * cases.len()) as f64).to_string());
    }
    fs::write(base.join("rust-us.txt"), samples.join("\n"))
}

#[cfg(test)]
mod tests {
    use super::*;
    fn data() -> Catalog {
        serde_json::from_str(include_str!("../assets/sample-catalog.json")).unwrap()
    }
    #[test]
    fn new_catalogs_reject_ambiguous_printings_and_rules() {
        use serde_json::json;
        let mut file: serde_json::Value =
            serde_json::from_str(include_str!("../assets/sample-catalog.json")).unwrap();
        file["printings"] = json!([{"printingId":"SMP-001","cardNumber":"SMP-001"},
                                   {"printingId":"SMP-001_p1","cardNumber":"SMP-001"}]);
        assert!(Catalog::checked(&file, true).is_ok());
        for id in ["", "SMP-002", "smp-001", "SMP-001-P1", "SMP-001_P1"] {
            let mut bad = file.clone();
            bad["printings"]
                .as_array_mut()
                .unwrap()
                .push(json!({"printingId":id,"cardNumber":"SMP-001"}));
            assert!(Catalog::checked(&bad, false).is_err(), "{id}");
        }
        file["rulesets"] = json!([{"id":"a"},{"id":"a"}]);
        assert!(Catalog::checked(&file, true).is_err());
        file["rulesets"] = json!([]);
        file["printings"] = json!([{"printingId":"unused","cardNumber":"missing"}]);
        assert!(Catalog::checked(&file, false).is_ok());
        assert!(Catalog::checked(&file, true).is_err());
    }
    #[test]
    fn new_catalogs_check_card_numbers_and_printings_in_the_same_namespace() {
        use serde_json::json;
        let mut file: serde_json::Value =
            serde_json::from_str(include_str!("../assets/sample-catalog.json")).unwrap();
        file["cards"][0]["cardNumber"] = json!("ABC-123-P1");
        file["printings"] = json!([{"printingId":"ABC-123-P1","cardNumber":"ABC-123-P1"},
                                   {"printingId":"ABC-123-PROMO","cardNumber":"SMP-002"},
                                   {"printingId":"ABC-123_PROMO","cardNumber":"SMP-002"}]);
        for linked in [false, true] {
            assert!(Catalog::checked(&file, linked).is_ok());
            let mut bad = file.clone();
            bad["printings"] = json!([{"printingId":"abc-123_p1","cardNumber":"SMP-002"}]);
            let message = Catalog::checked(&bad, linked).err().unwrap();
            assert!(message.contains("abc-123_p1") && message.contains("ABC-123-P1"));
            bad["printings"] = json!([]);
            bad["cards"][1]["cardNumber"] = json!("abc-123_p1");
            let message = Catalog::checked(&bad, linked).err().unwrap();
            assert!(message.contains("abc-123_p1") && message.contains("ABC-123-P1"));
        }
    }
    #[test]
    fn folding() {
        assert_eq!(fold("Üso ∀ Zaku Ⅱ ν"), "uso turn a zaku ii nu");
        assert_eq!(
            fold("“Ægir” Straße Łódź Œil Þór"),
            "\"aegir\" strasse lodz oeil thor"
        );
    }
    #[test]
    fn search_uses_displayed_effect_and_rebuilds_indexes() {
        let mut cat = data();
        cat.cards.truncate(1);
        cat.cards[0].text = "Superseded effect".into();
        assert_eq!(cat.search("superseded", "*", "*").len(), 1);
        cat.cards[0].corrected_text = Some("Deal “finál” damage".into());
        cat.prepare();
        assert!(cat.search("superseded", "*", "*").is_empty());
        assert_eq!(cat.search("deal \"final\" damage", "*", "*").len(), 1);
    }
    #[test]
    fn cached_filter_options_follow_the_catalog_and_editing_mode() {
        let mut cat = data();
        cat.cards.truncate(2);
        cat.cards[0].kind = "UNIT".into();
        cat.cards[0].cost = Some(1);
        cat.cards[1].kind = "RESOURCE".into();
        cat.cards[1].cost = Some(3);
        assert_eq!(cat.filter_options(false).stats[1], ["1", "2", "3"]);
        assert_eq!(cat.filter_options(true).stats[1], ["1"]);
        assert_eq!(cat.filter_options(true).kinds, ["UNIT"]);
        cat.cards[0].cost = Some(5);
        cat.prepare();
        assert_eq!(cat.filter_options(true).stats[1], ["5"]);
        assert_eq!(cat.filter_options(false).stats[1], ["3", "4", "5"]);
    }
    #[test]
    fn list_indexes_keep_playable_ambiguity_and_first_printing_until_reprepared() {
        let mut cat = data();
        cat.cards.truncate(3);
        for (i, card) in cat.cards.iter_mut().enumerate() {
            card.kind = if i == 1 { "UNIT_TOKEN" } else { "UNIT" }.into();
            card.name = "Sidé 7".into();
            card.variants = vec![("Foil".into(), String::new())];
        }
        cat.printings.clear();
        cat.prepare();
        assert!(cat.list_names.get().is_none() && cat.list_entries.get().is_none());
        let matches: Vec<_> = cat.cards_named("SIDE 7").collect();
        assert_eq!(matches.len(), 2);
        assert!(std::ptr::eq(matches[0], &cat.cards[0]));
        assert!(std::ptr::eq(matches[1], &cat.cards[2]));
        assert!(cat.list_entries.get().is_none());
        let (first, printing) = cat.list_entry("FOIL").unwrap();
        assert!(std::ptr::eq(first, &cat.cards[0]));
        assert_eq!(printing, Some("Foil"));
        cat.cards[0].name = "Renamed".into();
        cat.cards[0].variants.clear();
        cat.prepare();
        assert_eq!(cat.cards_named("side 7").count(), 1);
        assert_eq!(cat.cards_named("renamed").count(), 1);
        assert!(std::ptr::eq(
            cat.list_entry("foil").unwrap().0,
            &cat.cards[1]
        ));
    }
    #[test]
    fn repeated_prepare_retains_printing_ids_and_artwork() {
        let mut cat = data();
        cat.printings = vec![Printing {
            card_number: cat.cards[0].card_number.clone(),
            printing_id: "alternate".into(),
            label: "Alt".into(),
            artwork_url: Some("test-art".into()),
        }];
        cat.prepare();
        let key = cat.cards[0].art.clone().unwrap();
        cat.prepare();
        assert_eq!(cat.cards[0].art.as_ref(), Some(&key));
        assert_eq!(cat.cards[0].variants, [("alternate".to_string(), key)]);
        assert_eq!(cat.printing_labels["alternate"], "Alt");
    }
    #[test]
    fn search() {
        let data = data();
        assert_eq!(
            data.search("smp001", "BLUE", "UNIT")[0].name,
            "Lancer Frame"
        );
        assert!(data.search("smp001", "RED", "*").is_empty());
        assert!(!data.search("draw 1", "*", "UNIT").is_empty());
    }
    #[test]
    fn prefilter_matches_linear_scan() {
        let mut data = data();
        let first = serde_json::from_str::<Catalog>(crate::catalog::SAMPLE)
            .unwrap()
            .cards
            .remove(0);
        for i in 0..130 {
            let mut card = serde_json::from_str::<Catalog>(crate::catalog::SAMPLE)
                .unwrap()
                .cards
                .remove(0);
            card.name = format!("Üso-ν Mark Ⅱ / ユニコーン {i}");
            card.card_number = format!("TEST-{i:03}");
            data.cards.push(card);
        }
        data.cards.push(first);
        for query in [
            "",
            "ν",
            "Usonu",
            "nu mark ii",
            "ユニ",
            "test129",
            "esT-065",
            "Lancer",
            "-",
            "draw 1",
            "⭐",
        ] {
            let needle = fold(query);
            let compact: String = needle.chars().filter(|c| c.is_alphanumeric()).collect();
            let expected: Vec<_> = data
                .cards
                .iter()
                .filter(|c| {
                    let t = SearchText::new(c);
                    t.all.contains(&needle)
                        || (compact.chars().count() > 1
                            && t.starts
                                .iter()
                                .any(|&i| t.joined[i..].starts_with(&compact)))
                })
                .map(|c| &c.card_number)
                .collect();
            let actual: Vec<_> = data
                .search(query, "*", "*")
                .into_iter()
                .map(|c| &c.card_number)
                .collect();
            assert_eq!(actual, expected, "{query}");
        }
    }
    #[test]
    fn copies() {
        let data = data();
        let mut d = Deck::default();
        let c = &data.cards[0];
        d.adjust(c, "MAIN", 8, 4);
        d.adjust(c, "CONSIDERING", 3, 99);
        assert_eq!(d.copies("SMP-001", "MAIN"), 4);
        d.adjust(c, "MAIN", -6, 4);
        assert_eq!(d.count("MAIN"), 0);
        assert_eq!(d.count("CONSIDERING"), 3);
    }
}

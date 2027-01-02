//! Desktop library, folder rail and editor presentation.
use super::*;
use model::fold;

// A library refresh supplies an ordered snapshot. Keep only derived data
// for that snapshot, never image handles or copies of the decks.
#[derive(Default)]
pub(super) struct LibraryIndex {
    generation: Option<(u64, u64)>,
    rows: Vec<LibraryRow>,
    search: Vec<Vec<Rc<str>>>,
}

struct LibraryRow {
    legal: bool,
    colors: Vec<String>,
    win_rate: i32,
    record: String,
}

impl LibraryIndex {
    fn prepare(&mut self, library: &Library, catalog: &Catalog, loaded_catalog: u64, query: &str) {
        let generation = (library.generation, loaded_catalog);
        if self.generation != Some(generation) || self.rows.len() != library.decks.len() {
            self.rows = library
                .decks
                .iter()
                .map(|r| {
                    let status = Analysis::validation(catalog, &r.deck);
                    let (win_rate, record) = match_record(&r.deck);
                    LibraryRow {
                        legal: !r.conflict && status.legal(),
                        colors: status.colors.into_keys().collect(),
                        win_rate,
                        record,
                    }
                })
                .collect();
            self.search.clear();
            self.generation = Some(generation);
        }
        if !query.is_empty() && self.search.is_empty() {
            // Fold repeated card names and numbers once, on the first search.
            // Search fields separately to avoid matches spanning two tags.
            let mut fields = HashMap::<&str, Rc<str>>::new();
            self.search = library
                .decks
                .iter()
                .map(|r| {
                    let d = &r.deck;
                    let cards = d.entries.iter().flat_map(|entry| {
                        std::iter::once(entry.card_number.as_str())
                            .chain(catalog.card(&entry.card_number).map(|c| c.name.as_str()))
                    });
                    std::iter::once(d.name.as_str())
                        .chain(d.tags.iter().map(String::as_str))
                        .chain(cards)
                        .map(|s| fields.entry(s).or_insert_with(|| Rc::from(fold(s))).clone())
                        .collect()
                })
                .collect();
        }
    }

    fn matches(&self, i: usize, query: &str) -> bool {
        query.is_empty() || self.search[i].iter().any(|field| field.contains(query))
    }
}

#[test]
fn library_search_follows_edits_conflicts_and_catalog_replacements() {
    let mut catalog: Catalog = serde_json::from_str(catalog::SAMPLE).unwrap();
    let card = &mut catalog.cards[0];
    card.kind = "UNIT".into();
    card.name = "Üso".into();
    card.colors = vec!["BLUE".into()];
    catalog.rules.main_deck_size = 1;
    catalog.prepare();
    let mut library = Library::default();
    let mut deck = Deck {
        name: "Launch".into(),
        tags: vec!["one".into(), "two".into()],
        ..Default::default()
    };
    deck.adjust(&catalog.cards[0], "MAIN", 1, 4);
    deck.entries.push(model::Entry {
        card_number: "UNKNOWN-1".into(),
        section: "CONSIDERING".into(),
        quantity: 1,
        printing_id: None,
    });
    library.decks.push(Record {
        deck,
        ..Default::default()
    });
    let mut index = LibraryIndex::default();
    index.prepare(&library, &catalog, 0, "");
    assert!(index.search.is_empty() && index.matches(0, ""));
    assert!(index.rows[0].legal);
    assert_eq!(index.rows[0].colors, ["BLUE"]);
    assert_eq!(index.rows[0].win_rate, -1);
    assert!(index.rows[0].record.is_empty());
    index.prepare(&library, &catalog, 0, "uso");
    for query in ["uso", "launch", "one", "two", "unknown-1"] {
        assert!(index.matches(0, query));
    }
    assert!(!index.matches(0, "one two"));
    library.generation += 1;
    library.decks[0].deck.name = "New name".into();
    library.decks[0].deck.matches = ["WIN", "LOSS", "DRAW"]
        .map(|result| Game {
            result: result.into(),
            ..Default::default()
        })
        .into();
    library.decks[0].conflict = true;
    index.prepare(&library, &catalog, 0, "new");
    assert!(!index.rows[0].legal && !index.matches(0, "launch"));
    assert!(index.matches(0, "new"));
    assert_eq!(index.rows[0].win_rate, 33);
    assert_eq!(index.rows[0].record, "1–1  ·  33%");
    catalog.cards[0].name = "Replacement".into();
    catalog.cards[0].colors = vec!["GREEN".into()];
    catalog.prepare();
    index.prepare(&library, &catalog, 1, "uso");
    assert!(!index.matches(0, "uso") && index.matches(0, "replacement"));
    assert_eq!(index.rows[0].colors, ["GREEN"]);
}

fn match_record(d: &Deck) -> (i32, String) {
    if d.matches.is_empty() {
        return (-1, String::new());
    }
    let (mut wins, mut losses) = (0, 0);
    for game in &d.matches {
        match game.result.as_str() {
            "WIN" => wins += 1,
            "LOSS" => losses += 1,
            _ => (),
        }
    }
    let rate = (100.0 * wins as f64 / d.matches.len() as f64).round() as i32;
    (rate, format!("{wins}–{losses}  ·  {rate}%"))
}
fn age(ms: i64) -> String {
    match (now() - ms) / 60_000 {
        ..=0 => "Now".into(),
        m @ 1..60 => format!("{m}m"),
        m @ 60..1440 => format!("{}h", m / 60),
        m => format!("{}d", m / 1440),
    }
}

fn curve(values: &std::collections::BTreeMap<i32, i32>, cost: bool) -> (Vec<ui::Bar>, String) {
    let Some((&lo, _)) = values.first_key_value() else {
        return Default::default();
    };
    let hi = *values.last_key_value().unwrap().0;
    let sum: i64 = values.values().map(|&n| n as i64).sum();
    let average = values
        .iter()
        .map(|(&v, &n)| v as f64 * n as f64)
        .sum::<f64>()
        / sum.max(1) as f64;
    let bucket = |x: i32| if cost { x.min(5) } else { x };
    let start = bucket(lo);
    let end = bucket(hi).min(start.saturating_add(99));
    let mut bars: Vec<_> = (start..=end)
        .map(|v| {
            let grouped = cost && v == 5;
            let count = if grouped {
                values.range(5..).map(|(_, n)| *n).sum()
            } else {
                *values.get(&v).unwrap_or(&0)
            };
            ui::Bar {
                label: if grouped {
                    "5+".into()
                } else {
                    v.to_string().into()
                },
                count,
                ..Default::default()
            }
        })
        .collect();
    let peak = bars.iter().map(|b| b.count).max().unwrap_or(0).max(1) as f32;
    for b in &mut bars {
        b.fraction = b.count as f32 / peak;
    }
    (bars, format!("{:.1}", (average * 10.).round() / 10.))
}

fn shares(data: Vec<(String, i32, Color)>) -> Vec<ui::Bar> {
    let total = data.iter().map(|(_, count, _)| *count).sum::<i32>().max(1) as f32;
    let mut offset = 0.;
    data.into_iter()
        .map(|(label, count, tint)| {
            let b = ui::Bar {
                label: label.into(),
                count,
                tint,
                offset,
                fraction: count as f32 / total,
            };
            offset += b.fraction;
            b
        })
        .collect()
}

pub(super) trait PresentAnalysis {
    fn present(&self, a: &App);
}
impl PresentAnalysis for Analysis {
    fn present(&self, a: &App) {
        let (costs, avg) = curve(&self.costs, true);
        a.set_cost_bars(items(costs));
        a.set_average_cost(avg.into());
        let (levels, avg) = curve(&self.levels, false);
        a.set_level_bars(items(levels));
        a.set_average_level(avg.into());
        a.set_analysis_counts(items(vec![
            self.burst,
            self.blocker,
            self.links.len() as i32,
        ]));
        a.set_analysis_links(items(
            self.unlinked
                .iter()
                .chain(&self.links)
                .map(|link| ui::PilotLink {
                    unit: link.unit.as_str().into(),
                    condition: link.condition.as_str().into(),
                    pilots: link.pilots.as_str().into(),
                })
                .collect(),
        ));
        a.set_analysis_issues(
            self.errors
                .iter()
                .chain(&self.warnings)
                .cloned()
                .collect::<Vec<_>>()
                .join("\n")
                .into(),
        );
        let mut types = vec![];
        let shades = if a.global::<Palette>().get_light() {
            [0xff253461, 0xff42517b, 0xff5e6d93, 0xff7887a9]
        } else {
            [0xffc5cdeb, 0xffa4aed2, 0xff8794bb, 0xff6f7ca7]
        };
        for (key, name) in [
            ("UNIT", "Unit"),
            ("PILOT", "Pilot"),
            ("COMMAND", "Command"),
            ("BASE", "Base"),
        ] {
            if let Some(&n) = self.types.get(key) {
                types.push((
                    format!("{n} {name}{}", if n == 1 { "" } else { "s" }),
                    n,
                    Color::from_argb_encoded(shades[types.len()]),
                ));
            }
        }
        a.set_type_shares(items(shares(types)));
        let colors = COLORS[1..]
            .iter()
            .filter_map(|&key| {
                let n = *self.colors.get(key)?;
                Some((
                    format!("{}{} {n}", &key[..1], key[1..].to_lowercase()),
                    n,
                    tint(key),
                ))
            })
            .collect();
        a.set_color_shares(items(shares(colors)));
    }
}

#[test]
fn chart_groups_expensive_cards_but_averages_original_costs() {
    let counts = [(2, 2), (4, 1), (5, 1), (7, 2)].into_iter().collect();
    let (bars, average) = curve(&counts, true);
    assert_eq!(average, "4.5");
    assert_eq!(
        bars.iter().map(|b| b.count).collect::<Vec<_>>(),
        [2, 0, 1, 3]
    );
    assert_eq!(bars[3].label, "5+");
    assert_eq!(bars[3].fraction, 1.);
    assert_eq!(curve(&counts, false).0.len(), 6);
}

impl State {
    pub(super) fn match_report(&self, a: &App) {
        let games = &self.deck().matches;
        let mut recent = vec![slint::SharedString::default(); 10usize.saturating_sub(games.len())];
        recent.extend(games.iter().skip(games.len().saturating_sub(10)).map(|g| {
            match g.result.as_str() {
                "WIN" => "W".into(),
                "LOSS" => "L".into(),
                _ => "D".into(),
            }
        }));
        a.set_recent_results(items(recent));
        let mut order = Vec::new();
        let mut opponents: std::collections::BTreeMap<String, Vec<&Game>> = Default::default();
        for game in games {
            if !game.opponent.is_empty() {
                opponents
                    .entry(game.opponent.to_lowercase())
                    .or_default()
                    .push(game);
            }
        }
        let report = |name: &str, list: Vec<&Game>| {
            let n = list.len() as i32;
            let w = list.iter().filter(|g| g.result == "WIN").count() as i32;
            let l = list.iter().filter(|g| g.result == "LOSS").count() as i32;
            ui::Bar {
                label: name.into(),
                count: n,
                offset: w as f32 / n.max(1) as f32,
                fraction: l as f32 / n.max(1) as f32,
                ..Default::default()
            }
        };
        if games.iter().any(|g| g.went_first.is_some()) {
            for (title, first) in [
                ("Went 1st", Some(true)),
                ("Went 2nd", Some(false)),
                ("Order not logged", None),
            ] {
                let group: Vec<_> = games.iter().filter(|g| g.went_first == first).collect();
                if !group.is_empty() {
                    order.push(report(title, group))
                }
            }
        }
        a.set_by_order(items(order));
        a.set_by_opponent(items(
            opponents
                .into_values()
                .map(|list| {
                    let name = list[0].opponent.clone();
                    report(&name, list)
                })
                .collect(),
        ));
        a.set_section_caption(score(games.iter()).into());
        a.set_section_items(items(
            games
                .iter()
                .enumerate()
                .rev()
                .map(|(i, g)| {
                    let name = if g.opponent.is_empty() {
                        format!("Game {}", i + 1)
                    } else {
                        g.opponent.clone()
                    };
                    let order = match g.went_first {
                        Some(true) => "  ·  Went 1st",
                        Some(false) => "  ·  Went 2nd",
                        _ => "",
                    };
                    let date = chrono::DateTime::from_timestamp_millis(g.played_at)
                        .unwrap_or_default()
                        .with_timezone(&chrono::Local);
                    let result = match g.result.as_str() {
                        "WIN" => "Win",
                        "LOSS" => "Loss",
                        _ => "Draw",
                    };
                    row(
                        format!("{result}    {name}{order}    ·    {}", date.format("%b %d")),
                        &g.notes,
                    )
                })
                .collect(),
        ));
    }

    // Keep the empty library and welcome tour on the same sample of colors.
    pub(super) fn sample_cards(&self) -> Vec<&Card> {
        let mut choices: Vec<_> = self
            .catalog
            .cards
            .iter()
            .filter(|c| c.playable() && !c.kind.contains("RESOURCE"))
            .collect();
        choices.sort_by_key(|c| &c.card_number);
        let mut seen = BTreeSet::new();
        let mut picks: Vec<_> = choices
            .iter()
            .copied()
            .filter(|c| seen.insert(c.colors.first()))
            .take(3)
            .collect();
        for c in choices {
            if picks.len() == 3 {
                break;
            }
            if !picks.iter().any(|p| p.card_number == c.card_number) {
                picks.push(c)
            }
        }
        picks
    }

    pub(super) fn library(&self, a: &App, q: &str) {
        let folders = self.folder_list();
        let mut rail = vec![
            "All decks".to_owned(),
            "Legal decks".into(),
            "Drafts".into(),
        ];
        rail.extend(folders);
        rail.push("No folder".into());
        let mut counts = vec![0; rail.len()];
        let selected = if self.prefs.folder.is_empty() {
            self.prefs.filter.clamp(0, 2) as usize
        } else if self.prefs.filter == 3 {
            rail.len() - 1
        } else {
            rail[3..rail.len() - 1]
                .iter()
                .position(|name| *name == self.prefs.folder)
                .map_or(0, |i| i + 3)
        };
        let mut index = self.library_index.borrow_mut();
        index.prepare(&self.lib, &self.catalog, self.loaded_catalog, q);
        let mut list = vec![];
        for (i, r) in self.lib.decks.iter().enumerate() {
            let d = &r.deck;
            if !index.matches(i, q) {
                continue;
            }
            let summary = &index.rows[i];
            let status = if summary.legal { 1 } else { 2 };
            let folder = d
                .folder
                .as_ref()
                .and_then(|f| rail[3..rail.len() - 1].binary_search(f).ok())
                .map_or(rail.len() - 1, |i| i + 3);
            counts[0] += 1;
            counts[status] += 1;
            counts[folder] += 1;
            if selected == 0 || selected == status || selected == folder {
                list.push((r, summary))
            }
        }
        match self.prefs.sort {
            1 => list.sort_by_cached_key(|(r, _)| r.deck.name.to_lowercase()),
            2 => list.sort_by_key(|(_, summary)| std::cmp::Reverse(summary.win_rate)),
            _ => list.sort_by_key(|(r, _)| std::cmp::Reverse(r.updated)),
        }
        a.set_library_sort(self.prefs.sort.clamp(0, 2));
        a.set_library_selection(selected as i32);
        a.set_library_groups(items(
            rail.into_iter()
                .zip(counts)
                .map(|(title, count)| row(title, &count.to_string()))
                .collect(),
        ));
        a.set_empty_library(self.lib.decks.is_empty());
        a.set_catalog_count(self.catalog.cards.len() as i32);
        a.set_matches(list.len() as i32);
        a.set_page(0);
        a.set_pages(1);
        if self.lib.decks.is_empty() {
            a.set_library_cards(items(
                self.sample_cards()
                    .into_iter()
                    .map(|c| self.tile(c))
                    .filter(|c| c.filled)
                    .collect(),
            ));
        } else {
            let mut images = Batch::default();
            a.set_library_cards(items(
                list.into_iter()
                    .enumerate()
                    .map(|(i, (r, summary))| {
                        let d = &r.deck;
                        let colors = &summary.colors;
                        let cover = self.cover(d);
                        let art = images.image(
                            self,
                            cover.and_then(|c| self.art_key(c, d)),
                            Slot::Cover(i),
                        );
                        let mut tile = self.deck_tile(
                            r,
                            summary.legal,
                            colors.first().map_or("", String::as_str),
                            art,
                        );
                        tile.tag = age(r.updated).into();
                        tile.caption = d
                            .name
                            .split_whitespace()
                            .filter_map(|s| s.chars().next())
                            .take(2)
                            .collect::<String>()
                            .to_uppercase()
                            .into();
                        tile.info = summary.record.as_str().into();
                        tile.marks = items(
                            colors
                                .iter()
                                .map(|s| ui::ColorDot {
                                    letter: s[..1].into(),
                                    tint: tint(s),
                                })
                                .collect(),
                        );
                        tile
                    })
                    .collect(),
            ));
            self.page_art(a, images);
        }
    }
    pub(super) fn library_action(&mut self, a: &App, cmd: &str, i: usize) -> Result<()> {
        a.set_library_menu(false);
        match cmd {
            "library-select" => {
                let groups = a.get_library_groups();
                let Some(item) = groups.row_data(i) else {
                    return Ok(());
                };
                self.prefs.filter = if i < 3 {
                    i as i32
                } else if i + 1 == groups.row_count() {
                    3
                } else {
                    0
                };
                self.prefs.folder = if i < 3 {
                    String::new()
                } else {
                    item.label.to_string()
                };
            }
            "library-sort" => self.prefs.sort = i.min(2) as i32,
            "library-view" => self.prefs.grid = i == 1,
            "new" => {
                a.set_draft_name("".into());
                a.set_body(Default::default());
                a.set_new_folder(
                    if self.prefs.filter == 3 {
                        String::new()
                    } else {
                        self.prefs.folder.clone()
                    }
                    .into(),
                );
                a.set_dialog(1);
                return Ok(());
            }
            "new-folder" => {
                self.start_folder(a, false);
                return Ok(());
            }
            "deck-actions" | "library-move" => {
                let Some(item) = a.get_library_cards().row_data(i) else {
                    return Ok(());
                };
                let Some(pos) = self.lib.decks.iter().position(|r| r.id == item.id.as_str()) else {
                    return Ok(());
                };
                self.current = pos;
                if cmd == "library-move" {
                    let group = a.get_drop_folder();
                    if group < 3 {
                        return Ok(());
                    }
                    let groups = a.get_library_groups();
                    if group as usize == groups.row_count() {
                        self.start_folder(a, true);
                    } else if let Some(dest) = groups.row_data(group as usize) {
                        let to = if group as usize + 1 < groups.row_count() {
                            dest.label.as_str()
                        } else {
                            ""
                        };
                        self.move_folder(a, to)?;
                    }
                    return Ok(());
                }
                return self.act(a, "tools", 0);
            }
            _ => return Ok(()),
        }
        a.set_library_scroll(0.);
        self.remember();
        self.render(a, 0);
        Ok(())
    }
}

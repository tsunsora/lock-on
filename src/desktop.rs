//! Desktop library, folder rail and editor presentation.
use super::*;

fn win_rate(d: &Deck) -> i32 {
    if d.matches.is_empty() {
        return -1;
    }
    (100.0 * d.matches.iter().filter(|g| g.result == "WIN").count() as f64 / d.matches.len() as f64)
        .round() as i32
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

impl Analysis {
    pub(super) fn present(&self, a: &App) {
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
        a.set_analysis_links(self.links.join("\n").into());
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
        let mut list = vec![];
        for r in &self.lib.decks {
            let d = &r.deck;
            if !q.is_empty()
                && !d.name.to_lowercase().contains(q)
                && !d.tags.iter().any(|t| t.to_lowercase().contains(q))
                && !d.entries.iter().any(|e| {
                    e.card_number.to_lowercase().contains(q)
                        || self
                            .catalog
                            .card(&e.card_number)
                            .is_some_and(|c| c.name.to_lowercase().contains(q))
                })
            {
                continue;
            }
            let status = if !r.conflict && Analysis::new(&self.catalog, d).legal() {
                1
            } else {
                2
            };
            let folder = d
                .folder
                .as_ref()
                .and_then(|f| rail[3..rail.len() - 1].iter().position(|v| v == f))
                .map_or(rail.len() - 1, |i| i + 3);
            counts[0] += 1;
            counts[status] += 1;
            counts[folder] += 1;
            if selected == 0 || selected == status || selected == folder {
                list.push((r, status == 1))
            }
        }
        match self.prefs.sort {
            1 => list.sort_by_cached_key(|(r, _)| r.deck.name.to_lowercase()),
            2 => list.sort_by_cached_key(|(r, _)| std::cmp::Reverse(win_rate(&r.deck))),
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
            a.set_cards(items(
                picks
                    .into_iter()
                    .map(|c| self.tile(c))
                    .filter(|c| c.filled)
                    .collect(),
            ));
        } else {
            let mut images = Batch::default();
            a.set_cards(items(
                list.into_iter()
                    .enumerate()
                    .map(|(i, (r, legal))| {
                        let d = &r.deck;
                        let colors = rules::colors(d, &self.catalog);
                        let cover = self.cover(d);
                        let art = images.image(
                            self,
                            cover.and_then(|c| self.art_key(c, d)),
                            Slot::Cover(i),
                        );
                        let mut tile = self.deck_tile(
                            r,
                            legal,
                            colors.iter().next().copied().unwrap_or(""),
                            art,
                        );
                        tile.tag = age(r.updated).into();
                        tile.colors = colors
                            .iter()
                            .map(|s| s.chars().next().unwrap_or('?'))
                            .collect::<String>()
                            .into();
                        tile.caption = d
                            .name
                            .split_whitespace()
                            .filter_map(|s| s.chars().next())
                            .take(2)
                            .collect::<String>()
                            .to_uppercase()
                            .into();
                        tile.info = if d.matches.is_empty() {
                            String::new()
                        } else {
                            let wins = d.matches.iter().filter(|g| g.result == "WIN").count();
                            let losses = d.matches.iter().filter(|g| g.result == "LOSS").count();
                            format!("{wins}–{losses}  ·  {}%", win_rate(d))
                        }
                        .into();
                        tile.marks = items(
                            colors
                                .iter()
                                .map(|s| ui::ColorDot {
                                    letter: s[..1].into(),
                                    tint: tint(s),
                                })
                                .collect(),
                        );
                        if !self.prefs.grid && self.catalog.art {
                            let mut seen = BTreeSet::new();
                            if let Some(c) = cover {
                                seen.insert(&c.card_number);
                            }
                            let mut fan = d
                                .entries
                                .iter()
                                .filter(|e| e.section == "MAIN")
                                .filter_map(|e| self.catalog.card(&e.card_number))
                                .filter(|c| seen.insert(&c.card_number))
                                .map(|c| self.art_key(c, d));
                            tile.left = images.image(self, fan.next().flatten(), Slot::Left(i));
                            tile.right = images.image(self, fan.next().flatten(), Slot::Right(i));
                        }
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
                let Some(item) = a.get_cards().row_data(i) else {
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

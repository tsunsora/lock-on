//! Build the library, catalog and editor models for the current view.
use super::*;

impl State {
    pub(super) fn art(&self, key: Option<&String>, full: bool) -> Image {
        if !self.display.art {
            return Image::default();
        }
        key.map(|k| self.images.borrow_mut().get(&self.art_dir, k, full))
            .unwrap_or_default()
    }
    pub(super) fn art_key<'a>(&self, c: &'a Card, d: &Deck) -> Option<&'a String> {
        c.variants
            .get(self.preferred(c, d))
            .map(|v| &v.1)
            .or(c.art.as_ref())
    }
    fn preferred(&self, c: &Card, d: &Deck) -> usize {
        self.preferred_in(c, d, self.side)
    }
    pub(super) fn preferred_in(&self, c: &Card, d: &Deck, side: bool) -> usize {
        let zone = editor_zone(c, d, side);
        let entry = d
            .entries
            .iter()
            .find(|e| e.card_number == c.card_number && e.section == zone);
        let id = if let Some(entry) = entry {
            entry.printing_id.as_ref()
        } else if !self.pending_prints.is_empty() && std::ptr::eq(d, self.deck()) {
            self.pending_prints
                .get(&(self.record().id.clone(), c.card_number.clone(), side))
        } else {
            None
        };
        c.variants
            .iter()
            .position(|(v, _)| Some(v) == id)
            .unwrap_or(0)
    }
    pub(super) fn tile(&self, c: &Card) -> Tile {
        self.tile_with_art(c, None, self.art(self.art_key(c, self.deck()), false))
    }
    pub(super) fn tile_with_art(&self, c: &Card, variant: Option<usize>, art: Image) -> Tile {
        self.editor_tile(c, variant, art, &rules::colors(self.deck(), &self.catalog))
    }
    pub(super) fn editor_tile(
        &self,
        c: &Card,
        variant: Option<usize>,
        art: Image,
        colors: &BTreeSet<&str>,
    ) -> Tile {
        self.editor_tile_in(c, variant, art, colors, self.side)
    }
    pub(super) fn editor_tile_in(
        &self,
        c: &Card,
        variant: Option<usize>,
        art: Image,
        colors: &BTreeSet<&str>,
        side: bool,
    ) -> Tile {
        let count = self.deck().copies(&c.card_number, c.section(side));
        let limit = self.catalog.rules.limit(c, side);
        let tag = if count >= limit {
            "Max"
        } else if !side && rules::outside(colors, &self.catalog, c) {
            "Off-color"
        } else {
            ""
        };
        let other = self.deck().copies(&c.card_number, c.section(!side));
        Tile {
            other_section: if other > 0 {
                format!("{} {other}", if side { "Main" } else { "Side" }).into()
            } else {
                Default::default()
            },
            count,
            limit,
            // The detail view uses its own structured rules and stats. Grid tiles
            // do not need a formatted copy of every stat or printing.
            info: variant
                .map(|index| {
                    c.variants
                        .get(index)
                        .map(|printing| printing.0.as_str())
                        .unwrap_or(&c.card_number)
                        .into()
                })
                .unwrap_or_default(),
            row: 0,
            tag: tag.into(),
            in_side: side,
            ..c.browser_tile(art)
        }
    }
    pub(super) fn cover<'a>(&'a self, d: &'a Deck) -> Option<&'a Card> {
        d.cover_card
            .as_ref()
            .and_then(|v| self.catalog.card(v))
            .or_else(|| {
                d.entries
                    .iter()
                    .filter(|e| e.section == "MAIN")
                    .filter_map(|e| self.catalog.card(&e.card_number))
                    .max_by_key(|c| (c.kind == "UNIT", c.level))
            })
    }
    pub(super) fn deck_tile(&self, r: &Record, legal: bool, first_color: &str, art: Image) -> Tile {
        let d = &r.deck;
        Tile {
            id: r.id.as_str().into(),
            title: d.name.as_str().into(),
            filled: art.size().width > 0,
            art,
            tint: tint(first_color),
            count: d.count("MAIN"),
            limit: self.catalog.rules.main_deck_size,
            subtitle: if r.conflict {
                "Review"
            } else if legal {
                "Legal"
            } else {
                "Draft"
            }
            .into(),

            ..Default::default()
        }
    }
    pub(super) fn render(&self, a: &App, page: i32) {
        self.render_at(a, page, 0.);
    }
    pub(super) fn refresh_view(&self, a: &App) {
        self.render_at(a, a.get_page(), -a.get_scroll_y());
    }
    // A filter or query only changes the catalog pane. Keep the deck model,
    // analysis, scroll position and any in-flight deck images intact.
    pub(super) fn render_results(&self, a: &App, distance: f32) {
        let screen = a.get_screen();
        let query = a.get_query();
        let q = query.trim();
        a.set_only(self.only);
        let in_order = q.is_empty() && self.browsing_order == 0;
        let deck_colors = rules::colors(self.deck(), &self.catalog);
        self.card_controls(a, &deck_colors);
        let colors = a.get_color_index();
        let types = a.get_type_index();
        let [set, rarity, level, cost, ap, hp, traits] = &self.filters;
        let needles: Vec<_> = traits
            .split(',')
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(str::to_lowercase)
            .collect();
        // Deck colors has its own indicator. Only explicit criteria light up Filters.
        a.set_filtered(
            colors != 0
                || types != 0
                || [set, rarity, level, cost, ap, hp]
                    .iter()
                    .any(|v| !v.is_empty())
                || !needles.is_empty(),
        );
        // The default Cards view already has an ordered index. Do not
        // filter every card and hash every card number just to recover it.
        if screen == 1 && in_order && !a.get_filtered() {
            a.set_matches(self.catalog.by_release.len() as i32);
            self.grid
                .borrow_mut()
                .results
                .clone_from(&self.catalog.by_release);
            self.scroll_to(a, distance);
            return;
        }
        let mut list: Vec<_> = if in_order {
            self.catalog
                .by_release
                .iter()
                .map(|&i| &self.catalog.cards[i])
                .collect()
        } else {
            self.catalog.search(q, "*", "*")
        };
        list.retain(|c| {
            (screen != 2
                || c.playable()
                    && c.kind != "RESOURCE"
                    && (!self.only
                        || deck_colors.is_empty()
                        || c.colors
                            .iter()
                            .all(|color| deck_colors.contains(color.as_str()))))
                && matches_mask(types, &TYPES, &c.kind)
                && (colors == 0 || c.colors.iter().any(|v| matches_mask(colors, &COLORS, v)))
                && matches_value(set, &c.set_code)
                && matches_value(rarity, &c.rarity)
                && matches_number(level, c.level)
                && matches_number(cost, c.cost)
                && matches_number(ap, c.ap)
                && matches_number(hp, c.hp)
                && (needles.is_empty()
                    || c.traits.iter().any(|v| {
                        let name = v.to_lowercase();
                        needles.iter().any(|t| name.contains(t))
                    }))
        });
        match self.browsing_order {
            0 if in_order => (),
            1 => {
                list.sort_by_key(|c| (c.level.unwrap_or(99), c.cost.unwrap_or(99), &c.card_number))
            }
            2 => {
                list.sort_by_key(|c| (c.cost.unwrap_or(99), c.level.unwrap_or(99), &c.card_number))
            }
            3 => list.sort_by_cached_key(|c| c.name.to_lowercase()),
            4 | 5 => list.sort_by_key(|c| {
                (
                    std::cmp::Reverse(if self.browsing_order == 4 { c.ap } else { c.hp }),
                    c.cost.unwrap_or(99),
                    &c.card_number,
                )
            }),
            _ => list.sort_by_cached_key(|c| {
                (
                    release_rank(&c.card_number, self.browsing_order == 6),
                    &c.card_number,
                )
            }),
        }
        a.set_matches(list.len() as i32);
        // Keep the selected printing while it is still in the result set.
        if screen == 1
            && a.get_show_detail()
            && let Some(first) = list.first()
        {
            let selected = a.get_detail().id;
            if !list
                .iter()
                .any(|card| card.card_number == selected.as_str())
            {
                self.show_browser_card(a, first, 0);
            }
        }
        self.grid.borrow_mut().results = list
            .iter()
            .map(|c| self.catalog.card_index(&c.card_number).unwrap())
            .collect();
        self.scroll_to(a, distance);
    }

    pub(super) fn render_at(&self, a: &App, _page: i32, distance: f32) {
        let screen = a.get_screen();
        let light = self.display.theme == "LIGHT"
            || self.display.theme == "SYSTEM" && self.display.system_light;
        self.drain_warmup(a, true);
        self.display.colors.apply(a, light, self.display.black);
        self.refresh_tabs(a);
        if screen != 2 {
            self.page_art(a, Batch::default());
        }
        if screen >= 3 {
            self.grid.borrow_mut().reset(a);
            if screen == 3
                && let Err(e) = self.settings(a)
            {
                a.invoke_show_toast(e.into(), ToastKind::Error);
            }
            if screen == 4 {
                self.deck_choices(a);
            }
            return;
        }
        a.set_side(self.side);
        a.set_grid(self.prefs.grid);
        a.set_deck_grid(self.prefs.deck_grid);
        a.set_cap(self.catalog.rules.main_deck_size.max(1));
        a.set_folder(self.prefs.folder.as_str().into());
        if screen == 0 {
            self.grid.borrow_mut().reset(a);

            self.library(a, &model::fold(a.get_query().trim()));
        } else {
            self.render_results(a, distance);
        }
        if screen == 2 {
            let d = self.deck();
            a.set_current(d.name.as_str().into());
            a.set_editing_id(self.record().id.as_str().into());
            self.deck_summary(a);
            a.set_deck_marks(items(
                rules::colors(d, &self.catalog)
                    .iter()
                    .map(|v| ui::ColorDot {
                        letter: v[..1].into(),
                        tint: tint(v),
                    })
                    .collect(),
            ));
            let mut images = Batch::default();
            a.set_deck_cover(images.image(
                self,
                self.cover(d).and_then(|c| self.art_key(c, d)),
                Slot::Banner,
            ));
            let rows = self.editor_rows(d);
            let mut groups: Vec<ui::DeckGroup> = vec![];
            for (i, entry) in rows.iter().enumerate() {
                let label = if entry.section == "CONSIDERING" {
                    "Side"
                } else {
                    match self
                        .catalog
                        .card(&entry.card_number)
                        .map(|c| c.kind.as_str())
                    {
                        Some("UNIT") => "Units",
                        Some("PILOT") => "Pilots",
                        Some("COMMAND") => "Commands",
                        Some("BASE") => "Bases",
                        _ => "Other",
                    }
                };
                if groups.last().is_none_or(|g| g.label != label) {
                    groups.push(ui::DeckGroup {
                        label: label.into(),
                        start: i as i32,
                        ..Default::default()
                    });
                }
                let group = groups.last_mut().unwrap();
                group.count += entry.quantity;
                group.size += 1;
            }
            if groups.last().is_none_or(|g| g.label != "Side") {
                groups.push(ui::DeckGroup {
                    label: "Side".into(),
                    start: rows.len() as i32,
                    ..Default::default()
                });
            }
            a.set_deck_groups(items(groups));
            a.set_rows(items(
                rows.into_iter()
                    .enumerate()
                    .map(|(i, e)| {
                        self.catalog
                            .card(&e.card_number)
                            .map(|c| {
                                let side = e.section == "CONSIDERING";
                                let print = self.preferred_in(c, d, side);
                                let key = c.variants.get(print).map(|v| &v.1).or(c.art.as_ref());
                                let mut tile =
                                    c.browser_tile(images.image(self, key, Slot::Row(i)));
                                tile.count = e.quantity;
                                tile.limit = if e.section == c.section(side) {
                                    self.catalog.rules.limit(c, side)
                                } else {
                                    0
                                };
                                tile.in_side = side;
                                tile
                            })
                            .unwrap_or_else(|| Tile {
                                title: "Missing card".into(),
                                in_side: e.section == "CONSIDERING",
                                id: e.card_number.as_str().into(),
                                count: e.quantity,
                                ..Default::default()
                            })
                    })
                    .collect(),
            ));
            self.page_art(a, images);
        }
    }
    // The first visible cards are ordered by group, level and cost, even
    // when the deck was imported or edited in a different order.
    pub(super) fn editor_rows<'a>(&self, d: &'a Deck) -> Vec<&'a model::Entry> {
        let mut rows: Vec<_> = d
            .entries
            .iter()
            .filter(|e| e.section == "MAIN" || e.section == "CONSIDERING")
            .collect();
        rows.sort_by_key(|e| {
            model::editor_key(
                self.catalog.card(&e.card_number),
                &e.card_number,
                e.section == "CONSIDERING",
            )
        });
        rows
    }
    pub(super) fn deck_summary(&self, a: &App) {
        let d = self.deck();
        a.set_main_count(d.count("MAIN"));
        a.set_side_count(d.count("CONSIDERING"));
        let stats = if a.get_editor_section() == 1 {
            let full = Analysis::new(&self.catalog, d);
            full.present(a);
            full
        } else {
            Analysis::validation(&self.catalog, d)
        };
        if a.get_editor_section() == 3 {
            self.match_report(a);
        }
        a.set_first_issue(
            stats
                .errors
                .first()
                .map(|s| s.as_str())
                .unwrap_or("")
                .into(),
        );
        a.set_status(
            if self.record().conflict {
                "Needs review"
            } else if stats.legal() {
                "Legal"
            } else {
                "Draft"
            }
            .into(),
        );
    }
}

#![cfg_attr(windows, windows_subsystem = "windows")]
use cards::CardTile;
#[cfg(test)]
use catalog::SAMPLE;
use desktop::PresentAnalysis;
mod abilities;
mod archive;
mod art;
mod cards;
mod catalog;
mod exchange;
mod grid;
mod inspect;
mod lists;
mod model;
mod panels;
mod poster_data;
mod rules;
mod store;
mod sweep;
mod sync;
mod theme;
mod transfer;
mod ui;
mod view_art;
mod window;
use view_art::{Batch, Slot};
mod deck_ui;
mod desktop;
use model::{COLORS, Card, Catalog, Deck, Game, TYPES};
mod practice;
mod release;
mod reset;
mod update;
mod update_install;
use practice::Practice;
use rules::{Analysis, score};
use serde_json::{Value, json};
use slint::{
    Color, ComponentHandle, Image, Model, ModelRc, Rgba8Pixel, SharedPixelBuffer, Timer, VecModel,
};
use std::{
    cell::RefCell,
    collections::{BTreeSet, HashMap},
    fs,
    path::{Path, PathBuf},
    rc::Rc,
    time::{Duration, SystemTime, UNIX_EPOCH},
};
use store::{Library, Record, Result, Store, Version};
use ui::{App, OptionRow, Palette, Tile, ToastKind};

mod catalog_format;
use catalog_format::release_rank;
fn active(mask: i32, i: i32) -> bool {
    if i == 0 {
        mask == 0
    } else {
        mask & (1 << i) != 0
    }
}
fn matches_mask(mask: i32, list: &[&str], value: &str) -> bool {
    mask == 0
        || list
            .iter()
            .enumerate()
            .any(|(i, &v)| active(mask, i as i32) && v == value)
}
fn matches_value(filter: &str, value: &str) -> bool {
    filter.is_empty()
        || filter
            .split(',')
            .any(|v| v.trim().eq_ignore_ascii_case(value))
}
fn matches_number(filter: &str, value: Option<i32>) -> bool {
    filter.is_empty()
        || filter
            .split(',')
            .any(|v| v.trim().parse::<i32>().ok() == value)
}
fn tint(c: &str) -> Color {
    Color::from_argb_encoded(match c {
        "GREEN" => 0xff2e9e5b,
        "RED" => 0xffd9443b,
        "WHITE" => 0xffd9dde6,
        "PURPLE" => 0xffa36dee,
        "BLUE" => 0xff3b7be8,
        _ => 0xff7a8296,
    })
}
fn items<T: 'static + Clone>(v: Vec<T>) -> ModelRc<T> {
    Rc::new(VecModel::from(v)).into()
}
fn row(label: impl Into<String>, action: &str) -> OptionRow {
    OptionRow {
        label: label.into().into(),
        action: action.into(),
    }
}
fn lines(a: &App, rows: Vec<OptionRow>) {
    a.set_options(items(rows))
}
fn now() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as i64
}
// A catalog replacement can identify a card imported into Main as a resource.
// The editor shows Main and Side rows only. Keep their actions and artwork on
// the visible entry even if the deck also has a separate Resource entry.
fn editor_zone(c: &Card, deck: &Deck, side: bool) -> &'static str {
    if !side && c.kind == "RESOURCE" && deck.copies(&c.card_number, "MAIN") > 0 {
        "MAIN"
    } else {
        c.section(side)
    }
}

#[derive(serde::Serialize, serde::Deserialize)]
#[serde(default)]
struct Prefs {
    tabs: Vec<String>,
    folder: String,
    filter: i32,
    sort: i32,
    last: String,
    grid: bool,
    deck_grid: bool,
    editor_width: f32,
}
impl Default for Prefs {
    fn default() -> Self {
        Self {
            tabs: Vec::new(),
            folder: String::new(),
            filter: 0,
            sort: 0,
            last: String::new(),
            grid: false,
            deck_grid: true,
            editor_width: 0.,
        }
    }
}
#[derive(Clone, Copy, Default)]
struct DeckAnchor {
    group: usize,
    item: i32,
    // A negative offset is inside the group heading, in logical pixels.
    // Inside a row, keep the visible fraction across different row heights.
    offset: f32,
}
impl DeckAnchor {
    fn layout(a: &App, group: usize) -> (f32, f32) {
        let top = a.get_deck_offsets().row_data(group).unwrap_or_default();
        let side = group + 1 == a.get_deck_groups().row_count();
        (
            top + if group > 0 { 34. } else { 0. },
            a.get_deck_step() + if side { a.get_side_extra() } else { 0. },
        )
    }
    fn capture(a: &App) -> Self {
        let y = (-a.get_deck_scroll()).max(0.);
        let group = a.invoke_current_group(a.get_deck_offsets(), y) as usize;
        let (top, step) = Self::layout(a, group);
        let row = (y - top).max(0.) / step;
        Self {
            group,
            item: row.floor() as i32 * a.get_deck_columns(),
            offset: if y < top { y - top } else { row.fract() },
        }
    }
    fn restore(self, a: &App) {
        let (top, step) = Self::layout(a, self.group);
        let row = self.item / a.get_deck_columns().max(1);
        let y = top
            + row as f32 * step
            + if self.offset < 0. {
                self.offset
            } else {
                self.offset * step
            };
        a.set_deck_scroll(-y.clamp(0., a.get_deck_limit()));
    }
}
struct TabState {
    list: bool,
    details: bool,
    show_filters: bool,
    selected_card: slint::SharedString,
    printing: usize,
    deck_anchor: DeckAnchor,
    query: slint::SharedString,
    color: i32,
    kind: i32,
    scroll: f32,
    filters: [String; 7],
    order: usize,
    side: bool,
    only: bool,
    colors_applied: bool,
}
struct State {
    views: HashMap<String, TabState>,
    tab_rows: Rc<VecModel<OptionRow>>,
    db: Store,
    sync: Option<sync::Sync>,
    art_dir: PathBuf,
    panels: panels::Panels,
    updates: update::Updates,
    catalog: Catalog,
    display: catalog::Display,
    loaded_catalog: u64,
    lib: Library,
    library_index: RefCell<desktop::LibraryIndex>,
    current: usize,
    empty: Record,
    profile: PathBuf,
    reset_requested: bool,
    images: RefCell<art::Cache>,
    grid: RefCell<grid::Grid>,
    editor_warmup: RefCell<Option<art::Pending>>,
    page_images: RefCell<Batch>,
    detail_images: RefCell<Batch>,
    tour_images: RefCell<Batch>,
    prefs: Prefs,
    tab_save: Timer,
    side: bool,
    only: bool,
    colors_applied: bool,
    pending_prints: HashMap<(String, String, bool), String>,
    dialogs: deck_ui::Dialogs,
    versions: Vec<Version>,
    selected: usize,
    undo: Option<Record>,
    undo_edit: Option<(String, Deck)>,
    editing_game: String,
    game: Practice,
    filters: [String; 7],
    browsing_order: usize,
}
impl State {
    fn record(&self) -> &Record {
        self.lib.decks.get(self.current).unwrap_or(&self.empty)
    }
    fn deck(&self) -> &Deck {
        &self.record().deck
    }
    fn art(&self, key: Option<&String>, full: bool) -> Image {
        if !self.display.art {
            return Image::default();
        }
        key.map(|k| self.images.borrow_mut().get(&self.art_dir, k, full))
            .unwrap_or_default()
    }
    fn art_key<'a>(&self, c: &'a Card, d: &Deck) -> Option<&'a String> {
        c.variants
            .get(self.preferred(c, d))
            .map(|v| &v.1)
            .or(c.art.as_ref())
    }
    fn preferred(&self, c: &Card, d: &Deck) -> usize {
        self.preferred_in(c, d, self.side)
    }
    fn preferred_in(&self, c: &Card, d: &Deck, side: bool) -> usize {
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
    fn tile(&self, c: &Card) -> Tile {
        self.tile_with_art(c, None, self.art(self.art_key(c, self.deck()), false))
    }
    fn tile_with_art(&self, c: &Card, variant: Option<usize>, art: Image) -> Tile {
        self.editor_tile(c, variant, art, &rules::colors(self.deck(), &self.catalog))
    }
    fn editor_tile(
        &self,
        c: &Card,
        variant: Option<usize>,
        art: Image,
        colors: &BTreeSet<&str>,
    ) -> Tile {
        self.editor_tile_in(c, variant, art, colors, self.side)
    }
    fn editor_tile_in(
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
    fn cover<'a>(&'a self, d: &'a Deck) -> Option<&'a Card> {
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
    fn deck_tile(&self, r: &Record, legal: bool, first_color: &str, art: Image) -> Tile {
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
    fn welcome(&mut self, a: &App) -> Result<()> {
        if self.lib.decks.is_empty() && self.db.get("welcomed", "false")? != "true" {
            self.native(a, "pref-tour", 0)?;
            self.db.set("welcomed", "true")?;
        }
        Ok(())
    }

    fn warm(&self) -> Option<art::Pending> {
        if !self.display.art {
            return None;
        }
        // Only decode covers when the application opens to the library.
        if self.display.start == "CARDS"
            || self.display.start == "LAST" && !self.prefs.last.is_empty()
            || !self.prefs.folder.is_empty()
            || self.prefs.filter != 0
            || self.prefs.sort != 0
        {
            return None;
        }
        let mut decks: Vec<_> = self.lib.decks.iter().collect();
        decks.sort_by_key(|r| std::cmp::Reverse(r.updated));
        let mut cache = self.images.borrow_mut();
        let covers = decks
            .iter()
            .take(6)
            .filter_map(|r| self.cover(&r.deck).and_then(|c| self.art_key(c, &r.deck)));

        let kind = if self.prefs.grid {
            art::Kind::Preview
        } else {
            art::Kind::Cover
        };
        Some(cache.request(&self.art_dir, covers.map(|k| (k, kind))))
    }
    // Insert and remove individual rows so Slint keeps each surviving tab's
    // hover, position and animation. Artwork and count refreshes do no work here.
    fn refresh_tabs(&self, a: &App) {
        let tabs = &self.tab_rows;
        let active = (a.get_screen() == 2).then(|| self.record().id.as_str());
        let previous = usize::try_from(a.get_active_tab())
            .ok()
            .and_then(|i| tabs.row_data(i));
        let switching = previous
            .as_ref()
            .zip(active)
            .is_some_and(|(old, id)| old.action != id);
        // Tab order is stable. Only new decks are inserted, including when
        // opening a thirteenth deck also retires the first one.
        for i in (0..tabs.row_count()).rev() {
            let tab = tabs.row_data(i).unwrap();
            if !self.prefs.tabs.iter().any(|id| id == tab.action.as_str()) {
                a.invoke_retire_tab(i as i32, tab.label);
                tabs.remove(i);
            }
        }
        let mut selected = -1;
        for (i, id) in self.prefs.tabs.iter().enumerate() {
            if active == Some(id.as_str()) {
                selected = i as i32;
            }
            let Some(deck) = self.lib.decks.iter().find(|r| &r.id == id) else {
                continue;
            };
            match tabs.row_data(i) {
                Some(tab) if tab.action == id.as_str() => {
                    if tab.label != deck.deck.name.as_str() {
                        tabs.set_row_data(i, row(&deck.deck.name, id));
                    }
                }
                _ => tabs.insert(i, row(&deck.deck.name, id)),
            }
        }
        a.set_active_tab(selected);
        if switching {
            a.invoke_swap_deck();
        }
    }

    fn render(&self, a: &App, page: i32) {
        self.render_at(a, page, 0.);
    }
    fn refresh_view(&self, a: &App) {
        self.render_at(a, a.get_page(), -a.get_scroll_y());
    }
    // A filter or query only changes the catalog pane. Keep the deck model,
    // analysis, scroll position and any in-flight deck images intact.
    fn render_results(&self, a: &App, distance: f32) {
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

    fn render_at(&self, a: &App, _page: i32, distance: f32) {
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
    fn editor_rows<'a>(&self, d: &'a Deck) -> Vec<&'a model::Entry> {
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
    fn deck_summary(&self, a: &App) {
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
    // Only view preferences can wait. Deck edits still commit before the UI
    // acknowledges them. Restarting the timer replaces any older snapshot.
    fn remember(&self) {
        let Ok(data) = serde_json::to_vec(&self.prefs) else {
            return;
        };
        let path = self.profile.join("tabs.json");
        self.tab_save.start(
            slint::TimerMode::SingleShot,
            Duration::from_millis(350),
            move || {
                let _ = store::replace_file(&path, &data);
            },
        );
    }
    fn save_tabs(&self) -> Result<()> {
        let data = serde_json::to_vec(&self.prefs).map_err(store::err)?;
        store::replace_file(&self.profile.join("tabs.json"), &data)
            .map_err(|e| format!("Could not save deck preferences. {e}"))?;
        // A successful explicit change supersedes any queued navigation.
        self.tab_save.stop();
        Ok(())
    }
    fn navigate(&mut self, a: &App, screen: i32) {
        if a.get_screen() == 1
            || (a.get_screen() == 2 && self.prefs.tabs.contains(&self.prefs.last))
        {
            self.views.insert(
                self.prefs.last.clone(),
                TabState {
                    list: a.get_card_list(),
                    details: a.get_show_detail(),
                    show_filters: a.get_show_filters(),
                    selected_card: a.get_detail().id,
                    printing: a.get_print_index().max(0) as usize,
                    deck_anchor: DeckAnchor::capture(a),
                    query: a.get_query(),
                    color: a.get_color_index(),
                    kind: a.get_type_index(),
                    scroll: -a.get_scroll_y(),
                    filters: self.filters.clone(),
                    order: self.browsing_order,
                    side: self.side,
                    only: self.only,
                    colors_applied: self.colors_applied,
                },
            );
        }
        self.undo = None;
        self.undo_edit = None;
        self.dialogs.undo = None;
        self.views
            .retain(|id, _| id == "cards" || self.prefs.tabs.contains(id));
        a.set_card_menu(0);
        a.set_card_list(false);
        a.invoke_restore_filters(false);
        a.set_show_detail(screen == 1);
        self.detail_art(a, Batch::default());
        a.set_detail(Tile::default());
        a.set_deck_scroll(0.);
        a.set_library_menu(false);
        a.set_editor_section(0);
        a.set_dragging(-1);
        a.set_query("".into());
        a.set_type_index(0);
        a.set_color_index(0);
        // Only split the first cold library -> editor paint. Restoring an
        // editor at startup and switching open tabs stay atomic.
        a.set_defer_results(
            cfg!(windows)
                && screen == 2
                && a.get_screen() == 0
                && a.get_editing_id().is_empty()
                && !a.get_show_launch()
                && a.window().is_visible(),
        );
        let leaving_library = a.get_screen() == 0 && screen != 0;
        a.set_screen(screen);
        if leaving_library {
            // Keep the bounded card pool, not every cover in a large library.
            a.set_library_cards(Default::default());
        }
        self.filters = Default::default();
        self.only = false;
        self.colors_applied = false;
        self.side = false;
        self.prefs.last = if screen == 2 {
            self.record().id.clone()
        } else if screen == 1 {
            "cards".into()
        } else if screen == 3 {
            "settings".into()
        } else if screen == 4 {
            "sync".into()
        } else {
            String::new()
        };
        let mut scroll = 0.;
        self.browsing_order = a.get_default_sort() as usize;
        let mut selection = None;
        if matches!(screen, 1 | 2) {
            if let Some(tab) = self.views.get(&self.prefs.last) {
                a.set_card_list(tab.list);
                a.invoke_restore_filters(tab.show_filters);
                if screen == 1 {
                    a.set_show_detail(tab.details);
                    if tab.details {
                        selection = Some((tab.selected_card.clone(), tab.printing));
                    }
                }
                a.set_query(tab.query.clone());
                a.set_color_index(tab.color);
                a.set_type_index(tab.kind);
                self.side = tab.side;
                self.only = tab.only;
                self.colors_applied = tab.colors_applied;
                self.browsing_order = tab.order;
                self.filters = tab.filters.clone();
                scroll = tab.scroll;
            }
        }
        if screen == 2 {
            self.apply_deck_colors(a);
        }
        self.remember();
        a.set_dialog(0);
        a.invoke_dismiss_toast();
        if let Some((id, index)) = selection {
            self.inspect(a, &id, Some(index));
        }
        self.render_at(a, 0, scroll);
        if screen == 2
            && let Some(tab) = self.views.get(&self.prefs.last)
        {
            tab.deck_anchor.restore(a);
        }
    }
    fn open(&mut self, a: &App, id: &str) {
        if let Some(i) = self.lib.decks.iter().position(|r| r.id == id) {
            self.current = i;
            if !self.prefs.tabs.contains(&id.to_string()) {
                let at = self
                    .prefs
                    .tabs
                    .iter()
                    .position(|key| key == &self.prefs.last)
                    .map_or(self.prefs.tabs.len(), |i| i + 1);
                self.prefs.tabs.insert(at, id.to_string());
                if self.prefs.tabs.len() > 12 {
                    self.prefs.tabs.remove(0);
                }
            }
            self.navigate(a, 2);
        } else {
            self.navigate(a, 0)
        }
    }
    fn apply_deck_colors(&mut self, a: &App) {
        if self.display.auto_colors
            && !self.colors_applied
            && rules::colors(self.deck(), &self.catalog).len() >= self.catalog.rules.max_colors
        {
            self.colors_applied = true;
            self.only = true;
            a.set_color_index(0);
        }
    }
    fn reload(&mut self, a: &App, lib: Library) {
        let old = self.record();
        let id = old.id.clone();
        // A background sync can arrive while Versions is open. Do not let
        // Restore apply an old comparison to a newly loaded current deck.
        let incoming = lib.decks.iter().find(|r| r.id == id);
        let practice = incoming.and_then(|r| self.practice_update(a, &r.deck));
        let changed = a.get_screen() == 2
            && a.get_editor_section() == 4
            && incoming.is_some_and(|r| {
                r.head != old.head || r.conflict != old.conflict || r.deck != old.deck
            });
        self.lib = lib;
        self.after_reload(a, &id);
        if let Some(cmd) = practice {
            self.game(a, cmd);
        }
        if changed && let Err(e) = self.show_history(a, None) {
            a.invoke_show_toast(e.into(), ToastKind::Error);
        }
    }
    fn after_reload(&mut self, a: &App, id: &str) {
        self.prefs
            .tabs
            .retain(|id| self.lib.decks.iter().any(|r| &r.id == id));
        self.current = self.lib.decks.iter().position(|r| r.id == id).unwrap_or(0);
        if a.get_screen() == 2 && id != self.record().id {
            self.navigate(a, 0)
        } else {
            if a.get_screen() == 2 {
                self.apply_deck_colors(a);
            }
            self.refresh_view(a);
        }
    }
    fn save(&mut self, a: &App, deck: Deck) -> Result<()> {
        self.save_change(a, deck, None)
    }
    fn save_change(&mut self, a: &App, deck: Deck, quantity: Option<(&str, bool)>) -> Result<()> {
        let id = self.record().id.clone();
        let practice = self.practice_update(a, &deck);
        let replacement = self.db.save_cached(&mut self.lib, self.current, &deck)?;
        self.undo = None;
        self.undo_edit = None;
        self.dialogs.undo = None;
        if let Some(lib) = replacement {
            // A concurrent write invalidated the snapshot.
            self.lib = lib;
            self.after_reload(a, &id);
        } else if let Some((card, side)) = quantity
            && a.get_screen() == 2
            && let Some(index) = self.lib.decks.iter().position(|r| r.id == id)
        {
            // save_cached can move the edited deck to the front.
            self.current = index;
            if !self.patch_quantity(a, card, side) {
                self.after_reload(a, &id);
            }
        } else {
            self.after_reload(a, &id);
        }
        if a.get_screen() == 2 && a.get_editor_section() == 4 {
            self.show_history(a, None)?;
        }
        if let Some(cmd) = practice {
            self.game(a, cmd);
        }
        // A new revision invalidates an older Undo. Quantities, match results and
        // the deck gauge already reflect a successful edit in place.
        if a.get_undoable() {
            a.invoke_dismiss_toast();
        }
        Ok(())
    }
    // Existing copies keep their section, printing, sort order and filter
    // membership. Rebind only the count, its section and the matching card
    // tile. The pending artwork requests still target the same slots.
    fn patch_quantity(&self, a: &App, id: &str, side: bool) -> bool {
        let Some(card) = self.catalog.card(id) else {
            return false;
        };
        let rows = a.get_rows();
        let Some(index) = rows.iter().position(|r| r.id == id && r.in_side == side) else {
            return false;
        };
        let groups = a.get_deck_groups();
        let Some(section) = groups
            .iter()
            .position(|g| (g.start..g.start + g.size).contains(&(index as i32)))
        else {
            return false;
        };
        let mut row = rows.row_data(index).unwrap();
        let mut group = groups.row_data(section).unwrap();
        let count = self.deck().copies(id, editor_zone(card, self.deck(), side));
        group.count += count - row.count;
        row.count = count;
        rows.set_row_data(index, row);
        groups.set_row_data(section, group);
        let tiles = a.get_cards();
        if let Some(i) = tiles.iter().position(|t| t.id == id) {
            let old = tiles.row_data(i).unwrap();
            let mut tile = self.tile_with_art(card, None, old.art);
            tile.row = old.row;
            tiles.set_row_data(i, tile);
        }
        self.deck_summary(a);
        true
    }
    fn offer_undo(&mut self, a: &App, old: Deck, notice: &str) {
        self.undo_edit = Some((self.record().head.clone(), old));
        a.invoke_show_toast(notice.into(), ToastKind::Undo);
    }
    fn create(&mut self, a: &App, d: Deck) -> Result<()> {
        let id = self.db.import(&[d])?;
        self.lib = self.db.library()?;
        self.open(a, &id);
        Ok(())
    }
    fn inspect(&mut self, a: &App, id: &str, index: Option<usize>) {
        self.inspect_in(a, id, index, self.side)
    }
    fn inspect_in(&mut self, a: &App, id: &str, index: Option<usize>, side: bool) {
        if let Some(c) = self.catalog.card(id) {
            if a.get_screen() == 1 {
                self.show_browser_card(a, c, index.unwrap_or(0));
                if !a.get_show_detail() {
                    a.invoke_open_details();
                    self.move_grid(a, -1);
                }
                return;
            }
            let variant = index.unwrap_or_else(|| self.preferred_in(c, self.deck(), side))
                % c.variants.len().max(1);
            self.show_browser_card(a, c, variant);
            let mut tile = self.editor_tile_in(
                c,
                Some(variant),
                a.get_detail().art,
                &rules::colors(self.deck(), &self.catalog),
                side,
            );
            let zone = editor_zone(c, self.deck(), side);
            tile.count = self.deck().copies(id, zone);
            if zone != c.section(side) || !c.playable() {
                tile.limit = 0;
            }
            a.set_practice_inspect(false);
            a.set_detail(tile);
            a.set_dialog(3);
        }
    }
    fn adjust(&mut self, a: &App, id: &str, delta: i32) -> Result<()> {
        self.adjust_in(a, id, delta, self.side)
    }
    fn adjust_in(&mut self, a: &App, id: &str, delta: i32, side: bool) -> Result<()> {
        let mut d = self.deck().clone();
        let mut quantity = None;
        if let Some(c) = self.catalog.card(id) {
            let zone = editor_zone(c, &d, side);
            if delta > 0 && zone != c.section(side) {
                return Err("This card belongs in the resource deck.".into());
            }
            let count = d.copies(id, zone);
            let new = count == 0;
            d.adjust(c, zone, delta, self.catalog.rules.limit(c, side));
            if d.copies(id, zone) == count {
                return Ok(());
            }
            if !new
                && d.copies(id, zone) > 0
                && d.entries
                    .iter()
                    .filter(|e| e.card_number == id && e.section == zone)
                    .count()
                    == 1
            {
                quantity = Some((id, side));
            }
            if new
                && !self.pending_prints.is_empty()
                && let Some(e) = d
                    .entries
                    .iter_mut()
                    .find(|e| e.card_number == id && e.section == zone)
            {
                e.printing_id = self
                    .pending_prints
                    .get(&(self.record().id.clone(), id.to_owned(), side))
                    .cloned();
            }
        } else if delta < 0 {
            // A missing card still has a quantity and a zone. One minus click
            // must not remove all copies (or a parallel resource entry).
            let zone = if side { "CONSIDERING" } else { "MAIN" };
            let Some(i) = d
                .entries
                .iter()
                .position(|e| e.card_number == id && e.section == zone)
            else {
                return Ok(());
            };
            d.entries[i].quantity += delta;
            if d.entries[i].quantity <= 0 {
                d.entries.remove(i);
            }
        } else {
            return Err("Install a card list containing this card first.".into());
        }
        self.save_change(a, d, quantity)?;
        a.invoke_card_edited(id.into(), side, delta);
        if delta > 0 {
            self.pending_prints
                .remove(&(self.record().id.clone(), id.to_owned(), side));
        }
        Ok(())
    }
    fn practice_update(&self, a: &App, next: &Deck) -> Option<&'static str> {
        if a.get_screen() != 2 || a.get_editor_section() != 2 {
            return None;
        }
        // A new composition requires a fresh shuffle. Repaint changed Main
        // artwork in place and leave the hand alone for Side or metadata edits.
        let mut update = None;
        for (zone, _, old, new) in rules::card_changes(self.deck(), next) {
            if zone == "MAIN" {
                if old != new {
                    return Some("test");
                }
                update = Some("refresh");
            }
        }
        update
    }
    fn practice_tile(&self, id: &str) -> Tile {
        let Some(c) = self.catalog.card(id) else {
            return Tile {
                id: id.into(),
                title: id.into(),
                ..Default::default()
            };
        };
        let print = self.preferred_in(c, self.deck(), false);
        let key = c.variants.get(print).map(|v| &v.1).or(c.art.as_ref());
        c.browser_tile(self.art(key, false))
    }
    fn game(&mut self, a: &App, cmd: &str) {
        if cmd == "test" {
            self.game = if self.deck().count("MAIN") < 11 {
                Practice::default()
            } else {
                Practice::deal(self.deck()).unwrap_or_default()
            };
            a.set_reveal(false)
        } else if cmd != "refresh" {
            self.game.play(cmd)
        }
        if matches!(cmd, "test" | "mulligan") {
            a.set_deal_id(a.get_deal_id().wrapping_add(1));
        }
        let g = &self.game;
        let tiles = |ids: &[String]| items(ids.iter().map(|id| self.practice_tile(id)).collect());
        if cmd == "draw"
            && let Some(hand) = a.get_hand().as_any().downcast_ref::<VecModel<Tile>>()
            && hand.row_count() + 1 == g.hand.len()
        {
            hand.push(self.practice_tile(g.hand.last().unwrap()));
        } else if cmd != "keep" {
            a.set_hand(tiles(&g.hand));
        }
        if cmd != "draw" {
            a.set_shields(tiles(&g.shields));
        }
        a.set_redrawn(g.redrawn);
        a.set_draws(g.draws as i32);
        a.set_remaining(g.pile.len() as i32);
    }
    fn folder_list(&self) -> Vec<String> {
        self.lib
            .folders
            .iter()
            .chain(self.lib.decks.iter().filter_map(|r| r.deck.folder.as_ref()))
            .cloned()
            .collect::<BTreeSet<_>>()
            .into_iter()
            .collect()
    }
    fn act(&mut self, a: &App, cmd: &str, index: i32) -> Result<()> {
        let i = index.max(0) as usize;

        let show = |title: &str, dialog: i32| {
            a.set_heading(title.into());
            a.set_dialog(dialog);
            a.set_hint("".into());
        };
        let input = || a.get_first().trim().to_string();
        match cmd {
            "app-manual" | "app-auto" | "app-daily" | "app-check" | "app-apply" => {
                return self.updates.action(&self.db, a, &cmd[4..]);
            }
            "section" => {
                if i > 4 {
                    return Ok(());
                }
                a.set_editor_section(index);
                if i == 1 {
                    Analysis::new(&self.catalog, self.deck()).present(a);
                } else if i == 2 {
                    self.game(a, "test");
                } else if i == 3 {
                    self.act(a, "matches", 0)?;
                } else if i == 4 {
                    self.show_history(a, None)?;
                }
            }
            "section-action" if a.get_editor_section() == 4 => {
                self.show_history(a, Some(i))?;
            }
            "section-action" if a.get_editor_section() == 3 => {
                let Some(game) = self.deck().matches.iter().rev().nth(i).cloned() else {
                    return Ok(());
                };
                self.editing_game = game.id.clone();
                a.set_edit_opponent(game.opponent.as_str().into());
                a.set_edit_notes(game.notes.as_str().into());
                a.set_edit_order(match game.went_first {
                    Some(true) => 1,
                    Some(false) => 2,
                    None => 0,
                });
                a.set_edit_result(match game.result.as_str() {
                    "WIN" => 0,
                    "LOSS" => 1,
                    _ => 2,
                });
                show("Edit game", 11);
            }
            "edit-game" => {
                let mut d = self.deck().clone();
                let Some(i_game) = d.matches.iter().position(|g| g.id == self.editing_game) else {
                    return Err("Game has changed.".into());
                };
                let before = d.clone();
                if i == 1 {
                    d.matches.remove(i_game);
                } else {
                    let g = &mut d.matches[i_game];
                    g.opponent = a.get_edit_opponent().trim().to_owned();
                    g.notes = a.get_edit_notes().trim().to_owned();
                    g.went_first = match a.get_edit_order() {
                        1 => Some(true),
                        2 => Some(false),
                        _ => None,
                    };
                    g.result =
                        ["WIN", "LOSS", "DRAW"][a.get_edit_result().clamp(0, 2) as usize].into();
                }
                self.save(a, d)?;
                self.offer_undo(
                    a,
                    before,
                    if i == 1 { "Game removed" } else { "Game saved" },
                );
                a.set_dialog(0);
            }
            "inspect-hand" | "inspect-shield" => {
                let cards = if cmd == "inspect-hand" {
                    &self.game.hand
                } else {
                    &self.game.shields
                };
                if let Some(id) = cards.get(i).cloned() {
                    self.inspect_in(a, &id, None, false);
                    a.set_practice_inspect(true);
                }
            }
            "section-game" => {
                self.game(a, ["test", "mulligan", "keep", "draw"][i.min(3)]);
                a.set_dialog(0);
            }

            "tools" => self.menu(a),
            "rename" => {
                a.set_draft_name(self.deck().name.as_str().into());
                a.set_dialog(2);
            }
            "menu-pick" if a.get_dialog() == 5 => {
                if let Some(item) = a.get_options().row_data(i) {
                    a.set_dialog(0);
                    self.act(a, &item.action, 0)?;
                }
            }
            "toggle-view" => {
                self.prefs.deck_grid = !self.prefs.deck_grid;
                if let Err(e) = self.save_tabs() {
                    self.prefs.deck_grid = !self.prefs.deck_grid;
                    return Err(e);
                }
                let anchor = DeckAnchor::capture(a);
                a.set_deck_grid(self.prefs.deck_grid);
                self.refresh_deck_art(a);
                anchor.restore(a);
                a.set_dialog(0);
            }
            "organize" => {
                let d = self.deck();
                show("Deck details", 6);
                a.set_first(d.name.as_str().into());
                a.set_second(d.folder.as_deref().unwrap_or_default().into());
                a.set_third(d.tags.join(", ").into());
                a.set_body(d.notes.as_str().into());
                a.set_hint(self.folder_list().join("  ·  ").into());
            }
            "apply" => {
                let mut d = self.deck().clone();
                if input().is_empty() {
                    return Err("Give your deck a name.".into());
                }
                d.name = input();
                let f = a.get_second().trim().to_string();
                d.folder = (!f.is_empty()).then(|| {
                    self.folder_list()
                        .into_iter()
                        .find(|v| v.eq_ignore_ascii_case(&f))
                        .unwrap_or(f)
                });
                d.tags = a
                    .get_third()
                    .split(',')
                    .map(str::trim)
                    .filter(|t| !t.is_empty())
                    .map(String::from)
                    .collect();
                d.notes = a.get_body().to_string();
                self.save(a, d)?;
                a.set_dialog(0);
                a.invoke_show_toast("Deck details saved".into(), ToastKind::Success);
            }
            "duplicate" => {
                let mut d = self.deck().clone();
                d.matches.clear();
                d.name.push_str(" (copy)");
                self.create(a, d)?
            }
            "delete" => {
                let mut d = self.deck().clone();
                if self.record().conflict {
                    return self.native(a, "conflict", 0);
                }
                let old = self.record().clone();
                d.deleted = true;
                self.lib = self.db.save(&old, &d, true)?;
                self.prefs.tabs.retain(|t| t != &old.id);
                self.current = 0;
                self.navigate(a, 0);
                self.undo = Some(old);
                a.invoke_show_toast("Deck deleted".into(), ToastKind::Undo);
            }
            "undo" => {
                if self.dialogs.undo.is_some() {
                    return self.undo_folder(a);
                } else if let Some((head, old)) = &self.undo_edit {
                    if *head != self.record().head {
                        return Err("This deck has changed since that edit.".into());
                    }
                    self.save(a, old.clone())?;
                    a.invoke_show_toast("Restored".into(), ToastKind::Success);
                } else if let Some(old) = &self.undo {
                    self.lib = self.db.undo(old)?;
                    self.undo = None;
                    self.navigate(a, 0);
                    a.invoke_show_toast("Restored".into(), ToastKind::Success);
                }
            }
            "text" => {
                let text = exchange::LISTS.text(self.deck(), &self.catalog, 0, false);
                show("Edit as text", 7);
                a.set_original_list(text.as_str().into());
                a.set_body(text.into());
                a.set_list_problem("".into());
            }
            "validate-list" => {
                let problem = if a.get_body() == a.get_original_list() {
                    None
                } else {
                    self.text_input(a).err()
                };
                a.set_list_problem(problem.unwrap_or_default().into());
            }
            "parse" => {
                let mut d = self.deck().clone();
                let parsed = self.text_input(a)?;
                let before = d.clone();
                // Kotlin preserves tags and the chosen printing when the edited list
                // only specifies the card number.
                let mut entries = parsed.entries;
                for entry in &mut entries {
                    if entry.printing_id.is_none() {
                        entry.printing_id = d
                            .entries
                            .iter()
                            .find(|old| {
                                old.section == entry.section && old.card_number == entry.card_number
                            })
                            .and_then(|old| old.printing_id.clone());
                    }
                }
                d.entries = entries;
                d.name = parsed.name;
                self.save(a, d)?;
                if a.get_body() != a.get_original_list() {
                    self.offer_undo(a, before, "Deck updated from the list");
                }
                a.set_dialog(0);
            }
            "folders" | "folder" | "folder-pick" | "renameFolder" | "removeFolder"
            | "move-folder" | "move-here" => return self.folder_action(a, cmd, i),
            "closeTab" | "close-at" => {
                let id = self.record().id.clone();
                let index = if cmd == "closeTab" {
                    self.prefs.tabs.iter().position(|t| t == &id)
                } else {
                    Some(i)
                };
                if let Some(i) = index.filter(|n| *n < self.prefs.tabs.len()) {
                    let closed = self.prefs.tabs.remove(i);
                    self.views.remove(&closed);
                    if a.get_screen() == 2 && closed == id {
                        if let Some(next) = self
                            .prefs
                            .tabs
                            .get(i.min(self.prefs.tabs.len().saturating_sub(1)))
                            .cloned()
                        {
                            self.open(a, &next);
                        } else {
                            self.navigate(a, 0)
                        }
                    } else {
                        self.remember();
                        self.refresh_view(a);
                    }
                }
            }
            "editor-width" => {
                self.prefs.editor_width = index.max(0) as f32;
                self.remember();
            }
            "library-select" | "library-sort" | "library-view" | "deck-actions" | "new"
            | "new-folder" | "library-move" => return self.library_action(a, cmd, i),
            "cycle" => {
                let n = self.prefs.tabs.len() as i32 + 1;
                let from = if a.get_screen() == 2 {
                    self.prefs
                        .tabs
                        .iter()
                        .position(|t| t == &self.record().id)
                        .map_or(0, |j| j as i32 + 1)
                } else {
                    0
                };
                let to = (from + index).rem_euclid(n);
                if to == 0 {
                    self.navigate(a, 0)
                } else {
                    let tab = self.prefs.tabs[to as usize - 1].clone();
                    self.open(a, &tab)
                }
            }
            "types" | "colors" | "deck-colors" | "filters" | "card-sort" | "card-trait"
            | "card-set" | "card-rarity" | "clear" => self.card_action(a, cmd, i),
            "card-print" => self.inspect(a, &a.get_detail().id, Some(i)),
            "deck-inc" | "deck-dec" | "deck-inspect" | "to-deck" => {
                let Some(tile) = a.get_rows().row_data(i) else {
                    return Ok(());
                };
                if cmd == "deck-inc" || cmd == "deck-dec" {
                    return self.adjust_in(
                        a,
                        &tile.id,
                        if cmd == "deck-inc" { 1 } else { -1 },
                        tile.in_side,
                    );
                }
                if self.catalog.card_index(tile.id.as_str()).is_none() {
                    return Ok(());
                }
                self.inspect_in(a, &tile.id, None, tile.in_side);
                if cmd == "to-deck" && tile.in_side {
                    a.set_dialog(0);
                    return self.act(a, "move", 0);
                }
            }
            "side" => {
                a.set_editor_section(0);
                self.side = !self.side;
                self.refresh_view(a)
            }
            "matches" => {
                a.set_editor_section(3);
                a.set_match_opponent("".into());
                a.set_match_note("".into());
                a.set_choice(0);
                self.match_report(a);
                a.set_dialog(0);
            }
            "log" => {
                let mut d = self.deck().clone();
                d.matches.push(Game {
                    id: format!("{:032x}", rand::random::<u128>()),
                    played_at: now(),
                    opponent: a.get_match_opponent().trim().to_string(),
                    notes: a.get_match_note().to_string(),
                    result: (*["WIN", "LOSS", "DRAW"]
                        .get(i)
                        .ok_or("Choose a game result.")?)
                    .into(),
                    went_first: match a.get_choice() {
                        1 => Some(true),
                        2 => Some(false),
                        _ => None,
                    },
                });
                self.save(a, d)?;
                self.act(a, "matches", 0)?;
            }
            "versions" => self.show_history(a, None)?,
            "freeze" => {
                let lib = self.db.save(self.record(), self.deck(), true)?;
                self.reload(a, lib);
                a.set_dialog(0);
                if a.get_editor_section() == 4 {
                    self.act(a, "section", 4)?;
                }
                a.invoke_show_toast("Version kept".into(), ToastKind::Success);
            }
            "restore" => {
                let mut d = self.deck().clone();
                let chosen = self
                    .dialogs
                    .version
                    .ok_or("Select an earlier version first.")?;
                let old = &self
                    .versions
                    .get(chosen)
                    .ok_or("Review the current history first.")?
                    .deck;
                let before = d.clone();
                d.entries = old.entries.clone();
                self.db.save(self.record(), self.deck(), true)?;
                self.save(a, d)?;
                a.set_dialog(0);
                a.set_editor_section(0);
                self.offer_undo(a, before, "Cards restored");
            }
            "choose" => return self.native(a, cmd, i),
            "detail-inc" | "detail-dec" if a.get_dialog() == 3 && !a.get_practice_inspect() => {
                let tile = a.get_detail();
                let delta = if cmd == "detail-inc" { 1 } else { -1 };
                if (delta > 0 && tile.count >= tile.limit) || (delta < 0 && tile.count == 0) {
                    return Ok(());
                }
                let printing = a.get_print_index() as usize;
                self.adjust_in(a, &tile.id, delta, tile.in_side)?;
                // Re-adding the last copy should restore its chosen artwork.
                if delta < 0 && tile.count == 1 && printing > 0 {
                    self.pending_prints.insert(
                        (self.record().id.clone(), tile.id.to_string(), tile.in_side),
                        tile.info.to_string(),
                    );
                }
                self.inspect_in(a, &tile.id, Some(printing), tile.in_side);
            }
            "detail-inc" | "detail-dec" => {}
            "cover" | "printing" | "move" if a.get_dialog() == 3 && a.get_practice_inspect() => {
                if cmd == "printing" {
                    self.inspect_in(a, &a.get_detail().id, Some(i), false);
                    a.set_practice_inspect(true);
                }
            }
            "cover" | "printing" | "move" => {
                if cmd == "printing" && a.get_print_index() == index {
                    return Ok(());
                }
                let mut d = self.deck().clone();
                let detail = a.get_detail();
                let cid = detail.id.as_str();
                let side = detail.in_side;
                let Some(c) = self.catalog.card(cid) else {
                    return Ok(());
                };
                let zone = editor_zone(c, &d, side);
                let entry = d
                    .entries
                    .iter_mut()
                    .find(|e| e.card_number == cid && e.section == zone);
                if cmd == "cover" {
                    d.cover_card = Some(cid.to_owned())
                } else if cmd == "printing" {
                    let Some((printing, _)) = c.variants.get(i) else {
                        return Ok(());
                    };
                    if let Some(entry) = entry {
                        entry.printing_id = Some(printing.clone());
                        self.save(a, d)?;
                    } else {
                        self.pending_prints.insert(
                            (self.record().id.clone(), cid.to_owned(), side),
                            printing.clone(),
                        );
                        self.refresh_view(a);
                    }
                    // A deck row can be on the opposite side from the card browser.
                    self.inspect_in(a, cid, Some(i), side);
                    return Ok(());
                } else {
                    let Some(entry) = entry else {
                        return Err("This card is no longer in the deck.".into());
                    };
                    let print = entry.printing_id.clone();
                    let dest = c.section(!side);
                    let limit = self.catalog.rules.limit(c, !side);
                    if d.copies(cid, dest) >= limit {
                        return Err("Copy limit reached in destination.".into());
                    }
                    d.adjust(c, zone, -1, i32::MAX);
                    d.adjust(c, dest, 1, limit);
                    if let Some(e) = d
                        .entries
                        .iter_mut()
                        .find(|e| e.card_number == cid && e.section == dest && e.quantity == 1)
                    {
                        e.printing_id = print
                    }
                }
                self.save(a, d)?;
                if cmd == "cover" {
                    a.invoke_show_toast("Deck cover updated".into(), ToastKind::Success);
                }
                if cmd == "move" {
                    self.pending_prints
                        .remove(&(self.record().id.clone(), cid.to_owned(), !side));
                }
                // The side-deck shortcut also uses "move" without opening an inspector.
                if a.get_dialog() == 3 {
                    a.invoke_dismiss();
                }
            }
            _ => return self.native(a, cmd, i),
        }
        Ok(())
    }
}
// The channel owns the result. A failed wake or a nested event loop can
// leave it there safely until the next housekeeping tick.
fn worker_finished(a: &App) -> impl FnOnce() + Send + 'static {
    let weak = a.as_weak();
    move || {
        let _ = weak.upgrade_in_event_loop(|a| a.invoke_poll_background(false));
    }
}

fn wire(a: &App, state: State) -> Rc<RefCell<State>> {
    a.on_active(active);
    a.on_same_folder(|left, right| left.trim().eq_ignore_ascii_case(right.trim()));
    a.on_deck_positions(|groups, columns, step| {
        let mut offsets = vec![0.0];
        let mut pos = 0.0;
        for (i, group) in groups.iter().enumerate() {
            if i > 0 {
                pos += 34.;
            }
            pos += (group.size as usize).div_ceil(columns.max(1) as usize) as f32 * step;
            offsets.push(pos);
        }
        items(offsets)
    });
    a.on_current_group(|positions, y| {
        (positions
            .iter()
            .take(positions.row_count().saturating_sub(1))
            .take_while(|p| *p <= y + 1.)
            .count() as i32
            - 1)
        .max(0)
    });
    let state = Rc::new(RefCell::new(state));
    let (shared, weak) = (state.clone(), a.as_weak());
    a.on_poll_background(move |maintenance| {
        let Some(a) = weak.upgrade() else { return };
        let Ok(mut s) = shared.try_borrow_mut() else {
            return;
        };
        if s.reset_requested {
            return;
        }
        let result = if maintenance {
            window::poll(&mut s, &a)
        } else {
            Ok(())
        };
        // A persistent background failure should only notify once per outage.
        let error = result.and_then(|_| s.poll(&a)).err();
        if s.panels.last_poll_error != error {
            if let Some(e) = &error {
                a.invoke_show_toast(e.as_str().into(), ToastKind::Error);
            }
            s.panels.last_poll_error = error;
        }
    });
    macro_rules! wire{
        ($handler:ident,|$s:ident,$app:ident $(,$arg:ident)*| $body:block)=>{{
            let weak=a.as_weak();let shared=state.clone();
            a.$handler(move|$($arg),*|{
                let $app=&weak.unwrap();
                let $s=&mut *shared.borrow_mut();
                let result:Result<()>=$body;
                if let Err(e)=result{$app.invoke_show_toast(e.into(), ToastKind::Error)}
            });
        }};
    }
    let (shared, weak) = (state.clone(), a.as_weak());
    a.on_monitor_scale(move |scale| {
        if let Some(a) = weak.upgrade() {
            let mut state = shared.borrow_mut();
            state.panels.scale = scale;
            state.apply_scale(&a);
        }
    });
    wire!(on_navigate, |s, a, screen| {
        s.navigate(a, screen);
        Ok(())
    });
    wire!(on_refresh, |s, a| {
        if matches!(a.get_screen(), 1 | 2) {
            s.render_results(a, 0.);
        } else {
            s.render(a, 0);
        }
        Ok(())
    });
    {
        let weak = a.as_weak();
        let shared = state.clone();
        a.on_drain_art(move || {
            let a = weak.unwrap();
            let s = shared.borrow();
            s.drain_view_art(&a);
            s.drain_warmup(&a, false);
            if a.get_grid_loading() {
                s.drain_art(&a);
            }
        });
        let weak = a.as_weak();
        let shared = state.clone();
        a.on_move_grid(move |top| shared.borrow().move_grid(&weak.unwrap(), top));
    }
    wire!(on_prepare_editor, |s, a, id| {
        s.prepare_editor(a, &id);
        Ok(())
    });
    wire!(on_request_preview, |s, a, id| {
        s.preview_card(a, &id);
        Ok(())
    });
    wire!(on_pick_stat, |s, a, field, anchor, to, dragged| {
        s.pick_stat(a, field, anchor, to, dragged);
        Ok(())
    });
    wire!(on_turn, |s, a, d| {
        let page = a.get_page() + d;
        if a.get_screen() == 0 {
            s.render(a, page);
        } else {
            s.turn_grid(a, page);
        }
        Ok(())
    });
    wire!(on_open_deck, |s, a, id| {
        s.open(a, &id);
        Ok(())
    });
    wire!(on_edit_name, |s, a, name, new| {
        let name = name.trim().to_string();
        if new {
            let folder = a.get_new_folder().trim().to_string();
            s.create(
                a,
                Deck {
                    name: if name.is_empty() {
                        "Untitled deck".into()
                    } else {
                        name
                    },
                    folder: (!folder.is_empty()).then(|| {
                        s.folder_list()
                            .into_iter()
                            .find(|v| v.eq_ignore_ascii_case(&folder))
                            .unwrap_or(folder)
                    }),
                    ..Default::default()
                },
            )
        } else if name.is_empty() {
            Err("Enter a deck name.".into())
        } else {
            let mut d = s.deck().clone();
            d.name = name;
            s.save(a, d).map(|()| a.set_dialog(0))
        }
    });
    wire!(on_adjust, |s, a, id, d| { s.adjust(a, &id, d) });
    let shared = state.clone();
    a.on_find_pilots(move |condition| {
        let state = shared.borrow();
        items(
            rules::matching_pilots(&state.catalog, &condition)
                .map(|c| ui::OptionRow {
                    label: format!("{} · {}", c.name, c.card_number).into(),
                    action: c.card_number.as_str().into(),
                })
                .collect(),
        )
    });
    wire!(on_inspect, |s, a, id| {
        s.inspect(a, &id, None);
        Ok(())
    });
    wire!(on_act, |s, a, cmd, i| { s.act(a, &cmd, i) });
    state
}
fn verify(s: &mut State, a: &App) -> Result<()> {
    let mut cases = 0;
    for r in &s.lib.decks {
        let t = exchange::LISTS.text(&r.deck, &s.catalog, 0, false);
        let back = exchange::LISTS.import(&t, &s.catalog, "Test")?.remove(0);
        assert!(rules::changes(&r.deck, &back) == ["Same card counts"]);
        let mut bad = r.deck.clone();
        bad.entries[0].quantity += 1;
        assert!(!Analysis::new(&s.catalog, &bad).legal());
        cases += 1;
    }
    let backup = exchange::backup(&s.lib)?;
    fs::write(s.profile.join("backup.json"), &backup).map_err(store::err)?;
    fs::write(s.profile.join("pull.json"), s.db.pull(0, 500)?.to_string()).map_err(store::err)?;
    fs::write(
        s.profile.join("state.json"),
        s.db.mirror_state("Native", "gcg-api-en@1")?.to_string(),
    )
    .map_err(store::err)?;
    assert_eq!(
        exchange::LISTS.import(&backup, &s.catalog, "Test")?.len(),
        s.lib.decks.len()
    );
    s.verify_view_art(a);
    s.navigate(a, 1);
    assert!(a.get_show_detail() && !a.get_detail().id.is_empty());
    for (list, detail) in [(false, true), (true, true), (false, false)] {
        a.set_card_list(list);
        a.set_show_detail(detail);
        s.move_grid(a, -1);
        let cols = a.get_card_columns() as usize;
        let pitch = a.get_pitch().max(1.);
        if list {
            assert_eq!(cols, 1);
        }
        for top in [0, 1, 2, 15, 17, 16, 120, 9999, 10, 0] {
            s.scroll_to(a, top as f32 * pitch);
            let grid = s.grid.borrow();
            let row = (-a.get_scroll_y() / pitch).floor() as usize;
            assert_eq!(a.get_top_row(), row as i32);
            let visible = ((a.get_card_viewport() - a.get_scroll_y()) / pitch).ceil() as usize;
            let cards = a.get_cards();
            for i in row * cols..(visible * cols).min(grid.results.len()) {
                let card = cards.row_data(i % cards.row_count()).unwrap();
                assert_eq!(card.id, s.catalog.cards[grid.results[i]].card_number);
                assert_eq!(card.row, (i / cols) as i32);
                assert_eq!(card.title, s.catalog.cards[grid.results[i]].name);
            }
        }
    }
    let id = a.get_cards().row_data(0).unwrap().id;
    s.inspect(a, &id, None);
    assert!(a.get_show_detail() && a.get_dialog() == 0 && a.get_detail().id == id);
    assert!(a.get_card_metadata().row_count() > 0);
    if a.get_print_count() > 1 {
        s.act(a, "card-print", 1)?;
        assert_eq!(a.get_print_index(), 1);
    }
    let next = s
        .catalog
        .cards
        .iter()
        .find(|c| c.card_number != id.as_str() && c.playable())
        .unwrap()
        .card_number
        .clone();
    a.set_query(next.clone().into());
    s.render_results(a, 0.);
    assert_eq!(a.get_detail().id, next);
    a.set_query(Default::default());
    s.render_results(a, 0.);
    s.act(a, "types", 1)?;
    assert!(a.get_filtered());
    let units = a.get_matches();
    s.act(a, "types", 2)?;
    assert!(a.get_matches() > units);
    s.act(a, "types", 0)?;
    s.act(a, "filters", 0)?;
    assert!(a.get_show_filters() && a.get_dialog() == 0 && !a.get_filtered());
    s.act(a, "card-sort", 4)?;
    assert!(!a.get_filtered());
    s.act(a, "colors", 1)?;
    assert!(a.get_filtered());
    s.act(a, "colors", 1)?;
    assert!(!a.get_filtered());
    for (text, active) in [("Clan", true), (" , ", false), ("", false)] {
        a.set_card_trait(text.into());
        s.act(a, "card-trait", 0)?;
        assert_eq!(a.get_filtered(), active);
    }
    let ap = a.get_card_strips().row_data(2).unwrap();
    let two = ap.cells.iter().position(|r| r.label == "2").unwrap() as i32;
    s.pick_stat(a, 2, two, two + 1, true);
    assert!(a.get_filtered() && a.get_matches() > 0);
    assert!(a.get_cards().iter().filter(|v| !v.id.is_empty()).all(|v| {
        s.catalog
            .card(&v.id)
            .is_some_and(|c| matches!(c.ap, Some(2 | 3)))
    }));
    a.set_query("Gundam".into());
    s.act(a, "clear", 0)?;
    assert!(!a.get_filtered() && a.get_query() == "Gundam");
    s.act(a, "filters", 0)?;
    s.native(a, "settings", 0)?;
    assert_eq!(a.get_screen(), 3);
    let section = a.get_settings_section();
    a.set_settings_section(3);
    s.act(a, "reset-data", 0)?;
    assert_eq!(a.get_dialog(), 52);
    for input in ["", "delete", "DELET", "DELETE "] {
        a.set_reset_code(input.into());
        assert!(s.act(a, "confirm-reset", 0).is_err());
    }
    a.set_reset_code("DELETE".into());
    a.set_update_busy(true);
    assert!(s.act(a, "confirm-reset", 0).is_err());
    a.set_update_busy(false);
    a.invoke_dismiss();
    assert!(s.act(a, "confirm-reset", 0).is_err());
    s.act(a, "reset-data", 0)?;
    assert!(a.get_reset_code().is_empty() && !s.reset_requested);
    a.invoke_dismiss();
    a.set_settings_section(section);
    let catalog_ptr = s.catalog.cards.as_ptr();
    let before_printings = s
        .catalog
        .cards
        .iter()
        .map(|c| c.variants.len())
        .sum::<usize>();
    let order = a.get_default_sort();
    s.native(a, "pref-sort", 3)?;
    assert_eq!(a.get_default_sort(), 3);
    s.native(a, "pref-sort", order as usize)?;
    let shown = a.get_sync_shown();
    s.native(a, "pref-sync", 0)?;
    assert_ne!(a.get_sync_shown(), shown);
    s.native(a, "pref-sync", 0)?;
    assert_eq!(a.get_sync_shown(), shown);
    let black = s.display.black;
    s.native(a, "pref-black", 0)?;
    assert_ne!(s.display.black, black);
    s.native(a, "pref-black", 0)?;
    assert_eq!(s.display.black, black);
    let art = s.display.art;
    s.native(a, "pref-artwork", 0)?;
    assert_ne!(s.display.art, art);
    s.navigate(a, 1);
    assert!(!a.get_cards().iter().any(|tile| tile.filled));
    s.native(a, "settings", 0)?;
    s.native(a, "pref-artwork", 0)?;
    assert_eq!(s.display.art, art);
    s.poll(a)?;
    assert_eq!(
        s.catalog.cards.as_ptr(),
        catalog_ptr,
        "Settings must not rebuild the card catalog"
    );
    assert_eq!(
        s.catalog
            .cards
            .iter()
            .map(|c| c.variants.len())
            .sum::<usize>(),
        before_printings
    );
    s.native(a, "import", 0)?;
    a.set_body(backup.into());
    s.native(a, "preview", 0)?;
    assert_eq!(a.get_options().row_count(), cases + 2);
    s.native(a, "choose", 1)?;
    assert_eq!(s.db.library()?.decks.len(), cases);
    a.set_body("2 GD01-001".into());
    s.native(a, "preview", 0)?;
    assert!(
        a.get_options()
            .row_data(2)
            .unwrap()
            .label
            .contains("2 main")
    );
    s.native(a, "choose", 1)?;
    s.navigate(a, 0);
    assert_eq!(a.get_screen(), 0);
    assert_eq!(a.get_matches(), cases as i32);
    s.act(a, "deck-actions", 0)?;
    let details = a
        .get_options()
        .iter()
        .position(|row| row.action == "organize")
        .expect("Deck details missing from library menu");
    s.act(a, "menu-pick", details as i32)?;
    assert_eq!(a.get_dialog(), 6);
    a.set_dialog(0);
    s.act(a, "library-select", 1)?;
    let legal = a.get_matches();
    s.act(a, "library-select", 2)?;
    assert_eq!(legal + a.get_matches(), cases as i32);
    s.act(a, "library-select", 0)?;
    let initial = s.lib.folder_layout();
    s.act(a, "new-folder", 0)?;
    a.set_first("Folder checks".into());
    s.act(a, "folder-pick", 0)?;
    s.act(a, "folder-pick", 1)?;
    assert_eq!(a.get_folder_picks(), 2);
    s.act(a, "folder", 0)?;
    assert!(a.get_undoable());
    s.act(a, "folders", 0)?;
    assert_eq!(a.get_folder_members(), 2);
    a.set_first("Folder renamed".into());
    s.act(a, "renameFolder", 0)?;
    assert_eq!(s.prefs.folder, "Folder renamed");
    s.deck_choices(a);
    let folder = a
        .get_send_folders()
        .iter()
        .position(|folder| folder.label == "Folder renamed")
        .expect("shared folder") as i32;
    s.act(a, "send-folder", folder)?;
    let picked = a.get_send_folders().row_data(folder as usize).unwrap();
    assert!(picked.selected && picked.count == 2);
    s.act(a, "send-folder", folder)?;
    assert_eq!(a.get_send_count(), 0);
    s.act(a, "folders", 0)?;
    s.act(a, "removeFolder", 0)?;
    assert_eq!(a.get_dialog(), 35);
    assert!(s.lib.folder_layout().names.contains("Folder renamed"));
    s.act(a, "removeFolder", 0)?;
    assert!(!s.lib.folder_layout().names.contains("Folder renamed"));
    s.act(a, "undo", 0)?;
    assert!(s.lib.folder_layout().names.contains("Folder renamed"));
    let restored = s.db.set_folders(&s.lib.folder_layout(), &initial)?;
    s.reload(a, restored);
    s.act(a, "library-select", 0)?;
    s.native(a, "sync", 0)?;
    assert_eq!(a.get_screen(), 4);
    s.act(a, "sync-help", 0)?;
    assert_eq!(a.get_dialog(), 41);
    s.act(a, "select-decks", 0)?;
    assert_eq!(a.get_dialog(), 42);
    s.act(a, "send-all", 0)?;
    assert_eq!(a.get_send_count(), cases as i32);
    assert!(a.get_send_choices().iter().all(|choice| choice.selected));
    assert!(a.get_send_folders().iter().all(|folder| folder.selected));
    s.act(a, "send-clear", 0)?;
    assert!(a.get_send_choices().iter().all(|choice| !choice.selected));
    assert!(a.get_send_folders().iter().all(|folder| !folder.selected));
    s.act(a, "send-picked", 0)?;
    assert_eq!(a.get_dialog(), 0);
    s.act(a, "send-choice", 0)?;
    assert_eq!(a.get_send_count(), 1);
    s.act(a, "send-choice", 0)?;
    assert_eq!(a.get_send_count(), 0);
    s.verify_sync_options(a)?;
    s.open(a, "prototype-0");
    let was_only = s.only;
    if !was_only {
        s.act(a, "deck-colors", 0)?;
    }
    assert!(a.get_only() && !a.get_filtered());
    s.act(a, "colors", 1)?;
    assert!(!a.get_only() && a.get_color_index() == 1 << 1);
    s.act(a, "deck-colors", 0)?;
    assert!(a.get_only() && a.get_color_index() == 0);
    s.act(a, "types", 1)?;
    assert!(a.get_only() && a.get_filtered());
    s.open(a, "prototype-1");
    assert!(!a.get_filtered());
    s.open(a, "prototype-2");
    s.open(a, "prototype-1");
    s.act(a, "closeTab", 0)?;
    assert_eq!(s.record().id, "prototype-2");
    s.act(a, "closeTab", 0)?;
    assert_eq!(s.record().id, "prototype-0");
    assert_eq!(a.get_open_tabs().row_count(), 1);
    assert!(a.get_only() && a.get_filtered());
    s.act(a, "types", 1)?;
    assert!(a.get_only() && !a.get_filtered());
    if !was_only {
        s.act(a, "deck-colors", 0)?;
    }
    // A one-color deck must still offer other colors. Only the first transition to
    // the color limit turns the filter on, and manually disabling it survives edits.
    assert_eq!(
        s.only,
        s.display.auto_colors
            && rules::colors(s.deck(), &s.catalog).len() >= s.catalog.rules.max_colors
    );
    let p = exchange::poster(s.deck(), &s.catalog, 0, &s.art_dir)?;
    assert_eq!(p.width(), 2160);
    p.save(s.profile.join("test-export.png"))
        .map_err(store::err)?;
    fs::write(
        s.profile.join("registration.html"),
        exchange::LISTS.sheet(s.deck(), &s.catalog, 0),
    )
    .map_err(store::err)?;
    let mut d = s.deck().clone();
    d.name = format!("Practice {}", now());
    d.notes = "before".into();
    s.create(a, d.clone())?;
    let id = s.record().id.clone();
    a.set_query("gundam".into());
    s.open(a, "prototype-0");
    s.open(a, &id);
    assert_eq!(a.get_query(), "gundam");
    a.set_query("".into());
    let other = s
        .catalog
        .cards
        .iter()
        .find(|c| {
            c.kind == "UNIT"
                && !c.colors.is_empty()
                && !c
                    .colors
                    .iter()
                    .any(|color| rules::colors(s.deck(), &s.catalog).contains(color.as_str()))
        })
        .map(|c| c.card_number.clone());
    if let Some(other) = other
        && s.display.auto_colors
        && s.catalog.rules.max_colors == 2
        && rules::colors(s.deck(), &s.catalog).len() == 1
    {
        s.adjust(a, &other, 1)?;
        assert!(s.only);
        s.act(a, "deck-colors", 0)?;
        s.adjust(a, &other, -1)?;
        s.adjust(a, &other, 1)?;
        assert!(!s.only);
        s.adjust(a, &other, -1)?;
    }
    s.act(a, "freeze", 0)?;
    let card = d.entries[0].card_number.clone();
    s.adjust(a, &card, -1)?;
    assert_eq!(s.deck().count("MAIN"), d.count("MAIN") - 1);
    s.act(a, "side", 0)?;
    s.adjust(a, &card, 1)?;
    s.act(a, "side", 0)?;
    assert_eq!(s.deck().count("CONSIDERING"), 1);
    let side_row = a
        .get_rows()
        .iter()
        .position(|c| c.in_side && c.id == card)
        .unwrap() as i32;
    s.act(a, "to-deck", side_row)?;
    assert_eq!(s.deck().count("CONSIDERING"), 0);
    assert_eq!(s.deck().count("MAIN"), d.count("MAIN"));
    s.adjust(a, &card, -1)?;
    s.adjust_in(a, &card, 1, true)?;
    s.act(a, "matches", 0)?;
    a.set_match_opponent("Practice".into());
    a.set_match_note("Kept opening hand".into());
    a.set_choice(1);
    s.act(a, "tools", 0)?;
    let details = a
        .get_options()
        .iter()
        .position(|row| row.action == "organize")
        .expect("Deck details missing from editor menu");
    s.act(a, "menu-pick", details as i32)?;
    assert_eq!(a.get_dialog(), 6);
    a.set_first("Discard this title".into());
    a.set_dialog(0);
    assert_eq!(a.get_match_opponent(), "Practice");
    assert_eq!(a.get_match_note(), "Kept opening hand");
    s.act(a, "tools", 0)?;
    s.act(a, "menu-pick", details as i32)?;
    a.set_second("Test folder".into());
    a.set_body("after".into());
    s.act(a, "apply", 0)?;
    s.act(a, "log", 0)?;
    let game = &s.deck().matches[0];
    assert_eq!(game.opponent, "Practice");
    assert_eq!(game.notes, "Kept opening hand");
    assert_eq!(game.went_first, Some(true));
    assert!(a.get_match_opponent().is_empty() && a.get_match_note().is_empty());
    assert_eq!(a.get_recent_results().row_data(9).unwrap(), "W");
    s.act(a, "section-action", 0)?;
    a.set_edit_order(2);
    s.act(a, "edit-game", 0)?;
    assert_eq!(s.deck().matches[0].went_first, Some(false));
    s.act(a, "section-action", 0)?;
    s.act(a, "edit-game", 1)?;
    assert!(s.deck().matches.is_empty());
    s.act(a, "undo", 0)?;
    assert_eq!(s.deck().matches.len(), 1);
    s.act(a, "versions", 0)?;
    assert!(!s.versions.is_empty());
    let rows = a.get_history_rows();
    assert_eq!(rows.row_count(), s.versions.len());
    assert!(s.show_history(a, Some(s.versions.len())).is_err());
    s.act(a, "section-action", 0)?;
    assert!(a.get_history_rows() == rows);
    assert!(a.get_version_deltas().row_count() > 0 && a.get_version_index() == 0);
    s.act(a, "restore", 0)?;
    assert_eq!(s.deck().count("MAIN"), d.count("MAIN"));
    assert_eq!(s.deck().count("CONSIDERING"), 0);
    assert_eq!(s.deck().matches[0].result, "WIN");
    assert_eq!(s.deck().notes, "after");
    s.act(a, "text", 0)?;
    a.set_body("not a valid list".into());
    s.act(a, "validate-list", 0)?;
    assert!(!a.get_list_problem().is_empty());
    assert!(s.act(a, "parse", 0).is_err());
    assert_eq!(s.deck().count("MAIN"), d.count("MAIN"));
    a.set_body(a.get_original_list());
    s.act(a, "validate-list", 0)?;
    assert!(a.get_list_problem().is_empty());
    s.act(a, "parse", 0)?;
    let reload = s.db.library()?;
    let saved = reload.decks.iter().find(|r| r.id == id).unwrap();
    assert_eq!(saved.deck.matches.len(), 1);
    assert_eq!(saved.deck.folder.as_deref(), Some("Test folder"));
    // A plain-text edit must preserve non-list data and an existing art choice.
    let mut with_art = s.deck().clone();
    with_art.tags = vec!["testing".into()];
    let card = s
        .catalog
        .cards
        .iter()
        .find(|c| c.playable() && c.kind != "RESOURCE" && c.variants.len() > 1)
        .unwrap();
    let number = card.card_number.clone();
    let printing = card.variants[1].0.clone();
    with_art.entries = vec![model::Entry {
        card_number: number.clone(),
        section: "MAIN".into(),
        quantity: 2,
        printing_id: None,
    }];
    s.save(a, with_art)?;
    s.inspect_in(a, &number, None, false);
    for index in [1, 0, 1] {
        s.act(a, "printing", index)?;
        let detail = a.get_detail();
        assert_eq!((a.get_dialog(), a.get_print_index()), (3, index));
        assert_eq!(detail.id, number);
        assert_eq!(detail.count, 2);
        assert!(!detail.in_side);
        let chosen = s.deck().entries[0].printing_id.as_deref().unwrap();
        assert!(detail.info.starts_with(chosen));
    }
    let saved = s.record().head.clone();
    s.act(a, "printing", 1)?;
    assert_eq!(s.record().head, saved);
    // A pending choice must stay local to this side until the first copy is added.
    s.inspect_in(a, &number, None, true);
    s.act(a, "printing", 1)?;
    assert_eq!((a.get_dialog(), a.get_print_index()), (3, 1));
    assert!(a.get_detail().in_side && a.get_detail().count == 0);
    assert_eq!(s.record().head, saved);
    a.invoke_dismiss_toast();
    s.act(a, "detail-inc", 0)?;
    assert!(a.get_detail().in_side && a.get_detail().count == 1);
    assert!(!a.get_toast_active());
    s.act(a, "detail-dec", 0)?;
    s.act(a, "detail-inc", 0)?;
    assert!(s.deck().entries.iter().any(
        |entry| entry.section == "CONSIDERING" && entry.printing_id.as_ref() == Some(&printing)
    ));
    assert_eq!(a.get_print_index(), 1);
    s.act(a, "printing", 0)?;
    assert_eq!((a.get_dialog(), a.get_print_index()), (3, 0));
    assert!(a.get_detail().in_side && a.get_detail().count == 1);
    a.set_dialog(0);
    s.adjust_in(a, &number, -1, true)?;
    s.inspect_in(a, &number, None, false);
    assert_eq!(a.get_print_index(), 1);
    a.set_dialog(0);
    s.act(a, "text", 0)?;
    a.set_body(format!("1 {number}").into());
    s.act(a, "parse", 0)?;
    assert_eq!(s.deck().tags, ["testing"]);
    assert_eq!(s.deck().entries[0].printing_id.as_ref(), Some(&printing));
    assert_eq!(s.deck().entries[0].quantity, 1);
    assert_eq!(s.deck().matches.len(), 1);
    // Moving a copy preserves the destination's printing, even when that
    // printing is implicit. A new destination inherits the source art.
    s.adjust_in(a, &number, 1, true)?;
    s.inspect_in(a, &number, None, false);
    s.act(a, "move", 0)?;
    assert_eq!(s.deck().copies(&number, "CONSIDERING"), 2);
    assert!(s.deck().entries[0].printing_id.is_none());
    s.inspect_in(a, &number, None, true);
    s.act(a, "printing", 1)?;
    s.act(a, "move", 0)?;
    s.adjust_in(a, &number, -1, true)?;
    assert_eq!(s.deck().entries[0].printing_id, Some(printing));
    assert_eq!(s.deck().entries[0].section, "MAIN");
    // Practice always uses Main, even with the browser targeting Side.
    let mut practice = s.deck().clone();
    practice.entries[0].quantity = 14;
    s.save(a, practice)?;
    s.side = true;
    s.act(a, "section", 2)?;
    s.act(a, "inspect-hand", 0)?;
    assert!(!a.get_detail().in_side);
    assert_eq!(a.get_print_index(), 1);
    a.set_dialog(0);
    s.act(a, "section-game", 2)?;
    let hand = a.get_hand();
    s.act(a, "section-game", 3)?;
    assert!(a.get_hand() == hand);
    assert_eq!(hand.row_count(), 6);
    s.adjust_in(a, &number, 1, true)?;
    assert_eq!(
        (a.get_hand().row_count(), a.get_shields().row_count()),
        (6, 6)
    );
    s.adjust_in(a, &number, -1, true)?;
    s.act(a, "inspect-shield", 0)?;
    assert!(a.get_practice_inspect());
    let before = s.record().head.clone();
    for command in ["printing", "detail-inc", "detail-dec", "cover", "move"] {
        s.act(a, command, 0)?;
        assert_eq!(s.record().head, before);
        assert_eq!(
            (a.get_hand().row_count(), a.get_shields().row_count()),
            (6, 6)
        );
    }
    a.set_dialog(0);
    s.adjust_in(a, &number, -1, false)?;
    assert_eq!(
        (a.get_hand().row_count(), a.get_shields().row_count()),
        (5, 0)
    );
    s.side = false;
    let mut unknown = s.deck().clone();
    unknown.entries[0].card_number = "QA-999".into();
    s.save(a, unknown.clone())?;
    assert_eq!(a.get_hand().row_count(), 5);
    assert_eq!(a.get_hand().row_data(0).unwrap().id, "QA-999");
    s.act(a, "section-game", 2)?;
    assert_eq!(a.get_shields().row_count(), 6);
    unknown.entries[0].quantity = 3;
    s.save(a, unknown)?;
    assert_eq!(
        (a.get_hand().row_count(), a.get_shields().row_count()),
        (0, 0)
    );
    s.act(a, "section", 0)?;
    s.adjust_in(a, "QA-999", -1, false)?;
    assert_eq!(s.deck().copies("QA-999", "MAIN"), 2);
    // Refreshing a changed deck must invalidate the comparison a user saw
    // before sync. An unrelated refresh should retain the selection.
    s.act(a, "versions", 0)?;
    s.act(a, "section-action", 0)?;
    s.reload(a, s.db.library()?);
    assert_eq!(a.get_version_index(), 0);
    let mut changed = s.deck().clone();
    changed.entries[0].quantity = 3;
    let incoming = s.db.save(s.record(), &changed, true)?;
    s.reload(a, incoming);
    assert_eq!(a.get_version_index(), -1);
    assert!(s.dialogs.version.is_none());
    assert!(s.act(a, "restore", 0).is_err());
    s.act(a, "section", 0)?;
    // Catalog changes can identify a previously unknown Main entry as a
    // resource. The minus button must still edit the row the user clicked.
    if let Some(resource) = s.catalog.cards.iter().find(|c| c.kind == "RESOURCE") {
        let number = resource.card_number.clone();
        let mut mixed = s.deck().clone();
        mixed.entries[0].card_number = number.clone();
        let mut separate = mixed.entries[0].clone();
        separate.section = "RESOURCE".into();
        mixed.entries.push(separate);
        s.save(a, mixed)?;
        s.act(a, "deck-dec", 0)?;
        assert_eq!(s.deck().copies(&number, "MAIN"), 2);
        assert_eq!(s.deck().copies(&number, "RESOURCE"), 3);
        let row = a.get_rows().row_data(0).unwrap();
        assert_eq!((row.count, row.limit), (2, 0));
    }
    s.act(a, "delete", 0)?;
    assert!(a.get_undoable());
    s.act(a, "undo", 0)?;
    s.open(a, &id);
    s.act(a, "delete", 0)?;
    s.navigate(a, 1);
    assert!(
        !a.get_undoable(),
        "Delete undo must not follow unrelated actions"
    );
    fs::write(s.profile.join("checks.txt"),format!("{cases} text round trips, draft rules, settings, multi-filter, per-tab state, import preview, backup, PNG and print sheet passed. Save, side, folder, match, version, restore, text import, reload, delete and undo passed. Catalog reuse, artwork toggle, main and side printing selection, printing and tag retention and missing-card decrements passed.")).map_err(|e|e.to_string())?;
    Ok(())
}
fn run(base: &Path) -> std::result::Result<(), Box<dyn std::error::Error>> {
    let start = std::time::Instant::now();
    let args: Vec<_> = std::env::args().collect();
    if args.get(1).map(String::as_str) == Some("--migrate") {
        return archive::migrate(base, &args[2..]).map_err(Into::into);
    }
    let flag = |k: &str| args.iter().any(|s| s == k);
    if flag("--prepare") {
        fs::create_dir_all(base)?;
        let data = catalog::fetch("")?;
        fs::write(base.join("catalog.json"), catalog::check(&data)?)?;
        return Ok(());
    }
    if flag("--bench") {
        model::benchmark(&Catalog::read(&base.join("catalog.json"))?, base)?;
        return Ok(());
    }
    // Keep Skia's DPI-aware text and transforms. Let Skia choose a GPU
    // surface and fall back to its CPU renderer when acceleration is unavailable.
    // SLINT_BACKEND=winit-skia-software remains an explicit override.
    #[cfg(windows)]
    if std::env::var_os("SLINT_BACKEND").is_none() {
        slint::BackendSelector::new()
            .backend_name("winit".into())
            .renderer_name("skia".into())
            .select()?;
    }
    let review = flag("--review");
    let launch_review = review && flag("--launch-review");
    let editor_timing = review && flag("--editor-timing");
    let frame_review = review && (flag("--frame-review") || editor_timing);
    let small = flag("--small");
    let scroll = flag("--scroll");
    let tools = flag("--tools");
    let probe = flag("--probe");
    let check = flag("--verify");
    let testing = review || probe || tools || check || scroll;
    let profile = base.join(if probe || tools || scroll {
        "native-benchmark"
    } else if review || check {
        "native-review"
    } else {
        "native-profile"
    });
    fs::create_dir_all(&profile)?;
    let guard = fs::OpenOptions::new()
        .create(true)
        .truncate(false)
        .write(true)
        .open(profile.join("app.lock"))?;
    guard
        .try_lock()
        .map_err(|_| "This Lock On profile is already open.")?;
    let previous = base.join("rust-profile/lock-on.db");
    let seed: Vec<Deck> = if testing {
        let seed_path = base.join("seed.json");
        if seed_path.is_file() {
            serde_json::from_slice(&fs::read(seed_path)?)?
        } else {
            serde_json::from_str(include_str!("../fixtures/seed.json"))?
        }
    } else {
        vec![]
    };
    let db = Store::open(&profile, &seed, (!testing).then_some(previous.as_path()))?;
    if !db.has_catalog()? {
        let src = base.join("catalog.json");
        let file: Value = if src.is_file() {
            serde_json::from_slice(&fs::read(src)?)?
        } else {
            serde_json::from_str(catalog::SAMPLE)?
        };
        catalog::install(&db, &file)?;
    }
    let storage_ready = start.elapsed();
    let sync = match sync::Sync::start(db.clone(), testing) {
        Ok(s) => Some(s),
        Err(e) if testing => return Err(e.into()),
        Err(e) => {
            fs::write(profile.join("sync-error.log"), e)?;
            None
        }
    };
    let sync_ready = start.elapsed();
    let lib = db.library()?;
    let (catalog, display) = catalog::load(&db)?;
    let prefs = if testing {
        Prefs::default()
    } else {
        fs::read(profile.join("tabs.json"))
            .ok()
            .and_then(|p| serde_json::from_slice(&p).ok())
            .unwrap_or_default()
    };
    let data_ready = start.elapsed();
    let mut state = State {
        views: HashMap::new(),
        tab_rows: Rc::new(VecModel::default()),
        updates: update::Updates::load(&db, base, testing),
        db,
        sync,
        art_dir: base.join("artwork"),
        panels: Default::default(),
        catalog,
        display,
        loaded_catalog: lib.catalog_generation,
        lib,
        library_index: Default::default(),
        profile,
        reset_requested: false,
        tab_save: Timer::default(),
        prefs,
        empty: Default::default(),
        current: 0,
        side: false,
        only: false,
        colors_applied: false,
        pending_prints: HashMap::new(),
        dialogs: Default::default(),
        versions: vec![],
        selected: 0,
        undo: None,
        undo_edit: None,
        editing_game: String::new(),
        game: Default::default(),
        filters: Default::default(),
        browsing_order: 0,
        images: Default::default(),
        grid: Default::default(),
        editor_warmup: Default::default(),
        page_images: Default::default(),
        detail_images: Default::default(),
        tour_images: Default::default(),
    };
    state
        .prefs
        .tabs
        .retain(|t| state.lib.decks.iter().any(|r| r.id == *t));
    if small {
        state.display.theme = "LIGHT".into();
    }
    let prefetch = state.warm();
    let a = App::new()?;
    a.set_open_tabs(state.tab_rows.clone().into());
    let save_window = window::bind(
        &a,
        probe || tools || scroll || frame_review,
        (!testing && !small).then_some(&state.db),
    );
    inspect::bind(&a);
    state.updates.present(&a);
    a.set_show_launch(!testing || launch_review);
    state.settings(&a)?;
    a.set_editor_width(state.prefs.editor_width);
    if small {
        a.window().set_size(slint::LogicalSize::new(990., 680.));
    }
    if review && !small {
        let size = if flag("--wide") {
            (1909., 1010.)
        } else {
            (1320., 828.)
        };
        a.window().set_size(slint::LogicalSize::new(size.0, size.1));
    }
    state.panels.scale = a.window().scale_factor();
    // Windows applies the initial zoom once the native monitor DPI is known.
    #[cfg(not(windows))]
    state.apply_scale(&a);
    let ui_ready = start.elapsed();
    if let Some(pending) = prefetch {
        // Only take covers already decoded during UI initialization. The
        // page will request any remaining artwork without blocking first paint.
        state.images.borrow_mut().drain(&pending);
    }
    let art_ready = start.elapsed();
    if (probe || tools) && state.lib.decks.len() != 6 {
        return Err("Expected six benchmark decks".into());
    }
    if check {
        verify(&mut state, &a)?;
        return Ok(());
    }
    let last = state.prefs.last.clone();
    match state.display.start.as_str() {
        "CARDS" => state.navigate(&a, 1),
        "LAST" if last == "cards" => state.navigate(&a, 1),
        "LAST" if last == "settings" => state.navigate(&a, 3),
        "LAST" if last == "sync" && a.get_sync_shown() => state.native(&a, "sync", 0)?,
        "LAST" if last == "sync" => state.navigate(&a, 0),
        "LAST" if !last.is_empty() => state.open(&a, &last),
        _ => state.render(&a, 0),
    }
    if !testing {
        state.weekly_check(&a)?;
        state.welcome(&a)?;
    }
    if launch_review {
        a.set_reduce_motion(flag("--reduced"));
    }
    if a.get_reduce_motion() {
        a.set_show_launch(false);
    }
    let state = wire(&a, state);
    let on_exit = state.clone();
    if probe || tools {
        let marker = base.join("rust-ready");
        let profile_path = base.join("startup-us.csv");
        let wired = start.elapsed();
        let mut ready = false;
        a.on_frame_presented(move || {
            if !ready {
                ready = true;
                fs::write(&marker, b"ready").unwrap();
                let stages = [
                    storage_ready,
                    sync_ready - storage_ready,
                    data_ready - sync_ready,
                    ui_ready - data_ready,
                    art_ready - ui_ready,
                    wired - art_ready,
                    start.elapsed() - wired,
                ];
                let _ = fs::write(
                    &profile_path,
                    format!(
                        "Storage,Sync,Catalog,UIWithArt,RemainingArt,Model,Frame\n{}",
                        stages.map(|d| d.as_micros().to_string()).join(",")
                    ),
                );
            }
        });
    }
    let tick = Timer::default();
    let weak = a.as_weak();
    if scroll {
        sweep::install(&a, state, &tick, base.join("native-benchmark"));
    } else if launch_review {
        sweep::launch_review(&a, &tick, base.to_owned(), start);
    } else if editor_timing {
        sweep::editor_timing(&a, &tick, base.to_owned());
    } else if frame_review {
        sweep::frames(&a, &tick, base.to_owned());
    } else if review && flag("--settings-review") {
        sweep::settings_review(&a, state, &tick, base.to_owned(), flag("--check-release"));
    } else if review && flag("--tab-review") {
        sweep::tab_review(&a, &tick, base.to_owned());
    } else if review && flag("--resize-review") {
        sweep::resize_review(&a, &tick, base.to_owned());
    } else if review && flag("--toast-review") {
        sweep::toast_review(&a, &tick, base.to_owned());
    } else if review && flag("--motion-review") {
        sweep::motion_review(&a, &tick, base.to_owned());
    } else if review {
        let review_card = args
            .iter()
            .find_map(|arg| arg.strip_prefix("--review-card=").map(str::to_owned));
        let mut step = if flag("--desktop-review") { 31 } else { 0 };
        let mut preview_ticks = 0;
        let mut rested = None;
        let mut original_print = None;
        let mut browse_ticks = 0;
        let mut navigation_ticks = 0;
        let mut wheel_ticks = 0;
        let mut waiting_on_animation = false;
        if step == 31 {
            a.invoke_open_deck("prototype-0".into());
            a.invoke_navigate(1);
            a.invoke_turn(a.get_pages());
        }
        let dir = if small {
            base.join("compact")
        } else {
            base.to_owned()
        };
        fs::create_dir_all(&dir)?;
        tick.start(
            slint::TimerMode::Repeated,
            Duration::from_millis(415),
            move || {
                let a = weak.unwrap();
                assert!(a.get_error().is_empty(), "{}", a.get_error());
                let names = [
                    "library",
                    "browse",
                    "editor",
                    "detail",
                    "search",
                    "hand",
                    "shields",
                    "draw",
                    "analysis",
                    "matches",
                    "versions",
                    "tools",
                    "folders",
                    "filters",
                    "new-deck",
                    "side",
                    "text",
                    "list",
                    "organize",
                    "tabs",
                    "view",
                    "settings",
                    "sync",
                    "import",
                    "export",
                    "qr",
                    "catalog",
                    "list-export",
                    "deck-grid",
                    "editor-scroll",
                    "catalog-scroll",
                    "catalog-last",
                    "card-list",
                    "card-sort",
                    "card-filters",
                    "general",
                    "appearance",
                    "settings-editor",
                    "settings-data",
                    "cards-restored",
                    "deck-list",
                    "panel-analysis",
                    "panel-test",
                    "panel-matches",
                    "panel-versions",
                    "sync-send",
                    "empty-library",
                    "welcome",
                    "tour-database",
                    "tour-decks",
                    "tour-cards",
                    "tour-sync",
                    "tour-settings",
                    "tour-finished",
                    "deck-menu",
                    "move-deck",
                    "folder-pick",
                    "folder-menu",
                    "folder-remove",
                    "sync-picker",
                    "sync-help",
                    "import-preview",
                    "text-validation",
                    "history-list",
                    "history-changes",
                    "image-preview",
                    "full-image",
                    "image-zoom",
                    "image-reset",
                    "paste-deck",
                    "update-progress",
                    "grid-resting",
                    "grid-hover",
                    "deck-hover",
                    "deck-end",
                    "color-options",
                    "color-filter",
                    "scrollbar-hover",
                    "tour-replay",
                    "tour-keyboard",
                    "tour-library",
                    "tour-catalog",
                    "tour-return",
                    "tour-practice",
                    "tour-full",
                    "tour-back",
                    "tour-themes",
                    "tour-sky",
                    "tour-twilight",
                    "tour-skip",
                ];
                if (step == 1 && a.get_loading()) || (step == 3 && a.get_detail_loading()) {
                    browse_ticks += 1;
                    assert!(browse_ticks < 40, "Browser artwork timed out");
                    return;
                }
                // One more tick outlasts the fade from card back to artwork.
                if matches!(step, 0 | 1 | 3) && rested != Some(step) {
                    rested = Some(step);
                    return;
                }
                // A software-rendered frame can outlast the review timer.
                // Measure spacing and hit targets after navigation settles.
                if matches!(step, 1 | 2 | 73 | 75) && a.get_page_drift() != 0. {
                    navigation_ticks += 1;
                    assert!(navigation_ticks < 10, "Page navigation did not settle");
                    return;
                }
                navigation_ticks = 0;
                // Slint animates wheel input. Wait for the expected rows before
                // recording them, even when the renderer skips a frame.
                if (step == 29 && a.get_top_row() < 1) || (step == 30 && a.get_top_row() <= 2) {
                    wheel_ticks += 1;
                    assert!(
                        wheel_ticks < 6,
                        "Wheel at step {step} did not scroll the catalog (offset {}, row {})",
                        a.get_scroll_y(),
                        a.get_top_row()
                    );
                    return;
                }
                wheel_ticks = 0;
                // Encoding the full PNG on step 65 can consume the next tick.
                if matches!(step, 5..=7 | 66) {
                    waiting_on_animation = !waiting_on_animation;
                    if waiting_on_animation {
                        return;
                    }
                }
                if step == 65 {
                    // Review mode has no housekeeping tick. Require the poster
                    // worker to wake the UI and deliver its result on its own.
                    if a.get_export_busy() || preview_ticks == 0 {
                        preview_ticks += 1;
                        assert!(preview_ticks < 80, "Image rendering timed out");
                        return;
                    }
                    let poster = a.get_export_picture();
                    assert_eq!(poster.size().width, 2160);
                    assert!(a.get_export_preview().size().width > 0);
                    let full = poster.to_rgba8().unwrap();
                    image::save_buffer(
                        dir.join("deck-export.png"),
                        full.as_bytes(),
                        full.width(),
                        full.height(),
                        image::ColorType::Rgba8,
                    )
                    .unwrap();
                }
                let pixels = a.window().take_snapshot().unwrap();
                image::save_buffer(
                    dir.join(format!(
                        "{}.png",
                        if step == 38 && a.get_dialog() == 52 {
                            "delete-data"
                        } else if original_print.is_some() {
                            "alternate-art"
                        } else if step == 7 && !a.get_reveal() {
                            "shields-hidden"
                        } else {
                            names[step]
                        }
                    )),
                    pixels.as_bytes(),
                    pixels.width(),
                    pixels.height(),
                    image::ColorType::Rgba8,
                )
                .unwrap();
                let act = |cmd: &str| a.invoke_act(cmd.into(), 0);
                let wheel = || {
                    sweep::pointer(&a, 112., 444., false);
                    a.window()
                        .dispatch_event(slint::platform::WindowEvent::PointerScrolled {
                            position: slint::LogicalPosition::new(112., 444.),
                            delta_x: 0.,
                            delta_y: -a.get_pitch() * 2.5,
                        })
                };
                let click = |x: f32, y: f32| {
                    use slint::platform::{PointerEventButton, WindowEvent};
                    let position = slint::LogicalPosition::new(x, y);
                    let button = PointerEventButton::Left;
                    for e in [
                        WindowEvent::PointerMoved { position },
                        WindowEvent::PointerPressed { position, button },
                        WindowEvent::PointerReleased { position, button },
                    ] {
                        a.window().dispatch_event(e);
                    }
                };
                let width = a
                    .window()
                    .size()
                    .to_logical(a.window().scale_factor())
                    .width;
                let view_x = width - 16. - (408.0_f32.min(width * 0.41) + 8.) - 76.;
                match step {
                    0 => {
                        click(152., 28.);
                        if let Some(id) = &review_card {
                            a.invoke_inspect(id.as_str().into());
                            assert_eq!(a.get_detail().id, id.as_str());
                        }
                    }
                    1 => a.invoke_open_deck("prototype-0".into()),
                    2 => {
                        assert!(a.get_deck_grid(), "New profiles open decks in grid view");
                        a.invoke_inspect(
                            review_card
                                .as_deref()
                                .map(Into::into)
                                .unwrap_or_else(|| a.get_rows().row_data(0).unwrap().id),
                        );
                    }
                    3 => {
                        let cx = width / 2.;
                        let cy = a
                            .window()
                            .size()
                            .to_logical(a.window().scale_factor())
                            .height
                            / 2.;
                        if a.get_print_count() > 1 {
                            let current = a.get_print_index();
                            // In targeted reviews also exercise a reprint, when available.
                            let candidate = if review_card.is_some() && a.get_print_count() > 2 {
                                2
                            } else {
                                1
                            };
                            let next =
                                original_print.unwrap_or(if current == 0 { candidate } else { 0 });
                            click(
                                cx - a.get_inspector_width() / 2. + 65.,
                                cy - a.get_inspector_height() / 2. + 132. + next as f32 * 120.,
                            );
                            assert_eq!((a.get_dialog(), a.get_print_index()), (3, next));
                            if original_print.take().is_none() {
                                original_print = Some(current);
                                if review_card.is_some() {
                                    a.window().dispatch_event(
                                        slint::platform::WindowEvent::PointerScrolled {
                                            position: slint::LogicalPosition::new(
                                                cx + 160.,
                                                cy + 20.,
                                            ),
                                            delta_x: 0.,
                                            delta_y: -700.,
                                        },
                                    );
                                }
                                return;
                            }
                        }
                        click(
                            cx + a.get_inspector_width() / 2. - 59.,
                            cy - a.get_inspector_height() / 2. + 40.,
                        );
                        assert_eq!(a.get_dialog(), 0);
                        if review_card.is_some() {
                            slint::quit_event_loop().unwrap();
                            return;
                        }
                        a.set_query("Gundam".into());
                        a.invoke_refresh();
                    }
                    4 => a.invoke_act("section".into(), 2),
                    5 => {
                        a.invoke_act("section-game".into(), 1);
                        assert!(a.get_redrawn());
                        a.invoke_act("section-game".into(), 2);
                        assert_eq!(a.get_shields().row_count(), 6);
                    }
                    6 => {
                        a.set_reveal(true);
                        a.invoke_act("section-game".into(), 3);
                        assert_eq!(a.get_hand().row_count(), 6);
                    }
                    7 if a.get_reveal() => {
                        a.set_reveal(false);
                        return;
                    }
                    7..=9 => a.invoke_act("section".into(), [1, 3, 4][step - 7]),
                    10 => click(width - 44., 128.),
                    11 => {
                        assert_eq!(a.get_dialog(), 5, "Editor More menu");
                        a.invoke_navigate(0);
                        act("new-folder");
                    }
                    12 => {
                        a.invoke_navigate(1);
                        act("filters");
                    }
                    13 => {
                        a.invoke_navigate(0);
                        act("new");
                    }
                    14 => {
                        a.invoke_open_deck("prototype-0".into());
                        act("toggle-view");
                        assert!(!a.get_deck_grid(), "Switch to list view for the side deck");
                        act("side");
                    }
                    15 => act("text"),
                    16 => {
                        a.invoke_navigate(0);
                        a.invoke_act("library-view".into(), 1);
                    }
                    17 => {
                        a.invoke_open_deck("prototype-0".into());
                        act("organize");
                    }
                    18 => {
                        a.set_dialog(0);
                        a.invoke_open_deck("prototype-1".into());
                    }
                    19 => {
                        a.invoke_navigate(0);
                        a.set_library_menu(true);
                    }
                    20 => act("settings"),
                    21 => act("sync"),
                    22 => act("import"),
                    23 => {
                        a.invoke_open_deck("prototype-0".into());
                        act("export");
                    }
                    24 => act("qr"),
                    25 => act("catalog"),
                    26 => act("list-export"),
                    27 => {
                        if a.get_side() {
                            act("side");
                        }
                        a.set_query("".into());
                        act("toggle-view");
                        assert!(a.get_deck_grid() && a.get_rows().row_count() > 0);
                    }
                    28 => wheel(),
                    29 => {
                        assert!(a.get_top_row() >= 1);
                        a.invoke_navigate(1);
                        assert!(
                            a.get_show_filters(),
                            "Filter drawer restored from earlier visit"
                        );
                        click(view_x - 164. + a.get_page_drift(), 96.);
                        assert!(!a.get_show_filters(), "Filters closed before scrolling");
                        a.invoke_turn(1);
                        wheel();
                    }
                    30 => {
                        assert!(a.get_top_row() > 2);
                        a.invoke_turn(a.get_pages());
                    }
                    31 => {
                        assert_eq!(a.get_page() + 1, a.get_pages());
                        a.set_scroll_y(0.);
                        click(view_x + 54., 96.);
                    }
                    32 => {
                        assert!(
                            a.get_card_list() && a.get_card_columns() == 1,
                            "List button"
                        );
                        click(view_x - 72., 96.);
                    }
                    33 => {
                        assert_eq!(a.get_card_menu(), 1, "Sort button");
                        click(view_x - 72., 146.);
                        click(view_x - 162., 96.);
                    }
                    34 => {
                        assert!(a.get_show_filters(), "Filters button");
                        click(338., 28.);
                    }
                    35..=37 => {
                        assert_eq!(a.get_screen(), 3, "Settings navigation");
                        assert_eq!(a.get_settings_section(), step as i32 - 35);
                        click(91., sweep::sidebar_row(step - 34));
                    }
                    38 => {
                        assert_eq!(a.get_settings_section(), 3);
                        if a.get_dialog() == 0 {
                            act("reset-data");
                            assert_eq!(a.get_dialog(), 52);
                            return;
                        }
                        assert_eq!(a.get_dialog(), 52);
                        a.invoke_dismiss();
                        click(157., 28.);
                    }
                    39 => {
                        assert!(
                            a.get_card_list() && a.get_show_filters() && a.get_screen() == 1,
                            "Cards list and filter state"
                        );
                        click(458., 28.);
                        if a.get_deck_grid() {
                            act("toggle-view");
                        }
                    }
                    40..=43 => {
                        assert_eq!(a.get_screen(), 2, "Named tab navigation");
                        if step == 41 {
                            assert_eq!(a.get_analysis_counts().row_count(), 3);
                            assert!(
                                a.get_cost_bars().row_count() > 0
                                    && a.get_type_shares().row_count() > 0
                            );
                        }
                        let i = step as f32 - 39.;
                        let pane = (width * 0.375).max(386.);
                        click(width - pane - 16. + (i + 0.5) * (pane - 24.) / 5., 172.);
                    }
                    44 => {
                        assert_eq!(a.get_editor_section(), 4);
                        click(231., 28.);
                        click(90., sweep::sidebar_row(1));
                        assert!(a.get_sync_sending(), "Send decks in Sync sidebar");
                    }
                    45 => {
                        assert_eq!(a.get_screen(), 4);
                        click(90., sweep::sidebar_row(0));
                        assert!(!a.get_sync_sending(), "Devices in Sync sidebar");
                        // Only replace the in-memory view in this isolated screenshot session.
                        let mut st = state.borrow_mut();
                        st.lib.decks.clear();
                        st.prefs.tabs.clear();
                        st.navigate(&a, 0);
                    }
                    46 => {
                        assert!(a.get_empty_library());
                        let mut st = state.borrow_mut();
                        st.db.set("welcomed", "false").unwrap();
                        st.welcome(&a).unwrap();
                    }
                    47..=52 => {
                        let i = step - 47;
                        assert_eq!(a.get_dialog(), 31);
                        assert_eq!(a.get_tour_stop(), i as i32);
                        assert_eq!(a.get_screen(), [0, 1, 0, 1, 4, 3][i]);
                        let height = a
                            .window()
                            .size()
                            .to_logical(a.window().scale_factor())
                            .height;
                        let (cx, cy) = (width / 2., height / 2.);
                        assert_eq!(a.get_tour_cards().row_count(), 3);
                        if i == 2 {
                            // Practice the last copy without changing a real deck.
                            assert_eq!(a.get_practice_copies(), 3);
                            click(cx + 139., cy - 94.);
                            assert_eq!(a.get_practice_copies(), 4);
                            click(cx - 29., cy - 94.);
                            assert_eq!(a.get_practice_copies(), 3);
                            assert!(state.borrow().lib.decks.is_empty());
                        }
                        click(cx + 238., cy + 196.);
                    }
                    53 => {
                        assert!(
                            a.get_empty_library() && a.get_dialog() == 0 && a.get_screen() == 0
                        );
                        {
                            let mut st = state.borrow_mut();
                            st.welcome(&a).unwrap();
                            assert_eq!(a.get_dialog(), 0, "Tour must only open once");
                            st.lib = st.db.library().unwrap();
                            st.navigate(&a, 0);
                        }
                        act("deck-actions");
                    }
                    54 => {
                        assert_eq!(a.get_dialog(), 5);
                        a.invoke_act("menu-pick".into(), 1);
                    }
                    55 => {
                        assert_eq!(a.get_dialog(), 34);
                        act("new-folder");
                        a.set_first("Practice".into());
                        act("folder-pick");
                    }
                    56 => {
                        assert_eq!(a.get_folder_picks(), 1);
                        act("folder");
                        act("folders");
                    }
                    57 => {
                        assert_eq!(a.get_dialog(), 8);
                        act("removeFolder");
                    }
                    58 => {
                        assert_eq!(a.get_dialog(), 35);
                        a.set_dialog(0);
                        act("undo");
                        act("sync");
                        act("select-decks");
                        act("send-choice");
                    }
                    59 => {
                        assert_eq!(a.get_dialog(), 42);
                        act("sync-help");
                    }
                    60 => {
                        assert_eq!(a.get_dialog(), 41);
                        act("import");
                        a.set_body("2 GD01-001".into());
                        act("preview");
                    }
                    61 => {
                        assert_eq!(a.get_dialog(), 29);
                        a.set_dialog(0);
                        a.invoke_open_deck("prototype-0".into());
                        act("text");
                        a.set_body("not a valid list".into());
                        act("validate-list");
                    }
                    62 => {
                        assert!(!a.get_list_problem().is_empty());
                        a.set_dialog(0);
                        act("freeze");
                        let mut st = state.borrow_mut();
                        let card = st.deck().entries[0].card_number.clone();
                        st.adjust(&a, &card, -1).unwrap();
                        st.act(&a, "versions", 0).unwrap();
                    }
                    63 => {
                        assert!(a.get_history_rows().row_count() > 0);
                        act("section-action");
                    }
                    64 => {
                        assert!(
                            a.get_version_index() == 0 && a.get_version_deltas().row_count() > 0
                        );
                        act("export");
                        act("image-preview");
                    }
                    65 => {
                        assert_eq!(a.get_dialog(), 51);
                        a.set_dialog(50);
                    }
                    66 => {
                        assert_eq!(a.get_image_zoom(), 1.);
                        click(width / 2., 280.);
                    }
                    67 => {
                        assert!(a.get_image_zoom() >= 2.49);
                        click(width / 2., 280.);
                    }
                    68 => {
                        assert_eq!(a.get_image_zoom(), 1.);
                        click(width - 36., 34.);
                        assert_eq!(a.get_dialog(), 51);
                        a.invoke_navigate(0);
                        act("new");
                        a.set_draft_name("Practice".into());
                        act("paste");
                        a.set_body("2 GD01-001".into());
                        act("read-import");
                    }
                    69 => {
                        assert!(a.get_dialog() == 18 && a.get_pasting_list());
                        // Exercise the download layout without contacting GitHub.
                        a.invoke_navigate(3);
                        a.set_settings_section(3);
                        a.set_update_action("".into());
                        a.set_update_busy(true);
                        a.set_update_status("Downloading update…".into());
                        a.set_update_progress(62);
                    }
                    70 => {
                        a.invoke_navigate(1);
                        a.invoke_restore_filters(false);
                        a.set_card_list(false);
                        a.set_reduce_motion(false);
                        a.invoke_refresh();
                    }
                    71 => sweep::pointer(&a, 72., 260., false),
                    72 => {
                        a.invoke_open_deck("prototype-0".into());
                        if !a.get_deck_grid() {
                            act("toggle-view");
                        }
                        a.set_deck_scroll(0.);
                        sweep::pointer(&a, width - 90., 285., false);
                    }
                    73 => sweep::check_deck_grid(&a, width),
                    74 => a.invoke_navigate(1),
                    75 => {
                        assert_eq!(a.get_color_index(), 0);
                        click(198., 140.);
                    }
                    76 | 77 => {
                        assert_eq!(a.get_color_index(), 1 << 5, "Purple color filter");
                        let height = a
                            .window()
                            .size()
                            .to_logical(a.window().scale_factor())
                            .height;
                        let right = if a.get_show_detail() {
                            view_x + 76.
                        } else {
                            width - 16.
                        };
                        let x = right - 7.;
                        let y = height - a.get_card_viewport() + 16.;
                        if step == 76 {
                            sweep::pointer(&a, x, y, false);
                        } else {
                            assert_eq!(
                                a.get_preview_slot(),
                                -1,
                                "Scrollbar triggered a card preview"
                            );
                            sweep::check_scrollbar(&a, x, y);
                            act("settings");
                            a.set_settings_section(0);
                        }
                    }
                    78..=89 => sweep::check_tour(&a, step - 78, click),
                    _ => unreachable!(),
                }
                step += 1;
            },
        );
    } else if tools {
        let dir = base.to_owned();
        let mut step = 0;
        tick.start(
            slint::TimerMode::Repeated,
            Duration::from_millis(450),
            move || {
                let a = weak.unwrap();
                if !dir.join("exercise").exists() || step > 6 {
                    return;
                }
                let mut st = state.borrow_mut();
                match step {
                    0 => st.navigate(&a, 1),
                    1 => st.open(&a, "prototype-0"),
                    2 => st.native(&a, "settings", 0).unwrap(),
                    4 => st.native(&a, "sync", 0).unwrap(),
                    3 | 5 => (),
                    _ => {
                        st.navigate(&a, 0);
                        fs::write(dir.join("exercised"), b"ready").unwrap();
                    }
                }
                step += 1;
            },
        );
    } else {
        tick.start(
            slint::TimerMode::Repeated,
            Duration::from_millis(950),
            move || {
                if let Some(a) = weak.upgrade() {
                    a.invoke_poll_background(true);
                }
            },
        );
    }
    a.run()?;
    if on_exit.borrow().reset_requested {
        // Stop accepting sync writes before clearing the profile. Do not save
        // window state or launch a pending automatic update after a reset.
        let mut state = on_exit.borrow_mut();
        drop(state.sync.take());
        if let Err(error) = reset::clear(&state.db, &state.profile) {
            rfd::MessageDialog::new()
                .set_title("Could not delete all data")
                .set_level(rfd::MessageLevel::Error)
                .set_description(format!(
                    "Your deck library was kept. Some temporary files may have been removed.\n\n{error}\n\nReopen Lock On to try again."
                ))
                .show();
        }
        return Ok(());
    }
    // Flush a rapid switch followed by Quit or Update. A reset above must
    // never recreate the cleared profile.
    if on_exit.borrow().tab_save.running() {
        let _ = on_exit.borrow().save_tabs();
    }
    // Update now quits the event loop directly, bypassing CloseRequested.
    save_window();
    if !testing {
        on_exit.borrow_mut().updates.on_exit();
    }
    Ok(())
}
fn main() {
    let base = std::env::var_os("LOCKON_LAB")
        .map(PathBuf::from)
        .unwrap_or_else(|| {
            let exe = std::env::current_exe().unwrap_or_default();
            let dir = exe.parent().unwrap_or_else(|| Path::new("."));
            if dir.join("data").is_dir() {
                return dir.join("data");
            }
            if dir.ends_with("target/release") || dir.ends_with("target/debug") {
                return dir.join("../../local");
            }
            PathBuf::from(std::env::var_os("LOCALAPPDATA").unwrap_or_default()).join("LockOnNative")
        });
    if let Err(err) = run(&base) {
        let _ = fs::write(base.join("error.log"), err.to_string());
        eprintln!("{err}");
        std::process::exit(1);
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn deck_grid_defaults_independently_of_library_view() {
        let fresh = Prefs::default();
        assert!(fresh.deck_grid);
        assert!(!fresh.grid);
        let legacy: Prefs = serde_json::from_str(r#"{"grid":false,"sort":2}"#).unwrap();
        assert!(legacy.deck_grid);
        assert!(!legacy.grid);
        assert_eq!(legacy.sort, 2);
    }

    #[test]
    fn saved_deck_view_survives_reload() {
        for deck_grid in [false, true] {
            let prefs = Prefs {
                deck_grid,
                grid: !deck_grid,
                ..Prefs::default()
            };
            let saved = serde_json::to_vec(&prefs).unwrap();
            let restored: Prefs = serde_json::from_slice(&saved).unwrap();
            assert_eq!(restored.deck_grid, deck_grid);
            assert_eq!(restored.grid, !deck_grid);
        }
    }

    #[test]
    fn practice_sequence() {
        let mut p = Practice {
            hand: (0..5).map(|i| i.to_string()).collect(),
            pile: (5..50).map(|i| i.to_string()).collect(),
            ..Default::default()
        };
        p.play("mulligan");
        p.play("mulligan");
        assert_eq!(p.hand[0], "5");
        assert_eq!(&p.pile[40], "0");
        p.play("keep");
        p.play("keep");
        assert_eq!(p.shields[0], "10");
        assert_eq!(p.pile.len(), 39);
        p.play("draw");
        assert_eq!(p.hand[5], "16");
        assert_eq!(p.pile.len(), 38);
        for _ in 0..60 {
            p.play("draw")
        }
        assert_eq!(p.hand.len(), 44);
        assert_eq!(p.draws, 39);
    }
}

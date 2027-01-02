//! Deck tabs, navigation and per-tab view state.
use super::*;

#[derive(Clone, Copy, Default)]
pub(super) struct DeckAnchor {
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
    pub(super) fn capture(a: &App) -> Self {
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
    pub(super) fn restore(self, a: &App) {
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
pub(super) struct TabState {
    list: bool,
    details: bool,
    show_filters: bool,
    selected_card: slint::SharedString,
    printing: usize,
    deck_anchor: DeckAnchor,
    query: slint::SharedString,
    pub(super) color: i32,
    kind: i32,
    pub(super) scroll: f32,
    filters: [String; 7],
    pub(super) order: usize,
    side: bool,
    pub(super) only: bool,
    pub(super) colors_applied: bool,
}

impl State {
    // Insert and remove individual rows so Slint keeps each surviving tab's
    // hover, position and animation. Artwork and count refreshes do no work here.
    pub(super) fn refresh_tabs(&self, a: &App) {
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
    // Only view preferences can wait. Deck edits still commit before the UI
    // acknowledges them. Restarting the timer replaces any older snapshot.
    pub(super) fn remember(&self) {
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
    pub(super) fn save_tabs(&self) -> Result<()> {
        let data = serde_json::to_vec(&self.prefs).map_err(store::err)?;
        store::replace_file(&self.profile.join("tabs.json"), &data)
            .map_err(|e| format!("Could not save deck preferences. {e}"))?;
        // A successful explicit change supersedes any queued navigation.
        self.tab_save.stop();
        Ok(())
    }
    pub(super) fn navigate(&mut self, a: &App, screen: i32) {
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
    pub(super) fn open(&mut self, a: &App, id: &str) {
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
    pub(super) fn apply_deck_colors(&mut self, a: &App) {
        if self.display.auto_colors
            && !self.colors_applied
            && rules::colors(self.deck(), &self.catalog).len() >= self.catalog.rules.max_colors
        {
            self.colors_applied = true;
            self.only = true;
            a.set_color_index(0);
        }
    }
}

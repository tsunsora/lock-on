//! Saving edits, selecting printings and keeping the practice hand in sync.
use super::*;

impl State {
    pub(super) fn reload(&mut self, a: &App, lib: Library) {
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
    pub(super) fn save(&mut self, a: &App, deck: Deck) -> Result<()> {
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
    pub(super) fn offer_undo(&mut self, a: &App, old: Deck, notice: &str) {
        self.undo_edit = Some((self.record().head.clone(), old));
        a.invoke_show_toast(notice.into(), ToastKind::Undo);
    }
    pub(super) fn create(&mut self, a: &App, d: Deck) -> Result<()> {
        let id = self.db.import(&[d])?;
        self.lib = self.db.library()?;
        self.open(a, &id);
        Ok(())
    }
    pub(super) fn inspect(&mut self, a: &App, id: &str, index: Option<usize>) {
        self.inspect_in(a, id, index, self.side)
    }
    pub(super) fn inspect_in(&mut self, a: &App, id: &str, index: Option<usize>, side: bool) {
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
    pub(super) fn adjust(&mut self, a: &App, id: &str, delta: i32) -> Result<()> {
        self.adjust_in(a, id, delta, self.side)
    }
    pub(super) fn adjust_in(&mut self, a: &App, id: &str, delta: i32, side: bool) -> Result<()> {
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
    pub(super) fn game(&mut self, a: &App, cmd: &str) {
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
}

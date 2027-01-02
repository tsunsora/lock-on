//! Commands from the desktop menus and controls.
use super::*;
use navigation::DeckAnchor;

impl State {
    pub(super) fn folder_list(&self) -> Vec<String> {
        self.lib
            .folders
            .iter()
            .chain(self.lib.decks.iter().filter_map(|r| r.deck.folder.as_ref()))
            .cloned()
            .collect::<BTreeSet<_>>()
            .into_iter()
            .collect()
    }
    pub(super) fn act(&mut self, a: &App, cmd: &str, index: i32) -> Result<()> {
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

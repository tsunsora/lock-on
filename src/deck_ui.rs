//! Library menus, reversible folder edits and the in-place version comparison.
use super::*;
use store::Folders;

#[derive(Default)]
pub(super) struct Dialogs {
    picked: BTreeSet<String>,
    pub conflicts: Vec<Version>,
    pub undo: Option<(Folders, Folders)>,
    pub version: Option<usize>,
}

impl State {
    pub(super) fn menu(&self, a: &App) {
        let mut choices = Vec::new();
        if self.record().conflict {
            choices.push(row("Review versions", "conflict"));
        }
        if a.get_screen() == 0 {
            choices.extend([
                row("Rename", "rename"),
                row("Move to folder", "move-folder"),
                row("Deck details", "organize"),
                row("Duplicate", "duplicate"),
                row("Export", "export"),
                row("Delete", "delete"),
            ]);
        } else {
            choices.push(row("Deck details", "organize"));
            choices.push(row("Edit as text", "text"));
        }
        lines(a, choices);
        a.set_heading(self.deck().name.as_str().into());
        a.set_dialog(5);
    }
    fn folder_choices(&self, a: &App) {
        a.set_folder_choices(items(
            self.lib
                .decks
                .iter()
                .map(|r| {
                    row(
                        &r.deck.name,
                        if self.dialogs.picked.contains(&r.id) {
                            "selected"
                        } else {
                            ""
                        },
                    )
                })
                .collect(),
        ));
        a.set_folder_picks(self.dialogs.picked.len() as i32);
    }
    pub(super) fn start_folder(&mut self, a: &App, preselect: bool) {
        self.dialogs.picked.clear();
        if preselect {
            self.dialogs.picked.insert(self.record().id.clone());
        }
        self.folder_choices(a);
        a.set_first("".into());
        a.set_dialog(33);
    }
    fn update_folders(
        &mut self,
        a: &App,
        next: Folders,
        notice: &str,
        selected: Option<&str>,
    ) -> Result<()> {
        let before = self.lib.folder_layout();
        if next == before {
            a.set_dialog(0);
            return Ok(());
        }
        let lib = self.db.set_folders(&before, &next)?;
        self.undo = None;
        self.undo_edit = None;
        self.dialogs.undo = Some((next, before));
        if let Some(folder) = selected {
            self.prefs.filter = 0;
            self.prefs.folder = folder.into();
            a.set_library_scroll(0.);
            self.remember();
        }
        self.reload(a, lib);
        a.set_dialog(0);
        a.invoke_show_toast(notice.into(), ToastKind::Undo);
        Ok(())
    }
    pub(super) fn move_folder(&mut self, a: &App, to: &str) -> Result<()> {
        let mut layout = self.lib.folder_layout();
        let dest = to.trim();
        let folder = (!dest.is_empty()).then(|| {
            layout
                .names
                .iter()
                .find(|n| n.eq_ignore_ascii_case(dest))
                .cloned()
                .unwrap_or_else(|| dest.into())
        });
        layout.names.extend(folder.clone());
        layout.assignments.insert(self.record().id.clone(), folder);
        self.update_folders(a, layout, "Deck moved", None)
    }
    pub(super) fn folder_action(&mut self, a: &App, cmd: &str, i: usize) -> Result<()> {
        let mut next = self.lib.folder_layout();
        let input = a.get_first().trim().to_string();
        let old = self.prefs.folder.clone();
        match cmd {
            "folders" => {
                if self.prefs.filter == 3 || !next.names.contains(&old) {
                    return Ok(());
                }
                let n = next
                    .assignments
                    .values()
                    .filter(|d| d.as_deref() == Some(&old))
                    .count();
                a.set_folder_members(n as i32);
                a.set_first(old.into());
                a.set_dialog(8);
            }
            "folder-pick" => {
                if let Some(r) = self.lib.decks.get(i) {
                    if !self.dialogs.picked.remove(&r.id) {
                        self.dialogs.picked.insert(r.id.clone());
                    }
                    self.folder_choices(a);
                }
            }
            "move-folder" => {
                a.set_first(self.deck().folder.clone().unwrap_or_default().into());
                a.set_move_origin(a.get_first());
                a.set_heading(self.deck().name.as_str().into());
                a.set_dialog(34);
            }
            "move-here" => return self.move_folder(a, &input),
            "folder" | "renameFolder" => {
                if input.is_empty() {
                    return Err("Enter a folder name.".into());
                }
                if next
                    .names
                    .iter()
                    .any(|n| n.eq_ignore_ascii_case(&input) && (cmd == "folder" || n != &old))
                {
                    return Err("A folder with that name already exists.".into());
                }
                if cmd == "renameFolder" && !next.names.remove(&old) {
                    return Err("Folder no longer available.".into());
                }
                next.names.insert(input.clone());
                for (id, dest) in &mut next.assignments {
                    if if cmd == "folder" {
                        self.dialogs.picked.contains(id)
                    } else {
                        dest.as_ref() == Some(&old)
                    } {
                        *dest = Some(input.clone());
                    }
                }
                self.update_folders(
                    a,
                    next,
                    if cmd == "folder" {
                        "Folder created"
                    } else {
                        "Folder renamed"
                    },
                    Some(&input),
                )?;
            }
            "removeFolder" => {
                if a.get_dialog() != 35 {
                    a.set_dialog(35);
                    return Ok(());
                }
                if self.prefs.filter == 3 || !next.names.remove(&old) {
                    return Err("Folder no longer available.".into());
                }
                for folder in next
                    .assignments
                    .values_mut()
                    .filter(|v| v.as_deref() == Some(&old))
                {
                    *folder = None;
                }
                self.update_folders(a, next, "Folder removed", Some(""))?;
            }
            _ => return Err("Unknown folder action".into()),
        }
        Ok(())
    }
    pub(super) fn undo_folder(&mut self, a: &App) -> Result<()> {
        let Some((after, before)) = self.dialogs.undo.as_ref() else {
            return Ok(());
        };
        let lib = self.db.set_folders(after, before)?;
        if !before.names.contains(&self.prefs.folder) && self.prefs.filter != 3 {
            self.prefs.folder.clear();
        }
        self.dialogs.undo = None;
        self.remember();
        self.reload(a, lib);
        a.invoke_show_toast("Restored".into(), ToastKind::Success);
        Ok(())
    }
    pub(super) fn text_input(&self, a: &App) -> Result<Deck> {
        let mut decks =
            exchange::LISTS.edit_list(&a.get_body(), &self.catalog, &self.deck().name)?;
        if decks.len() != 1 {
            return Err("Use Import for multiple decks.".into());
        }
        let parsed = decks.remove(0);
        store::validate(&parsed)?;
        Ok(parsed)
    }

    pub(super) fn compare(&self, from: &Deck, to: &Deck) -> Vec<ui::Delta> {
        rules::card_changes(from, to)
            .map(|(zone, id, old, new)| {
                let section = match zone {
                    "CONSIDERING" => "Side",
                    "RESOURCE" => "Resource",
                    _ => "Main",
                };
                let title = self.catalog.card(id).map_or(id, |c| &c.name);
                ui::Delta {
                    title: title.into(),
                    sub: format!("{section} · {id}").into(),
                    change: if old == new {
                        "Art".into()
                    } else {
                        format!("{old} → {new}").into()
                    },
                    added: new > old,
                }
            })
            .collect()
    }
    fn history_rows(&self) -> Vec<ui::HistoryRow> {
        fn counts(d: &Deck) -> HashMap<(&str, &str), i32> {
            d.entries
                .iter()
                .map(|e| ((e.section.as_str(), e.card_number.as_str()), e.quantity))
                .collect()
        }
        let n = self.versions.len();
        let mut rows = Vec::with_capacity(n);
        let mut new = self
            .versions
            .first()
            .map(|v| counts(&v.deck))
            .unwrap_or_default();
        for (i, v) in self.versions.iter().enumerate() {
            let meta = if let Some(previous) = self.versions.get(i + 1) {
                let before = &previous.deck;
                let old = counts(before);
                let added: i32 = new
                    .iter()
                    .map(|(k, q)| (*q - old.get(k).copied().unwrap_or(0)).max(0))
                    .sum();
                let removed: i32 = old
                    .iter()
                    .map(|(k, q)| (*q - new.get(k).copied().unwrap_or(0)).max(0))
                    .sum();
                new = old;
                let mut info = if added + removed == 0 {
                    "Same cards".into()
                } else {
                    format!("+{added}  −{removed} vs previous")
                };
                if before.name != v.deck.name {
                    info.push_str(" · Renamed");
                }
                info
            } else {
                "Created".into()
            };
            rows.push(ui::HistoryRow {
                title: format!("Version {} · {}", n - i, v.time).into(),
                sub: format!("{} cards · {meta}", v.deck.count("MAIN")).into(),
                local: v.local,
            });
        }
        rows
    }
    pub(super) fn show_history(&mut self, a: &App, selected: Option<usize>) -> Result<()> {
        if selected.is_none() {
            self.versions = match self.db.versions(&self.record().id, false) {
                Ok(versions) => versions,
                Err(error) => {
                    // A failed reload must not leave another deck's revisions actionable.
                    self.versions.clear();
                    self.dialogs.version = None;
                    a.set_history_rows(Default::default());
                    a.set_version_deltas(Default::default());
                    a.set_version_index(-1);
                    a.set_editor_section(0);
                    return Err(error);
                }
            };
            a.set_history_rows(items(self.history_rows()));
        }
        let d = self.deck();
        let n = self.versions.len();
        let mut changes = Vec::new();
        if let Some(i) = selected {
            let v = self.versions.get(i).ok_or("Version no longer available.")?;
            changes = self.compare(d, &v.deck);
            a.set_version_title(format!("Version {} · {}", n - i, v.time).into());
        } else if let Some(last) = self.versions.first() {
            changes = self.compare(&last.deck, d);
        }
        a.set_version_deltas(items(changes));
        a.set_version_index(selected.map_or(-1, |i| i as i32));
        self.dialogs.version = selected;
        a.set_editor_section(4);
        a.set_dialog(0);
        Ok(())
    }
}

//! Native checks run by --verify in a scratch profile.
use super::*;

pub(super) fn verify(s: &mut State, a: &App) -> Result<()> {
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

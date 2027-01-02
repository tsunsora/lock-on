//! Full screenshot walkthrough and focused card inspection for --review.
use super::*;

pub(super) fn walkthrough(
    a: &App,
    state: Rc<RefCell<State>>,
    tick: &Timer,
    base: &Path,
    args: &[String],
    small: bool,
) -> std::io::Result<()> {
    let weak = a.as_weak();
    let review_card = args
        .iter()
        .find_map(|arg| arg.strip_prefix("--review-card=").map(str::to_owned));
    let mut step = if args.iter().any(|arg| arg == "--desktop-review") {
        31
    } else {
        0
    };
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
                                        position: slint::LogicalPosition::new(cx + 160., cy + 20.),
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
                    assert!(a.get_empty_library() && a.get_dialog() == 0 && a.get_screen() == 0);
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
                    assert!(a.get_version_index() == 0 && a.get_version_deltas().row_count() > 0);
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
    Ok(())
}

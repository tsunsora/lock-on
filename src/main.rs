#![cfg_attr(windows, windows_subsystem = "windows")]
use cards::CardTile;
use deck_core::{abilities, catalog_format, model, practice, rules, transfer};
use desktop::PresentAnalysis;
mod actions;
mod archive;
mod art;
mod cards;
mod catalog;
mod editing;
mod events;
mod exchange;
mod grid;
mod inspect;
mod navigation;
mod panels;
mod store;
mod sweep;
mod sync;
mod theme;
mod ui {
    slint::include_modules!();
}
mod verify;
mod view_art;
mod window;
use events::{wire, worker_finished};
use navigation::TabState;
use verify::verify;
use view_art::{Batch, Slot};
mod deck_ui;
mod desktop;
use model::{COLORS, Card, Catalog, Deck, Game, TYPES};
mod release;
mod render;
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

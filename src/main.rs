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
mod review;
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
        review::walkthrough(&a, state, &tick, base, &args, small)?;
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

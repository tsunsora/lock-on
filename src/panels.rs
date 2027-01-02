use super::*;
use std::sync::mpsc::{self, Receiver, TryRecvError};
use store::err;

const THEMES: [&str; 3] = ["SYSTEM", "LIGHT", "DARK"];
const START: [&str; 3] = ["DECKS", "CARDS", "LAST"];
const SIZES: [&str; 4] = ["SMALL", "DEFAULT", "LARGE", "LARGER"];
const MOTION: [&str; 3] = ["SYSTEM", "REDUCED", "FULL"];
const STYLES: [&str; 4] = ["TONAL_SPOT", "NEUTRAL", "VIBRANT", "EXPRESSIVE"];
// Indices are shared with the browser's comparators, not the menu's visual order.
const SORT: [&str; 7] = ["NUMBER", "LEVEL", "COST", "NAME", "AP", "HP", "NEWEST"];
const SWATCHES: [&str; 7] = [
    "", "6750A4", "0061A4", "386A20", "8C4A60", "9C4146", "765A00",
];

fn selected(options: &[&str], value: &str, fallback: i32) -> i32 {
    options
        .iter()
        .position(|&v| v == value)
        .map_or(fallback, |i| i as i32)
}

fn hex_color(text: &str) -> Option<String> {
    let raw = text.trim();
    let code = raw.strip_prefix('#').unwrap_or(raw);
    (code.len() == 6 && code.bytes().all(|v| v.is_ascii_hexdigit()))
        .then(|| code.to_ascii_uppercase())
}

pub(super) fn system_reduces_motion() -> bool {
    #[cfg(windows)]
    {
        const SPI_GETCLIENTAREAANIMATION: u32 = 0x1042;
        #[link(name = "user32")]
        unsafe extern "system" {
            fn SystemParametersInfoW(action: u32, param: u32, value: *mut i32, flags: u32) -> i32;
        }
        let mut enabled = 1;
        // SAFETY: SPI_GETCLIENTAREAANIMATION only writes a BOOL to the supplied pointer.
        let ok = unsafe { SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, &mut enabled, 0) };
        ok != 0 && enabled == 0
    }
    #[cfg(not(windows))]
    false
}

// Validate once before showing the preview. Install exactly the bytes that
// passed validation, without reparsing the catalog on the UI thread.
struct CatalogPreview {
    file: Value,
    encoded: String,
}
impl CatalogPreview {
    fn new(file: Value) -> Result<Self> {
        let encoded = catalog::check(&file)?;
        Ok(Self { file, encoded })
    }
}

enum Work {
    Catalog(CatalogPreview, String),
    Poster(SharedPixelBuffer<Rgba8Pixel>, SharedPixelBuffer<Rgba8Pixel>),
    Checked(String),
    // An automatic check has nothing to say when it fails or finds no update.
    Quiet,
    Artwork(String),
}
#[derive(Default)]
pub struct Panels {
    pub(super) review_exports: Option<PathBuf>,
    pub(super) last_poll_error: Option<String>,
    pub scale: f32,
    renamed: bool,
    job: Option<Receiver<Result<Work>>>,
    download: Option<(CatalogPreview, String)>,
    preview: Option<String>,
    incoming: Vec<Deck>,
    archive: Option<String>,
    catalog_origin: String,
    poster: Option<SharedPixelBuffer<Rgba8Pixel>>,
    order: i32,
    address: usize,
    devices: Vec<(String, String, bool)>,
    sending: BTreeSet<String>,
    peer: usize,
    pick_target: bool,
    request: String,
    pending: String,
    link: String,
    notice: String,
}
fn bitmap(a: &App, img: image::RgbImage) {
    let b = image::DynamicImage::ImageRgb8(img).into_rgba8();
    a.set_picture(Image::from_rgba8(
        SharedPixelBuffer::<Rgba8Pixel>::clone_from_slice(b.as_raw(), b.width(), b.height()),
    ));
}
fn plural(n: usize, noun: &str) -> String {
    format!("{n} {noun}{}", if n == 1 { "" } else { "s" })
}
fn review_import(a: &App, decks: &[Deck], summary: String) {
    let mut rows = vec![
        row(summary, "Import copies"),
        row("Return to the import form", "Back"),
    ];
    rows.extend(decks.iter().map(|d| {
        row(
            format!(
                "{}  ·  {} main  ·  {} side  ·  {} matches",
                d.name,
                d.count("MAIN"),
                d.count("CONSIDERING"),
                d.matches.len()
            ),
            "",
        )
    }));
    lines(a, rows);
    a.set_import_archive(false);
    show(a, "Review import", 29)
}
fn newer_catalog(db: &store::Store, current: u64) -> Result<bool> {
    let changed = catalog::newer(current)?;
    db.set("catalogChecked", &store::now().to_string())?;
    db.set("catalogUpdate", if changed { "true" } else { "false" })?;
    Ok(changed)
}
fn save(path: &str, bytes: impl AsRef<[u8]>, a: &App) -> Result<()> {
    if let Some(dest) = rfd::FileDialog::new().set_file_name(path).save_file() {
        fs::write(dest, bytes).map_err(err)?;
        a.invoke_show_toast("Saved to disk".into(), ToastKind::Success);
    }
    Ok(())
}
fn file() -> Result<Option<String>> {
    rfd::FileDialog::new()
        .pick_file()
        .map(|path| {
            if fs::metadata(&path).map_err(err)?.len() > 32 * 1024 * 1024 {
                return Err("File exceeds 32 MiB".into());
            }
            fs::read_to_string(path)
                .map(|s| s.trim_start_matches('\u{feff}').to_owned())
                .map_err(err)
        })
        .transpose()
}
fn show(a: &App, title: &str, id: i32) {
    a.set_heading(title.into());
    a.set_dialog(id)
}
impl State {
    fn work(&mut self, a: &App, job: impl FnOnce() -> Result<Work> + Send + 'static) -> Result<()> {
        if self.panels.job.is_some() {
            return Err("Another task is running.".into());
        }
        self.start_job(a, job);
        a.invoke_show_toast("Working…".into(), ToastKind::Working);
        a.set_dialog(0);
        Ok(())
    }
    fn start_job(&mut self, a: &App, job: impl FnOnce() -> Result<Work> + Send + 'static) {
        let (tx, rx) = mpsc::channel();
        let notify = worker_finished(a);
        std::thread::spawn(move || {
            if tx.send(job()).is_ok() {
                notify();
            }
        });
        self.panels.job = Some(rx);
    }
    fn refresh_data(&mut self, a: &App) -> Result<()> {
        // Sample the generation before reading the associated data. A change
        // arriving during this refresh will still be visible on the next poll.
        let lib = self.db.library()?;
        let catalog_changed = self.loaded_catalog != lib.catalog_generation;
        let old_art = self.display.art;
        if catalog_changed {
            (self.catalog, self.display) = catalog::load(&self.db)?;
            self.loaded_catalog = lib.catalog_generation;
            self.images.borrow_mut().clear();
            self.grid.borrow_mut().reset(a);
            self.pending_prints.clear();
            self.detail_art(a, Batch::default());
            a.set_detail(Tile::default());
        } else {
            self.display =
                catalog::apply_preferences(&mut self.catalog, &catalog::prefs(&self.db)?)?;
        }
        self.apply_scale(a);
        self.reload(a, lib);
        if catalog_changed || self.display.art != old_art {
            self.refresh_practice_art(a);
        }
        if a.get_screen() != 3 {
            self.settings(a)?;
        }
        Ok(())
    }
    fn refresh_practice_art(&mut self, a: &App) {
        if a.get_screen() == 2 && a.get_editor_section() == 2 {
            self.game(a, "refresh");
        }
    }
    pub(super) fn poll(&mut self, a: &App) -> Result<()> {
        self.updates.poll(&self.db, a)?;
        if !matches!(a.get_dialog(), 50 | 51) && self.panels.poster.take().is_some() {
            a.set_export_picture(Image::default());
            a.set_export_preview(Image::default());
        }
        if let Some(rx) = &self.panels.job {
            match rx.try_recv() {
                Err(TryRecvError::Empty) => (),
                item => {
                    self.panels.job = None;
                    a.set_export_busy(false);
                    if a.get_dialog() == 21 && a.get_hint() == "Checking…" {
                        a.set_hint("Check failed".into());
                    }
                    if a.get_toast_kind() == ToastKind::Working {
                        a.invoke_dismiss_toast();
                    }
                    match item.map_err(err)?? {
                        Work::Poster(full, preview) => {
                            if a.get_dialog() == 51 {
                                a.set_export_picture(Image::from_rgba8(full.clone()));
                                a.set_export_preview(Image::from_rgba8(preview));
                                self.panels.poster = Some(full);
                            }
                        }
                        Work::Checked(note) => {
                            a.set_catalog_update(self.db.get("catalogUpdate", "false")? == "true");
                            if a.get_dialog() == 21 && a.get_catalog_official() {
                                a.set_hint(
                                    if a.get_catalog_update() {
                                        "Update available"
                                    } else {
                                        "Up to date"
                                    }
                                    .into(),
                                );
                            }
                            a.invoke_show_toast(note.into(), ToastKind::Info)
                        }
                        Work::Quiet => (),
                        Work::Artwork(note) => {
                            self.images.borrow_mut().clear();
                            self.refresh_view(a);
                            self.refresh_practice_art(a);
                            a.invoke_show_toast(note.into(), ToastKind::Info)
                        }
                        Work::Catalog(v, origin) => {
                            self.panels.download = Some((v, origin));
                            a.invoke_show_toast(
                                "Card list ready for review".into(),
                                ToastKind::Success,
                            )
                        }
                    }
                }
            }
        }
        let dialog = a.get_dialog();
        if dialog == 0
            && (self.lib.generation != self.db.generation()?
                || self.loaded_catalog != self.lib.catalog_generation)
        {
            self.refresh_data(a)?;
        }
        if let Some(sync) = &self.sync {
            let (code, notice, request, nearby) = sync.status();
            if let Some(prompt) = request {
                // A phone can send a deck or request replacement immediately
                // after pairing, while the computer still shows the chooser.
                if matches!(dialog, 0 | 22 | 24 | 40 | 41)
                    && (dialog != 24 || self.panels.request != prompt.id)
                {
                    self.panels.request = prompt.id;
                    a.set_sync_detail(prompt.detail.into());
                    a.set_sync_confirm(prompt.accept.into());
                    a.set_check_number(prompt.number.into());
                    a.set_sync_inbox(items(prompt.decks.into_iter().map(Into::into).collect()));
                    show(a, &prompt.title, 24);
                }
                return Ok(());
            } else if dialog == 24 {
                a.set_dialog(0);
            }
            if dialog == 0
                && let Some(peer) = sync.just_paired()
            {
                return self.after_pairing(a, &peer);
            }
            if a.get_screen() == 4 && matches!(dialog, 0 | 40 | 41) {
                let (count, target) = sync.pairing(self.panels.address, &code);
                if a.get_address_count() != count as i32
                    || self.panels.link != target.map(|(_, uri)| uri).unwrap_or_default()
                    || self.panels.notice != notice
                    || self.panels.devices != self.available_devices(nearby)?
                    || self.panels.devices.iter().enumerate().any(|(i, p)| {
                        let (label, busy) = sync.feedback(&p.0);
                        a.get_sync_wait().row_data(i) != Some(busy)
                            || (!label.is_empty()
                                && a.get_sync_peers()
                                    .row_data(i)
                                    .is_none_or(|r| r.action.as_str() != label))
                    })
                {
                    self.sync_panel(a)?;
                }
            }
        }
        if dialog == 0
            && let Some((v, origin)) = self.panels.download.take()
        {
            self.panels.catalog_origin = origin;
            self.catalog_preview(a, v)?;
        }
        Ok(())
    }
    fn catalog_preview(&mut self, a: &App, preview: CatalogPreview) -> Result<()> {
        let CatalogPreview { file, encoded } = preview;
        let ids: BTreeSet<_> = file["cards"]
            .as_array()
            .unwrap()
            .iter()
            .filter_map(|v| v["cardNumber"].as_str())
            .collect();
        let missing: BTreeSet<_> = self
            .lib
            .decks
            .iter()
            .flat_map(|r| &r.deck.entries)
            .filter(|e| !ids.contains(e.card_number.as_str()))
            .map(|e| e.card_number.as_str())
            .collect();
        let installed = self.catalog_metadata()?;
        let update = file["catalogId"] == installed["catalogId"];
        let newer = file["version"].as_u64() > installed["version"].as_u64();
        let printings = file["printings"].as_array().map_or(0, Vec::len);
        a.set_catalog_is_update(update);
        let mut rows = vec![
            row(
                file["name"]
                    .as_str()
                    .or_else(|| file["catalogId"].as_str())
                    .unwrap_or("Card list"),
                "",
            ),
            row(
                format!(
                    "Version {} · {} cards · {printings} printings",
                    file["version"],
                    ids.len()
                ),
                "",
            ),
            row(
                if !update {
                    "This replaces your card list. Your decks stay the same."
                } else if newer {
                    "This is a newer version of your card list."
                } else {
                    "This is the same or an older version than the one installed."
                },
                if update && !newer { "warning" } else { "" },
            ),
        ];
        if let Some(source) = file["source"].as_str().filter(|s| !s.is_empty()) {
            rows.push(row(source, ""));
        }
        if !missing.is_empty() {
            rows.push(row(
                format!(
                    "{} cards used by your decks are missing. They will appear as unknown cards.",
                    missing.len()
                ),
                "warning",
            ));
            rows.extend(missing.into_iter().map(|id| row(id, "warning")));
        }
        lines(a, rows);
        self.panels.preview = Some(encoded);
        show(a, "Review card list", 25);
        Ok(())
    }
    pub(super) fn apply_scale(&self, a: &App) {
        let scale = self.panels.scale * self.display.scale;
        if (scale - a.window().scale_factor()).abs() > 0.01 {
            use slint::platform::WindowEvent;
            let window = a.window();
            let physical = window.size();
            window.dispatch_event(WindowEvent::ScaleFactorChanged {
                scale_factor: scale,
            });
            // A preference change doesn't resize the native window. Keep layout and
            // pointer hit testing in sync with the new logical viewport immediately.
            if physical.width > 0 && physical.height > 0 {
                window.dispatch_event(WindowEvent::Resized {
                    size: physical.to_logical(scale),
                });
            }
        }
    }
    fn check_catalog(&mut self, a: &App, current: u64) -> Result<()> {
        let db = self.db.clone();
        self.work(a, move || {
            Ok(Work::Checked(
                if newer_catalog(&db, current)? {
                    "New card list in Settings"
                } else {
                    "Card list up to date"
                }
                .into(),
            ))
        })
    }
    fn catalog_metadata(&self) -> Result<Value> {
        catalog::metadata(&self.db, &self.catalog, self.loaded_catalog)
    }
    pub(super) fn weekly_check(&mut self, a: &App) -> Result<()> {
        let last = self.db.get("catalogChecked", "0")?.parse().unwrap_or(0_i64);
        if catalog::prefs(&self.db)?["settings.catalogChecks"] != "false"
            && store::now().saturating_sub(last) >= 604800000
        {
            let v = self.catalog_metadata()?;
            if v["catalogId"] == "gcg-api-en" {
                let (db, current) = (self.db.clone(), v["version"].as_u64().unwrap_or(0));
                self.start_job(a, move || {
                    Ok(match newer_catalog(&db, current) {
                        Ok(true) => Work::Checked("New card list in Settings".into()),
                        _ => Work::Quiet,
                    })
                });
            }
        }
        Ok(())
    }
    pub(super) fn settings(&self, a: &App) -> Result<()> {
        let v = catalog::prefs(&self.db)?;
        a.set_start_choice(selected(&START, &self.display.start, 0));
        a.set_default_sort(selected(
            &SORT,
            v["settings.cardSort"].as_str().unwrap_or(""),
            0,
        ));
        a.set_device_name(self.db.get("device", "Lock On Desktop")?.into());
        a.set_renamed(self.panels.renamed);
        a.set_sync_shown(self.db.get("syncShown", "true")? != "false");
        a.set_theme_choice(selected(&THEMES, &self.display.theme, 0));
        a.set_system_colors(theme::system_colors(&v));
        a.set_pure_black(self.display.black);
        a.set_usable_accent(catalog::system_accent().is_some());
        let color = theme::theme_color(&v).to_ascii_uppercase();
        a.set_swatch(selected(&SWATCHES, &color, -1));
        let saved: slint::SharedString = if color.is_empty() {
            "".into()
        } else {
            format!("#{color}").into()
        };
        a.set_saved_hex(saved.clone());
        a.set_theme_hex(saved);
        let style = selected(&STYLES, v["settings.colorStyle"].as_str().unwrap_or(""), 0);
        a.set_color_style(style);
        if a.get_screen() == 3 && !(a.get_system_colors() && a.get_usable_accent()) {
            let light = a.global::<Palette>().get_light();
            let key = 2 * style + i32::from(light);
            if a.get_swatch_key() != key {
                a.set_swatch_colors(items(
                    SWATCHES
                        .iter()
                        .flat_map(|value| {
                            let seed = u32::from_str_radix(value, 16).ok();
                            theme::Colors::new(seed, STYLES[style as usize]).swatch(light)
                        })
                        .collect(),
                ));
                a.set_swatch_key(key);
            }
        }
        a.set_deck_grid(self.prefs.deck_grid);
        a.set_interface_size(selected(
            &SIZES,
            v["settings.size"].as_str().unwrap_or(""),
            1,
        ));
        let motion = selected(&MOTION, v["settings.motion"].as_str().unwrap_or(""), 0);
        a.set_motion(motion);
        a.set_reduce_motion(motion == 1 || motion == 0 && system_reduces_motion());
        a.set_show_artwork(self.display.art);
        a.set_auto_colors(self.display.auto_colors);
        a.set_weekly_checks(v["settings.catalogChecks"] != "false");
        a.set_catalog_update(self.db.get("catalogUpdate", "false")? == "true");
        a.set_catalog_count(self.catalog.cards.len() as i32);
        let rules = self.catalog.rulesets.as_deref().unwrap_or_default();
        a.set_rule_index(
            rules
                .iter()
                .position(|r| r["id"] == v["ruleset"])
                .unwrap_or(0) as i32,
        );
        a.set_rule_names(items(
            rules
                .iter()
                .map(|r| r["name"].as_str().unwrap_or("Standard").into())
                .collect(),
        ));
        a.set_app_version(concat!("Lock On ", env!("CARGO_PKG_VERSION")).into());
        Ok(())
    }

    fn preference(&mut self, a: &App, cmd: &str, i: usize) -> Result<()> {
        const INVALID_COLOR: &str = "Enter a six-digit hex color, such as #2E86C1.";
        let mut v = catalog::prefs(&self.db)?;
        let before = v.clone();
        let pick = |choices: &[&str]| choices.get(i).map(|s| json!(s)).ok_or("Unknown choice");
        match cmd {
            "pref-start" => v["settings.start"] = pick(&START)?,
            "pref-sort" => v["settings.cardSort"] = pick(&SORT)?,
            "pref-theme" => v["settings.theme"] = pick(&THEMES)?,
            "pref-style" => v["settings.colorStyle"] = pick(&STYLES)?,
            "pref-size" => v["settings.size"] = pick(&SIZES)?,
            "pref-motion" => v["settings.motion"] = pick(&MOTION)?,
            "pref-black" => v["settings.pureBlack"] = json!((!self.display.black).to_string()),
            "pref-system-colors" => {
                v["settings.systemColors"] = json!((!a.get_system_colors()).to_string())
            }
            "pref-swatch" => v["settings.themeColor"] = pick(&SWATCHES)?,
            "pref-hex" => {
                let code = hex_color(&a.get_theme_hex()).ok_or(INVALID_COLOR)?;
                v["settings.themeColor"] = json!(code);
            }
            "pref-artwork" => v["showArtwork"] = json!((!self.display.art).to_string()),
            "pref-deck-colors" => {
                v["settings.autoDeckColors"] = json!((!self.display.auto_colors).to_string())
            }
            "pref-weekly" => {
                v["settings.catalogChecks"] = json!((!a.get_weekly_checks()).to_string())
            }
            "pref-rules" => {
                let rule = self
                    .catalog
                    .rulesets
                    .as_ref()
                    .and_then(|r| r.get(i))
                    .ok_or("Unknown ruleset")?;
                v["ruleset"] = rule["id"].clone();
            }
            "pref-reset-divider" => {
                let previous = std::mem::take(&mut self.prefs.editor_width);
                if let Err(e) = self.save_tabs() {
                    self.prefs.editor_width = previous;
                    return Err(e);
                }
                a.set_editor_width(0.);
                a.invoke_show_toast("Default deck width restored".into(), ToastKind::Success);
                return Ok(());
            }
            // Navigation visibility and the device name belong to this installation only.
            "pref-sync" => {
                self.db
                    .set("syncShown", &(!a.get_sync_shown()).to_string())?;
                return self.settings(a);
            }
            "pref-rename" => {
                if i == 0 {
                    a.set_first(a.get_device_name());
                    show(a, "Rename this device", 32);
                } else {
                    let input = a.get_first();
                    let name = input.trim();
                    if name.is_empty() || name.chars().count() > 60 {
                        return Err("Enter a device name of up to 60 characters.".into());
                    }
                    self.db.set("device", name)?;
                    self.panels.renamed = true;
                    a.set_dialog(0);
                    self.settings(a)?;
                    a.invoke_show_toast(
                        "Device name saved for next launch".into(),
                        ToastKind::Success,
                    );
                }
                return Ok(());
            }
            "pref-backup" | "pref-archive" => {
                let private = cmd == "pref-archive";
                let kind = if private { "private-archive" } else { "backup" };
                let dest = match &self.panels.review_exports {
                    Some(dir) => Some(dir.join(format!("{kind}.json"))),
                    None => rfd::FileDialog::new()
                        .set_file_name(format!("lock-on-{kind}-{}.json", now()))
                        .save_file(),
                };
                if let Some(dest) = dest {
                    if private {
                        exchange::save_new(&dest, &self.db.private_archive()?)?;
                        a.invoke_show_toast("Private archive saved".into(), ToastKind::Success);
                    } else {
                        exchange::save_backup(&dest, &self.db.library()?)?;
                        a.invoke_show_toast("Backup saved".into(), ToastKind::Success);
                    }
                }
                return Ok(());
            }
            _ => return Err("Unknown preference".into()),
        }
        // The button displays Applied once saved. Clear only the validation message.
        let choosing_color = matches!(cmd, "pref-swatch" | "pref-hex");
        if choosing_color && a.get_error().as_str() == INVALID_COLOR {
            a.invoke_dismiss_toast();
        }
        if before == v {
            if choosing_color {
                self.settings(a)?;
            }
            return Ok(());
        }
        let fresh = self.db.save_settings(&v.to_string(), &mut self.lib)?;
        if cmd == "pref-deck-colors" {
            for (id, tab) in &mut self.views {
                if id != "cards" {
                    // Re-evaluate the new default on entry, keeping manual color picks.
                    tab.only = false;
                    tab.colors_applied = tab.color != 0;
                    tab.scroll = 0.;
                }
            }
        }
        if cmd == "pref-sort" {
            // Kotlin initializes every tab's sort and scroll position on a new default.
            if a.get_default_sort() as usize != i {
                for tab in self.views.values_mut() {
                    tab.order = i;
                    tab.scroll = 0.;
                }
            }
        }
        if !fresh || self.loaded_catalog != self.lib.catalog_generation || a.get_screen() != 3 {
            self.refresh_data(a)?;
        } else {
            self.display = catalog::apply_preferences(&mut self.catalog, &v)?;
            if cmd == "pref-size" {
                self.apply_scale(a);
            }
            self.refresh_view(a);
        }
        Ok(())
    }
    fn available_devices(
        &self,
        nearby: Vec<(String, String)>,
    ) -> Result<Vec<(String, String, bool)>> {
        let mut peers = self
            .db
            .peers()?
            .into_iter()
            .map(|(id, name)| (id, name, true))
            .collect::<Vec<_>>();
        for (id, name) in nearby {
            if !peers.iter().any(|p| p.0 == id) {
                peers.push((id, name, false));
            }
        }
        peers.sort_by(|a, b| {
            b.2.cmp(&a.2)
                .then_with(|| a.1.cmp(&b.1))
                .then_with(|| a.0.cmp(&b.0))
        });
        Ok(peers)
    }

    pub(super) fn deck_choices(&self, a: &App) {
        let mut folders = std::collections::BTreeMap::<&str, (usize, usize)>::new();
        let mut picked = vec![];
        a.set_send_choices(items(
            self.lib
                .decks
                .iter()
                .enumerate()
                .map(|(i, r)| {
                    let chosen = self.panels.sending.contains(&r.id);
                    if chosen {
                        picked.push(i as i32);
                    }
                    if let Some(folder) = r.deck.folder.as_deref().filter(|s| !s.is_empty()) {
                        let entry = folders.entry(folder).or_default();
                        entry.0 += 1;
                        if chosen {
                            entry.1 += 1;
                        }
                    }
                    ui::SendChoice {
                        label: r.deck.name.as_str().into(),
                        selected: chosen,
                        count: 1,
                    }
                })
                .collect(),
        ));
        a.set_send_folders(items(
            folders
                .into_iter()
                .map(|(name, (n, k))| ui::SendChoice {
                    label: name.into(),
                    count: n as i32,
                    selected: n == k,
                })
                .collect(),
        ));
        a.set_send_count(picked.len() as i32);
        a.set_send_picked(items(picked));
    }

    fn sync_panel(&mut self, a: &App) -> Result<()> {
        let Some(s) = self.sync.as_ref() else {
            a.set_sync_notice(
                "Sync unavailable. Close any other copies of Lock On and try again.".into(),
            );
            return Ok(());
        };
        let (code, notice, _, nearby) = s.status();
        let (count, target) = s.pairing(self.panels.address, &code);
        a.set_address_count(count as i32);
        if let Some((address, uri)) = target {
            if self.panels.link != uri {
                let qr = exchange::qr(&uri, 600)?;
                a.set_pair_image(Image::from_rgb8(
                    SharedPixelBuffer::<slint::Rgb8Pixel>::clone_from_slice(
                        qr.as_raw(),
                        qr.width(),
                        qr.height(),
                    ),
                ));
                self.panels.link = uri;
                a.set_pair_address(address.into());
                a.set_pair_code(code.into());
            }
        } else {
            self.panels.link.clear();
            a.set_pair_image(Default::default());
            a.set_pair_address(Default::default());
            a.set_pair_code(Default::default());
            if a.get_dialog() == 40 {
                a.set_dialog(0);
            }
        }
        self.panels.notice = notice.clone();
        let peers = self.available_devices(nearby)?;
        a.set_sync_notice(if count == 0 && !peers.is_empty() && notice.is_empty() {
            "Connect both devices to the same local network to pair.".into()
        } else {
            notice.into()
        });
        let mut waiting = vec![];
        a.set_sync_peers(items(
            peers
                .iter()
                .map(|(id, name, paired)| {
                    let (label, busy) = s.feedback(id);
                    waiting.push(busy);
                    row(
                        name,
                        if !label.is_empty() {
                            &label
                        } else if *paired {
                            "Paired"
                        } else {
                            "Not paired"
                        },
                    )
                })
                .collect(),
        ));
        a.set_sync_wait(items(waiting));
        a.set_paired_count(peers.iter().filter(|p| p.2).count() as i32);
        self.panels.devices = peers;
        Ok(())
    }
    fn after_pairing(&mut self, a: &App, peer: &str) -> Result<()> {
        self.sync_panel(a)?;
        if let Some(i) = self.panels.devices.iter().position(|p| p.0 == peer && p.2) {
            // A QR scan from Send decks should continue with copies, never a replacement.
            self.native(a, "device", i)?;
        }
        Ok(())
    }
    pub(super) fn native(&mut self, a: &App, cmd: &str, i: usize) -> Result<()> {
        let dialog = a.get_dialog();
        match cmd {
            "settings" => self.navigate(a, 3),
            "reset-data" if dialog == 0 && a.get_screen() == 3 && a.get_settings_section() == 3 => {
                a.set_reset_code("".into());
                a.set_dialog(52);
            }
            "confirm-reset" => {
                if dialog != 52
                    || a.get_screen() != 3
                    || a.get_settings_section() != 3
                    || a.get_reset_code() != "DELETE"
                {
                    return Err("Type DELETE to confirm.".into());
                }
                if self.panels.job.is_some() || a.get_update_busy() {
                    return Err("Wait for the current task to finish, then try again.".into());
                }
                slint::quit_event_loop().map_err(err)?;
                self.reset_requested = true;
            }
            "pref-tour" => {
                if i >= 6 {
                    self.tour_art(a, false);
                    self.navigate(a, 0);
                    return Ok(());
                }
                if dialog != 31 {
                    a.set_practice_copies(3);
                    self.tour_art(a, true);
                }
                match i {
                    1 | 3 => self.navigate(a, 1),
                    2 => self.navigate(a, 0),
                    4 if a.get_sync_shown() => self.native(a, "sync", 0)?,
                    5 => self.navigate(a, 3),
                    _ => (),
                }
                a.set_tour_stop(i as i32);
                a.set_dialog(31);
            }
            pref if pref.starts_with("pref-") => return self.preference(a, pref, i),
            "send-choice" | "send-clear" | "send-all" | "send-folder" => {
                match cmd {
                    "send-choice" => {
                        if let Some(r) = self.lib.decks.get(i)
                            && !self.panels.sending.remove(&r.id)
                        {
                            self.panels.sending.insert(r.id.clone());
                        }
                    }
                    "send-clear" => self.panels.sending.clear(),
                    "send-all" => {
                        self.panels.sending = self.lib.decks.iter().map(|r| r.id.clone()).collect()
                    }
                    _ => {
                        let folder = a
                            .get_send_folders()
                            .row_data(i)
                            .ok_or("Folder no longer available.")?
                            .label;
                        let ids: Vec<_> = self
                            .lib
                            .decks
                            .iter()
                            .filter(|r| r.deck.folder.as_deref() == Some(folder.as_str()))
                            .map(|r| r.id.clone())
                            .collect();
                        if ids.iter().all(|id| self.panels.sending.contains(id)) {
                            for id in ids {
                                self.panels.sending.remove(&id);
                            }
                        } else {
                            self.panels.sending.extend(ids);
                        }
                    }
                }
                self.deck_choices(a);
                if a.get_send_count() > 50 && dialog != 42 {
                    self.panels.pick_target = false;
                    show(a, "Choose decks", 42);
                }
            }
            "select-decks" | "sync-folders" => {
                self.panels.pick_target = false;
                if cmd == "sync-folders" {
                    show(a, "Folders", 43);
                } else {
                    show(a, "Choose decks", 42);
                }
            }
            "send-picked" => {
                if a.get_send_count() > 50 {
                    return Err("Choose at most 50 decks.".into());
                }
                if self.panels.pick_target && a.get_send_count() > 0 {
                    return self.confirm_offer(a, "share");
                }
                a.set_dialog(0);
            }
            "sync-help" => show(a, "Can't see a device?", 41),
            "sync-address" | "address" | "new-code" => {
                let s = self.sync.as_ref().ok_or("Sync unavailable.")?;
                if cmd == "new-code" {
                    s.new_code();
                }
                if cmd == "address" {
                    self.panels.address =
                        (self.panels.address + 1) % a.get_address_count().max(1) as usize;
                }
                self.sync_panel(a)?;
                // The code is already on the page when no device has been found.
                if cmd == "sync-address" && a.get_address_count() > 0 {
                    show(a, "Pair a phone", 40);
                }
            }
            "sync" | "send" => {
                if cmd == "send" {
                    self.panels.sending.clear();
                    self.panels.sending.insert(self.record().id.clone());
                    a.set_sync_sending(true);
                }
                if a.get_screen() != 4 {
                    self.navigate(a, 4);
                } else if cmd == "send" {
                    self.deck_choices(a);
                }
                a.set_dialog(0);
                self.sync_panel(a)?;
            }
            "stop-sync" => {
                let (id, _, _) = self
                    .panels
                    .devices
                    .get(i)
                    .ok_or("Device no longer available.")?;
                self.sync.as_ref().ok_or("Sync unavailable.")?.cancel(id);
                self.sync_panel(a)?;
            }
            "device" => {
                let (_, name, paired) = self
                    .panels
                    .devices
                    .get(i)
                    .ok_or("Device no longer available.")?;
                self.panels.peer = i;
                a.set_sync_name(name.as_str().into());
                // Android can only check for copies from a paired computer.
                // Keep the selection until after_pairing resumes this action.
                if !paired {
                    return self.confirm_offer(a, "invite");
                }
                if a.get_screen() == 4 && a.get_sync_sending() {
                    if self.lib.decks.is_empty() {
                        return Ok(());
                    }
                    if !(1..=50).contains(&a.get_send_count()) {
                        self.panels.pick_target = true;
                        show(a, "Choose decks", 42);
                    } else {
                        return self.confirm_offer(a, "share");
                    }
                } else {
                    show(a, "Sync libraries", 22);
                }
            }
            "choose" if dialog == 22 => {
                let kind = ["invite", "MERGE", "TAKE", "GIVE", "forget"]
                    .get(i)
                    .ok_or("Invalid action.")?;
                if *kind == "MERGE" {
                    self.panels.pending = "MERGE".into();
                    return self.submit_offer(a);
                }
                return self.confirm_offer(a, kind);
            }
            "choose" if dialog == 23 => {
                if i == 1 {
                    return self.submit_offer(a);
                }
                a.set_dialog(0);
            }
            "choose" if dialog == 24 => {
                let s = self.sync.as_ref().ok_or("Sync unavailable.")?;
                let result = s.answer(&self.panels.request, i == 1);
                a.set_dialog(0);
                result?;
            }
            "conflict" => {
                self.dialogs.conflicts = self.db.versions(&self.record().id, true)?;
                if self.dialogs.conflicts.len() < 2 {
                    return Err("This deck no longer has conflicting versions.".into());
                }
                lines(
                    a,
                    self.dialogs
                        .conflicts
                        .iter()
                        .map(|v| {
                            let device = if v.local {
                                "This device"
                            } else {
                                "Other device"
                            };
                            let status = if v.deck.deleted {
                                "Deleted".into()
                            } else {
                                format!(
                                    "{} main · {} side · {} games",
                                    v.deck.count("MAIN"),
                                    v.deck.count("CONSIDERING"),
                                    v.deck.matches.len()
                                )
                            };
                            row(
                                format!("{} · {device}", v.deck.name),
                                &format!("{} · {status}", v.time),
                            )
                        })
                        .collect(),
                );
                show(a, "Compare versions", 27)
            }
            "choose" if dialog == 27 => {
                let choice = self
                    .dialogs
                    .conflicts
                    .get(i)
                    .ok_or("Select a version first.")?;
                let other = self
                    .dialogs
                    .conflicts
                    .get(if i == 0 { 1 } else { 0 })
                    .ok_or("Review the versions again.")?;
                a.set_conflict_deltas(items(self.compare(&other.deck, &choice.deck)));
                a.set_conflict_deleted(choice.deck.deleted);
                self.selected = i;
                show(a, &format!("{} · {}", choice.deck.name, choice.time), 28)
            }
            "choose" if dialog == 28 => {
                let choice = self
                    .dialogs
                    .conflicts
                    .get(self.selected)
                    .ok_or("Review the versions again.")?;
                let lib =
                    self.db
                        .resolve(&self.record().id, &choice.deck, &self.dialogs.conflicts)?;
                self.dialogs.conflicts.clear();
                a.set_dialog(0);
                self.reload(a, lib);
                a.invoke_show_toast("Conflict resolved".into(), ToastKind::Success);
            }
            "catalog" => {
                let v = self.catalog_metadata()?;
                let official = v["catalogId"] == "gcg-api-en";
                a.set_catalog_update(official && self.db.get("catalogUpdate", "false")? == "true");
                a.set_catalog_official(official);
                a.set_catalog_title(
                    if official {
                        "Gundam Card Game (EN) · gcg-api"
                    } else {
                        v["name"].as_str().unwrap_or("Card list")
                    }
                    .into(),
                );
                a.set_catalog_version(format!("Version {}", v["version"]).into());
                let origin = self.db.get("catalogOrigin", "Included with app")?;
                a.set_catalog_source(origin.into());
                a.set_first(Default::default());
                let installed = self
                    .db
                    .get("catalogInstalled", "")?
                    .parse::<i64>()
                    .ok()
                    .and_then(chrono::DateTime::from_timestamp_millis)
                    .map(|v| {
                        v.with_timezone(&chrono::Local)
                            .format("Installed %b %d, %Y")
                            .to_string()
                    })
                    .unwrap_or_else(|| "Included with app".into());
                a.set_catalog_installed(installed.into());
                let status = if a.get_catalog_update() {
                    "Update available"
                } else if self.db.get("catalogChecked", "0")? == "0" {
                    "Not checked"
                } else {
                    "Up to date"
                };
                a.set_hint(status.into());
                a.set_catalog_link_open(false);
                show(a, "Card list", 21)
            }
            "download" => {
                if self.panels.job.is_some() {
                    return Err("Another task is running.".into());
                }
                let url = if i == 0 {
                    String::new()
                } else {
                    a.get_first().trim().to_string()
                };
                if i != 0 && !url.starts_with("https://") {
                    return Err("Enter an HTTPS card list link.".into());
                }
                if self.panels.download.is_some() {
                    return Err("Review the pending download first.".into());
                }
                if i == 0 && a.get_catalog_official() && !a.get_catalog_update() {
                    let current = self.catalog_metadata()?["version"].as_u64().unwrap_or(0);
                    self.check_catalog(a, current)?;
                    a.set_hint("Checking…".into());
                    a.set_dialog(21);
                } else {
                    self.work(a, move || {
                        let v = CatalogPreview::new(catalog::fetch(&url)?)?;
                        Ok(Work::Catalog(
                            v,
                            if url.is_empty() {
                                "gcg-api".into()
                            } else {
                                "HTTPS link".into()
                            },
                        ))
                    })?
                }
            }
            "local" => {
                if self.panels.job.is_some() {
                    return Err("Another task is running.".into());
                }
                if let Some(s) = file()? {
                    self.panels.catalog_origin = "Local file".into();
                    self.catalog_preview(
                        a,
                        CatalogPreview::new(serde_json::from_str(&s).map_err(err)?)?,
                    )?
                }
            }
            "sample-catalog" => {
                if self.panels.job.is_some() {
                    return Err("Another task is running.".into());
                }
                self.panels.catalog_origin = "Included sample".into();
                self.catalog_preview(
                    a,
                    CatalogPreview::new(serde_json::from_str(catalog::SAMPLE).map_err(err)?)?,
                )?;
            }
            "install-art" => {
                let db = self.db.clone();
                let dir = self.art_dir.clone();
                self.work(a, move || {
                    catalog::art(&catalog::raw(&db)?, &dir).map(Work::Artwork)
                })?
            }
            "choose" if dialog == 25 => {
                if let Some(v) = self.panels.preview.take()
                    && i == 1
                {
                    self.db.set("catalog", &v)?;
                    self.db.set("catalogInstalled", &store::now().to_string())?;
                    self.db.set("catalogOrigin", &self.panels.catalog_origin)?;
                    self.db.set("catalogUpdate", "false")?;
                    self.db.set("catalogChecked", "0")?;
                    self.refresh_data(a)?;
                }
                self.native(a, "catalog", 0)?
            }
            "import" | "paste" => {
                let pasting = cmd == "paste";
                if !pasting {
                    a.set_body(Default::default());
                }
                a.set_first(if pasting {
                    a.get_draft_name()
                } else {
                    Default::default()
                });
                a.set_pasting_list(pasting);
                a.set_import_example(exchange::example(&self.catalog).into());
                a.set_import_summary("".into());
                a.set_import_backup(false);
                show(a, if pasting { "New deck" } else { "Import decks" }, 18);
                if pasting && !a.get_body().is_empty() {
                    self.native(a, "read-import", 0)?;
                }
            }
            "file" => {
                if let Some(s) = file()? {
                    a.set_body(s.into());
                    self.native(a, "read-import", 0)?;
                }
            }
            "read-import" | "preview" => {
                let body = a.get_body();
                let name = a.get_first();
                let (mut decks, backup) =
                    match exchange::LISTS.import_with_origin(&body, &self.catalog, name.trim()) {
                        Ok(v) => v,
                        Err(e) if cmd == "read-import" => {
                            a.set_import_backup(false);
                            a.set_import_summary(if body.trim().is_empty() {
                                Default::default()
                            } else {
                                e.into()
                            });
                            return Ok(());
                        }
                        Err(e) => return Err(e),
                    };
                a.set_import_backup(backup);
                if !backup {
                    let deck = &mut decks[0];
                    if !name.trim().is_empty() {
                        deck.name = name.trim().into();
                    }
                    let folder = a.get_new_folder();
                    let folder = folder.trim();
                    if a.get_pasting_list() && !folder.is_empty() {
                        deck.folder = Some(
                            self.folder_list()
                                .into_iter()
                                .find(|f| f.eq_ignore_ascii_case(folder))
                                .unwrap_or_else(|| folder.to_owned()),
                        );
                    }
                }
                let n: i32 = decks
                    .iter()
                    .flat_map(|d| &d.entries)
                    .map(|e| e.quantity)
                    .sum();
                let unknown = decks
                    .iter()
                    .flat_map(|d| &d.entries)
                    .filter(|e| self.catalog.card(&e.card_number).is_none())
                    .count();
                a.set_import_summary(
                    if backup {
                        format!("Lock On backup · {} decks", decks.len())
                    } else if unknown > 0 {
                        format!("{n} cards · {unknown} unknown")
                    } else {
                        format!("{n} cards")
                    }
                    .into(),
                );
                if cmd == "read-import" {
                    return Ok(());
                }
                if a.get_pasting_list() && !backup {
                    self.create(a, decks.remove(0))?;
                    if unknown > 0 {
                        a.invoke_show_toast(
                            format!("{unknown} unknown cards").into(),
                            ToastKind::Info,
                        );
                    }
                    return Ok(());
                }
                self.panels.archive = None;
                let count = plural(decks.len(), "deck");
                review_import(
                    a,
                    &decks,
                    format!("{count} · Originals will stay unchanged"),
                );
                self.panels.incoming = decks;
            }
            "restore-archive" => {
                let text = match &self.panels.review_exports {
                    Some(dir) => {
                        Some(fs::read_to_string(dir.join("private-archive.json")).map_err(err)?)
                    }
                    None => file()?,
                };
                let Some(text) = text else { return Ok(()) };
                let (decks, versions) = store::archived_decks(&text)?;
                review_import(
                    a,
                    &decks,
                    format!(
                        "{} · {} · Originals will stay unchanged",
                        plural(decks.len(), "deck"),
                        plural(versions, "saved version")
                    ),
                );
                self.panels.incoming.clear();
                self.panels.archive = Some(text);
                a.set_import_archive(true);
            }
            "choose" if dialog == 29 && a.get_import_archive() => {
                let archive = self.panels.archive.take();
                a.set_dialog(0);
                if i == 0 {
                    self.db
                        .restore_archive(&archive.ok_or("Choose the archive again.")?)?;
                    self.reload(a, self.db.library()?);
                    self.settings(a)?;
                    a.invoke_show_toast("Archive restored as copies".into(), ToastKind::Success);
                }
            }
            "choose" if dialog == 29 => {
                if i == 0 {
                    let key = self.db.import(&self.panels.incoming)?;
                    self.panels.incoming.clear();
                    self.reload(a, self.db.library()?);
                    if a.get_import_backup() {
                        a.set_dialog(0);
                        a.invoke_show_toast("Backup restored as copies".into(), ToastKind::Success);
                    } else {
                        self.open(a, &key);
                    }
                } else {
                    show(a, "Import decks", 18)
                }
            }
            "export" | "sort-export" | "list-export" | "text-export" | "image-preview" => {
                if cmd == "export" {
                    self.panels.order = 0;
                    let name: String = self
                        .deck()
                        .name
                        .chars()
                        .filter(|c| c.is_alphanumeric() || " -_".contains(*c))
                        .collect();
                    a.set_export_file(
                        if name.trim().is_empty() {
                            "deck"
                        } else {
                            name.trim()
                        }
                        .into(),
                    );
                    a.set_export_title(self.deck().name.as_str().into());
                }
                if cmd == "sort-export" {
                    self.panels.order = (i as i32).clamp(0, 4);
                }
                let order = self.panels.order;
                a.set_order(order);
                a.set_body(
                    exchange::LISTS
                        .text(self.deck(), &self.catalog, order, false)
                        .into(),
                );
                self.panels.poster = None;
                a.set_export_picture(Image::default());
                a.set_export_preview(Image::default());
                if cmd == "list-export" || cmd == "sort-export" && dialog == 30 {
                    let mut rows = vec![];
                    let mut previous = "";
                    for e in exchange::LISTS.sorted(self.deck(), &self.catalog, order) {
                        let c = self.catalog.card(&e.card_number);
                        let group = match e.section.as_str() {
                            "CONSIDERING" => "Side deck",
                            "RESOURCE" => "Resource deck",
                            _ => match c.map(|v| v.kind.as_str()) {
                                Some("UNIT") => "Units",
                                Some("PILOT") => "Pilots",
                                Some("COMMAND") => "Commands",
                                Some("BASE") => "Bases",
                                _ => "Other",
                            },
                        };
                        let mut tile = if let Some(card) = c {
                            let key = card
                                .variants
                                .iter()
                                .find(|v| Some(&v.0) == e.printing_id.as_ref())
                                .map(|v| &v.1)
                                .or(card.art.as_ref());
                            card.browser_tile(self.art(key, false))
                        } else {
                            Tile {
                                id: e.card_number.as_str().into(),
                                title: "Unknown card".into(),
                                ..Default::default()
                            }
                        };
                        tile.count = e.quantity;
                        if group != previous {
                            tile.tag = group.into();
                            previous = group;
                        }
                        rows.push(tile)
                    }
                    a.set_export_cards(items(rows));
                    show(a, "Export deck", 30)
                } else if cmd == "image-preview" || cmd == "sort-export" && dialog == 51 {
                    let deck = self.deck().clone();
                    let db = self.db.clone();
                    let dir = self.art_dir.clone();
                    let scale = a.window().scale_factor();
                    let view = a.window().size();
                    // Match FullImage's margins and maximum logical width.
                    let inset = (48. * scale).round() as u32;
                    let bounds = (
                        view.width
                            .saturating_sub(inset)
                            .min((1080. * scale).round() as u32),
                        view.height.saturating_sub(inset),
                    );
                    self.work(a, move || {
                        let (catalog, _) = catalog::load(&db)?;
                        let img = exchange::poster(&deck, &catalog, order, &dir)?;
                        let preview = exchange::thumbnail(&img, bounds)?;
                        let pixels = |i: &image::RgbaImage| {
                            SharedPixelBuffer::<Rgba8Pixel>::clone_from_slice(
                                i.as_raw(),
                                i.width(),
                                i.height(),
                            )
                        };
                        Ok(Work::Poster(pixels(&img), pixels(&preview)))
                    })?;
                    a.set_export_busy(true);
                    show(a, "Export deck", 51)
                } else {
                    show(a, "Export deck", 19)
                }
            }
            "qr" | "save-qr" => {
                let img = exchange::qr(
                    &exchange::LISTS.text(self.deck(), &self.catalog, 2, true),
                    900,
                )?;
                if cmd == "save-qr" {
                    if let Some(dest) = rfd::FileDialog::new()
                        .set_file_name(format!("{} QR.png", a.get_export_file()))
                        .save_file()
                    {
                        img.save_with_format(dest, image::ImageFormat::Png)
                            .map_err(err)?;
                        a.invoke_show_toast("Saved QR code".into(), ToastKind::Success);
                    }
                } else {
                    bitmap(a, img);
                    show(a, "QR code   ·   Main and resources", 20)
                }
            }
            "copy-text" => {
                arboard::Clipboard::new()
                    .map_err(err)?
                    .set_text(a.get_body().to_string())
                    .map_err(err)?;
                a.invoke_show_toast("Copied deck".into(), ToastKind::Success);
            }
            "save-text" => save(
                &format!("{}.txt", a.get_export_file()),
                a.get_body().as_bytes(),
                a,
            )?,
            "sheet" => save(
                &format!("{} registration.html", a.get_export_file()),
                exchange::LISTS.sheet(self.deck(), &self.catalog, self.panels.order),
                a,
            )?,
            "image" => {
                if let Some(img) = self.panels.poster.as_ref()
                    && let Some(dest) = rfd::FileDialog::new()
                        .set_file_name(format!("{}.png", a.get_export_file()))
                        .save_file()
                {
                    image::save_buffer_with_format(
                        dest,
                        img.as_bytes(),
                        img.width(),
                        img.height(),
                        image::ColorType::Rgba8,
                        image::ImageFormat::Png,
                    )
                    .map_err(err)?;
                    a.invoke_show_toast("Saved deck image".into(), ToastKind::Success);
                }
            }
            _ => return Err(format!("Unknown action {cmd}")),
        }
        Ok(())
    }
    fn confirm_offer(&mut self, a: &App, kind: &str) -> Result<()> {
        self.panels.pending = kind.into();
        let (_, name, _) = self
            .panels
            .devices
            .get(self.panels.peer)
            .ok_or("Device no longer available.")?;
        let n = a.get_send_count();
        let (title, question, confirm) = match kind {
            "invite" => (
                "Pair a device?".to_owned(),
                format!(
                    "Pair with {name}?\nConfirm the same number on both devices to allow syncing over Wi-Fi."
                ),
                "Pair",
            ),
            "forget" => (
                "Forget this device?".into(),
                format!("{name} will need to pair again. Saved decks will stay on both devices."),
                "Forget",
            ),
            "share" => (
                format!("Send {}?", plural(n as usize, "deck")),
                format!(
                    "To {name}\nCopies include notes, tags and covers. Folders and match history stay here."
                ),
                "Send",
            ),
            "TAKE" => (
                "Replace everything on this computer?".into(),
                format!(
                    "Your library, settings and card list will match {name}. Decks only on this computer will be removed."
                ),
                "Replace",
            ),
            "GIVE" => (
                "Replace the other library?".into(),
                format!(
                    "{name} will use this computer’s library, settings and card list. Decks only on the other device will be removed."
                ),
                "Replace",
            ),
            _ => return Err("Unknown device action".into()),
        };
        a.set_sync_detail(question.into());
        a.set_sync_confirm(confirm.into());
        show(a, &title, 23);
        Ok(())
    }
    fn submit_offer(&mut self, a: &App) -> Result<()> {
        let (id, _, paired) = self
            .panels
            .devices
            .get(self.panels.peer)
            .ok_or("Device no longer available.")?;
        let kind = self.panels.pending.as_str();
        let s = self.sync.as_ref().ok_or("Sync unavailable.")?;
        if *paired && !self.db.peers()?.iter().any(|p| p.0 == *id) {
            return Err("This device needs to pair again.".into());
        }
        if kind == "forget" {
            self.db.forget(id)?;
            s.forget(id);
        } else {
            let decks = if kind == "share" {
                self.lib
                    .decks
                    .iter()
                    .filter(|r| self.panels.sending.contains(&r.id))
                    .map(|r| r.deck.clone())
                    .collect::<Vec<_>>()
            } else {
                vec![]
            };
            s.offer(id, kind, &decks)?;
        }
        a.set_dialog(0);
        if a.get_screen() != 4 {
            self.navigate(a, 4);
        }
        self.sync_panel(a)?;
        Ok(())
    }

    // The --verify profile runs a loopback-only host. Exercise the same actions
    // as the device rows and confirmation dialogs without contacting a phone.
    pub(super) fn verify_sync_options(&mut self, a: &App) -> Result<()> {
        self.act(a, "sync-address", 0)?;
        assert_eq!(a.get_dialog(), 40);
        for command in ["new-code", "address"] {
            self.act(a, command, 0)?;
            assert!(
                self.panels
                    .link
                    .contains(&format!("&code={}&", a.get_pair_code()))
            );
            assert_eq!(a.get_address_count(), 1);
        }
        a.set_dialog(0);
        let peer = store::id();
        let name = "Test phone";
        let nearby = self.panels.devices.len() as i32;
        self.panels.devices.push((peer.clone(), name.into(), false));
        a.set_sync_sending(true);
        self.act(a, "device", nearby)?;
        assert_eq!(a.get_sync_confirm(), "Pair");
        self.act(a, "choose", 1)?;
        a.set_sync_sending(false);
        assert!(self.sync.as_ref().unwrap().feedback(&peer).1);
        self.sync.as_ref().unwrap().cancel(&peer);
        self.db.pair(&peer, name, &store::id())?;
        self.sync_panel(a)?;
        let i = self
            .panels
            .devices
            .iter()
            .position(|p| p.0 == peer)
            .unwrap() as i32;
        for (choice, mode) in [(2, "TAKE"), (3, "GIVE"), (1, "MERGE")] {
            self.act(a, "device", i)?;
            assert_eq!(a.get_dialog(), 22);
            self.act(a, "choose", choice)?;
            assert_eq!(self.panels.pending, mode);
            if mode != "MERGE" {
                assert_eq!(a.get_dialog(), 23);
                assert!(a.get_sync_detail().contains(name));
                assert_eq!(a.get_heading().contains("this computer"), mode == "TAKE");
                assert!(!self.sync.as_ref().unwrap().feedback(&peer).1);
                self.act(a, "choose", 1)?;
            }
            assert_eq!(a.get_dialog(), 0);
            assert_eq!(a.get_sync_wait().row_data(i as usize), Some(true));
            self.act(a, "stop-sync", i)?;
            assert_eq!(a.get_sync_wait().row_data(i as usize), Some(false));
        }

        // Selecting a recipient first must survive correcting an oversized selection.
        a.set_sync_sending(true);
        self.after_pairing(a, &peer)?;
        assert_eq!(a.get_dialog(), 42);
        let count = self.lib.decks.len();
        self.lib.decks.extend((count..51).map(|n| Record {
            id: format!("extra-{n}"),
            ..Record::default()
        }));
        self.act(a, "send-all", 0)?;
        assert!(self.act(a, "send-picked", 0).is_err());
        self.lib.decks.truncate(count);
        self.act(a, "send-clear", 0)?;
        self.act(a, "send-choice", 0)?;
        self.act(a, "send-picked", 0)?;
        assert_eq!(a.get_dialog(), 23);
        assert_eq!(a.get_sync_confirm(), "Send");
        assert!(a.get_sync_detail().contains(name));
        self.act(a, "choose", 1)?;
        assert!(self.sync.as_ref().unwrap().feedback(&peer).1);
        self.act(a, "stop-sync", i)?;
        self.act(a, "send-clear", 0)?;
        a.set_sync_sending(false);
        for accept in [0, 1] {
            self.act(a, "device", i)?;
            self.act(a, "choose", 4)?;
            assert_eq!(a.get_sync_confirm(), "Forget");
            self.act(a, "choose", accept)?;
            assert_eq!(self.db.peers()?.iter().any(|p| p.0 == peer), accept == 0);
        }
        assert_eq!(
            self.sync.as_ref().unwrap().feedback(&peer),
            (String::new(), false)
        );
        Ok(())
    }
}

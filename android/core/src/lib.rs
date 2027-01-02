#[path = "../../../src/abilities.rs"]
mod abilities;
mod catalog_tools;
mod editor;
mod exchange;
mod history;
mod journal;
mod merge;
#[cfg(test)]
mod parity_tests;
mod practice;
mod versions;
#[cfg(test)]
use catalog::SAMPLE;
#[path = "../../../src/catalog_format.rs"]
mod catalog_format;
#[allow(dead_code)]
#[path = "../../../src/lists.rs"]
mod lists;
#[path = "../../../src/poster_data.rs"]
mod poster_data;

#[allow(dead_code)]
#[path = "../../../src/model.rs"]
mod model;
#[allow(dead_code)]
#[path = "../../../src/rules.rs"]
mod rules;
#[allow(dead_code)]
#[path = "../../../src/transfer.rs"]
mod transfer;

#[cfg(test)]
mod catalog {
    pub const SAMPLE: &str = include_str!("../../../assets/sample-catalog.json");
}

use jni::{
    JNIEnv,
    objects::{JClass, JString},
    sys::{jbyteArray, jstring},
};
use model::{Catalog, Deck, Entry};
use serde::Serialize;
use serde_json::json;
use std::{
    collections::{BTreeSet, HashMap},
    sync::Mutex,
};

#[derive(Default)]
struct Session {
    catalog: Option<Catalog>,
    history: history::History,
    sizes: journal::Sizes,
    pending_history: Option<Vec<u8>>,
    // Never persisted. Restart, explicit checkpoints and sync all close edit groups.
    open_quantity_edit: Option<String>,
    filters: catalog_tools::Filters,
    practice: practice::Practice,
    library: Vec<(String, Deck)>,
    active: usize,
    draft: bool,
    query: String,
    deck_only: bool,
}

#[derive(Serialize)]
struct Tile<'a> {
    id: &'a str,
    name: &'a str,
    kind: &'a str,
    cost: i32,
    qty: i32,
    side: i32,
    limit: i32,
    side_limit: i32,
    playable: bool,
    colors: &'a [String],
    #[serde(skip_serializing_if = "Option::is_none", rename = "sideArt")]
    side_art: Option<&'a str>,
    art: &'a str,
}

#[derive(Serialize)]
struct DeckStatus<'a> {
    total: i32,
    size: i32,
    #[serde(rename = "underfilledOnly")]
    underfilled_only: bool,
    #[serde(rename = "colorLimit")]
    color_limit: usize,
    cover: Option<&'a str>,
    colors: BTreeSet<&'a str>,
    issues: Vec<String>,
    deck: &'a Deck,
    active: usize,
}

#[derive(Serialize)]
struct Screen<'a> {
    #[serde(flatten)]
    status: DeckStatus<'a>,
    #[serde(rename = "deckId")]
    deck_id: &'a str,
    #[serde(flatten)]
    rows: Tiles<'a>,
    editable: bool,
}

#[derive(Serialize)]
struct Step<'a> {
    #[serde(flatten)]
    status: DeckStatus<'a>,
    id: &'a str,
    qty: i32,
    side: i32,
}

#[derive(Serialize)]
struct DeckPane<'a> {
    id: &'a str,
    #[serde(flatten)]
    rows: Tiles<'a>,
}

#[derive(Serialize)]
struct Tiles<'a> {
    #[serde(rename = "sideOrder", skip_serializing_if = "Vec::is_empty")]
    side_order: Vec<usize>,
    cards: Vec<Tile<'a>>,
}

#[derive(Clone, Copy, Default)]
struct Sections<'a> {
    main: Option<&'a Entry>,
    side: Option<&'a Entry>,
}

type Entries<'a> = HashMap<&'a str, Sections<'a>>;

// Match the tile and the Android row's fallback when sideArt is absent.
fn displayed_art<'a>(card: &'a model::Card, deck: &Deck) -> (Option<&'a str>, Option<&'a str>) {
    let entry = |side| {
        deck.entries
            .iter()
            .find(|e| e.card_number == card.card_number && e.section == card.section(side))
    };
    let side = entry(true);
    let main = editor::artwork(card, entry(false).or(side));
    (
        main,
        side.and_then(|e| editor::artwork(card, Some(e))).or(main),
    )
}

fn tiles<'a>(
    cat: &'a Catalog,
    deck: &Deck,
    query: &str,
    filters: &catalog_tools::Filters,
    colors: &BTreeSet<&str>,
    deck_only: bool,
) -> Tiles<'a> {
    let mut entries = Entries::with_capacity(deck.entries.len());
    for e in &deck.entries {
        let Some(c) = cat.card(&e.card_number) else {
            continue;
        };
        if e.section == c.section(false) {
            entries.entry(&e.card_number).or_default().main = Some(e);
        } else if e.section == "CONSIDERING" {
            entries.entry(&e.card_number).or_default().side = Some(e);
        }
    }
    let rows = catalog_tools::results(cat, query, filters, colors, deck_only.then_some(&entries));
    // A card can belong to both sections. Reuse the same tile and its two
    // printings while letting Side switch instantly to its own order.
    let mut side_order = Vec::new();
    if deck_only {
        side_order.extend(
            (0..rows.len()).filter(|&i| entries[rows[i].card_number.as_str()].side.is_some()),
        );
        side_order.sort_by_key(|&i| model::editor_key(Some(rows[i]), &rows[i].card_number, true));
    }
    let cards = rows
        .into_iter()
        .map(|c| {
            let Sections { main, side } = entries
                .get(c.card_number.as_str())
                .copied()
                .unwrap_or_default();
            Tile {
                id: &c.card_number,
                name: &c.name,
                kind: &c.kind,
                cost: c.cost.unwrap_or(-1),
                qty: main.map_or(0, |e| e.quantity),
                side: side.map_or(0, |e| e.quantity),
                playable: c.playable(),
                colors: &c.colors,
                limit: cat.rules.limit(c, false).clamp(0, 1000),
                side_limit: cat.rules.limit(c, true).clamp(0, 1000),
                side_art: side.and_then(|e| editor::artwork(c, Some(e))),
                art: editor::artwork(c, main.or(side)).unwrap_or(""),
            }
        })
        .collect();
    Tiles { cards, side_order }
}

fn encode_reply(value: impl Serialize) -> Result<String, String> {
    serde_json::to_string(&value).map_err(|_| "Could not encode deck".into())
}

#[derive(serde::Deserialize)]
struct View {
    #[serde(default)]
    id: String,
    #[serde(default)]
    query: String,
    filters: catalog_tools::Filters,
}

fn named(name: &str) -> (String, Deck) {
    (
        history::id(),
        Deck {
            name: name.into(),
            ..Deck::default()
        },
    )
}

// Validation always reports a size mismatch. A draft has no other issues.
fn underfilled_only(analysis: &rules::Analysis, total: i32, size: i32) -> bool {
    total < size && analysis.errors.len() == 1 && analysis.warnings.is_empty()
}

fn can_edit(cat: &Catalog, deck: &Deck) -> bool {
    deck.other.get("format").is_none_or(|v| v == "standard")
        && deck.entries.iter().all(|e| {
            cat.card(&e.card_number).is_some_and(|c| {
                e.section == "CONSIDERING" || c.section(false) == e.section && c.playable()
            })
        })
}

impl Session {
    // Catalog and settings are already encoded by JSONObject on the serial
    // worker. Write the revisions directly so Android cannot coerce extension
    // numbers (e.g. 1.0 to 1) or round IDs while re-encoding the history.
    fn private_archive(&mut self, catalog: &str, settings: &str) -> Option<Vec<u8>> {
        let mut bytes = format!(
            r#"{{"format":"lock-on-archive","formatVersion":1,"catalog":{catalog},"settings":{settings},"keptFolders":"#
        )
        .into_bytes();
        serde_json::to_writer(&mut bytes, &self.history.kept_folders).ok()?;
        bytes.extend_from_slice(br#","revisions":["#);
        for (i, revision) in self.history.revisions.iter().enumerate() {
            if i > 0 {
                bytes.push(b',');
            }
            serde_json::to_writer(&mut bytes, revision).ok()?;
            if bytes.len() > transfer::MAX_BYTES {
                return None;
            }
        }
        bytes.extend_from_slice(b"]}");
        if bytes.len() > transfer::MAX_BYTES {
            return None;
        }
        self.open_quantity_edit = None;
        Some(bytes)
    }

    fn request(&mut self, op: &str, arg: &str, n: i32) -> Result<String, String> {
        if matches!(op, "init" | "prepare") {
            let mut cat: Catalog = serde_json::from_str(arg).map_err(|_| "Invalid catalog")?;
            cat.prepare();
            *self = Self {
                catalog: Some(cat),
                library: vec![named("My deck")],
                draft: true,
                ..Self::default()
            };
            if op == "prepare" {
                return Ok("{}".into());
            }
        }
        if let Some(response) = catalog_tools::handle(self, op, arg, n)? {
            return Ok(response);
        }
        // Keep profile loading separate from building the one visible page.
        // Legacy selection indices are still validated against the loaded history.
        if matches!(op, "loadProfile" | "loadJournal" | "restoreProfile") {
            let action = match op {
                "loadProfile" => "load",
                "loadJournal" => "loadJournal",
                _ => "restore",
            };
            self.mutate(action, arg, n)?;
            return Ok("{}".into());
        }
        let cat = self.catalog.as_ref().ok_or("Load a catalog first")?;
        let (key, deck) = &self.library[self.active];
        let mut previous = None;
        if matches!(
            op,
            "syncState"
                | "mirrorState"
                | "mirrorId"
                | "switch"
                | "versions"
                | "keepVersion"
                | "export"
        ) {
            self.open_quantity_edit = None;
        }
        match op {
            "init" | "filters" | "keepVersion" => (),
            // Wide view needs only the selected deck, independent of the catalog pane.
            "deckPane" => {
                return encode_reply(DeckPane {
                    id: key,
                    rows: tiles(
                        cat,
                        deck,
                        "",
                        &catalog_tools::Filters::default(),
                        &BTreeSet::new(),
                        true,
                    ),
                });
            }
            "syncId" | "mirrorId" => {
                return Ok(
                    json!({"deviceId":self.history.device_id,"count":self.history.revisions.len()})
                        .to_string(),
                );
            }
            "mergeIndex" => {
                self.open_quantity_edit = None;
                return merge::index(&self.history);
            }
            "mergeRows" => return merge::rows(&self.history, arg),
            "replayPage" => return merge::replay_page(arg),
            "mirrorState" => return self.history.mirror_state(&self.library),
            "syncState" => return Ok(self.history.state(&self.library).to_string()),
            "shareCopies" => {
                if self.draft {
                    return Err("Open a saved deck first".into());
                }
                return editor::shared_copies(&self.library, arg);
            }
            "shareCopy" => {
                if self.draft {
                    return Err("Open a saved deck first".into());
                }
                return serde_json::to_string(&editor::shared_copy(deck.clone())?)
                    .map_err(|_| "Could not prepare a copy".into());
            }
            "library" => return Ok(self.library_info().to_string()),
            "versions" | "versionPage" | "versionChanges" | "versionReview" => {
                return self.history.versions(key, deck, op, arg, n);
            }
            "analysis" => {
                let a = rules::Analysis::new(cat, deck);
                // Keep the original display strings for older clients. The table needs
                // separate fields, including when a card name contains punctuation.
                let pilot_rows = |rows: &[rules::Link]| {
                    rows.iter().map(|row| {
                    json!({"unit":row.unit,"detail":if row.pilots.is_empty() {&row.condition} else {&row.pilots}})
                }).collect::<Vec<_>>()
                };
                return Ok(json!({"lines":a.lines(), "score":rules::score(deck.matches.iter()),
                    "underfilledOnly":underfilled_only(&a,deck.count("MAIN"),cat.rules.main_deck_size),
                    "pilotMatches":pilot_rows(&a.links), "pilotRequirements":pilot_rows(&a.unlinked),
                    "rules":cat.rules.name,"resources":deck.count("RESOURCE"),"side":deck.count("CONSIDERING"),
                    "levels":a.levels, "costs":a.costs, "types":a.types, "colors":a.colors,
                    "errors":a.errors, "warnings":a.warnings, "links":a.links, "unlinked":a.unlinked,
                    "burst":a.burst, "blocker":a.blocker}).to_string());
            }
            // Keep Analysis lookups independent of the player's catalog and add-card filters.
            "matchingPilots" => {
                let choices: Vec<_> = rules::matching_pilots(cat, arg)
                    .map(|card| {
                        json!({
                            "id":card.card_number,"name":card.name,
                            "art":displayed_art(card,deck).0.unwrap_or(""),
                            "limit":cat.rules.limit(card,false),
                            "side_limit":cat.rules.limit(card,true)
                        })
                    })
                    .collect();
                return Ok(json!({"pilots":choices}).to_string());
            }
            "cardInfo" => return editor::card_info(cat, deck, arg),
            "practice" => return practice::request(&mut self.practice, cat, deck, arg),
            "exchange" => return exchange::request(cat, deck, arg, n),
            "switch" => {
                if n < 0 || n as usize >= self.library.len() {
                    return Err("No such deck".into());
                }
                if !arg.is_empty() {
                    let view: View = serde_json::from_str(arg).map_err(|_| "Invalid view")?;
                    if self.library[n as usize].0 != view.id {
                        return Err("Deck list changed. Select the deck again.".into());
                    }
                    self.filters = view.filters;
                    self.query = view.query;
                    self.deck_only = true;
                }
                self.active = n as usize;
                self.practice = Default::default();
            }
            "export" => {
                let groups = self.history.heads_by_deck();
                if self
                    .library
                    .iter()
                    .any(|(k, _)| groups.get(k.as_str()).is_some_and(|heads| heads.len() > 1))
                {
                    return Err("Resolve deck conflicts before exporting".into());
                }
                let decks = if self.draft {
                    &[][..]
                } else {
                    &self.library[..]
                };
                return Ok(json!({"backup":transfer::encode(decks, history::now())?, "active":self.active}).to_string());
            }
            "search" => {
                self.query = arg.to_owned();
                self.deck_only = n == 1;
            }
            "view" | "startView" | "bindView" | "catalogIds" => {
                let view: View = serde_json::from_str(arg).map_err(|_| "Invalid view")?;
                if op == "catalogIds" && n != 0 {
                    return Err("Expected catalog view".into());
                }
                if op == "startView"
                    && let Some(i) = self.library.iter().position(|(id, _)| *id == view.id)
                {
                    self.active = i;
                }
                self.filters = view.filters;
                self.query = view.query;
                self.deck_only = n == 1;
                // Java already has the matching page. Keep future edits and
                // searches bound to it without serializing that page again.
                if op == "bindView" {
                    return Ok("{}".into());
                }
                // Java has all tiles for this deck and catalog. Reuse the same
                // ordering and filters as tiles() and send only the matching IDs.
                if op == "catalogIds" {
                    #[derive(Serialize)]
                    struct Selection<'a> {
                        matches: Vec<&'a str>,
                    }
                    let colors = rules::colors(&self.library[self.active].1, cat);
                    let cards =
                        catalog_tools::results(cat, &self.query, &self.filters, &colors, None);
                    return encode_reply(Selection {
                        matches: cards.iter().map(|c| c.card_number.as_str()).collect(),
                    });
                }
            }
            _ => previous = self.mutate(op, arg, n)?,
        }
        let cat = self.catalog.as_ref().ok_or("Load a catalog first")?;
        let deck = &self.library[self.active].1;
        let mut analysis = rules::Analysis::validation(cat, deck);
        let conflicted = self.open_quantity_revision().is_none()
            && self.history.conflict(&self.library[self.active].0);
        let editable = !conflicted && can_edit(cat, deck);
        if conflicted {
            analysis
                .warnings
                .push("Resolve conflicting versions before editing.".into());
        } else if !editable {
            analysis.warnings.push("Read-only. Some cards, sections or rules are unavailable in this catalog. The backup keeps every entry.".into());
        }
        let total = deck.count("MAIN");
        let status = DeckStatus {
            active: self.active,
            total,
            size: cat.rules.main_deck_size,
            underfilled_only: underfilled_only(&analysis, total, cat.rules.main_deck_size),
            color_limit: cat.rules.max_colors,
            cover: editor::cover_art(cat, deck),
            colors: analysis.colors.keys().map(String::as_str).collect(),
            issues: analysis
                .errors
                .into_iter()
                .chain(analysis.warnings)
                .collect(),
            deck,
        };
        if matches!(op, "step" | "side")
            && !self.deck_only
            && let Some(before) = previous
        {
            let card = cat.card(arg).ok_or("Unknown card")?;
            let side = deck.copies(arg, card.section(true));
            // A first or last side copy can switch the displayed printing.
            // Repeated copies keep the same artwork and filter membership.
            let compact = if op == "side" {
                (side > 0 && before.copies(arg, card.section(true)) > 0)
                    || displayed_art(card, &before) == displayed_art(card, deck)
            } else {
                !self
                    .filters
                    .needs_refresh(cat, &self.query, card, &before, deck, &status.colors)
            };
            if compact {
                return encode_reply(Step {
                    status,
                    id: arg,
                    qty: deck.copies(arg, card.section(false)),
                    side,
                });
            }
        }
        encode_reply(Screen {
            deck_id: &self.library[self.active].0,
            rows: tiles(
                cat,
                deck,
                &self.query,
                &self.filters,
                &status.colors,
                self.deck_only,
            ),
            status,
            editable,
        })
    }
}

static STATE: Mutex<Option<Session>> = Mutex::new(None);

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_lockon_rustlab_MainActivity_privateArchive(
    mut env: JNIEnv,
    _: JClass,
    catalog: JString,
    settings: JString,
) -> jbyteArray {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let catalog: String = env.get_string(&catalog).ok()?.into();
        let settings: String = env.get_string(&settings).ok()?.into();
        let bytes = STATE
            .lock()
            .ok()?
            .as_mut()?
            .private_archive(&catalog, &settings)?;
        env.byte_array_from_slice(&bytes).ok().map(|a| a.into_raw())
    }))
    .ok()
    .flatten()
    .unwrap_or(std::ptr::null_mut())
}

// The serial JNI queue saves immediately after a mutation. Avoid allocating
// an escaped JSON envelope and a Java UTF-16 copy of the entire journal.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_lockon_rustlab_MainActivity_savedHistory(
    env: JNIEnv,
    _: JClass,
    stored: jni::sys::jint,
) -> jbyteArray {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let bytes = STATE
            .lock()
            .ok()?
            .as_mut()?
            .take_batch(stored.try_into().ok()?)
            .ok()?;
        env.byte_array_from_slice(&bytes).ok().map(|a| a.into_raw())
    }))
    .ok()
    .flatten()
    .unwrap_or(std::ptr::null_mut())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_app_lockon_rustlab_MainActivity_request(
    mut env: JNIEnv,
    _: JClass,
    op: JString,
    arg: JString,
    n: i32,
) -> jstring {
    let response = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let op: String = env.get_string(&op).map_err(|_| "Invalid operation")?.into();
        let arg: String = env.get_string(&arg).map_err(|_| "Invalid argument")?.into();
        let mut state = STATE.lock().map_err(|_| "Restart the app")?;
        state.get_or_insert_default().request(&op, &arg, n)
    }))
    .unwrap_or(Err("Request failed".into()))
    .unwrap_or_else(|msg| json!({"error":msg}).to_string());
    env.new_string(response)
        .map_or(std::ptr::null_mut(), |s| s.into_raw())
}

#[cfg(test)]
mod mobile_tests {
    use super::*;
    use serde_json::Value;

    fn run(s: &mut Session, op: &str, arg: &str, n: i32) -> Value {
        serde_json::from_str(&s.request(op, arg, n).unwrap()).unwrap()
    }

    #[test]
    fn phone_destinations_keep_selection_and_share_only_valid_copies() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        let empty = run(&mut s, "library", "", 0);
        assert!(empty["rows"].as_array().unwrap().is_empty());
        assert!(empty["picks"].is_array());
        run(&mut s, "load", &backup(), 0);
        let info = run(&mut s, "library", "", 0);
        assert_eq!(info["rows"][0]["id"], "a");
        assert!(info["rows"][0]["limit"].as_i64().unwrap() > 0);
        let current = s.active;
        let copies = run(&mut s, "shareCopies", r#"["b","a"]"#, 0);
        assert_eq!(copies["decks"][1]["name"], "空");
        assert!(copies["decks"][1]["folder"].is_null());
        assert!(
            copies["decks"][1]["matches"]
                .as_array()
                .is_none_or(Vec::is_empty)
        );
        for input in [r#"["b","b"]"#, r#"["a","unknown"]"#, "[]", "false"] {
            assert!(s.request("shareCopies", input, 0).is_err());
        }
        assert_eq!(s.active, current);
        let stats = run(&mut s, "analysis", "", 0);
        assert!(stats["types"].is_object() && stats["levels"].is_object());
        assert!(stats["links"].is_array() && stats["errors"].is_array());
    }

    #[test]
    fn analysis_reports_missing_pilots_with_zero_or_some_links() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        run(&mut s, "step", "SMP-004", 1);
        run(&mut s, "side", "SMP-005", 1);
        let missing = run(&mut s, "analysis", "", 0);
        assert_eq!(missing["links"], json!([]));
        assert_eq!(missing["pilotMatches"], json!([]));
        assert_eq!(
            missing["pilotRequirements"],
            json!([{"unit":"Aegis Prototype","detail":"Captain Mira Sol"}])
        );
        assert_eq!(
            missing["unlinked"],
            json!(["Aegis Prototype   →   Captain Mira Sol"])
        );
        run(&mut s, "step", "SMP-005", 1);
        run(&mut s, "step", "SMP-010", 1);
        let mixed = run(&mut s, "analysis", "", 0);
        assert_eq!(mixed["links"], missing["unlinked"]);
        assert_eq!(mixed["pilotMatches"], missing["pilotRequirements"]);
        assert_eq!(
            mixed["unlinked"],
            json!(["Inferno Lancer   →   Ace Rook Vance"])
        );
    }

    #[test]
    fn editor_only_marks_underfilled_decks_without_other_issues_as_drafts() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        let draft = run(&mut s, "step", "SMP-001", 1);
        assert_eq!(draft["underfilledOnly"], true);
        assert_eq!(run(&mut s, "analysis", "", 0)["underfilledOnly"], true);
        run(&mut s, "step", "SMP-008", 1);
        let invalid = run(&mut s, "step", "SMP-015", 1);
        assert_eq!(invalid["underfilledOnly"], false);
        assert_eq!(run(&mut s, "analysis", "", 0)["underfilledOnly"], false);
        assert_eq!(invalid["issues"].as_array().unwrap().len(), 2);
        assert_eq!(s.library_info()["rows"][0]["issueCount"], 2);
        let fixed = run(&mut s, "step", "SMP-015", -1);
        assert_eq!(fixed["underfilledOnly"], true);
        assert_eq!(s.library_info()["rows"][0]["issueCount"], 0);
    }

    #[test]
    fn side_copies_patch_counts_only_in_the_catalog_with_unchanged_art() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        run(&mut s, "step", "SMP-001", 1);
        for (delta, count) in [(1, 1), (1, 2), (-1, 1), (-1, 0)] {
            let patch = run(&mut s, "side", "SMP-001", delta);
            assert!(patch.get("cards").is_none());
            assert_eq!(patch["qty"], 1);
            assert_eq!(patch["side"], count);
            assert_eq!(patch["total"], 1);
        }
        run(&mut s, "search", "", 1);
        assert!(run(&mut s, "side", "SMP-001", 1)["cards"].is_array());
        assert!(run(&mut s, "side", "SMP-001", 1)["cards"].is_array());
    }

    #[test]
    fn side_boundaries_check_both_printings_including_the_main_fallback() {
        let mut source: Value = serde_json::from_str(catalog::SAMPLE).unwrap();
        source["printings"][0]["artworkUrl"] = json!("base");
        source["printings"][1]["artworkUrl"] = json!("alternate");
        let choice = r#"{"id":"SMP-001","printing":"SMP-001-P1"}"#;
        for main in ["none", "base", "alternate"] {
            for side in ["none", "base", "alternate"] {
                let mut s = Session::default();
                run(&mut s, "init", &source.to_string(), 0);
                let add = |s: &mut Session, art, n| match art {
                    "base" => {
                        run(s, if n == 0 { "step" } else { "side" }, "SMP-001", 1);
                    }
                    "alternate" => {
                        run(s, "addPrinting", choice, n);
                    }
                    _ => {}
                };
                add(&mut s, main, 0);
                add(&mut s, side, 1);
                let reply = run(
                    &mut s,
                    "side",
                    "SMP-001",
                    if side == "none" { 1 } else { -1 },
                );
                let changed = (main == "alternate") != (side == "alternate");
                assert_eq!(reply["cards"].is_array(), changed, "{main} + {side}");
                if !changed {
                    assert_eq!(reply["side"], i32::from(side == "none"));
                }
            }
        }
    }

    #[test]
    fn catalog_edits_only_resend_rows_when_filters_change_membership() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        run(&mut s, "filters", r#"{"deck_colors":true}"#, 0);
        let first = run(&mut s, "step", "SMP-001", 1);
        assert_eq!(first["colors"], json!(["BLUE"]));
        assert_eq!(first["qty"], 1);
        assert!(first.get("cards").is_none());
        let repeated = run(&mut s, "step", "SMP-001", 1);
        assert_eq!(repeated["qty"], 2);
        assert!(repeated.get("cards").is_none());
        assert_eq!(run(&mut s, "step", "SMP-001", -1)["qty"], 1);
        let two = run(&mut s, "step", "SMP-008", 1);
        assert_eq!(two["cards"].as_array().unwrap().len(), 16);
        assert_eq!(run(&mut s, "step", "SMP-002", 1)["qty"], 1);
        assert_eq!(run(&mut s, "step", "SMP-001", -1)["qty"], 0);
        let one = run(&mut s, "step", "SMP-008", -1);
        assert_eq!(one["cards"].as_array().unwrap().len(), 20);
        assert_eq!(run(&mut s, "step", "SMP-002", -1)["qty"], 0);
    }

    #[test]
    fn automatic_color_changes_account_for_queries_other_filters_and_multicolor_cards() {
        let mut source: Value = serde_json::from_str(catalog::SAMPLE).unwrap();
        source["cards"][14]["colors"] = json!(["GREEN", "WHITE"]);
        let mut s = Session::default();
        run(&mut s, "init", &source.to_string(), 0);
        run(&mut s, "filters", r#"{"deck_colors":true}"#, 0);
        // Even the first color rules out a card that needs two other colors.
        let narrowed = run(&mut s, "step", "SMP-001", 1);
        assert_eq!(narrowed["cards"].as_array().unwrap().len(), 19);
        run(&mut s, "search", "Lancer", 0);
        assert_eq!(run(&mut s, "step", "SMP-008", 1)["qty"], 1);
        run(
            &mut s,
            "view",
            r#"{"filters":{"deck_colors":true,"traits":"Orbital"}}"#,
            0,
        );
        assert_eq!(run(&mut s, "step", "SMP-008", -1)["qty"], 0);
        run(&mut s, "filters", r#"{"deck_colors":true}"#, 0);
        let full = run(&mut s, "step", "SMP-001", -1);
        assert_eq!(full["cards"].as_array().unwrap().len(), 20);
    }

    #[test]
    fn first_and_last_main_copy_preserve_side_printing_and_refresh_visible_art() {
        let mut source: Value = serde_json::from_str(catalog::SAMPLE).unwrap();
        source["printings"][0]["artworkUrl"] = json!("base");
        source["printings"][1]["artworkUrl"] = json!("alternate");
        let mut s = Session::default();
        let original = run(&mut s, "init", &source.to_string(), 0);
        let choice = r#"{"id":"SMP-001","printing":"SMP-001-P1"}"#;
        let side = run(&mut s, "addPrinting", choice, 1);
        let both = run(&mut s, "step", "SMP-001", 1);
        assert_eq!(both["cards"][0]["art"], original["cards"][0]["art"]);
        assert_eq!(both["cards"][0]["sideArt"], side["cards"][0]["art"]);
        assert_ne!(both["cards"][0]["sideArt"], both["cards"][0]["art"]);
        assert_eq!(run(&mut s, "step", "SMP-001", -1)["cards"], side["cards"]);
        // If both sections already show the same art, removing main is compact.
        run(&mut s, "addPrinting", choice, 0);
        assert_eq!(run(&mut s, "step", "SMP-001", -1)["qty"], 0);
        assert_eq!(run(&mut s, "deckPane", "", 0)["cards"][0], side["cards"][0]);
    }

    #[test]
    fn phone_and_wide_decks_follow_windows_order_for_every_catalog_sort() {
        let mut s = Session::default();
        let mut source: Value = serde_json::from_str(catalog::SAMPLE).unwrap();
        // Same level, lower cost. Side must ignore both type and cost.
        source["cards"][7]["cost"] = json!(1);
        run(&mut s, "init", &source.to_string(), 0);
        for id in [
            "019", "007", "006", "005", "002", "003", "015", "008", "009",
        ] {
            run(&mut s, "step", &format!("SMP-{id}"), 1);
        }
        for id in ["008", "005", "003", "006", "002", "014"] {
            run(&mut s, "side", &format!("SMP-{id}"), 1);
        }
        let wide = run(&mut s, "deckPane", "", 0);
        let cards = wide["cards"].as_array().unwrap();
        let main: Vec<_> = cards
            .iter()
            .filter(|c| c["qty"] != 0)
            .map(|c| &c["id"])
            .collect();
        assert_eq!(
            main,
            [
                "SMP-009", "SMP-008", "SMP-003", "SMP-015", "SMP-002", "SMP-005", "SMP-006",
                "SMP-007", "SMP-019"
            ]
        );
        let side: Vec<_> = wide["sideOrder"]
            .as_array()
            .unwrap()
            .iter()
            .map(|i| &cards[i.as_u64().unwrap() as usize]["id"])
            .collect();
        assert_eq!(
            side,
            [
                "SMP-006", "SMP-014", "SMP-003", "SMP-008", "SMP-002", "SMP-005"
            ]
        );
        for sort in 0..=6 {
            let view = json!({"filters":{"sort":sort}}).to_string();
            let catalog = run(&mut s, "view", &view, 0);
            assert!(catalog.get("sideOrder").is_none());
            if sort == 0 {
                assert_eq!(catalog["cards"][0]["id"], "SMP-001");
            }
            let phone = run(&mut s, "view", &view, 1);
            assert_eq!(phone["cards"], wide["cards"]);
            assert_eq!(phone["sideOrder"], wide["sideOrder"]);
            for tile in cards {
                assert!(catalog["cards"].as_array().unwrap().contains(tile));
            }
        }
    }

    #[test]
    fn compact_catalog_matches_full_pages_and_binds_future_edits() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        run(&mut s, "step", "SMP-001", 1);
        run(&mut s, "step", "SMP-008", 1);
        for sort in 0..=6 {
            for query in ["", "smp", "missing"] {
                let view = json!({
                    "query":query,"filters":{"sort":sort,"deck_colors":true,"types":["UNIT"]}
                })
                .to_string();
                let full = run(&mut s, "view", &view, 0);
                let ids: Vec<_> = full["cards"]
                    .as_array()
                    .unwrap()
                    .iter()
                    .map(|c| &c["id"])
                    .collect();
                run(&mut s, "search", "", 1);
                assert_eq!(run(&mut s, "catalogIds", &view, 0), json!({"matches":ids}));
            }
        }
        assert!(s.request("catalogIds", "bad", 0).is_err());
        assert!(s.request("catalogIds", r#"{"filters":{}}"#, 1).is_err());
        // The most recent query has no results. Losing a color has no effect
        // on its membership, so the next edit still returns just counts.
        let edit = run(&mut s, "step", "SMP-008", -1);
        assert_eq!(edit["qty"], 0);
        assert!(edit.get("cards").is_none());
    }

    #[test]
    fn cached_view_rebinds_query_filters_and_deck_mode_without_rows() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        run(&mut s, "step", "SMP-001", 1);
        run(&mut s, "side", "SMP-008", 1);
        let view = r#"{"query":"Lancer","filters":{"types":["UNIT"],"colors":["BLUE"]}}"#;
        let expected = run(&mut s, "view", view, 1);
        run(&mut s, "view", r#"{"filters":{"types":["RESOURCE"]}}"#, 0);
        assert_eq!(run(&mut s, "bindView", view, 1), json!({}));
        assert!(s.request("bindView", "invalid", 0).is_err());
        let edited = run(&mut s, "step", "SMP-002", 1);
        assert_eq!(edited["cards"], expected["cards"]);
        assert_eq!(edited["cards"].as_array().unwrap().len(), 1);
        assert_eq!(edited["cards"][0]["id"], "SMP-001");
        assert_eq!(run(&mut s, "bindView", view, 0), json!({}));
        assert_eq!(run(&mut s, "step", "SMP-002", -1)["qty"], 0);
        assert_eq!(
            run(&mut s, "search", "", 0)["cards"]
                .as_array()
                .unwrap()
                .len(),
            4
        );
    }

    #[test]
    fn edit_persist_draw() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        assert!(s.request("practice", "deal", 0).is_err());
        run(&mut s, "search", "smp001", 0);
        for i in 1..=4 {
            let page = run(&mut s, "adjust", "SMP-001", 1);
            assert_eq!(page["cards"].as_array().unwrap().len(), 1);
            assert_eq!(page["cards"][0]["qty"], i);
        }
        assert!(s.request("adjust", "SMP-001", 1).is_err());
        let deck = run(&mut s, "adjust", "SMP-002", 1)["deck"].to_string();
        run(&mut s, "init", catalog::SAMPLE, 0);
        assert_eq!(run(&mut s, "restore", &deck, 0)["total"], 5);
        assert!(
            s.request(
                "restore",
                r#"{"entries":[{"cardNumber":"SMP-001","quantity":-3}]}"#,
                0
            )
            .is_err()
        );
        let hand = run(&mut s, "practice", "deal", 0);
        let names = hand["hand"].as_array().unwrap();
        assert_eq!(names.len(), 5);
        assert_eq!(
            names.iter().filter(|v| v["name"] == "Lancer Frame").count(),
            4
        );
        run(&mut s, "search", "", 1);
        let after = run(&mut s, "adjust", "SMP-002", -1);
        assert_eq!(after["cards"].as_array().unwrap().len(), 1);
        assert_eq!(after["total"], 4);
    }

    fn backup() -> String {
        json!({
            "format":"lock-on-backup", "formatVersion":1, "exportedAt":1,
            "decks":[
                {"deckId":"a", "snapshot":{
                    "name":"空", "tags":["遊び"], "folder":"Group", "coverCard":"SMP-001",
                    "format":"standard", "notes":"Do not drop this", "custom":{"value":"kept"},
                    "entries":[
                        {"cardNumber":"SMP-001","quantity":2,"section":"MAIN","printingId":"foil"},
                        {"cardNumber":"SMP-001","quantity":1,"section":"CONSIDERING"}
                    ],
                    "matches":[{"id":"game","result":"WIN","playedAt":1761234567890_i64,"wentFirst":null,"notes":"ok"}]
                }},
                {"deckId":"b", "snapshot":{"name":"Missing card", "entries":[{"cardNumber":"UNKNOWN","quantity":1}]}}
            ]
        }).to_string()
    }

    #[test]
    fn folder_names_ignore_case_like_windows() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        run(&mut s, "import", &backup(), 0);
        let folder = |s: &Session, i: usize| s.library[i].1.folder.clone();
        let all = |s: &Session| s.library_info()["folders"].clone();
        let group = s
            .library
            .iter()
            .position(|(_, d)| d.folder.is_some())
            .unwrap();
        run(&mut s, "folder", r#"{"name":"group"}"#, 0);
        assert_eq!(all(&s), json!(["Group"]));
        run(&mut s, "switch", "", group as i32);
        run(
            &mut s,
            "metadata",
            r#"{"name":"A","notes":"","tags":[],"folder":"GROUP"}"#,
            0,
        );
        assert_eq!(folder(&s, group).as_deref(), Some("Group"));
        // Renaming can still correct a folder's own capitalization.
        run(&mut s, "folder", r#"{"old":"Group","name":"GROUP"}"#, 0);
        assert_eq!(folder(&s, group).as_deref(), Some("GROUP"));
        assert_eq!(all(&s), json!(["GROUP"]));
    }

    #[test]
    fn import_preserves_legacy_deck_metadata_and_active_selection() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        let legacy = r#"{"name":"","entries":[{"cardNumber":"SMP-002","quantity":3}]}"#;
        run(&mut s, "restore", legacy, 0);
        let page = run(&mut s, "import", &backup(), 0);
        assert_eq!(page["active"], 1);
        assert_eq!(
            s.library
                .iter()
                .map(|(_, d)| d.name.as_str())
                .collect::<Vec<_>>(),
            ["My deck", "空", "Missing card"]
        );
        assert_eq!(page["editable"], true);
        let mut expected = page["deck"].clone();
        expected["entries"][0]["quantity"] = json!(3);
        run(&mut s, "step", "SMP-001", 1);
        let data = run(&mut s, "export", "", 0);
        run(&mut s, "init", catalog::SAMPLE, 0);
        let restored = run(&mut s, "load", data["backup"].as_str().unwrap(), 1);
        assert_eq!(restored["deck"], expected);
        assert_eq!(run(&mut s, "switch", "", 0)["total"], 3);
        assert_eq!(run(&mut s, "switch", "", 2)["editable"], false);
        assert!(s.request("step", "SMP-002", 1).is_err());
        assert_eq!(run(&mut s, "new", "New", 0)["active"], 3);
        assert_eq!(run(&mut s, "switch", "", 1)["deck"], expected);
    }

    #[test]
    fn invalid_backup_cannot_replace_library_and_reimport_adds_copies() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        assert_eq!(run(&mut s, "import", &backup(), 0)["active"], 0);
        assert_eq!(s.library.len(), 2);
        let original = transfer::encode(&s.library, 0).unwrap();
        assert!(s.request("switch", "", 2).is_err());
        assert!(
            s.request("import", &backup().replace("UNKNOWN", ""), 0)
                .is_err()
        );
        assert_eq!(transfer::encode(&s.library, 0).unwrap(), original);
        assert_eq!(run(&mut s, "import", &backup(), 0)["active"], 2);
        assert_eq!(s.library.len(), 4);
        assert_eq!(transfer::encode(&s.library[..2], 0).unwrap(), original);
        assert_ne!(s.library[0].0, s.library[2].0);
        assert_ne!(s.library[1].0, s.library[3].0);
        assert_eq!(
            transfer::decode(&transfer::encode(&s.library, 0).unwrap())
                .unwrap()
                .len(),
            4
        );
    }

    #[test]
    fn archive_keeps_local_decks_and_exposes_conflicts() {
        const ARCHIVE: &str = include_str!("../../../fixtures/kotlin-archive.json");
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        run(&mut s, "new", "Keep me", 0);
        let mut conflict: Value = serde_json::from_str(ARCHIVE).unwrap();
        conflict["revisions"][1]["parents"] = json!([]);
        let mut branched = Session::default();
        run(&mut branched, "init", catalog::SAMPLE, 0);
        run(&mut branched, "archive", &conflict.to_string(), 0);
        assert_eq!(run(&mut branched, "versions", "", 0)["conflict"], true);
        assert!(branched.request("export", "", 0).is_err());
        assert_eq!(s.library.len(), 1);
        let page = run(&mut s, "archive", ARCHIVE, 0);
        assert_eq!(page["active"], 1);
        assert_eq!(s.library.len(), 3);
        assert_eq!(s.library[0].1.name, "Keep me");
        let original = transfer::active_from_archive(ARCHIVE).unwrap();
        assert_eq!(json!(&s.library[1..]), json!(original));
    }

    #[test]
    #[ignore = "requires the 1,300-card release catalog in local/catalog.json"]
    fn printing_and_wide_editor_do_not_change_catalog_search() {
        let data = std::fs::read_to_string("../../local/catalog.json").unwrap();
        let mut s = Session::default();
        run(&mut s, "init", &data, 0);
        run(&mut s, "search", "ST01-001", 0);
        let bad = r#"{"id":"ST06-007","printing":"missing"}"#;
        assert!(s.request("addPrinting", bad, 0).is_err());
        assert!(s.library[0].1.entries.is_empty());
        let choice = r#"{"id":"ST06-007","printing":"ST06-007_p1"}"#;
        let main = run(&mut s, "addPrinting", choice, 0);
        assert_eq!(main["cards"][0]["id"], "ST01-001");
        run(&mut s, "side", "ST06-007", 1);
        let pane = run(&mut s, "deckPane", "", 0);
        assert_eq!(pane["cards"][0]["id"], "ST06-007");
        assert_ne!(pane["cards"][0]["sideArt"], pane["cards"][0]["art"]);
        let both = run(&mut s, "printing", choice, 2);
        assert_eq!(both["cards"][0]["id"], "ST01-001");
        assert_eq!(both["cards"].as_array().unwrap().len(), 1);
        let card = &run(&mut s, "deckPane", "", 0)["cards"][0];
        assert_eq!(card["sideArt"], card["art"]);
        assert_eq!(card["qty"], 1);
        assert_eq!(card["side"], 1);
    }

    #[test]
    #[ignore = "requires the 1,300-card release catalog in local/catalog.json"]
    fn every_catalog_card_imports_from_each_list_style() {
        let data = std::fs::read_to_string("../../local/catalog.json").unwrap();
        let mut s = Session::default();
        run(&mut s, "init", &data, 0);
        let cat = s.catalog.as_ref().unwrap();
        let cards: Vec<_> = cat.cards.iter().filter(|c| c.playable()).collect();
        let check = |cards: &[&model::Card], style: &str, count: i32| {
            let list: Vec<_> = cards
                .iter()
                .map(|c| style.replace("ID", &c.card_number).replace("NAME", &c.name))
                .collect();
            let decks = exchange::LISTS
                .import(&list.join("\n"), cat, "")
                .expect(style);
            let entries = &decks[0].entries;
            assert_eq!(entries.len(), cards.len(), "{style}");
            for (e, c) in entries.iter().zip(cards) {
                assert_eq!(
                    (&e.card_number, e.quantity),
                    (&c.card_number, count),
                    "{style}"
                );
            }
        };
        for (style, count) in [
            ("3 ID", 3),
            ("3 ID NAME", 3),
            ("3 NAME (ID)", 3),
            ("3x NAME [ID]", 3),
            ("ID", 1),
            ("ID NAME", 1),
            ("ID x3", 3),
            ("ID NAME x3", 3),
            ("ID NAME 3", 3),
        ] {
            check(&cards, style, count);
        }
        // A name shared by several cards must ask for the number, never guess.
        let same = |c: &model::Card| {
            let name = model::fold(&c.name);
            cards
                .iter()
                .filter(|v| model::fold(&v.name) == name)
                .count()
        };
        let (unique, shared): (Vec<_>, Vec<_>) = cards.iter().partition(|c| same(c) == 1);
        assert!(!unique.is_empty() && !shared.is_empty());
        check(&unique, "3 NAME", 3);
        check(&unique, "NAME x3", 3);
        let error = exchange::LISTS
            .import(&shared[0].name, cat, "")
            .err()
            .unwrap();
        assert!(error.contains("Use a card number"), "{error}");
    }

    #[test]
    #[ignore = "requires the 1,300-card release catalog in local/catalog.json"]
    fn desktop_catalog() {
        let data = std::fs::read_to_string("../../local/catalog.json").unwrap();
        let mut s = Session::default();
        let first = run(&mut s, "init", &data, 0);
        assert_eq!(run(&mut s, "catalogCheck", &data, 0)["count"], 1300);
        assert_eq!(first["cards"].as_array().unwrap().len(), 1300);
        let hit = run(&mut s, "search", "EB01-001", 0);
        assert_eq!(hit["cards"][0]["art"].as_str().unwrap().len(), 64);
        let edit = run(&mut s, "step", "EB01-001", 1);
        assert_eq!(edit["total"], 1);
        assert_eq!(edit["qty"], 1);
        assert!(edit.get("cards").is_none());
        let view = r#"{"filters":{"deck_colors":true}}"#;
        let full = s.request("view", view, 0).unwrap();
        let ids = s.request("catalogIds", view, 0).unwrap();
        eprintln!(
            "Catalog {} bytes, ordered IDs {} bytes",
            full.len(),
            ids.len()
        );
        assert!(ids.len() < full.len() / 10);
        let last = s.request("step", "EB01-001", -1).unwrap();
        let first = s.request("step", "EB01-001", 1).unwrap();
        eprintln!(
            "Catalog {} bytes, first copy {} bytes, last copy {} bytes",
            full.len(),
            first.len(),
            last.len()
        );
        assert!(first.len() < full.len() / 100 && last.len() < full.len() / 100);
        let side = s.request("side", "EB01-001", 1).unwrap();
        let repeated = s.request("side", "EB01-001", 1).unwrap();
        eprintln!(
            "Side first {} bytes, second {} bytes",
            side.len(),
            repeated.len()
        );
        for (reply, count) in [
            (side, 1),
            (repeated, 2),
            (s.request("side", "EB01-001", -1).unwrap(), 1),
            (s.request("side", "EB01-001", -1).unwrap(), 0),
        ] {
            assert!(reply.len() < full.len() / 100);
            let patch: Value = serde_json::from_str(&reply).unwrap();
            assert_eq!(patch["side"], count);
            assert!(patch.get("cards").is_none());
        }
        assert_eq!(
            run(&mut s, "view", view, 0),
            serde_json::from_str::<Value>(&full).unwrap()
        );
    }
}

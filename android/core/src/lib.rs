// Android evaluates device colors in the view layer. The shared catalog has no desktop theme here.
type CatalogColors = ();
mod catalog_tools;
mod editor;
mod exchange;
mod history;
#[cfg(test)]
mod parity_tests;
mod practice;
use catalog_tools::release_rank;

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
use model::{Catalog, Deck};
use serde::Serialize;
use serde_json::json;
use std::sync::Mutex;

#[derive(Default)]
struct Session {
    catalog: Option<Catalog>,
    history: history::History,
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
    art: &'a str,
}

#[derive(Serialize)]
struct Screen<'a> {
    ids: Vec<&'a str>,
    cards: Vec<Tile<'a>>,
    total: i32,
    size: i32,
    issues: Vec<String>,
    deck: &'a Deck,
    names: Vec<&'a str>,
    active: usize,
    editable: bool,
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

fn can_edit(cat: &Catalog, deck: &Deck) -> bool {
    deck.other.get("format").is_none_or(|v| v == "standard")
        && deck.entries.iter().all(|e| {
            cat.card(&e.card_number).is_some_and(|c| {
                e.section == "CONSIDERING" || c.section(false) == e.section && c.playable()
            })
        })
}

impl Session {
    fn take_history(&mut self) -> Result<Vec<u8>, String> {
        match self.pending_history.take() {
            Some(bytes) => Ok(bytes),
            // Settings and first launch save without changing history.
            None => {
                serde_json::to_vec(&self.history).map_err(|_| "Unable to encode history".into())
            }
        }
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
        if matches!(op, "loadProfile" | "restoreProfile") {
            let action = if op == "loadProfile" {
                "load"
            } else {
                "restore"
            };
            self.mutate(action, arg, n)?;
            return Ok("{}".into());
        }
        let cat = self.catalog.as_ref().ok_or("Load a catalog first")?;
        let (key, deck) = &self.library[self.active];
        // Crossing an empty section can change which printing supplies the tile.
        let refresh_art = op == "step"
            && (self.filters.deck_colors
                || deck
                    .entries
                    .iter()
                    .any(|e| e.card_number == arg && e.printing_id.is_some()));
        if matches!(
            op,
            "syncState" | "switch" | "versions" | "keepVersion" | "export"
        ) {
            self.open_quantity_edit = None;
        }
        match op {
            "init"|"filters"|"keepVersion"=>(),
            "syncId"=>return Ok(json!({"deviceId":self.history.device_id,"count":self.history.revisions.len()}).to_string()),
            "syncState"=>return Ok(self.history.state(&self.library).to_string()),
            "shareCopy" => {
                if self.draft {return Err("Open a saved deck first".into());}
                return serde_json::to_string(&editor::shared_copy(deck.clone())?)
                    .map_err(|_|"Could not prepare a copy".into());
            }
            "library"=>return Ok(self.library_info().to_string()),
            "versions"=>return Ok(self.history.versions(key,deck).to_string()),
            "analysis"=>return Ok(json!({"lines":rules::Analysis::new(cat,deck).lines(),"score":rules::score(deck.matches.iter()),"rules":cat.rules.name,"resources":deck.count("RESOURCE"),"side":deck.count("CONSIDERING")}).to_string()),
            "cardInfo"=>return editor::card_info(cat,deck,arg),
            "practice"=>return practice::request(&mut self.practice,cat,deck,arg),
            "exchange"=>return exchange::request(cat,deck,arg,n),
            #[cfg(test)]
            "persist"=>return Ok(json!({"backup":String::from_utf8(self.take_history()?).unwrap(),"active":self.active}).to_string()),
            "switch" => {
                if n < 0 || n as usize >= self.library.len() {return Err("No such deck".into());}
                if !arg.is_empty() {
                    let view:View=serde_json::from_str(arg).map_err(|_|"Invalid view")?;
                    if self.library[n as usize].0!=view.id {return Err("Deck list changed. Select the deck again.".into());}
                    self.filters=view.filters;
                    self.query=view.query;
                    self.deck_only=true;
                }
                self.active=n as usize;
                self.practice=Default::default();
            }
            "export" => {
                if self.library.iter().any(|(k,_)|self.history.conflict(k)){return Err("Resolve deck conflicts before exporting".into())}
                let decks=if self.draft{&[][..]}else{&self.library[..]};
                return Ok(json!({"backup":transfer::encode(decks, history::now())?, "active":self.active}).to_string());
            }
            "search" => {self.query=arg.to_owned();self.deck_only=n==1;}
            "view" | "startView" => {
                let view:View=serde_json::from_str(arg).map_err(|_|"Invalid view")?;
                if op=="startView" && let Some(i)=self.library.iter().position(|(id,_)|*id==view.id) {
                    self.active=i;
                }
                self.filters=view.filters;
                self.query=view.query;
                self.deck_only=n==1;
            }
            _=>self.mutate(op,arg,n)?,
        }
        let cat = self.catalog.as_ref().ok_or("Load a catalog first")?;
        let deck = &self.library[self.active].1;
        let mut analysis = rules::Analysis::new(cat, deck);
        let conflicted = self.history.conflict(&self.library[self.active].0);
        let editable = !conflicted && can_edit(cat, deck);
        if conflicted {
            analysis
                .warnings
                .push("Resolve conflicting versions before editing.".into());
        } else if !editable {
            analysis.warnings.push("Read-only. Some cards, sections or rules are unavailable in this catalog. The backup keeps every entry.".into());
        }
        // Catalog edits only change a quantity. Do not resend every card over JNI.
        if op == "step" && !self.deck_only && !refresh_art {
            let card = cat.card(arg).ok_or("Unknown card")?;
            return Ok(json!({
                "active": self.active, "id": arg, "qty": deck.copies(arg, card.section(false)),
                "total": deck.count("MAIN"), "size":cat.rules.main_deck_size, "deck": deck,
                "issues": analysis.errors.into_iter().chain(analysis.warnings).collect::<Vec<_>>()
            })
            .to_string());
        }
        // Each entry is unique by card and section. Index once instead of scanning
        // the entire deck up to three times for every catalog tile.
        let entries: std::collections::HashMap<_, _> = deck
            .entries
            .iter()
            .map(|e| ((e.card_number.as_str(), e.section.as_str()), e))
            .collect();
        let cards = catalog_tools::results(cat, &self.query, &self.filters, deck, |c| {
            let number = c.card_number.as_str();
            !self.deck_only
                || entries.contains_key(&(number, c.section(false)))
                || entries.contains_key(&(number, "CONSIDERING"))
        })
        .into_iter()
        .map(|c| {
            let number = c.card_number.as_str();
            let main = entries.get(&(number, c.section(false)));
            let side = entries.get(&(number, "CONSIDERING"));
            Tile {
                id: &c.card_number,
                name: &c.name,
                kind: &c.kind,
                cost: c.cost.unwrap_or(-1),
                qty: main.map_or(0, |e| e.quantity),
                side: side.map_or(0, |e| e.quantity),
                art: main
                    .or(side)
                    .and_then(|e| e.printing_id.as_ref())
                    .and_then(|p| c.variants.iter().find(|(id, _)| id == p))
                    .map(|v| v.1.as_str())
                    .or(c.art.as_deref())
                    .unwrap_or(""),
            }
        })
        .collect();
        serde_json::to_string(&Screen {
            ids: self.library.iter().map(|(id, _)| id.as_str()).collect(),
            cards,
            total: deck.count("MAIN"),
            size: cat.rules.main_deck_size,
            issues: analysis
                .errors
                .into_iter()
                .chain(analysis.warnings)
                .collect(),
            deck,
            names: self.library.iter().map(|(_, d)| d.name.as_str()).collect(),
            active: self.active,
            editable,
        })
        .map_err(|_| "Could not encode deck".into())
    }
}

static STATE: Mutex<Option<Session>> = Mutex::new(None);

// The serial JNI queue saves immediately after a mutation. Avoid allocating
// an escaped JSON envelope and a Java UTF-16 copy of the entire journal.
#[unsafe(no_mangle)]
pub extern "system" fn Java_app_lockon_rustlab_MainActivity_savedHistory(
    env: JNIEnv,
    _: JClass,
) -> jbyteArray {
    std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        let bytes = STATE.lock().ok()?.as_mut()?.take_history().ok()?;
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
    fn import_preserves_legacy_deck_metadata_and_active_selection() {
        let mut s = Session::default();
        run(&mut s, "init", catalog::SAMPLE, 0);
        let legacy = r#"{"name":"","entries":[{"cardNumber":"SMP-002","quantity":3}]}"#;
        run(&mut s, "restore", legacy, 0);
        let page = run(&mut s, "import", &backup(), 0);
        assert_eq!(page["active"], 1);
        assert_eq!(page["names"], json!(["My deck", "空", "Missing card"]));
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
    }
}

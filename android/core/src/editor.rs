use crate::{
    Session,
    history::{self, History, Result},
    model::{Card, Catalog, Deck, Entry, Game},
    rules, transfer,
};
use serde_json::{Value, json};

pub fn artwork<'a>(card: &'a Card, entry: Option<&Entry>) -> Option<&'a str> {
    entry
        .and_then(|e| e.printing_id.as_ref())
        .and_then(|p| card.variants.iter().find(|(id, _)| id == p))
        .map(|v| v.1.as_str())
        .or(card.art.as_deref())
}

pub fn cover_art<'a>(cat: &'a Catalog, d: &Deck) -> Option<&'a str> {
    let cover = d
        .cover_card
        .as_ref()
        .and_then(|key| cat.card(key))
        .or_else(|| {
            d.entries
                .iter()
                .filter(|e| e.section == "MAIN")
                .filter_map(|e| cat.card(&e.card_number))
                .max_by_key(|c| (c.kind == "UNIT", c.level))
        });
    cover.and_then(|c| {
        let main = d
            .entries
            .iter()
            .find(|e| e.card_number == c.card_number && e.section == "MAIN");
        artwork(c, main)
    })
}

// Match the desktop and Kotlin copy contract. A full merge or backup still
// includes the user's folder and game history.
pub fn shared_copy(mut deck: Deck) -> Result<Deck> {
    if deck.deleted || deck.entries.len() > 500 {
        return Err("Send an active deck with at most 500 entries".into());
    }
    deck.name = deck.name.chars().take(80).collect();
    deck.matches.clear();
    deck.folder = None;
    Ok(deck)
}

pub fn shared_copies(library: &[(String, Deck)], input: &str) -> Result<String> {
    let ids: Vec<String> = serde_json::from_str(input).map_err(|_| "Invalid selection")?;
    if !(1..=50).contains(&ids.len()) {
        return Err("Select 1 to 50 decks".into());
    }
    let mut requested = std::collections::HashSet::new();
    let mut decks = Vec::with_capacity(ids.len());
    for id in &ids {
        if !requested.insert(id) {
            return Err("Duplicate deck selection".into());
        }
        let (_, d) = library
            .iter()
            .find(|(key, _)| key == id)
            .ok_or("Deck selection has changed")?;
        decks.push(shared_copy(d.clone())?);
    }
    Ok(json!({"decks":decks}).to_string())
}

pub fn card_info(cat: &Catalog, d: &Deck, id: &str) -> Result<String> {
    let c = cat.card(id).ok_or("Card unavailable")?;
    let entry = |side| {
        d.entries
            .iter()
            .find(|e| e.card_number == id && e.section == c.section(side))
    };
    Ok(
        json!({"number":id,"main":entry(false),"side":entry(true),"variants":c.variants,
        "labels":c.variants.iter().map(|(id,_)| cat.printing_labels.get(id)).collect::<Vec<_>>(),
        "abilities":crate::abilities::parse(c.display()),"errata":crate::abilities::errata(c),"zones":c.zones,
        "text":c.display(),"kind":c.kind,"colors":c.colors,"ap":c.ap,"hp":c.hp,"level":c.level,"cost":c.cost,
        "traits":c.traits,"link":c.link,"set":c.set_code,"rarity":c.rarity,"playable":c.playable()})
        .to_string(),
    )
}
pub fn edit(cat: &Catalog, d: &mut Deck, op: &str, arg: &str, n: i32) -> Result<()> {
    let object = || serde_json::from_str::<Value>(arg).map_err(|_| "Invalid edit");
    match op {
        "replaceList" => crate::exchange::replace_list(cat, d, arg)?,
        "metadata" => {
            let v = object()?;
            let name = v["name"].as_str().unwrap_or_default().trim();
            if name.is_empty() {
                return Err("Enter a deck name".into());
            }
            d.name = name.to_string();
            d.notes = v["notes"].as_str().ok_or("Missing notes")?.to_string();
            d.folder = v["folder"]
                .as_str()
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(str::to_string);
            d.tags = serde_json::from_value(v["tags"].clone()).map_err(|_| "Invalid tags")?;
        }
        "cover" => {
            if !arg.is_empty() && cat.card(arg).is_none() {
                return Err("Unknown cover card".into());
            }
            d.cover_card = (!arg.is_empty()).then(|| arg.to_string());
        }
        "match" => {
            let mut g: Game = serde_json::from_str(arg).map_err(|_| "Invalid match")?;
            if g.id.is_empty() {
                g.id = history::id();
                g.played_at = history::now();
                d.matches.push(g);
            } else {
                let old = d
                    .matches
                    .iter_mut()
                    .find(|m| m.id == g.id)
                    .ok_or("Match unavailable")?;
                g.played_at = old.played_at;
                *old = g;
            }
        }
        "removeMatch" => d.matches.retain(|m| m.id != arg),
        "addPrinting" => {
            let v = object()?;
            let id = v["id"].as_str().ok_or("Missing card")?;
            let c = cat.card(id).ok_or("Unknown card")?;
            let first = d.copies(id, c.section(n == 1)) == 0;
            edit(cat, d, if n == 1 { "side" } else { "adjust" }, id, 1)?;
            if first {
                edit(cat, d, "printing", arg, n)?;
            }
        }
        "printing" => {
            let v = object()?;
            let c = cat
                .card(v["id"].as_str().unwrap_or_default())
                .ok_or("Unknown card")?;
            let printing = v["printing"].as_str().ok_or("Missing printing")?;
            if !printing.is_empty() && !c.variants.iter().any(|(p, _)| p == printing) {
                return Err("Unknown printing".into());
            }
            let mut found = false;
            for e in &mut d.entries {
                if e.card_number == c.card_number && (n == 2 || e.section == c.section(n == 1)) {
                    e.printing_id = (!printing.is_empty()).then(|| printing.to_owned());
                    found = true;
                }
            }
            if !found {
                return Err("Add the card first".into());
            }
        }
        "step" | "adjust" | "side" | "move" => {
            if !matches!(n, -1 | 1) {
                return Err("Adjust one card at a time".into());
            }
            let c = cat.card(arg).ok_or("Unknown card")?;
            if !c.playable() {
                return Err("Tokens cannot be added".into());
            }
            let side = op == "side" || op == "move" && n == 1;
            let section = c.section(side);
            let limit = cat.rules.limit(c, side).clamp(0, 1000);
            if (op == "move" || n == 1) && d.copies(arg, section) >= limit {
                return Err("Copy limit reached".into());
            }
            if op == "move" {
                let source = c.section(!side);
                let existing = d
                    .entries
                    .iter()
                    .find(|e| e.card_number == arg && e.section == source)
                    .ok_or("Nothing to move")?
                    .printing_id
                    .clone();
                d.adjust(c, source, -1, 1000);
                d.adjust(c, section, 1, limit);
                if let Some(e) = d
                    .entries
                    .iter_mut()
                    .find(|e| e.card_number == arg && e.section == section && e.quantity == 1)
                {
                    e.printing_id = existing;
                }
            } else {
                if n < 0 && d.copies(arg, section) == 0 {
                    return Err("Nothing to remove".into());
                }
                d.adjust(c, section, n, limit);
            }
        }
        _ => return Err("Unknown operation".into()),
    }
    Ok(())
}

impl Session {
    fn folder_named(&self, name: &str) -> Option<&str> {
        self.library
            .iter()
            .filter_map(|(_, d)| d.folder.as_deref())
            .chain(self.history.kept_folders.iter().map(String::as_str))
            .filter(|f| f.eq_ignore_ascii_case(name))
            // Keep an exact match when an older library already has both.
            .max_by_key(|f| *f == name)
    }
    pub fn library_info(&self) -> Value {
        let cat = self.catalog.as_ref().expect("initialized");
        let mut folders = self.history.kept_folders.clone();
        let groups = self.history.heads_by_deck();
        let mut rows = Vec::new();
        for (i, (id, d)) in self.library.iter().enumerate() {
            if self.draft {
                break;
            }
            if let Some(folder) = &d.folder {
                folders.insert(folder.clone());
            }
            let art = cover_art(cat, d);
            let names = d
                .entries
                .iter()
                .map(|e| {
                    format!(
                        "{} {}",
                        e.card_number,
                        cat.card(&e.card_number).map_or("", |c| c.name.as_str())
                    )
                })
                .collect::<Vec<_>>()
                .join("\n");
            let heads = groups.get(id.as_str()).map_or(&[][..], Vec::as_slice);
            let analysis = rules::Analysis::validation(cat, d);
            let main = d.count("MAIN");
            let issues = if crate::underfilled_only(&analysis, main, cat.rules.main_deck_size) {
                0
            } else {
                analysis.errors.len() + analysis.warnings.len()
            };
            rows.push(json!({
                "index":i, "id":id, "limit":cat.rules.main_deck_size, "name":d.name, "folder":d.folder, "tags":d.tags, "notes":d.notes,
                "main":main, "issueCount":issues, "side":d.count("CONSIDERING"), "score":rules::score(d.matches.iter()),
                "conflict":heads.len()>1, "art":art, "games":d.matches.len(), "cards":names,
                "wins":d.matches.iter().filter(|g| g.result=="WIN").count(),
                "legal":analysis.legal(), "colors":analysis.colors.keys().collect::<Vec<_>>(),
                "updated":heads.iter().map(|r|r.created_at).max().unwrap_or_default()
            }));
        }
        let mut result = json!({"rows":rows,"folders":folders,"undo":self.history.undo.is_some(),"draft":self.draft});
        if self.draft {
            let mut used = std::collections::HashSet::new();
            let picks: Vec<_> = cat
                .cards
                .iter()
                .filter(|c| c.kind == "UNIT" && c.art.is_some() && used.insert(c.colors.first()))
                .filter_map(|c| c.art.as_deref())
                .take(3)
                .collect();
            result["picks"] = json!(picks);
        }
        result
    }
    // Quantity edits return the previous deck so the catalog can compare the
    // actual colors and printing after an edit without cloning another snapshot.
    pub fn mutate(&mut self, op: &str, arg: &str, n: i32) -> Result<Option<Deck>> {
        let cat = self.catalog.as_ref().ok_or("Missing catalog")?;
        let private = op == "load"
            && serde_json::from_str::<Value>(arg).is_ok_and(|v| v.get("revisions").is_some());
        let loading = matches!(op, "load" | "loadJournal");
        if loading && (!self.draft || !self.history.revisions.is_empty()) {
            return Err("Library already open".into());
        }
        let mut h = if op == "loadJournal" {
            History::load_journal(arg)?
        } else if private {
            History::load(arg)?
        } else {
            self.history.clone()
        };
        let (key, d) = &self.library[self.active];
        let mut focus = key.clone();
        let quantity_edit = matches!(op, "step" | "adjust" | "move" | "side" | "addPrinting");
        let mut edited = None;
        let mut amended = false;
        match op {
            "loadJournal" => {}
            "load" if private => {}
            "restore" => {
                if !self.draft {
                    return Err("Library already open".into());
                }
                let mut deck: Deck = serde_json::from_str(arg).map_err(|_| "Invalid deck")?;
                if deck.name.trim().is_empty() {
                    deck.name = "My deck".into();
                }
                h.commit(key, &deck)?;
            }
            "archive" => {
                let before = h.revisions.len();
                h.import_archive(arg)?;
                let live = h.live();
                focus = live
                    .iter()
                    .find(|(k, _)| h.revisions[before..].iter().any(|r| &r.deck_id == k))
                    .map(|v| v.0.clone())
                    .ok_or("This archive has no active decks")?;
            }
            "load" | "import" | "paste" | "receiveCopies" => {
                let incoming = transfer::decode(arg)?;
                if incoming.is_empty() {
                    return Err("This backup contains no decks".into());
                }
                if op == "receiveCopies" && incoming.len() > 50 {
                    return Err("Receive at most 50 decks at a time".into());
                }
                for (i, (mut k, deck)) in incoming.into_iter().enumerate() {
                    let deck = if op == "receiveCopies" {
                        shared_copy(deck)?
                    } else {
                        deck
                    };
                    if h.revisions.iter().any(|r| r.deck_id == k) {
                        k = history::id()
                    }
                    if i == 0 {
                        focus = k.clone();
                    }
                    h.commit(&k, &deck)?;
                }
            }
            "merge" | "mirror" => h.sync(arg, op == "mirror")?,
            "new" | "duplicate" => {
                if arg.trim().is_empty() {
                    return Err("Enter a deck name".into());
                }
                focus = history::id();
                let mut deck = if op == "new" {
                    Deck::default()
                } else {
                    d.clone()
                };
                deck.name = arg.trim().to_string();
                deck.matches.clear();
                h.commit(&focus, &deck)?;
            }
            "undoDelete" => {
                let rev = h.undo.take().ok_or("No recent deletion")?;
                let r = h
                    .revisions
                    .iter()
                    .find(|r| r.revision_id == rev)
                    .ok_or("Missing deck")?;
                focus = r.deck_id.clone();
                let heads = h.heads(&focus);
                if heads.len() != 1
                    || !heads[0].snapshot.deleted
                    || !heads[0].parents.contains(&rev)
                {
                    return Err("Deck changed since deletion".into());
                }
                let deck = r.snapshot.clone();
                h.commit(&focus, &deck)?;
            }
            "folder" => {
                let v: Value = serde_json::from_str(arg).map_err(|_| "Invalid folder")?;
                let old = v["old"].as_str().unwrap_or_default().trim();
                let name = v["name"].as_str().unwrap_or_default().trim();
                // Typing "league" means the League folder, as it does on Windows.
                // Renaming a folder can still change its own capitalization.
                let name = self
                    .folder_named(name)
                    .filter(|f| *f != old)
                    .unwrap_or(name);
                if name.is_empty() && old.is_empty() {
                    return Err("Enter a folder name".into());
                }
                if !old.is_empty() {
                    for (id, deck) in &self.library {
                        if deck.folder.as_deref() == Some(old) {
                            if h.conflict(id) {
                                return Err("Resolve deck conflicts first".into());
                            }
                            let mut deck = deck.clone();
                            deck.folder = (!name.is_empty()).then(|| name.to_string());
                            h.commit(id, &deck)?;
                        }
                    }
                    h.kept_folders.remove(old);
                }
                if !name.is_empty() {
                    h.kept_folders.insert(name.into());
                }
            }
            "restoreVersion" | "resolve" => h.restore(key, arg, op == "resolve")?,
            _ => {
                if h.conflict(key) {
                    return Err("Review conflicting versions first".into());
                }
                let mut next = d.clone();
                if op == "deleteDeck" {
                    if self.draft {
                        return Err("This empty draft is not saved".into());
                    }
                    h.undo = h.heads(key).first().map(|r| r.revision_id.clone());
                    next.deleted = true;
                } else {
                    if !crate::can_edit(cat, d)
                        && !matches!(op, "metadata" | "match" | "removeMatch" | "cover")
                    {
                        return Err("This deck is read-only".into());
                    }
                    edit(cat, &mut next, op, arg, n)?;
                    if op == "metadata"
                        && next.folder != d.folder
                        && let Some(name) =
                            next.folder.as_deref().and_then(|f| self.folder_named(f))
                    {
                        next.folder = Some(name.to_string());
                    }
                }
                // Fold a burst of local quantity taps into one editable version.
                // An ID made visible to sync is never amended.
                if quantity_edit
                    && let Some(last) = h.revisions.last_mut()
                    && self.open_quantity_edit.as_ref() == Some(&last.revision_id)
                    && last.deck_id == *key
                    && last.origin_device_id == h.device_id
                    && (0..1_800_000).contains(&(history::now() - last.created_at))
                {
                    let last = std::sync::Arc::make_mut(last);
                    amended = true;
                    last.snapshot = next.clone();
                    last.created_at = history::now();
                } else {
                    h.commit(key, &next)?;
                }
                if quantity_edit {
                    edited = Some(next);
                }
            }
        }
        let mut sizes = self.sizes;
        let start = self.history.revisions.len() - usize::from(amended);
        let (previous, sizes, encoded) = if let Some(next) = edited {
            sizes.backup = if sizes.backup == 0 {
                // First edit of a previously unsaved draft.
                transfer::encode(&[(key.clone(), next.clone())], i64::MAX)?.len()
            } else {
                sizes.edited_backup(d, &next)?
            };
            let (sizes, encoded) = sizes.batch(&h, start, amended)?;
            let old = std::mem::replace(&mut self.library[self.active].1, next);
            self.draft = false;
            (Some(old), sizes, encoded)
        } else {
            let mut library = h.live();
            let draft = library.is_empty();
            if draft {
                library.push(crate::named("My deck"));
            }
            let active = if loading {
                if n < 0 || n as usize >= library.len() {
                    return Err("Invalid saved library selection".into());
                }
                n as usize
            } else {
                library.iter().position(|(k, _)| *k == focus).unwrap_or(0)
            };
            sizes.backup = transfer::encode(&library, i64::MAX)?.len();
            let (sizes, encoded) = sizes.batch(&h, start, false)?;
            self.library = library;
            self.active = active;
            self.draft = draft;
            (None, sizes, encoded)
        };
        self.open_quantity_edit = if quantity_edit {
            h.revisions.last().map(|r| r.revision_id.clone())
        } else {
            None
        };
        // The next atomic save consumes the exact bytes we just validated.
        // A profile load doesn't need a save and must not retain a second copy.
        self.pending_history = (!loading).then_some(encoded);
        self.sizes = sizes;
        self.history = h;
        self.practice = Default::default();
        Ok(previous)
    }
}

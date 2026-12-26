use crate::{model::Deck, transfer};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::collections::{BTreeSet, HashMap, HashSet};

use std::sync::Arc;

const MAX_PARENTS: usize = 512;
pub type Result<T> = std::result::Result<T, String>;
pub type Library = Vec<(String, Deck)>;
pub fn id() -> String {
    format!("lab-{:032x}", rand::random::<u128>())
}
pub fn now() -> i64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis() as i64
}

#[derive(Serialize, Deserialize, Clone, PartialEq)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct Revision {
    pub revision_id: String,
    pub deck_id: String,
    pub parents: Vec<String>,
    pub origin_device_id: String,
    pub created_at: i64,
    pub data_format_version: i32,
    pub snapshot: Deck,
}

#[derive(Serialize, Deserialize, Clone)]
#[serde(rename_all = "camelCase", deny_unknown_fields)]
pub struct History {
    pub device_id: String,
    // Transactions share immutable snapshots. Only an open quantity edit can be amended.
    pub revisions: Vec<Arc<Revision>>,
    pub kept_folders: BTreeSet<String>,
    pub undo: Option<String>,
}

impl Default for History {
    fn default() -> Self {
        Self {
            device_id: id(),
            revisions: vec![],
            kept_folders: BTreeSet::new(),
            undo: None,
        }
    }
}

fn validate(deck: &str, snapshot: &Deck) -> Result<()> {
    let live;
    let snapshot = if snapshot.deleted {
        live = Deck {
            deleted: false,
            ..snapshot.clone()
        };
        &live
    } else {
        snapshot
    };
    transfer::encode_refs([(deck, snapshot)], 0)?;
    Ok(())
}

impl History {
    // Parents always precede their children, and IDs are unique across decks.
    // Keep the same newest-first order (including tombstones) as heads().
    pub fn heads_by_deck(&self) -> HashMap<&str, Vec<&Revision>> {
        let mut parents = HashSet::new();
        let mut groups = HashMap::<_, Vec<_>>::new();
        for r in self.revisions.iter().rev() {
            // A parent ID can be forgotten as soon as its row is reached.
            // On a linear history this keeps a single pending ID.
            if !parents.remove(&r.revision_id) {
                groups
                    .entry(r.deck_id.as_str())
                    .or_default()
                    .push(r.as_ref());
            }
            parents.extend(r.parents.iter());
        }
        groups
    }
    pub fn heads(&self, key: &str) -> Vec<&Revision> {
        let mut parents = HashSet::new();
        self.revisions
            .iter()
            .rev()
            .map(Arc::as_ref)
            .filter(|r| r.deck_id == key)
            .filter(|r| {
                let head = !parents.remove(&r.revision_id);
                parents.extend(r.parents.iter());
                head
            })
            .collect()
    }
    pub fn conflict(&self, key: &str) -> bool {
        self.heads(key).len() > 1
    }
    pub fn commit(&mut self, key: &str, d: &Deck) -> Result<()> {
        validate(key, d)?;
        let current = self.heads(key);
        if current.len() > MAX_PARENTS {
            return Err("Too many conflicting versions to save a resolution".into());
        }
        let parents = current.iter().map(|r| r.revision_id.clone()).collect();
        if current.len() == 1 && current[0].snapshot == *d {
            return Ok(());
        }
        if let Some(f) = &d.folder {
            self.kept_folders.insert(f.clone());
        }
        self.revisions.push(Arc::new(Revision {
            revision_id: id(),
            deck_id: key.to_owned(),
            parents,
            origin_device_id: self.device_id.clone(),
            created_at: now(),
            data_format_version: 3,
            snapshot: d.clone(),
        }));
        Ok(())
    }
    // Stable first-seen order keeps Android's saved active index valid across restarts.
    pub fn live(&self) -> Library {
        let parents: HashSet<_> = self.revisions.iter().flat_map(|r| &r.parents).collect();
        let mut live = HashMap::new();
        for r in &self.revisions {
            if !parents.contains(&r.revision_id) && !r.snapshot.deleted {
                live.insert(&r.deck_id, &r.snapshot);
            }
        }
        self.revisions
            .iter()
            .filter_map(|r| {
                live.remove(&r.deck_id)
                    .map(|d| (r.deck_id.clone(), d.clone()))
            })
            .collect()
    }
    fn state_decks(&self, library: &Library) -> Vec<Value> {
        let groups = self.heads_by_deck();
        library
            .iter()
            .filter_map(|(key, d)| {
                let heads: Vec<_> = groups
                    .get(key.as_str())?
                    .iter()
                    .map(|r| &r.revision_id)
                    .collect();
                Some(json!({"deckId":key,"heads":heads,"snapshot":d}))
            })
            .collect()
    }
    pub fn state(&self, library: &Library) -> Value {
        let decks = self.state_decks(library);
        json!({"deviceId":self.device_id,"decks":decks,"dataFormatVersion":3,"revisions":self.revisions,"keptFolders":self.kept_folders})
    }

    // Both copies of each active snapshot cross Java as encoded JSON, so
    // extensions retain their exact numeric representation and fingerprint.
    pub fn mirror_state(&self, library: &Library) -> Result<String> {
        #[derive(Serialize)]
        #[serde(rename_all = "camelCase")]
        struct Mirror<'a> {
            device_id: &'a str,
            kept_folders: &'a BTreeSet<String>,
            decks: String,
            revisions: String,
        }
        let decks = self.state_decks(library);
        if decks
            .iter()
            .any(|row| row["heads"].as_array().is_none_or(|heads| heads.len() != 1))
        {
            return Err(
                "Resolve conflicting versions on your phone before replacing the desktop.".into(),
            );
        }
        let data = Mirror {
            device_id: &self.device_id,
            kept_folders: &self.kept_folders,
            decks: serde_json::to_string(&decks).map_err(|e| e.to_string())?,
            revisions: serde_json::to_string(&self.revisions).map_err(|e| e.to_string())?,
        };
        serde_json::to_string(&data).map_err(|e| e.to_string())
    }
    pub fn load(text: &str) -> Result<Self> {
        let h: History = serde_json::from_str(text).map_err(|_| "Invalid library history")?;
        h.validated()
    }
    pub fn load_journal(text: &str) -> Result<Self> {
        let mut rows = text.split('\n');
        let mut h: History = serde_json::from_str(rows.next().unwrap_or_default())
            .map_err(|_| "Invalid journal header")?;
        if !h.revisions.is_empty() {
            return Err("Unexpected revisions in journal header".into());
        }
        for row in rows {
            h.revisions
                .push(serde_json::from_str(row).map_err(|_| "Invalid journal row")?);
        }
        let count = h.revisions.len();
        let h = h.validated()?;
        if h.revisions.len() != count {
            return Err("Duplicate journal row".into());
        }
        Ok(h)
    }
    fn validated(self) -> Result<Self> {
        let mut h = self;
        if h.device_id.trim().is_empty() {
            return Err("Invalid device ID".into());
        }
        let all = std::mem::take(&mut h.revisions);
        let kept = h.kept_folders.clone();
        h.append(all)?;
        h.kept_folders = kept;
        Ok(h)
    }
    fn append(&mut self, batch: Vec<Arc<Revision>>) -> Result<()> {
        let mut known: HashMap<String, usize> = self
            .revisions
            .iter()
            .enumerate()
            .map(|(i, r)| (r.revision_id.clone(), i))
            .collect();
        for r in batch {
            if let Some(i) = known.get(&r.revision_id) {
                let old = &self.revisions[*i];
                if old != &r {
                    return Err("Revision ID collision".into());
                }
                continue;
            }
            if r.data_format_version != 3
                || r.revision_id.trim().is_empty()
                || r.origin_device_id.trim().is_empty()
                || r.parents.len() > MAX_PARENTS
            {
                return Err("Unsupported revision".into());
            }
            let mut unique = HashSet::new();
            for p in &r.parents {
                let idx = known.get(p).ok_or("Missing earlier revision")?;
                if self.revisions[*idx].deck_id != r.deck_id || !unique.insert(p) {
                    return Err("Invalid revision parents".into());
                }
            }
            validate(&r.deck_id, &r.snapshot)?;
            if let Some(f) = &r.snapshot.folder {
                self.kept_folders.insert(f.clone());
            }
            known.insert(r.revision_id.clone(), self.revisions.len());
            self.revisions.push(r);
        }
        Ok(())
    }
    // An archive imported alongside existing decks must not silently link to, replace
    // or resurrect an unrelated local branch, even when backed up on this device.
    pub fn import_archive(&mut self, text: &str) -> Result<()> {
        let a = transfer::archive(text)?;
        let used: HashSet<_> = self.revisions.iter().map(|r| &r.deck_id).collect();
        let used_revs: HashSet<_> = self.revisions.iter().map(|r| &r.revision_id).collect();
        let mut remap = HashMap::new();
        let mut revisions = Vec::new();
        let mut keys = HashMap::new();
        for value in a.revisions {
            let r: Revision =
                serde_json::from_value(value).map_err(|_| "Invalid archived revision")?;
            if used.contains(&r.deck_id) || used_revs.contains(&r.revision_id) {
                keys.entry(r.deck_id.clone()).or_insert_with(id);
            }
            revisions.push(r);
        }
        for r in &mut revisions {
            if let Some(key) = keys.get(&r.deck_id) {
                r.deck_id = key.clone();
                for p in &mut r.parents {
                    *p = remap.get(p).cloned().ok_or("Missing archived parent")?;
                }
                let next = id();
                remap.insert(r.revision_id.clone(), next.clone());
                r.revision_id = next;
            }
        }
        let mut kept = self.kept_folders.clone();
        kept.extend(a.kept_folders);
        self.append(revisions.into_iter().map(Arc::new).collect())?;
        self.kept_folders = kept;
        Ok(())
    }
    pub fn sync(&mut self, text: &str, mirror: bool) -> Result<()> {
        let req: Value = serde_json::from_str(text).map_err(|_| "Invalid sync request")?;
        if mirror && req["expectedRevisions"].as_u64() != Some(self.revisions.len() as u64) {
            return Err("Library changed. Review again.".into());
        }
        // Incremental merge keeps complete response pages intact through Java
        // so numeric snapshot extensions survive the trip unchanged.
        let pages = match (&req["pages"], mirror) {
            (Value::Array(pages), false) => pages.as_slice(),
            _ => std::slice::from_ref(&req),
        };
        let mut batch = Vec::new();
        for page in pages {
            for v in page["revisions"].as_array().ok_or("Missing revisions")? {
                let r = Revision::deserialize(v).map_err(|_| "Invalid revision")?;
                // Reject unsupported nested metadata instead of silently dropping it.
                if json!(r) != *v {
                    return Err("Incomplete or unsupported revision".into());
                }
                batch.push(Arc::new(r));
            }
        }
        if !mirror {
            return self.append(batch);
        }
        // Check the complete source graph separately from ours. Index its
        // heads once instead of scanning the entire journal for every deck.
        let parents: HashSet<_> = batch.iter().flat_map(|r| &r.parents).collect();
        let mut source_ids = HashSet::new();
        let mut source_heads = HashMap::new();
        for r in &batch {
            if !r.parents.iter().all(|p| source_ids.contains(p))
                || !source_ids.insert(&r.revision_id)
            {
                return Err("Incomplete source history".into());
            }
            // Independent deletions agree and leave no live deck to review.
            if !parents.contains(&r.revision_id)
                && let Some(prior) = source_heads.insert(r.deck_id.as_str(), r)
                && !(prior.snapshot.deleted && r.snapshot.deleted)
            {
                return Err("Resolve conflicts on the computer before matching libraries".into());
            }
        }
        source_heads.retain(|_, r| !r.snapshot.deleted);
        let state = &req["state"];
        if state["dataFormatVersion"] != 3 {
            return Err("Unsupported mirror format".into());
        }
        let mut wanted = HashSet::new();
        let mut targets = Vec::new();
        for row in state["decks"].as_array().ok_or("Missing mirror decks")? {
            let key = row["deckId"].as_str().ok_or("Invalid deck ID")?;
            if !wanted.insert(key) {
                return Err("Duplicate mirror deck".into());
            }
            let heads = row["heads"].as_array().ok_or("Invalid source heads")?;
            let source = source_heads.get(key).ok_or("Missing source version")?;
            if heads.len() != 1
                || heads[0] != source.revision_id
                || json!(source.snapshot) != row["snapshot"]
            {
                return Err(
                    "Missing or conflicting source version. Sync and resolve first.".into(),
                );
            }
            targets.push((key, Arc::clone(source)));
        }
        if source_heads.len() != wanted.len() {
            return Err("Source deck list is incomplete".into());
        }
        self.append(batch)?;
        // A source tip already present as the sole head needs no new
        // revision. Resolve only decks with a competing local version.
        let current = self.heads_by_deck();
        targets.retain(|(key, source)| {
            current
                .get(key)
                .is_none_or(|heads| heads.len() != 1 || heads[0].revision_id != source.revision_id)
        });
        for (key, mut deck) in self.live() {
            if !wanted.contains(key.as_str()) {
                deck.deleted = true;
                self.commit(&key, &deck)?;
            }
        }
        for (key, source) in targets {
            self.commit(key, &source.snapshot)?;
        }
        self.kept_folders = serde_json::from_value(state["keptFolders"].clone())
            .map_err(|_| "Invalid folder list")?;
        self.undo = None;
        Ok(())
    }
    pub fn restore(&mut self, key: &str, arg: &str, resolve: bool) -> Result<()> {
        let req: Value = serde_json::from_str(arg).map_err(|_| "Select a version")?;
        let heads = self.heads(key);
        if req.get("deckId").is_some_and(|id| id != key)
            || resolve != (heads.len() > 1)
            || req["heads"] != json!(heads.iter().map(|r| &r.revision_id).collect::<Vec<_>>())
        {
            return Err("Versions changed. Review again.".into());
        }
        let selected = self
            .revisions
            .iter()
            .find(|r| r.deck_id == key && req["id"] == r.revision_id)
            .ok_or("Missing version")?;
        let mut deck = selected.snapshot.clone();
        if resolve {
            if !heads.iter().any(|r| r.revision_id == selected.revision_id) {
                return Err("Select a current branch".into());
            }
            let mut seen: HashSet<_> = deck.matches.iter().map(|g| g.id.clone()).collect();
            for r in heads {
                for g in &r.snapshot.matches {
                    if seen.insert(g.id.clone()) {
                        deck.matches.push(g.clone());
                    }
                }
            }
            deck.matches.sort_by_key(|g| g.played_at);
        } else {
            let current = heads.first().ok_or("Missing current deck")?;
            if deck.deleted || current.snapshot.deleted {
                return Err("Select an earlier live version".into());
            }
            // Restoring a card list must not roll back later games or edits to
            // the name, tags, folder, notes, cover, or other deck metadata.
            deck = Deck {
                entries: deck.entries,
                ..current.snapshot.clone()
            };
        }
        self.commit(key, &deck)
    }
}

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

#[derive(Serialize, Deserialize, Clone)]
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
    let mut live = snapshot.clone();
    live.deleted = false;
    transfer::encode(&[(deck.to_owned(), live)], 0)?;
    Ok(())
}

impl History {
    pub fn heads(&self, key: &str) -> Vec<&Revision> {
        let mut parents = HashSet::new();
        self.revisions
            .iter()
            .rev()
            .map(Arc::as_ref)
            .filter(|r| r.deck_id == key)
            .filter(|r| {
                parents.extend(r.parents.iter());
                !parents.contains(&r.revision_id)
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
        if current.len() == 1 && json!(current[0].snapshot) == json!(d) {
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
    pub fn state(&self, library: &Library) -> Value {
        let decks: Vec<_> = library
            .iter()
            .filter_map(|(key, d)| {
                let heads: Vec<_> = self.heads(key).iter().map(|r| &r.revision_id).collect();
                (!heads.is_empty()).then(|| json!({"deckId":key,"heads":heads,"snapshot":d}))
            })
            .collect();
        json!({"deviceId":self.device_id,"decks":decks,"dataFormatVersion":3,"revisions":self.revisions,"keptFolders":self.kept_folders})
    }
    pub fn load(text: &str) -> Result<Self> {
        let mut h: History = serde_json::from_str(text).map_err(|_| "Invalid library history")?;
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
                if json!(old) != json!(r) {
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
        let rows = req["revisions"].as_array().ok_or("Missing revisions")?;
        let mut batch = Vec::new();
        for v in rows {
            let r: Revision = serde_json::from_value(v.clone()).map_err(|_| "Invalid revision")?;
            // Reject unsupported nested metadata instead of silently dropping it.
            if json!(r) != *v {
                return Err("Incomplete or unsupported revision".into());
            }
            batch.push(Arc::new(r));
        }
        // A mirror receives the complete source journal. Check its heads separately
        // from ours so missing rows cannot masquerade as intentional deletions.
        let mut source_heads = HashMap::new();
        if mirror {
            let parents: HashSet<_> = batch.iter().flat_map(|r| &r.parents).collect();
            let mut source_ids = HashSet::new();
            for r in &batch {
                if !source_ids.insert(&r.revision_id)
                    || !r.parents.iter().all(|p| source_ids.contains(p))
                {
                    return Err("Incomplete source history".into());
                }
                if !parents.contains(&r.revision_id)
                    && source_heads
                        .insert(
                            r.deck_id.clone(),
                            (r.revision_id.clone(), r.snapshot.deleted),
                        )
                        .is_some()
                {
                    return Err(
                        "Resolve conflicts on the computer before matching libraries".into(),
                    );
                }
            }
            source_heads.retain(|_, (_, deleted)| !*deleted);
        }
        self.append(batch)?;
        if !mirror {
            return Ok(());
        }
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
            if heads.len() != 1
                || source_heads.get(key).is_none_or(|(id, _)| heads[0] != *id)
                || !self.revisions.iter().any(|r| {
                    r.deck_id == key
                        && heads[0] == r.revision_id
                        && json!(r.snapshot) == row["snapshot"]
                        && !r.snapshot.deleted
                })
            {
                return Err(
                    "Missing or conflicting source version. Sync and resolve first.".into(),
                );
            }
            let deck: Deck = serde_json::from_value(row["snapshot"].clone())
                .map_err(|_| "Invalid mirror deck")?;
            targets.push((key, deck));
        }
        if source_heads.len() != wanted.len() {
            return Err("Source deck list is incomplete".into());
        }
        for (key, mut deck) in self.live() {
            if !wanted.contains(key.as_str()) {
                deck.deleted = true;
                self.commit(&key, &deck)?;
            }
        }
        for (key, deck) in targets {
            self.commit(key, &deck)?;
        }
        self.kept_folders = serde_json::from_value(state["keptFolders"].clone())
            .map_err(|_| "Invalid folder list")?;
        self.undo = None;
        Ok(())
    }
    pub fn versions(&self, key: &str, current: &Deck) -> Value {
        let heads = self.heads(key);
        let rows: Vec<_> = self
            .revisions
            .iter()
            .rev()
            .filter(|r| r.deck_id == key)
            .map(|r| {
                json!({
                    "id":r.revision_id,"head":heads.iter().any(|h|h.revision_id==r.revision_id),
                    "time":r.created_at, "deck":r.snapshot, "changes":crate::rules::changes(&r.snapshot,current)
                })
            })
            .collect();
        json!({"conflict":heads.len()>1,"versions":rows,"heads":heads.iter().map(|r|&r.revision_id).collect::<Vec<_>>()})
    }
    pub fn restore(&mut self, key: &str, arg: &str, resolve: bool) -> Result<()> {
        let req: Value = serde_json::from_str(arg).map_err(|_| "Select a version")?;
        let heads = self.heads(key);
        if resolve != (heads.len() > 1)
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

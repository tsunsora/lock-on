mod merge;
use crate::model::Deck;
use rusqlite::{Connection, OptionalExtension, params};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::{
    collections::{BTreeSet, HashMap, HashSet},
    path::Path,
    sync::{Arc, Mutex},
};
pub type Result<T> = std::result::Result<T, String>;
pub fn err(e: impl ToString) -> String {
    e.to_string()
}
pub fn id() -> String {
    uuid::Uuid::new_v4().to_string()
}
fn archived(text: &str) -> Result<(crate::transfer::Archive, Vec<Revision>)> {
    let mut archive = crate::transfer::archive(text)?;
    let revisions = std::mem::take(&mut archive.revisions)
        .into_iter()
        .map(|v| serde_json::from_value(v).map_err(err))
        .collect::<Result<_>>()?;
    Ok((archive, revisions))
}
/// The decks an archive would show in the library, and its revision count.
pub fn archived_decks(text: &str) -> Result<(Vec<Deck>, usize)> {
    let (_, revisions) = archived(text)?;
    let parents: HashSet<_> = revisions.iter().flat_map(|r| &r.parents).collect();
    let mut shown = HashSet::new();
    let decks = revisions
        .iter()
        .rev()
        .filter(|r| {
            !parents.contains(&r.revision_id) && !r.snapshot.deleted && shown.insert(&r.deck_id)
        })
        .map(|r| r.snapshot.clone())
        .collect();
    Ok((decks, revisions.len()))
}
/// Never leave a shortened file behind when the app closes during a write.
pub fn replace_file(path: &std::path::Path, bytes: &[u8]) -> std::io::Result<()> {
    let pending = path.with_extension("tmp");
    std::fs::write(&pending, bytes)?;
    std::fs::rename(&pending, path)
}
pub fn now() -> i64 {
    chrono::Utc::now().timestamp_millis()
}

#[derive(Default)]
pub struct Library {
    pub generation: u64,
    pub catalog_generation: u64,
    pub folders: Vec<String>,
    pub decks: Vec<Record>,
}
/// Reversible folder changes carry only assignments, never snapshots of the decks.
#[derive(Clone, PartialEq, Eq, Debug, Default)]
pub struct Folders {
    pub names: std::collections::BTreeSet<String>,
    pub assignments: std::collections::BTreeMap<String, Option<String>>,
}
impl Library {
    pub fn folder_layout(&self) -> Folders {
        Folders {
            names: self
                .folders
                .iter()
                .cloned()
                .chain(self.decks.iter().filter_map(|r| r.deck.folder.clone()))
                .collect(),
            assignments: self
                .decks
                .iter()
                .map(|r| (r.id.clone(), r.deck.folder.clone()))
                .collect(),
        }
    }
}
#[derive(Default, Clone)]
pub struct Record {
    pub id: String,
    pub head: String,
    pub conflict: bool,
    pub updated: i64,
    pub deck: Deck,
}
pub struct Version {
    revision_id: String,
    pub local: bool,
    pub time: String,
    pub deck: Deck,
}
#[derive(Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Revision {
    revision_id: String,
    deck_id: String,
    parents: Vec<String>,
    origin_device_id: String,
    created_at: i64,
    data_format_version: i32,
    snapshot: Deck,
}
impl Revision {
    fn from_wire(value: &Value) -> Result<Self> {
        let revision = Self::deserialize(value).map_err(err)?;
        // A replay must preserve the complete snapshot the sender advertised.
        // Serde retains deck extensions but would ignore new card or game fields.
        if json!(revision) != *value {
            return Err("Incomplete or unsupported revision".into());
        }
        Ok(revision)
    }
}
#[derive(Clone)]
pub struct Store(Arc<Mutex<Connection>>);
pub fn validate(d: &Deck) -> Result<()> {
    crate::transfer::validate_snapshot(d)
}
fn get(c: &Connection, k: &str) -> Result<Option<String>> {
    c.prepare_cached("select v from config where k=?")
        .map_err(err)?
        .query_row([k], |r| r.get(0))
        .optional()
        .map_err(err)
}
fn set(c: &Connection, k: &str, v: &str) -> Result<()> {
    c.prepare_cached("insert into config(k,v) values(?,?) on conflict(k) do update set v=excluded.v where config.v<>excluded.v")
        .map_err(err)?
        .execute([k, v])
        .map_err(err)?;
    Ok(())
}
fn folders(c: &Connection) -> Result<BTreeSet<String>> {
    serde_json::from_str(&get(c, "folders")?.unwrap_or_else(|| "[]".into())).map_err(err)
}
fn remember_folder(c: &Connection, d: &Deck) -> Result<()> {
    if let Some(folder) = &d.folder {
        let mut saved = folders(c)?;
        if saved.insert(folder.clone()) {
            set(c, "folders", &serde_json::to_string(&saved).map_err(err)?)?;
        }
    }
    Ok(())
}
fn heads(c: &Connection, id: Option<&str>) -> Result<Vec<Revision>> {
    // Drive the join from the small set of heads. Fetch data by rowid so
    // amendments are visible without duplicating or maintaining snapshots.
    let query = match id {
        Some(_) => {
            "select r.data from live l cross join rev r on r.seq=l.seq where l.deck=?1 order by r.ts desc,r.rid"
        }
        None => {
            "select r.data from live l cross join rev r on r.seq=l.seq order by r.ts desc,r.rid"
        }
    };
    let mut st = c.prepare_cached(query).map_err(err)?;
    let mut rows = st.query(rusqlite::params_from_iter(id)).map_err(err)?;
    let mut out = Vec::new();
    while let Some(row) = rows.next().map_err(err)? {
        let text = row.get_ref(0).map_err(err)?.as_str().map_err(err)?;
        out.push(serde_json::from_str(text).map_err(err)?);
    }
    Ok(out)
}
fn insert(c: &Connection, v: &Revision, shared: bool) -> Result<()> {
    validate(&v.snapshot)?;
    if v.data_format_version != 3
        || v.revision_id.trim().is_empty()
        || v.deck_id.trim().is_empty()
        || v.origin_device_id.trim().is_empty()
        || v.parents.len() > 512
    {
        return Err("Incompatible revision".into());
    }
    for p in &v.parents {
        if !c
            .query_row(
                "select exists(select 1 from rev where rid=? and deck=?)",
                params![p, v.deck_id],
                |r| r.get::<_, bool>(0),
            )
            .map_err(err)?
        {
            return Err("Missing revision parent".into());
        }
    }
    c.execute(
        "insert into rev(rid,deck,ts,data,shared)values(?,?,?,?,?)",
        params![
            v.revision_id,
            v.deck_id,
            v.created_at,
            serde_json::to_string(v).map_err(err)?,
            shared
        ],
    )
    .map_err(err)?;
    for p in &v.parents {
        c.execute("insert into edges values(?,?)", params![v.revision_id, p])
            .map_err(err)?;
    }
    remember_folder(c, &v.snapshot)
}
// Replays must never silently treat a different branch with the same ID as delivered.
fn receive(c: &Connection, revision: &Revision) -> Result<bool> {
    let prior: Option<(String, bool)> = c
        .query_row(
            "select data,shared from rev where rid=?",
            [&revision.revision_id],
            |row| Ok((row.get(0)?, row.get(1)?)),
        )
        .optional()
        .map_err(err)?;
    if let Some((text, shared)) = prior {
        if serde_json::from_str::<Value>(&text).map_err(err)? != json!(revision) {
            return Err("Conflicting revision ID".into());
        }
        // A private archive may have reached a second device before the first
        // pull. Its echo proves this revision is no longer a local autosave.
        if !shared {
            c.execute(
                "update rev set shared=1 where rid=?",
                [&revision.revision_id],
            )
            .map_err(err)?;
        }
        return Ok(false);
    }
    insert(c, revision, true)?;
    Ok(true)
}

// For a phone-authoritative replacement, stage the complete phone graph in the
// same transaction as the visible state. Validate against the *source* tips,
// since the destination can legitimately have extra branches.
fn mirror_history(c: &Connection, revisions: &[Value], decks: &[Value]) -> Result<()> {
    let mut seen = HashMap::new();
    let mut tips = HashMap::new();
    for value in revisions {
        let r = Revision::from_wire(value)?;
        for parent in &r.parents {
            if seen.get(parent) != Some(&r.deck_id) {
                return Err("Incomplete phone history".into());
            }
            tips.remove(parent);
        }
        if seen
            .insert(r.revision_id.clone(), r.deck_id.clone())
            .is_some()
        {
            return Err("Duplicate phone revision".into());
        }
        receive(c, &r)?;
        tips.insert(r.revision_id, value);
    }
    let mut active = HashMap::new();
    let mut deleted = HashSet::new();
    for (id, revision) in tips {
        let deck = revision["deckId"].as_str().ok_or("Missing deck ID")?;
        // Two independent deletions agree on the visible state. Both
        // branches travel in the graph, with no live deck to review.
        let removed = revision["snapshot"]["deleted"] == true;
        if active.contains_key(deck) || (!removed && deleted.contains(deck)) {
            return Err("Resolve phone conflicts before replacing the desktop".into());
        }
        if removed {
            deleted.insert(deck);
        } else {
            active.insert(deck, (id, &revision["snapshot"]));
        }
    }
    for row in decks {
        let key = row["deckId"].as_str().ok_or("Missing deck ID")?;
        let (head, snapshot) = active.remove(key).ok_or("Missing phone revision")?;
        if row["heads"] != json!([head]) || row["snapshot"] != *snapshot {
            return Err("Phone deck differs from its history".into());
        }
    }
    if !active.is_empty() {
        return Err("Incomplete phone deck list".into());
    }
    Ok(())
}

fn write(
    c: &Connection,
    deck: &str,
    d: &Deck,
    base: Option<&Record>,
    freeze: bool,
) -> Result<Revision> {
    validate(d)?;
    let parents = heads(c, Some(deck))?;
    // An unshared autosave can be amended without changing its ID or even
    // its millisecond timestamp. Check the snapshot the edit was based on.
    if let Some(b) = base
        && (parents.len() != 1 || parents[0].revision_id != b.head || parents[0].snapshot != b.deck)
    {
        return Err("This deck changed. Reopen it to review the latest version.".into());
    }
    let local = get(c, "id")?.ok_or("No device identity")?;
    let mut rev = Revision {
        revision_id: id(),
        deck_id: deck.into(),
        parents: parents.iter().map(|v| v.revision_id.clone()).collect(),
        origin_device_id: local.clone(),
        created_at: now(),
        data_format_version: 3,
        snapshot: d.clone(),
    };
    if let [last] = parents.as_slice() {
        if last.snapshot == *d {
            if freeze {
                c.execute("update rev set shared=1 where rid=?", [&last.revision_id])
                    .map_err(err)?;
            }
            return Ok(last.clone());
        }
        if last.origin_device_id == local
            && (0..1_800_000).contains(&now().saturating_sub(last.created_at))
            && last.snapshot.deleted == d.deleted
        {
            rev.revision_id = last.revision_id.clone();
            rev.parents = last.parents.clone();
            if c.prepare_cached("update rev set ts=?,data=?,shared=? where rid=? and shared=0")
                .map_err(err)?
                .execute(params![
                    rev.created_at,
                    serde_json::to_string(&rev).map_err(err)?,
                    freeze,
                    rev.revision_id
                ])
                .map_err(err)?
                == 1
            {
                remember_folder(c, d)?;
                return Ok(rev);
            }
            rev.revision_id = id();
            rev.parents = vec![last.revision_id.clone()];
        }
    }
    insert(c, &rev, freeze)?;
    Ok(rev)
}
fn library(c: &Connection) -> Result<Library> {
    let mut out = Library {
        generation: generation(c)?,
        catalog_generation: catalog_generation(c)?,
        folders: folders(c)?.into_iter().collect(),
        decks: vec![],
    };
    // A deletion can sort before a competing edit. Remember it as a conflict
    // even though only the first live head gets a visible row.
    let mut seen: HashMap<String, Option<usize>> = HashMap::new();
    for v in heads(c, None)? {
        let prior = seen.get(&v.deck_id);
        if let Some(Some(index)) = prior {
            out.decks[*index].conflict = true;
            continue;
        }
        let conflict = prior.is_some();
        seen.insert(
            v.deck_id.clone(),
            (!v.snapshot.deleted).then_some(out.decks.len()),
        );
        if !v.snapshot.deleted {
            out.decks.push(Record {
                id: v.deck_id,
                head: v.revision_id,
                updated: v.created_at,
                conflict,
                deck: v.snapshot,
            })
        }
    }
    Ok(out)
}
// All Store clones use one connection. A connection-local counter rolls back
// with the writer and avoids reading the catalog on unrelated library changes.
fn catalog_generation(c: &Connection) -> Result<u64> {
    c.query_row("select n from temp.catalog_changes", [], |r| {
        r.get::<_, i64>(0)
    })
    .map(|n| n as u64)
    .map_err(err)
}
fn generation(c: &Connection) -> Result<u64> {
    Ok(c.total_changes())
}
impl Store {
    fn tx<T>(&self, f: impl FnOnce(&Connection) -> Result<T>) -> Result<T> {
        let mut lock = self.0.lock().map_err(err)?;
        let tx = lock.transaction().map_err(err)?;
        let v = f(&tx)?;
        tx.commit().map_err(err)?;
        Ok(v)
    }
    pub fn open(profile: &Path, seed: &[Deck], old: Option<&Path>) -> Result<Self> {
        std::fs::create_dir_all(profile).map_err(err)?;
        let db = Connection::open(profile.join("native.sqlite")).map_err(err)?;
        db.execute_batch("PRAGMA journal_mode=WAL;PRAGMA foreign_keys=on;
        create table if not exists config(k text primary key,v text not null);
        create table if not exists rev(seq integer primary key autoincrement,rid text unique not null,deck text not null,ts integer not null,data text not null,shared integer not null);
        create index if not exists bydeck on rev(deck);
        create table if not exists edges(child text references rev(rid),parent text references rev(rid),primary key(child,parent));
        create index if not exists children on edges(parent);
        create table if not exists peers(device text primary key,name text,hash text unique);
        -- The profile has a single writer connection. Rebuild once on open,
        -- including conflicts and tombstones. Only reset removes edges and
        -- it deletes the revisions in the same transaction.
        create temp table live(seq integer primary key,deck text not null,rid text unique);
        create index temp.live_by_deck on live(deck);
        insert into live select seq,deck,rid from main.rev r
            where not exists(select 1 from main.edges where parent=r.rid);
        create temp trigger new_head after insert on main.rev
            begin insert into live values(new.seq,new.deck,new.rid); end;
        create temp trigger retire_head after insert on main.edges
            begin delete from live where rid=new.parent; end;
        create temp trigger remove_head after delete on main.rev
            begin delete from live where seq=old.seq; end;
        create temp table catalog_changes(n integer not null);
        insert into catalog_changes values(0);
        create temp trigger catalog_insert after insert on main.config when new.k='catalog'
            begin update catalog_changes set n=n+1; end;
        create temp trigger catalog_update after update on main.config when new.k='catalog' and old.v<>new.v
            begin update catalog_changes set n=n+1; end;
        create temp trigger catalog_delete after delete on main.config when old.k='catalog'
            begin update catalog_changes set n=n+1; end;").map_err(err)?;
        let store = Self(Arc::new(Mutex::new(db)));
        store.tx(|c|{
            if get(c,"id")?.is_some(){return Ok(())}
            set(c,"id",&id())?;
            if let Some(old)=old.filter(|p|p.is_file()){
                let db=Connection::open_with_flags(old,rusqlite::OpenFlags::SQLITE_OPEN_READ_ONLY).map_err(err)?;
                let mut st=db.prepare("select revisionId,deckId,originDeviceId,createdAt,snapshotJson from revisions order by seq").map_err(err)?;
                let mut rows=st.query([]).map_err(err)?;
                while let Some(r)=rows.next().map_err(err)?{
                    let rid:String=r.get(0).map_err(err)?;
                    let parents=db.prepare("select parentId from revision_parents where revisionId=?").map_err(err)?.query_map([&rid],|r|r.get(0)).map_err(err)?.collect::<rusqlite::Result<Vec<_>>>().map_err(err)?;
                    insert(c,&Revision{revision_id:rid,deck_id:r.get(1).map_err(err)?,parents,origin_device_id:r.get(2).map_err(err)?,created_at:r.get(3).map_err(err)?,snapshot:serde_json::from_str(&r.get::<_,String>(4).map_err(err)?).map_err(err)?,data_format_version:3},true)?;
                }
                if let Some(v)=db.query_row("select value from meta where key='decks.keptFolders'",[],|r|r.get::<_,String>(0)).optional().map_err(err)?{let mut f=folders(c)?; f.extend(serde_json::from_str::<Vec<String>>(&v).map_err(err)?);set(c,"folders",&json!(f).to_string())?;}
            }else{
                for (i,d) in seed.iter().enumerate(){write(c,&format!("prototype-{i}"),d,None,true)?;}
            }
            Ok(())
        })?;
        Ok(store)
    }
    /// Forget the whole local identity, without producing deletions for sync.
    /// Finish the sidecar cleanup before committing the database changes.
    pub fn reset(&self, clear_files: impl FnOnce() -> Result<()>) -> Result<()> {
        let mut conn = self.0.lock().map_err(err)?;
        conn.pragma_update(None, "secure_delete", true)
            .map_err(err)?;
        let tx = conn.transaction().map_err(err)?;
        tx.execute_batch(
            "DELETE FROM edges;
             DELETE FROM rev;
             DELETE FROM sqlite_sequence WHERE name='rev';
             DELETE FROM peers;
             DELETE FROM config;",
        )
        .map_err(err)?;
        // An absent ID signals first launch and would import a legacy library again.
        set(&tx, "id", &id())?;
        clear_files()?;
        tx.commit().map_err(err)?;
        // The reset has committed even if another reader delays WAL cleanup.
        let _ = conn.execute_batch("PRAGMA wal_checkpoint(TRUNCATE)");
        Ok(())
    }
    pub fn has_catalog(&self) -> Result<bool> {
        self.tx(|c| {
            c.query_row(
                "select exists(select 1 from config where k='catalog' and v!='')",
                [],
                |r| r.get(0),
            )
            .map_err(err)
        })
    }
    pub fn get(&self, k: &str, default: &str) -> Result<String> {
        self.tx(|c| Ok(get(c, k)?.unwrap_or_else(|| default.into())))
    }
    pub fn set(&self, k: &str, v: &str) -> Result<()> {
        self.tx(|c| set(c, k, v))
    }
    // A settings-only write leaves the cached decks intact. Never advance past
    // a concurrent sync write: the regular refresh will pick it up.
    pub fn save_settings(&self, settings: &str, lib: &mut Library) -> Result<bool> {
        let fresh = self.tx(|c| {
            let current = generation(c)? == lib.generation;
            set(c, "settings", settings)?;
            Ok(current.then_some(generation(c)?))
        })?;
        if let Some(next) = fresh {
            lib.generation = next;
        }
        Ok(fresh.is_some())
    }
    pub fn catalog_generation(&self) -> Result<u64> {
        self.tx(catalog_generation)
    }
    pub fn generation(&self) -> Result<u64> {
        self.tx(generation)
    }
    pub fn library(&self) -> Result<Library> {
        self.tx(library)
    }
    pub fn save(&self, r: &Record, d: &Deck, keep: bool) -> Result<Library> {
        self.tx(|c| {
            write(c, &r.id, d, Some(r), keep)?;
            library(c)
        })
    }
    /// Patch one committed row, or return a complete replacement if the
    /// caller's snapshot no longer describes the rest of the library.
    pub fn save_cached(
        &self,
        lib: &mut Library,
        index: usize,
        d: &Deck,
    ) -> Result<Option<Library>> {
        let r = lib
            .decks
            .get(index)
            .ok_or("Reopen this deck before editing.")?;
        let (saved, generation, replacement) = self.tx(|c| {
            // Check under the writer lock. write still validates the exact
            // head, even if a sync created competing heads on this deck.
            let fresh = lib.generation == generation(c)?
                && !d.deleted
                && d.folder == r.deck.folder
                && d.folder
                    .as_ref()
                    .is_none_or(|f| lib.folders.binary_search(f).is_ok());
            let saved = write(c, &r.id, d, Some(r), false)?;
            let replacement = if fresh { None } else { Some(library(c)?) };
            Ok((saved, generation(c)?, replacement))
        })?;
        if replacement.is_none() {
            // Match the SQL order (ts DESC, rid ASC), even for identical
            // timestamps, clock changes, and coalesced local revisions.
            let slot = lib.decks.partition_point(|row| {
                row.updated > saved.created_at
                    || (row.updated == saved.created_at && row.head < saved.revision_id)
            });
            let row = &mut lib.decks[index];
            row.head = saved.revision_id;
            row.updated = saved.created_at;
            row.deck = saved.snapshot;
            if slot < index {
                lib.decks[slot..=index].rotate_right(1);
            } else if slot > index + 1 {
                lib.decks[index..slot].rotate_left(1);
            }
            lib.generation = generation;
        }
        Ok(replacement)
    }
    pub fn import(&self, decks: &[Deck]) -> Result<String> {
        self.tx(|c| {
            let mut key = String::new();
            for d in decks {
                if d.deleted {
                    return Err("Cannot import a deleted deck as a copy".into());
                }
                key = id();
                write(c, &key, d, None, false)?;
            }
            if key.is_empty() {
                return Err("No active decks found".into());
            }
            Ok(key)
        })
    }
    /// Add an archive beside the current library, as Android does. A deck that
    /// is already here gets a new identity instead of joining its history.
    pub fn restore_archive(&self, text: &str) -> Result<()> {
        let (archive, mut revisions) = archived(text)?;
        self.tx(|c| {
            let mut keys: HashMap<String, String> = HashMap::new();
            for r in &revisions {
                let known: bool = c
                    .query_row(
                        "select exists(select 1 from rev where deck=? or rid=?)",
                        [&r.deck_id, &r.revision_id],
                        |row| row.get(0),
                    )
                    .map_err(err)?;
                if known {
                    keys.entry(r.deck_id.clone()).or_insert_with(id);
                }
            }
            let mut moved: HashMap<String, String> = HashMap::new();
            for r in &mut revisions {
                if let Some(key) = keys.get(&r.deck_id) {
                    r.deck_id = key.clone();
                    for p in &mut r.parents {
                        *p = moved.get(p).cloned().ok_or("Missing archived parent")?;
                    }
                    let next = id();
                    moved.insert(std::mem::replace(&mut r.revision_id, next.clone()), next);
                }
                insert(c, r, true)?;
            }
            let mut names = folders(c)?;
            names.extend(archive.kept_folders.iter().cloned());
            set(c, "folders", &json!(names).to_string())
        })
    }
    pub fn undo(&self, r: &Record) -> Result<Library> {
        self.tx(|c| {
            let top = heads(c, Some(&r.id))?;
            if top.len() != 1 || !top[0].snapshot.deleted || !top[0].parents.contains(&r.head) {
                return Err("This deletion has already changed".into());
            }
            write(c, &r.id, &r.deck, None, true)?;
            library(c)
        })
    }
    pub fn set_folders(&self, expected: &Folders, next: &Folders) -> Result<Library> {
        self.tx(|c| {
            let before = library(c)?;
            if &before.folder_layout() != expected
                || !next.assignments.keys().eq(expected.assignments.keys())
            {
                return Err(
                    "Folders changed on another device. Review the library before trying again."
                        .into(),
                );
            }
            for r in before.decks {
                let to = &next.assignments[&r.id];
                if let Some(name) = to
                    && !next.names.contains(name)
                {
                    return Err("Unknown folder".into());
                }
                if &r.deck.folder != to {
                    let mut d = r.deck.clone();
                    d.folder = to.clone();
                    write(c, &r.id, &d, Some(&r), false)?;
                }
            }
            set(c, "folders", &json!(next.names).to_string())?;
            library(c)
        })
    }
    pub fn versions(&self, deck: &str, conflicts: bool) -> Result<Vec<Version>> {
        self.tx(|c| {
            let local=get(c,"id")?.unwrap_or_default();
            let revs=if conflicts {heads(c,Some(deck))?} else {
                let mut stmt=c.prepare("select data from rev r where deck=? and exists(select 1 from edges where parent=r.rid) order by seq desc").map_err(err)?;
                stmt.query_map([deck],|r|r.get::<_,String>(0)).map_err(err)?
                    .map(|r|serde_json::from_str::<Revision>(&r.map_err(err)?).map_err(err)).collect::<Result<Vec<_>>>()?
            };
            let today=chrono::Local::now().date_naive();
            Ok(revs.into_iter().filter(|v|conflicts||!v.snapshot.deleted).map(|v|{
                let at=chrono::DateTime::from_timestamp_millis(v.created_at).unwrap_or_default().with_timezone(&chrono::Local);
                let fmt=match (today-at.date_naive()).num_days() {
                    0=>"Today %-I:%M %p",
                    1=>"Yesterday %-I:%M %p",
                    _=>"%b %-d, %Y  %-I:%M %p",
                };
                Version{
                    revision_id:v.revision_id,
                    local:v.origin_device_id==local,
                    time:at.format(fmt).to_string(),
                    deck:v.snapshot
                }
            }).collect())
        })
    }
    pub fn resolve(&self, deck: &str, selected: &Deck, reviewed: &[Version]) -> Result<Library> {
        self.tx(|c| {
            let branches = heads(c, Some(deck))?;
            // Keep an unseen change from becoming a parent of this resolution.
            // Both queries return tips in the same deterministic order.
            if branches.len() < 2
                || !branches
                    .iter()
                    .map(|r| &r.revision_id)
                    .eq(reviewed.iter().map(|v| &v.revision_id))
                || !branches.iter().any(|b| b.snapshot == *selected)
            {
                return Err("Versions changed. Review again.".into());
            }
            let mut pick = selected.clone();
            let mut seen: HashSet<_> = pick.matches.iter().map(|game| game.id.clone()).collect();
            for v in branches {
                for g in v.snapshot.matches {
                    if seen.insert(g.id.clone()) {
                        pick.matches.push(g)
                    }
                }
            }
            pick.matches.sort_by_key(|g| g.played_at);
            write(c, deck, &pick, None, true)?;
            library(c)
        })
    }
    pub fn peers(&self) -> Result<Vec<(String, String)>> {
        self.tx(|c| {
            c.prepare("select device,name from peers order by name")
                .map_err(err)?
                .query_map([], |r| Ok((r.get(0)?, r.get(1)?)))
                .map_err(err)?
                .collect::<rusqlite::Result<_>>()
                .map_err(err)
        })
    }
    pub fn pair(&self, device: &str, name: &str, hash: &str) -> Result<()> {
        self.tx(|c| {
            c.execute(
                "insert or replace into peers values(?,?,?)",
                params![device, name, hash],
            )
            .map_err(err)?;
            Ok(())
        })
    }
    pub fn forget(&self, device: &str) -> Result<()> {
        self.tx(|c| {
            c.execute("delete from peers where device=?", [device])
                .map_err(err)?;
            Ok(())
        })
    }
    pub fn authenticate(&self, hash: &str) -> Result<Option<String>> {
        self.tx(|c| {
            c.query_row("select device from peers where hash=?", [hash], |r| {
                r.get(0)
            })
            .optional()
            .map_err(err)
        })
    }
    pub fn push(&self, req: &Value) -> Result<Value> {
        let rows = req["revisions"].as_array().ok_or("Missing revisions")?;
        if rows.len() > 1000 {
            return Err("Batch too large".into());
        }
        let batch = rows
            .iter()
            .map(Revision::from_wire)
            .collect::<Result<Vec<_>>>()?;
        self.tx(|c|{
            let mut received=0;
            for v in &batch{
                if receive(c,v)? { received+=1; }
            }
            Ok(json!({"batchId":req["batchId"],"received":received,"alreadyKnown":batch.len()-received}))
        })
    }
    pub fn changed(&self, after: i64) -> Result<bool> {
        self.tx(|c| {
            c.query_row(
                "select exists(select 1 from rev where seq>?)",
                [after],
                |r| r.get(0),
            )
            .map_err(err)
        })
    }
    /// An exported ID can reach a peer before our first sync. Seal the exported
    /// revisions in the same transaction so later edits get their own IDs.
    pub fn private_archive(&self) -> Result<String> {
        self.tx(|c| {
            let catalog = get(c, "catalog")?.ok_or("No card list installed")?;
            let settings: Value =
                serde_json::from_str(&get(c, "settings")?.unwrap_or_else(|| "{}".into()))
                    .map_err(err)?;
            let prefs = crate::catalog::settings(&settings)?;
            let mut output = format!(
                r#"{{"format":"lock-on-archive","formatVersion":1,"catalog":{catalog},"settings":{prefs},"keptFolders":{},"revisions":["#,
                json!(folders(c)?),
            );
            let mut query = c.prepare("select data from rev order by seq").map_err(err)?;
            let mut rows = query.query([]).map_err(err)?;
            let mut first = true;
            while let Some(row) = rows.next().map_err(err)? {
                if !first {
                    output.push(',');
                }
                first = false;
                output.push_str(&row.get::<_, String>(0).map_err(err)?);
                if output.len() > crate::transfer::MAX_BYTES {
                    return Err("Archive exceeds 32 MiB".into());
                }
            }
            output.push_str("]}");
            crate::transfer::archive(&output)?;
            c.execute("update rev set shared=1 where shared=0", []).map_err(err)?;
            Ok(output)
        })
    }
    pub fn pull(&self, after: i64, limit: i64) -> Result<Value> {
        // Keep ordinary pages small on both ends. An oversized single revision
        // must still advance the cursor as long as it fits Android's transport.
        self.pull_page(after, limit, 4 * 1024 * 1024)
    }
    fn pull_page(&self, after: i64, limit: i64, byte_budget: usize) -> Result<Value> {
        self.tx(|c| {
            let count = limit.clamp(1, 500);
            let mut st = c
                .prepare_cached("select seq,data from rev where seq>? order by seq limit ?")
                .map_err(err)?;
            let mut rows = st.query([after, count + 1]).map_err(err)?;
            let mut list = vec![];
            let mut cursor = after;
            let mut more = false;
            let mut bytes = 0;
            while let Some(r) = rows.next().map_err(err)? {
                if list.len() as i64 == count {
                    more = true;
                    break;
                }
                let data: &str = r.get_ref(1).map_err(err)?.as_str().map_err(err)?;
                if !list.is_empty() && bytes + data.len() > byte_budget {
                    more = true;
                    break;
                }
                if data.len() > 24 * 1024 * 1024 - 256 {
                    return Err("A revision exceeds the transfer limit.".into());
                }
                bytes += data.len();
                cursor = r.get(0).map_err(err)?;
                list.push(serde_json::from_str::<Value>(data).map_err(err)?);
            }
            if cursor != after {
                c.execute(
                    "update rev set shared=1 where seq>? and seq<=? and shared=0",
                    [after, cursor],
                )
                .map_err(err)?;
            }
            // Moving the array avoids cloning every card and game in the page.
            Ok(Value::Object(
                [
                    ("revisions".to_owned(), Value::Array(list)),
                    ("nextCursor".to_owned(), cursor.into()),
                    ("hasMore".to_owned(), more.into()),
                ]
                .into_iter()
                .collect(),
            ))
        })
    }
    pub fn mirror_state(&self, name: &str, key: &str) -> Result<Value> {
        self.tx(|c|{
        let lib=library(c)?;
        let mut decks=vec![];
        for d in lib.decks{
            let h = if d.conflict {
                heads(c, Some(&d.id))?.into_iter().map(|v| v.revision_id).collect()
            } else {
                vec![d.head]
            };
            decks.push(json!({"deckId":d.id,"heads":h,"snapshot":d.deck}));
        }
        let settings:Value=serde_json::from_str(&get(c,"settings")?.unwrap_or("{}".into())).map_err(err)?;
        Ok(json!({"deviceId":get(c,"id")?,"deviceName":name,"dataFormatVersion":3,"decks":decks,"keptFolders":lib.folders,"settings":settings,"catalog":key,"mirrorGeneration":lib.generation}))
    })
    }
    pub fn mirror(&self, req: &Value) -> Result<Value> {
        let s = &req["state"];
        if s["dataFormatVersion"] != 3 {
            return Err("Incompatible mirror format".into());
        }
        let decks = s["decks"].as_array().ok_or("Missing deck list")?;
        let catalog = if !req["catalog"].is_null() {
            Some(crate::catalog::check(&req["catalog"]["file"])?)
        } else {
            None
        };
        self.tx(|c|{
            let before=library(c)?;
            if (req.get("revisions").is_some() || req.get("expectedGeneration").is_some())
                && req["expectedGeneration"].as_u64()!=Some(before.generation) {
                return Err("Desktop changed. Review the replacement again.".into());
            }
            // Legacy snapshot-only senders also displace open autosaves.
            c.execute("update rev set shared=1 where shared=0",[]).map_err(err)?;
            if let Some(history)=req.get("revisions") {
                mirror_history(c,history.as_array().ok_or("Invalid phone history")?,decks)?;
            }
            let (mut updated,mut added,mut removed)=(0,0,0);
            let existing:HashSet<_>=before.decks.iter().map(|r|r.id.as_str()).collect();
            let mut ids=HashSet::new();
            for row in decks{
                let deck=row["deckId"].as_str().ok_or("Missing ID")?;
                if deck.is_empty()||!ids.insert(deck){return Err("Duplicate deck".into())}
                let snap:Deck=serde_json::from_value(row["snapshot"].clone()).map_err(err)?;
                if snap.deleted{return Err("Invalid mirror".into())}
                if existing.contains(deck){updated+=1}else{added+=1}
                write(c,deck,&snap,None,true)?;
            }
            for mut r in before.decks{if !ids.contains(r.id.as_str()){r.deck.deleted=true;write(c,&r.id,&r.deck,None,true)?;removed+=1}}
            let f:Vec<String>=serde_json::from_value(s["keptFolders"].clone()).map_err(err)?;
            set(c,"folders",&json!(f).to_string())?;
            let settings=crate::catalog::settings(&s["settings"])?;
            set(c,"settings",&settings.to_string())?;
            if let Some(cat)=&catalog{set(c,"catalog",cat)?}
            Ok(json!({"updated":updated,"added":added,"removed":removed,"settings":true,"catalog":catalog.is_some()}))
        })
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    fn db() -> Store {
        Store::open(&std::env::temp_dir().join(id()), &[], None).unwrap()
    }
    fn assert_current(store: &Store, cached: &Library) {
        let actual = store.library().unwrap();
        assert_eq!(cached.generation, actual.generation);
        assert_eq!(cached.catalog_generation, actual.catalog_generation);
        assert_eq!(cached.folders, actual.folders);
        assert_eq!(cached.decks.len(), actual.decks.len());
        for (a, b) in cached.decks.iter().zip(actual.decks) {
            assert_eq!(a.id, b.id);
            assert_eq!(a.head, b.head);
            assert_eq!(a.updated, b.updated);
            assert_eq!(a.conflict, b.conflict);
            assert_eq!(json!(a.deck), json!(b.deck));
        }
    }
    #[test]
    fn heads_survive_rollback_reopen_and_reset() {
        let dir = std::env::temp_dir().join(id());
        let store = Store::open(
            &dir,
            &[Deck {
                name: "Test".into(),
                ..Default::default()
            }],
            None,
        )
        .unwrap();
        let mut branch = store.pull(0, 10).unwrap()["revisions"][0].clone();
        branch["parents"] = json!([branch["revisionId"]]);
        branch["revisionId"] = json!("left");
        let mut deleted = branch.clone();
        deleted["revisionId"] = json!("right");
        deleted["snapshot"]["deleted"] = json!(true);
        store.push(&json!({"revisions":[branch,deleted]})).unwrap();
        let check = |store: &Store| {
            store
                .tx(|c| {
                    for key in [Some("prototype-0"), None] {
                        let rows = heads(c, key)?;
                        assert_eq!(
                            rows.iter()
                                .map(|r| r.revision_id.as_str())
                                .collect::<Vec<_>>(),
                            ["left", "right"]
                        );
                        assert!(rows[1].snapshot.deleted);
                    }
                    Ok(())
                })
                .unwrap();
        };
        check(&store);
        assert!(store.reset(|| Err("rollback".into())).is_err());
        check(&store);
        drop(store);
        let store = Store::open(&dir, &[], None).unwrap();
        check(&store);
        store.reset(|| Ok(())).unwrap();
        assert!(store.tx(|c| heads(c, None)).unwrap().is_empty());
    }
    #[test]
    fn cached_edits_match_database_order_and_revision_coalescing() {
        let db = db();
        let deck = Deck {
            name: "Test".into(),
            folder: Some("Folder".into()),
            ..Default::default()
        };
        db.import(&[deck.clone(), deck.clone(), deck]).unwrap();
        db.pull(0, 10).unwrap();
        let mut lib = db.library().unwrap();
        let key = lib.decks[2].id.clone();
        for i in [1, 2, 2, 3] {
            let index = lib.decks.iter().position(|r| r.id == key).unwrap();
            let before = lib.decks[index].clone();
            let mut edited = before.deck;
            edited.name = format!("Edit {i}");
            assert!(db.save_cached(&mut lib, index, &edited).unwrap().is_none());
            assert_current(&db, &lib);
            let after = lib.decks.iter().find(|r| r.id == key).unwrap();
            assert_eq!(after.head != before.head, i == 1);
            assert_eq!(after.deck.name, edited.name);
        }
    }
    #[test]
    fn cached_edits_refresh_after_other_writes_and_keep_conflicts() {
        let db = db();
        let mut d = Deck {
            name: "Initial".into(),
            ..Default::default()
        };
        db.import(&[d.clone()]).unwrap();
        let base = db.pull(0, 10).unwrap()["revisions"][0].clone();
        let mut lib = db.library().unwrap();
        db.clone().import(&[d.clone()]).unwrap();
        d.name = "Edited".into();
        lib = db.save_cached(&mut lib, 0, &d).unwrap().unwrap();
        assert_current(&db, &lib);
        let index = lib
            .decks
            .iter()
            .position(|r| r.deck.name == d.name)
            .unwrap();
        let mut fork = base;
        fork["revisionId"] = json!("conflict");
        db.push(&json!({"revisions":[fork]})).unwrap();
        let generation = lib.generation;
        d.name = "Rejected".into();
        assert!(db.save_cached(&mut lib, index, &d).is_err());
        assert_eq!(lib.generation, generation);
        assert_eq!(lib.decks[index].deck.name, "Edited");
        assert!(db.library().unwrap().decks.iter().any(|r| r.conflict));
    }
    #[test]
    fn push_preserves_extensions_and_rejects_unsupported_fields_atomically() {
        let db = db();
        let mut archive: Value =
            serde_json::from_str(include_str!("../fixtures/kotlin-archive.json")).unwrap();
        let rows = archive["revisions"].as_array_mut().unwrap();
        rows[0]["snapshot"]["extension"] = json!({"n":1.0,"id":u64::MAX});
        let mut invalid = rows.clone();
        invalid.last_mut().unwrap()["snapshot"]["entries"] = json!([{
            "cardNumber":"X", "section":"MAIN", "quantity":1, "printingId":null, "futureField":true
        }]);
        assert!(db.push(&json!({"revisions":invalid})).is_err());
        assert!(!db.changed(0).unwrap());
        db.push(&archive).unwrap();
        assert_eq!(db.pull(0, 100).unwrap()["revisions"], archive["revisions"]);
    }
    #[test]
    fn stale_amended_snapshot_cannot_overwrite_a_newer_edit() {
        let db = db();
        db.import(&[Deck {
            name: "One".into(),
            ..Deck::default()
        }])
        .unwrap();
        let mut stale = db.library().unwrap();
        let before = &stale.decks[0];
        let mut newer = before.deck.clone();
        newer.notes = "Just saved".into();
        let current = db.save(before, &newer, false).unwrap();
        // An open autosave keeps the same ID, even within the same millisecond.
        assert_eq!(current.decks[0].head, before.head);
        let mut outdated = before.deck.clone();
        outdated.name = "Stale".into();
        assert!(db.save(before, &outdated, false).is_err());
        assert!(db.save_cached(&mut stale, 0, &outdated).is_err());
        assert_current(&db, &current);
    }
    #[test]
    fn mirror_accepts_independent_deletions_but_rejects_live_conflicts() {
        let source = db();
        source
            .import(&[Deck {
                name: "Original".into(),
                ..Default::default()
            }])
            .unwrap();
        let base = source.pull(0, 1).unwrap()["revisions"][0].clone();
        let branch = |id: &str, deleted: bool| {
            let mut row = base.clone();
            row["revisionId"] = json!(id);
            row["parents"] = json!([base["revisionId"]]);
            row["snapshot"]["deleted"] = json!(deleted);
            row
        };
        source
            .push(&json!({"revisions":[branch("a",true),branch("b",true)]}))
            .unwrap();
        let target = db();
        let mirror = || {
            target.mirror(&json!({
                "state":source.mirror_state("Test","test").unwrap(),
                "revisions":source.pull(0,10).unwrap()["revisions"],
                "expectedGeneration":target.generation().unwrap()
            }))
        };
        mirror().unwrap();
        assert!(target.library().unwrap().decks.is_empty());
        assert_eq!(target.pull(0, 10).unwrap(), source.pull(0, 10).unwrap());
        source
            .push(&json!({"revisions":[branch("c", false)]}))
            .unwrap();
        assert!(mirror().is_err());
        assert!(target.library().unwrap().decks.is_empty());
    }
    #[test]
    fn cached_edit_reloads_folder_changes_and_deletions() {
        let db = db();
        let mut d = Deck {
            name: "Initial".into(),
            ..Default::default()
        };
        db.import(&[d.clone()]).unwrap();
        let mut lib = db.library().unwrap();
        d.folder = Some("New".into());
        lib = db.save_cached(&mut lib, 0, &d).unwrap().unwrap();
        assert_current(&db, &lib);
        d.deleted = true;
        lib = db.save_cached(&mut lib, 0, &d).unwrap().unwrap();
        assert_current(&db, &lib);
        assert!(lib.decks.is_empty());
    }
    #[test]
    fn echoed_private_version_is_immutable_before_first_pull() {
        let db = db();
        db.set("catalog", crate::catalog::SAMPLE).unwrap();
        db.import(&[Deck {
            name: "One".into(),
            ..Default::default()
        }])
        .unwrap();
        let archive: Value = serde_json::from_str(&db.private_archive().unwrap()).unwrap();
        assert_eq!(db.push(&archive).unwrap()["alreadyKnown"], 1);
        let before = db.library().unwrap().decks.remove(0);
        let edited = Deck {
            name: "Two".into(),
            ..before.deck.clone()
        };
        let after = db.save(&before, &edited, false).unwrap();
        assert_ne!(after.decks[0].head, before.head);
        assert_eq!(db.push(&archive).unwrap()["alreadyKnown"], 1);
        assert_eq!(db.versions(&before.id, false).unwrap()[0].deck.name, "One");
    }
    #[test]
    fn settings_write_never_masks_an_unrelated_sync_change() {
        let db = db();
        let mut lib = db.library().unwrap();
        assert!(db.save_settings("{}", &mut lib).unwrap());
        assert_eq!(lib.generation, db.generation().unwrap());
        let known = lib.generation;
        db.set("folders", r#"["New"]"#).unwrap();
        assert!(
            !db.save_settings(r#"{"settings.start":"CARDS"}"#, &mut lib)
                .unwrap()
        );
        assert_eq!(lib.generation, known);
        assert_ne!(lib.generation, db.generation().unwrap());
    }
    #[test]
    fn catalog_counter_tracks_only_committed_catalog_changes() {
        let db = db();
        let before = db.library().unwrap().catalog_generation;
        db.set("settings", "{}").unwrap();
        assert_eq!(db.catalog_generation().unwrap(), before);
        db.set("catalog", "one").unwrap();
        let version = db.catalog_generation().unwrap();
        assert_ne!(version, before);
        let generation = db.generation().unwrap();
        db.set("catalog", "one").unwrap();
        assert_eq!(db.generation().unwrap(), generation);
        let result: Result<()> = db.tx(|c| {
            set(c, "catalog", "two")?;
            Err("rollback".into())
        });
        assert!(result.is_err());
        assert_eq!(db.library().unwrap().catalog_generation, version);
        db.set("catalog", "two").unwrap();
        assert_ne!(db.catalog_generation().unwrap(), version);
    }
    #[test]
    fn byte_limited_pages_advance_and_only_freeze_delivered_rows() {
        let db = db();
        let first = Deck {
            name: "One".into(),
            ..Default::default()
        };
        let second = Deck {
            name: "Two".into(),
            ..Default::default()
        };
        let last = db.import(&[first, second]).unwrap();
        let page = db.pull_page(0, 200, 1).unwrap();
        assert_eq!(page["hasMore"], true);
        assert_eq!(page["revisions"].as_array().unwrap().len(), 1);
        let deck = db
            .library()
            .unwrap()
            .decks
            .into_iter()
            .find(|r| r.id == last)
            .unwrap();
        db.save(
            &deck,
            &Deck {
                name: "Changed".into(),
                ..deck.deck.clone()
            },
            false,
        )
        .unwrap();
        let next = db.pull(page["nextCursor"].as_i64().unwrap(), 1).unwrap();
        assert_eq!(next["hasMore"], false);
        assert_eq!(next["revisions"][0]["snapshot"]["name"], "Changed");
        assert_eq!(next["revisions"][0]["revisionId"], deck.head);
    }
    #[test]
    fn legacy_snapshot_mirror_keeps_unshared_edits() {
        let db = db();
        let id = db
            .import(&[Deck {
                name: "Before".into(),
                ..Default::default()
            }])
            .unwrap();
        let mut state = db.mirror_state("Phone", "test").unwrap();
        state["decks"][0]["snapshot"]["name"] = json!("After");
        db.mirror(&json!({"state":state})).unwrap();
        assert_eq!(db.library().unwrap().decks[0].deck.name, "After");
        assert_eq!(db.versions(&id, false).unwrap()[0].deck.name, "Before");
    }
    #[test]
    fn undo_folder_keeps_other_edits_and_rejects_a_stale_layout() {
        let db = db();
        let key = db
            .import(&[Deck {
                name: "One".into(),
                ..Deck::default()
            }])
            .unwrap();
        let before = db.library().unwrap().folder_layout();
        let mut after = before.clone();
        after.names.insert("Keep".into());
        after.assignments.insert(key, Some("Keep".into()));
        let deck = db.set_folders(&before, &after).unwrap().decks.remove(0);
        assert!(db.set_folders(&before, &after).is_err());
        let mut edited = deck.deck.clone();
        edited.name = "Two".into();
        db.save(&deck, &edited, false).unwrap();
        let reverted = db.set_folders(&after, &before).unwrap();
        assert_eq!(reverted.folder_layout(), before);
        assert_eq!(reverted.decks[0].deck.name, "Two");
        assert!(db.set_folders(&after, &before).is_err());
    }
    #[test]
    fn restoring_an_archive_adds_copies_and_keeps_this_library() {
        let deck = |name: &str, folder: Option<&str>| Deck {
            name: name.into(),
            folder: folder.map(Into::into),
            ..Default::default()
        };
        let source = db();
        source.set("catalog", crate::catalog::SAMPLE).unwrap();
        let key = source.import(&[deck("First", Some("League"))]).unwrap();
        let first = source.library().unwrap().decks.remove(0);
        source.pull(0, 10).unwrap();
        source
            .save(&first, &deck("Second", Some("League")), true)
            .unwrap();
        let text = source.private_archive().unwrap();
        let (decks, versions) = archived_decks(&text).unwrap();
        assert_eq!((decks.len(), versions), (1, 2));
        assert_eq!(decks[0].name, "Second");

        // An empty computer keeps the original identities, so sync still matches.
        let clean = db();
        clean
            .set("settings", r#"{"settings.theme":"DARK"}"#)
            .unwrap();
        clean.restore_archive(&text).unwrap();
        let lib = clean.library().unwrap();
        assert_eq!(lib.decks.len(), 1);
        assert_eq!(lib.decks[0].id, key);
        assert!(lib.folders.contains(&"League".into()));
        assert_eq!(clean.versions(&key, false).unwrap().len(), 1);
        assert_eq!(
            clean.get("settings", "").unwrap(),
            r#"{"settings.theme":"DARK"}"#
        );

        // Restoring beside the same deck adds a copy and leaves the original alone.
        source.restore_archive(&text).unwrap();
        let lib = source.library().unwrap();
        assert_eq!(lib.decks.len(), 2);
        assert!(lib.decks.iter().all(|r| !r.conflict));
        let copy = lib.decks.iter().find(|r| r.id != key).unwrap();
        assert_eq!(source.versions(&copy.id, false).unwrap().len(), 1);
        assert_eq!(source.versions(&key, false).unwrap().len(), 1);

        let before = source.library().unwrap().decks.len();
        assert!(source.restore_archive("{}").is_err());
        assert_eq!(source.library().unwrap().decks.len(), before);
    }
    #[test]
    fn private_archive_preserves_history_and_checkpoints_edits_without_secrets() {
        let db = db();
        db.set("catalog", crate::catalog::SAMPLE).unwrap();
        db.set("folders", r#"["Empty"]"#).unwrap();
        db.set("settings", r#"{"settings.theme":"LIGHT","token":"secret"}"#)
            .unwrap();
        db.set("device", "private-device").unwrap();
        db.import(&[Deck {
            name: "Test".into(),
            ..Deck::default()
        }])
        .unwrap();
        let before = db.library().unwrap().decks.remove(0);
        let mut deleted = before.deck.clone();
        deleted.deleted = true;
        db.save(&before, &deleted, true).unwrap();
        db.import(&[Deck {
            name: "Live".into(),
            ..Deck::default()
        }])
        .unwrap();
        let before_export = db.generation().unwrap();
        let text = db.private_archive().unwrap();
        let archive = crate::transfer::archive(&text).unwrap();
        let generation = db.generation().unwrap();
        assert_ne!(generation, before_export);
        assert_eq!(db.private_archive().unwrap(), text);
        assert_eq!(db.generation().unwrap(), generation);
        assert_eq!(archive.revisions.len(), 3);
        assert_eq!(archive.revisions[1]["snapshot"]["deleted"], true);
        assert_eq!(archive.kept_folders, ["Empty"]);
        assert_eq!(archive.settings["settings.theme"], "LIGHT");
        assert!(!text.contains("private-device") && !text.contains("secret"));
    }
    #[test]
    fn restored_archive_can_merge_after_an_immediate_edit_before_first_sync() {
        let pc = db();
        let phone = db();
        pc.set("catalog", crate::catalog::SAMPLE).unwrap();
        pc.import(&[Deck {
            name: "First".into(),
            ..Default::default()
        }])
        .unwrap();
        let before = pc.library().unwrap().decks.remove(0);
        let saved = pc.private_archive().unwrap();
        let edited = Deck {
            name: "Second".into(),
            ..before.deck.clone()
        };
        let current = pc.save(&before, &edited, false).unwrap();
        assert_ne!(before.head, current.decks[0].head);
        phone.restore_archive(&saved).unwrap();
        assert_eq!(
            pc.push(&phone.pull(0, 100).unwrap()).unwrap()["alreadyKnown"],
            1
        );
        phone.push(&pc.pull(0, 100).unwrap()).unwrap();
        let restored = phone.library().unwrap();
        assert_eq!(restored.decks.len(), 1);
        assert_eq!(restored.decks[0].head, current.decks[0].head);
        assert_eq!(restored.decks[0].deck.name, "Second");
    }
    #[test]
    fn phone_history_mirror_rolls_back_and_replays_without_forking() {
        let phone = db();
        let pc = db();
        let seed = Deck {
            name: "Original".into(),
            ..Deck::default()
        };
        phone.import(&[seed.clone()]).unwrap();
        let original = phone.library().unwrap().decks.remove(0);
        phone.pull(0, 10).unwrap();
        phone
            .save(
                &original,
                &Deck {
                    name: "Changed".into(),
                    ..seed.clone()
                },
                true,
            )
            .unwrap();
        pc.import(&[seed]).unwrap();
        let history = phone.pull(0, 10).unwrap();
        let state = phone.mirror_state("Phone", "test").unwrap();
        let mut request = json!({"state":state,"revisions":history["revisions"],"expectedGeneration":pc.generation().unwrap()});
        let mut invalid = request.clone();
        invalid["state"]["decks"][0]["snapshot"]["name"] = json!("Stale");
        assert!(pc.mirror(&invalid).is_err());
        assert_eq!(pc.library().unwrap().decks[0].deck.name, "Original");
        assert_eq!(
            pc.pull(0, 10).unwrap()["revisions"]
                .as_array()
                .unwrap()
                .len(),
            1
        );
        assert!(pc.mirror(&request).is_err()); // stale generation
        request["expectedGeneration"] = json!(pc.generation().unwrap());
        pc.mirror(&request).unwrap();
        let library = pc.library().unwrap();
        assert_eq!(library.decks.len(), 1);
        assert_eq!(library.decks[0].deck.name, "Changed");
        assert_eq!(library.decks[0].head, history["revisions"][1]["revisionId"]);
        assert_eq!(pc.push(&history).unwrap()["alreadyKnown"], 2);
        let mut collision = history;
        collision["revisions"][1]["snapshot"]["name"] = json!("Collision");
        assert!(pc.push(&collision).is_err());
        assert!(!pc.library().unwrap().decks[0].conflict);
    }
    #[test]
    fn mirror_is_atomic_and_retains_history() {
        let source = db();
        let target = db();
        source
            .import(&[Deck {
                name: "From phone".into(),
                ..Deck::default()
            }])
            .unwrap();
        target
            .import(&[Deck {
                name: "Old".into(),
                ..Deck::default()
            }])
            .unwrap();
        let old = target.library().unwrap().decks.remove(0);
        let state = source.mirror_state("Source", "test").unwrap();
        let mut req = json!({"state":state});
        req["state"]["settings"] = json!({"settings.theme":"LIGHT"});
        req["state"]["decks"]
            .as_array_mut()
            .unwrap()
            .push(json!({"deckId":"","snapshot":null}));
        assert!(target.mirror(&req).is_err());
        assert_eq!(target.library().unwrap().decks[0].id, old.id);
        req["state"]["decks"].as_array_mut().unwrap().pop();
        let summary = target.mirror(&req).unwrap();
        assert_eq!(summary["removed"], 1);
        assert_eq!(summary["added"], 1);
        assert_eq!(target.library().unwrap().decks[0].deck.name, "From phone");
        assert!(target.save(&old, &old.deck, false).is_err());
        assert_eq!(
            crate::catalog::prefs(&target).unwrap()["settings.theme"],
            "LIGHT"
        );
    }
    #[test]
    fn rollback() {
        let db = db();
        assert!(
            db.import(&[
                Deck {
                    name: "A".into(),
                    ..Default::default()
                },
                Deck::default()
            ])
            .is_err()
        );
        assert!(db.library().unwrap().decks.is_empty());
        assert!(
            db.import(&[
                Deck {
                    name: "First".into(),
                    folder: Some("Rollback".into()),
                    ..Default::default()
                },
                Deck {
                    name: "Deleted".into(),
                    deleted: true,
                    ..Default::default()
                },
            ])
            .is_err()
        );
        let lib = db.library().unwrap();
        assert!(lib.decks.is_empty() && lib.folders.is_empty());
    }
    #[test]
    fn mirror_includes_live_and_deleted_conflict_heads() {
        let store = db();
        store
            .import(&[Deck {
                name: "Original".into(),
                ..Deck::default()
            }])
            .unwrap();
        let mut deletion = store.pull(0, 10).unwrap()["revisions"][0].clone();
        let original = deletion["revisionId"].clone();
        deletion["revisionId"] = json!("deleted");
        deletion["createdAt"] = json!(now() + 1000);
        deletion["snapshot"]["deleted"] = json!(true);
        store.push(&json!({"revisions":[deletion]})).unwrap();
        let state = store.mirror_state("PC", "test").unwrap();
        assert_eq!(state["decks"][0]["heads"], json!(["deleted", original]));
        assert_eq!(state["decks"][0]["snapshot"]["name"], "Original");
    }
    #[test]
    fn sync_conflict() {
        let a = db();
        let b = db();
        let id = a
            .import(&[Deck {
                name: "A".into(),
                ..Default::default()
            }])
            .unwrap();
        let page = a.pull(0, 10).unwrap();
        b.push(&page).unwrap();
        assert_eq!(b.push(&page).unwrap()["received"], 0);
        for (db, title) in [(&a, "one"), (&b, "two")] {
            let r = &db.library().unwrap().decks[0];
            db.save(
                r,
                &Deck {
                    name: title.into(),
                    ..Default::default()
                },
                false,
            )
            .unwrap();
        }
        a.push(&b.pull(0, 10).unwrap()).unwrap();
        let lib = a.library().unwrap();
        assert!(lib.decks[0].conflict);
        assert!(crate::exchange::backup(&lib).is_err());
        let reviewed = a.versions(&id, true).unwrap();
        let mut incoming = page["revisions"][0].clone();
        incoming["revisionId"] = json!("third");
        incoming["snapshot"]["name"] = json!("Unseen");
        let incoming = json!({"revisions":[incoming]});
        a.push(&incoming).unwrap();
        assert!(a.resolve(&id, &lib.decks[0].deck, &reviewed).is_err());
        let fresh = a.versions(&id, true).unwrap();
        assert_eq!(fresh.len(), 3);
        a.resolve(&id, &lib.decks[0].deck, &fresh).unwrap();
        b.push(&a.pull(0, 10).unwrap()).unwrap();
        assert!(!b.library().unwrap().decks[0].conflict);
        assert_eq!(
            a.library().unwrap().decks[0].head,
            b.library().unwrap().decks[0].head
        )
    }
}

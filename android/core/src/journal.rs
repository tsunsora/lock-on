//! Private Android storage. A batch starts with a big-endian revision offset,
//! then one compact JSON line for metadata (empty revisions) and one per
//! replacement revision. JSON escapes embedded newlines. The database keeps
//! the prefix intact and commits the metadata and suffix together.
use crate::{
    Session,
    history::{History, Result, Revision},
    model::Deck,
    transfer,
};
use serde::Serialize;
use std::sync::Arc;

#[derive(Default, Clone, Copy)]
pub struct Sizes {
    pub backup: usize,
    // Include one delimiter per record, including the first.
    rows: usize,
    last: usize,
}

pub enum Batch<'a> {
    Measure,
    Append(usize),
    Amend(&'a Arc<Revision>),
}

fn size(value: &impl Serialize) -> Result<usize> {
    serde_json::to_vec(value)
        .map(|b| b.len())
        .map_err(|e| e.to_string())
}

impl Sizes {
    // A quantity edit preserves the IDs and order of the validated library.
    // The only changed part of the exported JSON is this one snapshot.
    pub fn edited_backup(&self, old: &Deck, next: &Deck) -> Result<usize> {
        transfer::validate_snapshot(next)?;
        let bytes = self.backup - size(old)? + size(next)?;
        if bytes > transfer::MAX_BYTES {
            return Err("Backup exceeds 32 MiB".into());
        }
        Ok(bytes)
    }

    pub fn batch(mut self, h: &History, batch: Batch<'_>) -> Result<(Self, Vec<u8>)> {
        let (from, changed) = match batch {
            Batch::Measure => {
                self.rows = 0;
                self.last = 0;
                (0, h.revisions.as_slice())
            }
            Batch::Append(start) => (start, &h.revisions[start..]),
            Batch::Amend(next) => {
                self.rows -= self.last;
                (h.revisions.len() - 1, std::slice::from_ref(next))
            }
        };
        let mut bytes = (from as u32).to_be_bytes().to_vec();
        let header = History {
            device_id: h.device_id.clone(),
            kept_folders: h.kept_folders.clone(),
            undo: h.undo.clone(),
            revisions: Vec::new(),
        };
        serde_json::to_writer(&mut bytes, &header).map_err(|e| e.to_string())?;
        let header_len = bytes.len() - 4;
        for rev in changed {
            // On load the journal is already stored. Reuse one row's
            // buffer instead of constructing a second full copy in memory.
            if matches!(batch, Batch::Measure) {
                bytes.clear();
            }
            let before = bytes.len();
            bytes.push(b'\n');
            serde_json::to_writer(&mut bytes, rev).map_err(|e| e.to_string())?;
            self.last = bytes.len() - before;
            self.rows += self.last;
        }
        // Same limit as serializing History with the records between [].
        if header_len + self.rows.saturating_sub(1) > 2 * transfer::MAX_BYTES {
            return Err("Library history exceeds 64 MiB".into());
        }
        Ok((
            self,
            if matches!(batch, Batch::Measure) {
                Vec::new()
            } else {
                bytes
            },
        ))
    }
}

impl Session {
    // A successful quantity edit has exactly one head. Switching decks,
    // reloading, sharing and all non-quantity mutations close the group.
    pub fn open_quantity_revision(&self) -> Option<&Revision> {
        let id = self.open_quantity_edit.as_ref()?;
        let last = self.history.revisions.last()?;
        (last.revision_id == *id
            && last.deck_id == self.library[self.active].0
            && last.origin_device_id == self.history.device_id)
            .then_some(last)
    }

    // Stage just the replacement row. Keep the published prefix and the
    // current library untouched until validation and encoding both succeed.
    pub fn amend_quantity(&mut self, next: Deck, time: i64) -> Result<Deck> {
        let last = self.open_quantity_revision().ok_or("No open edit")?;
        let revision = Arc::new(Revision {
            revision_id: last.revision_id.clone(),
            deck_id: last.deck_id.clone(),
            parents: last.parents.clone(),
            origin_device_id: last.origin_device_id.clone(),
            data_format_version: last.data_format_version,
            created_at: time,
            snapshot: next.clone(),
        });
        let current = &mut self.library[self.active].1;
        let mut sizes = self.sizes;
        sizes.backup = sizes.edited_backup(current, &next)?;
        let index = self.history.revisions.len() - 1;
        let (sizes, encoded) = sizes.batch(&self.history, Batch::Amend(&revision))?;
        self.history.revisions[index] = revision;
        self.sizes = sizes;
        self.pending_history = Some(encoded);
        self.practice = Default::default();
        Ok(std::mem::replace(current, next))
    }

    pub fn take_batch(&mut self, stored: usize) -> Result<Vec<u8>> {
        let count = self.history.revisions.len();
        if stored > count {
            return Err("Library changed. Reopen the app.".into());
        }
        if let Some(bytes) = self.pending_history.take() {
            let from = u32::from_be_bytes(bytes[..4].try_into().unwrap()) as usize;
            if from <= stored {
                return Ok(bytes);
            }
        }
        // Fresh install, migration, or a settings-only save.
        let (sizes, start) = if stored == count {
            (self.sizes, count)
        } else {
            (Sizes::default(), 0)
        };
        sizes
            .batch(&self.history, Batch::Append(start))
            .map(|(_, bytes)| bytes)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::catalog;
    use serde_json::json;

    #[test]
    fn incremental_saves_match_full_history_and_backup_sizes() {
        let mut s = Session::default();
        s.request("prepare", catalog::SAMPLE, 0).unwrap();
        let mut rows = Vec::new();
        let mut save = |s: &mut Session, from, changed| {
            let batch = s.take_batch(rows.len()).unwrap();
            let start = u32::from_be_bytes(batch[..4].try_into().unwrap()) as usize;
            assert_eq!(start, from);
            let mut lines = std::str::from_utf8(&batch[4..]).unwrap().split('\n');
            let header = lines.next().unwrap().to_owned();
            rows.truncate(start);
            rows.extend(lines.map(str::to_owned));
            assert_eq!(rows.len() - start, changed);
            let text = std::iter::once(header.as_str())
                .chain(rows.iter().map(String::as_str))
                .collect::<Vec<_>>()
                .join("\n");
            let loaded = History::load_journal(&text).unwrap();
            assert_eq!(json!(loaded), json!(s.history));
            assert_eq!(
                text.len(),
                serde_json::to_vec(&s.history).unwrap().len() + usize::from(!rows.is_empty())
            );
            assert_eq!(
                s.sizes.backup,
                transfer::encode(&s.library, i64::MAX).unwrap().len()
            );
        };
        for (op, arg, delta, from, changed) in [
            ("step", "SMP-001", 1, 0, 1),
            ("side", "SMP-001", 1, 0, 1),
            ("keepVersion", "", 0, 1, 0),
            ("side", "SMP-001", -1, 1, 1),
            (
                "metadata",
                r#"{"name":"x\ny","notes":"雪\nz","tags":["中文"],"folder":"a"}"#,
                0,
                2,
                1,
            ),
            ("duplicate", "Next", 0, 3, 1),
            ("folder", r#"{"old":"a","name":"b"}"#, 0, 4, 2),
            ("step", "SMP-002", 1, 6, 1),
            ("step", "SMP-002", -1, 6, 1),
            ("deleteDeck", "", 0, 7, 1),
            ("undoDelete", "", 0, 8, 1),
        ] {
            s.request(op, arg, delta).unwrap();
            save(&mut s, from, changed);
        }
        save(&mut s, 9, 0);
        let legacy = serde_json::to_string(&s.history).unwrap();
        let mut migrated = Session::default();
        migrated.request("prepare", catalog::SAMPLE, 0).unwrap();
        migrated
            .request("loadProfile", &legacy, s.active as i32)
            .unwrap();
        assert_eq!(migrated.sizes.rows, s.sizes.rows);
        assert_eq!(migrated.sizes.last, s.sizes.last);
        assert!(migrated.pending_history.is_none());
        let all = migrated.take_batch(0).unwrap();
        let journal = std::str::from_utf8(&all[4..]).unwrap();
        assert_eq!(
            json!(History::load_journal(journal).unwrap()),
            json!(s.history)
        );
        assert!(History::load_journal(&format!("{journal}\n")).is_err());
        assert!(
            History::load_journal(&format!("{journal}\n{}", journal.lines().last().unwrap()))
                .is_err()
        );
    }

    #[test]
    fn quantity_edits_keep_the_journal_allocation_and_checkpoint() {
        let mut s = Session::default();
        s.request("prepare", catalog::SAMPLE, 0).unwrap();
        s.request("new", "Deck", 0).unwrap();
        s.take_batch(0).unwrap();
        let prior = s.history.revisions[0].clone();
        s.request("step", "SMP-001", 1).unwrap();
        s.take_batch(1).unwrap();
        let allocation = s.history.revisions.as_ptr();
        for delta in [1, -1] {
            s.request("side", "SMP-001", delta).unwrap();
            assert_eq!(s.history.revisions.as_ptr(), allocation);
            let bytes = s.take_batch(2).unwrap();
            assert_eq!(&bytes[..4], &1u32.to_be_bytes());
        }
        assert!(Arc::ptr_eq(&prior, &s.history.revisions[0]));
        assert_eq!(s.history.revisions.len(), 2);
        assert_eq!(s.history.revisions[1].parents, [prior.revision_id.as_str()]);
        s.request("keepVersion", "", 0).unwrap();
        s.request("step", "SMP-001", -1).unwrap();
        assert_eq!(s.history.revisions.len(), 3);
        assert_eq!(s.history.revisions[1].snapshot.count("MAIN"), 1);
        assert_eq!(s.history.revisions[2].snapshot.count("MAIN"), 0);
    }

    #[test]
    fn mirror_accepts_independent_deletions_but_rejects_live_conflicts() {
        let mut source = History::default();
        let mut d = Deck {
            name: "Test".into(),
            ..Default::default()
        };
        source.commit("deck", &d).unwrap();
        let mut other = source.clone();
        let mut live = source.clone();
        d.deleted = true;
        source.commit("deck", &d).unwrap();
        other.commit("deck", &d).unwrap();
        source.revisions.push(other.revisions.pop().unwrap());
        let payload = |h: &History, n: usize| {
            json!({"state":h.state(&h.live()),"revisions":h.revisions,"expectedRevisions":n})
                .to_string()
        };
        let mut dest = History::default();
        dest.sync(&payload(&source, 0), true).unwrap();
        assert!(dest.live().is_empty());
        assert_eq!(json!(dest.revisions), json!(source.revisions));
        d.deleted = false;
        d.notes = "Edited".into();
        live.commit("deck", &d).unwrap();
        source.revisions.push(live.revisions.pop().unwrap());
        assert!(dest.sync(&payload(&source, 3), true).is_err());
        assert!(dest.live().is_empty());
    }

    #[test]
    fn oversize_edits_do_not_publish_a_partial_session() {
        let mut s = Session::default();
        s.request("prepare", catalog::SAMPLE, 0).unwrap();
        s.request("step", "SMP-001", 1).unwrap();
        s.take_batch(0).unwrap();
        let old = json!(s.history);
        let sizes = s.sizes;
        // Model a validated prefix filling each limit without allocating 96 MiB.
        s.sizes.backup = transfer::MAX_BYTES;
        assert_eq!(
            s.request("step", "SMP-002", 1).unwrap_err(),
            "Backup exceeds 32 MiB"
        );
        s.sizes = sizes;
        s.sizes.rows = 2 * transfer::MAX_BYTES;
        assert_eq!(
            s.request("step", "SMP-002", 1).unwrap_err(),
            "Library history exceeds 64 MiB"
        );
        assert_eq!(json!(s.history), old);
        assert_eq!(s.library[0].1.count("MAIN"), 1);
        assert!(s.pending_history.is_none());
    }
}

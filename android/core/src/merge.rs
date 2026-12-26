use crate::history::{History, Result};
use serde::{Deserialize, Serialize};
use serde_json::json;

#[path = "../../../src/revision_fingerprint.rs"]
mod revision_fingerprint;
use revision_fingerprint::fingerprint;

pub fn index(history: &History) -> Result<String> {
    #[derive(Serialize)]
    #[serde(rename_all = "camelCase")]
    struct Index<'a> {
        device_id: &'a str,
        hashes: Vec<String>,
    }
    let hashes = history
        .revisions
        .iter()
        .map(|r| fingerprint(&mut json!(r)))
        .collect();
    serde_json::to_string(&Index {
        device_id: &history.device_id,
        hashes,
    })
    .map_err(|_| "Could not prepare revision index".into())
}

// Full replay has no peer inventory. Return the canonical JSON alongside
// each hash so Android can omit exact echoes without re-encoding numbers.
pub fn replay_page(text: &str) -> Result<String> {
    #[derive(Deserialize, Serialize)]
    #[serde(rename_all = "camelCase")]
    struct Page<T> {
        next_cursor: i64,
        has_more: bool,
        revisions: Vec<T>,
    }
    let page: Page<serde_json::Value> =
        serde_json::from_str(text).map_err(|_| "Invalid history page")?;
    if page.revisions.len() > 200 {
        return Err("Invalid page size".into());
    }
    let rows: Vec<_> = page
        .revisions
        .into_iter()
        .map(|mut row| (fingerprint(&mut row), row.to_string()))
        .collect();
    serde_json::to_string(&Page {
        next_cursor: page.next_cursor,
        has_more: page.has_more,
        revisions: rows,
    })
    .map_err(|_| "Could not encode history page".into())
}

// Positions only refer to the journal we just advertised. Validate each
// requested row again on the serial worker before exposing it to Java.
pub fn rows(history: &History, text: &str) -> Result<String> {
    #[derive(Deserialize)]
    #[serde(rename_all = "camelCase")]
    struct Selection {
        device_id: String,
        count: usize,
        send: Vec<(usize, String)>,
    }
    let selection: Selection = serde_json::from_str(text).map_err(|_| "Invalid sync request")?;
    if selection.send.len() > 200 {
        return Err("Invalid page size".into());
    }
    if selection.device_id != history.device_id || selection.count != history.revisions.len() {
        return Err("Library changed. Retry sync.".into());
    }
    // Bound the amount of JSON parsed by the phone at once, including an
    // initial merge with a completely empty desktop.
    let batch = crate::history::id();
    let mut page = format!(r#"{{"batchId":"{batch}","revisions":["#);
    let mut count = 0;
    let mut last = None;
    for (position, hash) in selection.send {
        if last.is_some_and(|prior| position <= prior) {
            return Err("Invalid revision order".into());
        }
        let row = history
            .revisions
            .get(position)
            .ok_or("Invalid revision position")?;
        let data = serde_json::to_string(row).map_err(|_| "Could not prepare revision")?;
        if last.is_some() && page.len() + data.len() > 4 * 1024 * 1024 {
            break;
        }
        if data.len() > 24 * 1024 * 1024 - 256 {
            return Err("A revision exceeds the transfer limit.".into());
        }
        if fingerprint(&mut json!(row)) != hash {
            return Err("Revision changed. Retry sync.".into());
        }
        if last.is_some() {
            page.push(',');
        }
        page.push_str(&data);
        count += 1;
        last = Some(position);
    }
    page.push_str("]}");
    // Keep the original JSON across Android's JSONObject bridge. Re-encoding
    // a numeric extension (e.g. 1.0 as 1) would change the revision fingerprint.
    Ok(json!({"batchId": batch, "count": count, "payload": page}).to_string())
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{Session, catalog, model::Deck};
    use serde_json::Value;
    use std::sync::Arc;

    #[test]
    fn legacy_replay_and_mirror_preserve_complete_snapshots_and_seal_edits() {
        let mut s = Session::default();
        s.request("prepare", catalog::SAMPLE, 0).unwrap();
        let mut deck = Deck {
            name: "Custom".into(),
            ..Default::default()
        };
        deck.other
            .insert("ext".into(), json!({"n":1.0,"id":u64::MAX}));
        s.history.commit("deck", &deck).unwrap();
        s.library = s.history.live();
        s.draft = false;
        s.request("step", "SMP-001", 1).unwrap();
        assert!(s.open_quantity_edit.is_some());
        let local: Value = serde_json::from_str(&s.request("mirrorState", "", 0).unwrap()).unwrap();
        assert!(s.open_quantity_edit.is_none());
        let state = s.history.state(&s.library);
        for field in ["decks", "revisions"] {
            let raw = local[field].as_str().unwrap();
            assert_eq!(serde_json::from_str::<Value>(raw).unwrap(), state[field]);
        }
        let page = json!({"nextCursor":22,"hasMore":false,"revisions":state["revisions"]});
        let incoming: Value =
            serde_json::from_str(&s.request("replayPage", &page.to_string(), 0).unwrap()).unwrap();
        let index: Value = serde_json::from_str(&s.request("mergeIndex", "", 0).unwrap()).unwrap();
        for (i, row) in incoming["revisions"].as_array().unwrap().iter().enumerate() {
            assert_eq!(row[0], index["hashes"][i]);
            assert_eq!(
                serde_json::from_str::<Value>(row[1].as_str().unwrap()).unwrap(),
                state["revisions"][i]
            );
        }
        s.request("side", "SMP-001", 1).unwrap();
        assert!(s.open_quantity_edit.is_some());
        let id: Value = serde_json::from_str(&s.request("mirrorId", "", 0).unwrap()).unwrap();
        assert_eq!(id["count"], 3);
        assert!(s.open_quantity_edit.is_none());
        let mut fork = s.history.revisions[0].as_ref().clone();
        fork.revision_id = "branch".into();
        s.history.revisions.push(Arc::new(fork));
        assert!(s.request("mirrorState", "", 0).is_err());
    }

    #[test]
    fn merge_pages_preserve_numeric_extensions_and_replay_exactly() {
        let mut source = History::default();
        let mut deck = Deck {
            name: "Test".into(),
            ..Deck::default()
        };
        deck.other
            .insert("ext".into(), json!({"num":1.0, "id":u64::MAX}));
        source.commit("deck", &deck).unwrap();
        let hash = fingerprint(&mut json!(source.revisions[0]));
        let request = json!({"deviceId":source.device_id,"count":1,"send":[[0,hash]]});
        let page: Value =
            serde_json::from_str(&rows(&source, &request.to_string()).unwrap()).unwrap();
        let incoming = format!(r#"{{"pages":[{}]}}"#, page["payload"].as_str().unwrap());
        let mut dest = History::default();
        dest.sync(&incoming, false).unwrap();
        dest.sync(&incoming, false).unwrap();
        assert_eq!(json!(dest.revisions), json!(source.revisions));
        assert_eq!(fingerprint(&mut json!(dest.revisions[0])), hash);
        assert!(dest.sync(&incoming.replace("1.0", "1"), false).is_err());
    }

    #[test]
    fn merge_index_freezes_edits_and_only_selected_rows_cross_jni() {
        let mut session = Session::default();
        session.request("init", catalog::SAMPLE, 0).unwrap();
        for name in ["Base", "Edit"] {
            session
                .history
                .commit(
                    "deck",
                    &Deck {
                        name: name.into(),
                        ..Deck::default()
                    },
                )
                .unwrap();
        }
        session.open_quantity_edit = Some(session.history.revisions[1].revision_id.clone());
        let index: Value =
            serde_json::from_str(&session.request("mergeIndex", "", 0).unwrap()).unwrap();
        assert!(session.open_quantity_edit.is_none());
        assert!(index.get("revisions").is_none());
        assert_eq!(index["hashes"].as_array().unwrap().len(), 2);
        let selection =
            |send: Value| json!({"deviceId":index["deviceId"],"count":2,"send":send}).to_string();
        let request = selection(json!([[1, index["hashes"][1]]]));
        let rows: Value =
            serde_json::from_str(&session.request("mergeRows", &request, 0).unwrap()).unwrap();
        let payload: Value = serde_json::from_str(rows["payload"].as_str().unwrap()).unwrap();
        assert_eq!(rows["count"], 1);
        assert_eq!(
            payload,
            json!({"batchId":rows["batchId"],"revisions":[session.history.revisions[1]]})
        );
        let empty = session
            .request("mergeRows", &selection(json!([])), 0)
            .unwrap();
        assert_eq!(serde_json::from_str::<Value>(&empty).unwrap()["count"], 0);
        for invalid in [
            json!([[2, "x"]]),
            json!([[0, index["hashes"][1]]]),
            json!([[1, index["hashes"][1]], [0, index["hashes"][0]]]),
        ] {
            assert!(
                session
                    .request("mergeRows", &selection(invalid), 0)
                    .is_err()
            );
        }
        // A same-sized replacement cannot reuse an old plan.
        Arc::make_mut(&mut session.history.revisions[1])
            .snapshot
            .notes = "Changed".into();
        assert!(session.request("mergeRows", &request, 0).is_err());
        session.history.revisions.pop();
        assert!(session.request("mergeRows", &request, 0).is_err());
    }
}

use crate::{
    history::{History, Result, Revision},
    model::Deck,
    rules::changes,
};
use serde_json::{Value, json};

const PAGE_SIZE: usize = 32;
const STALE: &str = "Versions changed. Review again.";

impl History {
    pub fn versions(
        &self,
        key: &str,
        current: &Deck,
        op: &str,
        arg: &str,
        offset: i32,
    ) -> Result<String> {
        let heads = self.heads(key);
        let ids = json!(heads.iter().map(|r| &r.revision_id).collect::<Vec<_>>());
        let conflict = heads.len() > 1;
        let initial = op == "versions";
        let request = if initial {
            if !arg.is_empty() && arg != key {
                return Err(STALE.into());
            }
            Value::Null
        } else {
            let req: Value = serde_json::from_str(arg).map_err(|_| STALE)?;
            if req["deckId"] != key || req["heads"] != ids {
                return Err(STALE.into());
            }
            req
        };

        // Use the same newest-first selection for paging, comparison and review.
        // A deletion is a valid conflict choice, never an ordinary restore target.
        let mut rows: Box<dyn Iterator<Item = &Revision> + '_> = if conflict {
            Box::new(heads.iter().copied())
        } else {
            let head = heads.first().map(|r| &r.revision_id);
            Box::new(
                self.revisions
                    .iter()
                    .rev()
                    .map(AsRef::as_ref)
                    .filter(move |r| {
                        r.deck_id == key && !r.snapshot.deleted && Some(&r.revision_id) != head
                    }),
            )
        };
        let mut reply = json!({"deckId":key, "heads":ids, "conflict":conflict});
        if matches!(op, "versionChanges" | "versionReview") {
            let selected = rows
                .find(|r| request["id"] == r.revision_id)
                .ok_or("Missing version")?;
            let d = &selected.snapshot;
            reply["id"] = json!(selected.revision_id);
            reply["changes"] = json!(changes(d, current));
            if op == "versionReview" {
                reply["time"] = json!(selected.created_at);
                reply["deck"] = json!({
                    "name":d.name, "deleted":d.deleted, "folder":d.folder,
                    "tags":d.tags, "notes":d.notes, "entries":d.entries, "games":d.matches.len()
                });
            }
            return Ok(reply.to_string());
        }

        let offset = usize::try_from(offset).map_err(|_| "Invalid version offset")?;
        if initial && offset != 0 {
            return Err("Invalid version offset".into());
        }
        let mut page = Vec::with_capacity(PAGE_SIZE);
        for r in rows.by_ref().skip(offset).take(PAGE_SIZE) {
            let d = &r.snapshot;
            let mut row = json!({
                "id":r.revision_id, "time":r.created_at,
                "main":d.count("MAIN"), "side":d.count("CONSIDERING")
            });
            if conflict {
                row["name"] = json!(d.name);
                row["deleted"] = json!(d.deleted);
            } else if initial && page.is_empty() {
                row["changes"] = json!(changes(d, current));
            }
            page.push(row);
        }
        if initial {
            reply["total"] = json!(page.len() + rows.count());
        } else if page.is_empty() {
            return Err("Invalid version offset".into());
        }
        reply["offset"] = json!(offset);
        reply["versions"] = Value::Array(page);
        Ok(reply.to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn read(h: &History, d: &Deck, op: &str, arg: &str, offset: i32) -> Value {
        let text = h.versions("deck", d, op, arg, offset).unwrap();
        serde_json::from_str(&text).unwrap()
    }

    #[test]
    fn versions_page_live_rows_and_defer_snapshot_and_comparisons() {
        let mut h = History::default();
        let mut d: Deck = serde_json::from_value(json!({
            "name":"Sample", "notes":"Only needed to confirm", "tags":["tag"], "folder":"Folder",
            "matches":[{"id":"g", "result":"DRAW", "notes":"Not displayed"}],
            "entries":[{"cardNumber":"MAIN", "quantity":1},
                {"cardNumber":"SIDE", "quantity":2, "section":"CONSIDERING","printingId":"alternate"}]
        })).unwrap();
        let empty = read(&h, &d, "versions", "deck", 0);
        assert_eq!(empty["total"], 0);
        assert_eq!(empty["versions"], json!([]));

        // 65 prior live versions, one hidden deletion and one current head.
        for i in 1..=67 {
            d.entries[0].quantity = i;
            d.deleted = i == 32;
            h.commit("deck", &d).unwrap();
            if i == 40 {
                h.commit("other", &d).unwrap();
            }
        }
        let first = read(&h, &d, "versions", "deck", 0);
        assert_eq!(first["total"], 65);
        assert_eq!(first["conflict"], false);
        let mut req = json!({"deckId":"deck", "heads":first["heads"]});
        let next = read(&h, &d, "versionPage", &req.to_string(), 32);
        let last = read(&h, &d, "versionPage", &req.to_string(), 64);
        let mut counts = Vec::new();
        for (offset, page, size) in [(0, &first, 32), (32, &next, 32), (64, &last, 1)] {
            assert_eq!(page["offset"], offset);
            let rows = page["versions"].as_array().unwrap();
            assert_eq!(rows.len(), size);
            for row in rows {
                assert_eq!(row.get("changes").is_some(), counts.is_empty());
                assert!(row.get("deck").is_none());
                assert_eq!(row["side"], 2);
                counts.push(row["main"].as_u64().unwrap());
            }
        }
        assert_eq!(
            counts,
            (1..=66).rev().filter(|&i| i != 32).collect::<Vec<_>>()
        );
        let recent = &h.revisions[h.revisions.len() - 2];
        assert_eq!(
            first["versions"][0]["changes"],
            json!(changes(&recent.snapshot, &d))
        );
        for invalid in [-1, 65] {
            assert!(
                h.versions("deck", &d, "versionPage", &req.to_string(), invalid)
                    .is_err()
            );
        }
        for hidden in [&first["heads"][0], &json!(h.revisions[31].revision_id)] {
            req["id"] = hidden.clone();
            assert!(
                h.versions("deck", &d, "versionReview", &req.to_string(), 0)
                    .is_err()
            );
        }
        req["id"] = last["versions"][0]["id"].clone();
        let arg = req.to_string();
        let selected = &h.revisions[0];
        let diff = read(&h, &d, "versionChanges", &arg, 0);
        assert_eq!(diff["changes"], json!(changes(&selected.snapshot, &d)));
        assert!(diff.get("deck").is_none());
        let review = read(&h, &d, "versionReview", &arg, 0);
        assert_eq!(review["changes"], diff["changes"]);
        assert_eq!(review["deck"]["games"], 1);
        assert!(review["deck"].get("matches").is_none());
        assert_eq!(review["deck"]["entries"], json!(selected.snapshot.entries));
        assert_eq!(review["deck"]["notes"], d.notes);

        req["deckId"] = json!("other");
        assert!(h.restore("deck", &req.to_string(), false).is_err());
        d.name = "Renamed".into();
        h.commit("deck", &d).unwrap();
        for op in ["versionPage", "versionChanges", "versionReview"] {
            assert_eq!(h.versions("deck", &d, op, &arg, 0).unwrap_err(), STALE);
            assert_eq!(h.versions("other", &d, op, &arg, 0).unwrap_err(), STALE);
        }
        assert_eq!(h.restore("deck", &arg, false).unwrap_err(), STALE);
    }

    #[test]
    fn versions_only_offer_heads_including_conflicting_deletion() {
        let mut h = History::default();
        let mut d = Deck {
            name: "Original".into(),
            ..Deck::default()
        };
        h.commit("deck", &d).unwrap();
        let mut other = h.clone();
        d.deleted = true;
        other.commit("deck", &d).unwrap();
        d.deleted = false;
        d.name = "Live".into();
        h.commit("deck", &d).unwrap();
        h.revisions.push(other.revisions.pop().unwrap());
        let first = read(&h, &d, "versions", "deck", 0);
        assert_eq!(first["conflict"], true);
        assert_eq!(first["total"], 2);
        for i in 0..2 {
            let row = &first["versions"][i];
            assert_eq!(row["id"], first["heads"][i]);
            assert_eq!(row["deleted"], i == 0);
            assert!(row.get("changes").is_none());
        }
        let mut req =
            json!({"deckId":"deck", "heads":first["heads"],"id":h.revisions[0].revision_id});
        assert!(
            h.versions("deck", &d, "versionChanges", &req.to_string(), 0)
                .is_err()
        );
        req["id"] = first["heads"][0].clone();
        let arg = req.to_string();
        let review = read(&h, &d, "versionReview", &arg, 0);
        assert_eq!(review["deck"]["deleted"], true);
        assert!(h.restore("deck", &arg, false).is_err());
        h.restore("deck", &arg, true).unwrap();
        assert!(h.live().is_empty());
        assert_eq!(h.restore("deck", &arg, true).unwrap_err(), STALE);
    }
}

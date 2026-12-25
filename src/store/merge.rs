use super::*;
#[path = "../revision_fingerprint.rs"]
mod revision_fingerprint;
use revision_fingerprint::fingerprint;

// At most 70 bytes per [position, SHA-256] pair, below the 24 MiB transport
// limit even if both libraries are disjoint. Larger plans use v1 replay.
const MAX_DIFFERENCES: usize = 300_000;

impl Store {
    /// Compare the actual journals every time. No peer cursor can outlive a
    /// restore, a failed batch, or a replacement with the same revision count.
    pub fn merge_diff(&self, request: &Value) -> Result<Value> {
        let hashes = request["hashes"].as_array().ok_or("Missing fingerprints")?;
        let mut missing = HashSet::new();
        for hash in hashes {
            let hash = hash.as_str().ok_or("Invalid fingerprint")?;
            if hash.len() != 43
                || !hash
                    .bytes()
                    .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
                || !missing.insert(hash)
            {
                return Err("Invalid or duplicate fingerprint".into());
            }
        }
        self.tx(|c| {
            let mut query = c
                .prepare_cached("select seq,data,shared from rev order by seq")
                .map_err(err)?;
            let mut rows = query.query([]).map_err(err)?;
            let mut freeze = vec![];
            let mut receive = vec![];
            while let Some(row) = rows.next().map_err(err)? {
                let seq: i64 = row.get(0).map_err(err)?;
                let data = row.get_ref(1).map_err(err)?.as_str().map_err(err)?;
                let hash = fingerprint(&mut serde_json::from_str(data).map_err(err)?);
                if missing.remove(hash.as_str()) {
                    // Like receive(), an exact echo from a private archive
                    // closes this autosave even when no rows need to move.
                    if !row.get::<_, bool>(2).map_err(err)? {
                        freeze.push(seq);
                    }
                } else {
                    receive.push((seq, hash));
                    if receive.len() > MAX_DIFFERENCES {
                        return Ok(json!({"fullReplay":true}));
                    }
                }
            }
            if receive.len() + missing.len() > MAX_DIFFERENCES {
                return Ok(json!({"fullReplay":true}));
            }
            let mut share = c
                .prepare_cached("update rev set shared=1 where seq=?")
                .map_err(err)?;
            for seq in freeze {
                share.execute([seq]).map_err(err)?;
            }
            // Journal order is topological on each device, even if unrelated
            // revisions were received in different orders.
            let send: Vec<_> = hashes
                .iter()
                .enumerate()
                .filter(|(_, hash)| missing.contains(hash.as_str().unwrap()))
                .collect();
            Ok(json!({"send":send,"receive":receive}))
        })
    }

    pub fn merge_rows(&self, request: &Value) -> Result<Value> {
        self.merge_page(request, 4 * 1024 * 1024)
    }

    fn merge_page(&self, request: &Value, budget: usize) -> Result<Value> {
        let wanted = request["rows"].as_array().ok_or("Missing revisions")?;
        if wanted.is_empty() || wanted.len() > 200 {
            return Err("Invalid page size".into());
        }
        self.tx(|c| {
            let mut query = c
                .prepare_cached("select data from rev where seq=?")
                .map_err(err)?;
            let mut share = c
                .prepare_cached("update rev set shared=1 where seq=? and shared=0")
                .map_err(err)?;
            let mut page = Vec::with_capacity(wanted.len());
            let mut bytes = 0;
            let mut last = 0;
            for item in wanted {
                let (seq, hash): (i64, &str) = Deserialize::deserialize(item).map_err(err)?;
                if seq <= last {
                    return Err("Invalid revision order".into());
                }
                let data: String = query.query_row([seq], |r| r.get(0)).map_err(err)?;
                if !page.is_empty() && bytes + data.len() > budget {
                    break;
                }
                if data.len() > 24 * 1024 * 1024 - 256 {
                    return Err("A revision exceeds the transfer limit.".into());
                }
                let mut revision = serde_json::from_str(&data).map_err(err)?;
                // An unseen private edit could still be amended between requests.
                if fingerprint(&mut revision) != hash {
                    return Err("Revision changed. Retry sync.".into());
                }
                share.execute([seq]).map_err(err)?;
                last = seq;
                bytes += data.len();
                page.push(revision);
            }
            Ok(Value::Object(
                [("revisions".into(), Value::Array(page))]
                    .into_iter()
                    .collect(),
            ))
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn database() -> Store {
        Store::open(&std::env::temp_dir().join(id()), &[], None).unwrap()
    }

    fn deck(name: &str) -> Deck {
        Deck {
            name: name.into(),
            ..Deck::default()
        }
    }

    fn diff(db: &Store, entries: &[Value]) -> Value {
        let hashes: Vec<_> = entries
            .iter()
            .cloned()
            .map(|mut v| fingerprint(&mut v))
            .collect();
        db.merge_diff(&json!({"hashes":hashes})).unwrap()
    }

    #[test]
    fn incremental_merge_noop_one_change_failed_retry_and_rollback() {
        let db = database();
        db.import(&[deck("Base")]).unwrap();
        let base = db.pull(0, 1).unwrap()["revisions"][0].clone();
        let generation = db.generation().unwrap();
        let empty = json!({"send":[],"receive":[]});
        assert_eq!(diff(&db, std::slice::from_ref(&base)), empty);
        assert_eq!(db.generation().unwrap(), generation);
        let mut edit = base.clone();
        edit["parents"] = json!([base["revisionId"]]);
        edit["revisionId"] = json!("phone-edit");
        edit["snapshot"]["name"] = json!("New");
        let phone = [base.clone(), edit.clone()];
        let plan = diff(&db, &phone);
        assert_eq!(plan["receive"], json!([]));
        assert_eq!(plan["send"], json!([[1, fingerprint(&mut edit)]]));
        let push = json!({"revisions":[edit]});
        assert_eq!(db.push(&push).unwrap()["received"], 1);
        // Simulate a lost acknowledgment. Replay is harmless and a new sync
        // sends no rows, even if the devices inserted other decks in between.
        assert_eq!(db.push(&push).unwrap()["alreadyKnown"], 1);
        assert_eq!(diff(&db, &phone), empty);
        let rolled_back = diff(&db, &[base]);
        assert_eq!(rolled_back["send"], json!([]));
        let page = db
            .merge_rows(&json!({"rows":rolled_back["receive"]}))
            .unwrap();
        assert_eq!(page, push);
        // Same length, different contents. Reusing an ID must still reach
        // receive() and fail, even if only a nested field changed.
        let mut replaced = phone;
        replaced[1]["snapshot"]["notes"] = json!("Other");
        let plan = diff(&db, &replaced);
        assert_eq!(plan["send"][0][0], 1);
        assert_eq!(plan["receive"].as_array().unwrap().len(), 1);
        assert_eq!(
            db.push(&json!({"revisions":[replaced[1]]})).unwrap_err(),
            "Conflicting revision ID"
        );
    }

    #[test]
    fn incremental_merge_shares_only_matching_or_delivered_rows() {
        let db = database();
        db.import(&[deck("A"), deck("B"), deck("C")]).unwrap();
        let journal = db.tx(|c| heads(c, None)).unwrap();
        let a = journal.iter().find(|r| r.snapshot.name == "A").unwrap();
        let plan = diff(&db, &[json!(a)]);
        let request = json!({"rows":plan["receive"]});
        let page = db.merge_page(&request, 1).unwrap();
        assert_eq!(page["revisions"].as_array().unwrap().len(), 1);
        assert_eq!(page["revisions"][0]["snapshot"]["name"], "B");
        // A was already known. B was read. Only C can still be amended.
        for row in db.library().unwrap().decks {
            let name = &row.deck.name;
            let next = db
                .save(&row, &deck(&format!("{name} edited")), false)
                .unwrap();
            let amended = next.decks.iter().any(|r| r.head == row.head);
            assert_eq!(amended, name == "C");
        }
        assert!(db.merge_rows(&request).is_err());
        let retry = diff(&db, &[json!(a), page["revisions"][0].clone()]);
        let revisions = db.merge_rows(&json!({"rows":retry["receive"]})).unwrap();
        assert_eq!(revisions["revisions"].as_array().unwrap().len(), 3);
        assert_eq!(revisions["revisions"][0]["snapshot"]["name"], "C edited");
    }
}

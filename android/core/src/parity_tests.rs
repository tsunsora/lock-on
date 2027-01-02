use super::*;
use serde_json::Value;

fn request(s: &mut Session, op: &str, arg: &str, n: i32) -> Value {
    let text = s
        .request(op, arg, n)
        .unwrap_or_else(|e| panic!("{op} failed: {e}"));
    serde_json::from_str(&text).unwrap()
}
fn start() -> Session {
    let mut s = Session::default();
    request(&mut s, "init", catalog::SAMPLE, 0);
    s
}
#[test]
fn pilot_lookup_does_not_replace_the_catalog_query_or_deck() {
    let mut s = start();
    request(&mut s, "step", "SMP-004", 1);
    s.query = "Prototype".into();
    let before = json!(s.library);
    let pilots = request(&mut s, "matchingPilots", "Captain Mira Sol", 0);
    assert_eq!(pilots["pilots"][0]["id"], "SMP-005");
    assert_eq!(
        request(&mut s, "matchingPilots", "Absent pilot", 0)["pilots"],
        json!([])
    );
    assert_eq!(s.query, "Prototype");
    assert_eq!(before, json!(s.library));
}

#[test]
fn unknown_and_explicit_turn_order_survive_reload_and_sync() {
    let mut s = start();
    for order in [None, Some(true), Some(false), None] {
        let game = json!({"result":"WIN","wentFirst":order});
        request(&mut s, "match", &game.to_string(), 0);
    }
    let mut other = start();
    merge(&mut other, &state(&mut s));
    for session in [restart(&mut s), other] {
        let orders: Vec<_> = session.library[0]
            .1
            .matches
            .iter()
            .map(|g| g.went_first)
            .collect();
        assert_eq!(orders, [None, Some(true), Some(false), None]);
    }
}

#[test]
fn only_unpublished_taps_are_grouped() {
    let mut s = start();
    request(&mut s, "step", "SMP-001", 1);
    request(&mut s, "step", "SMP-001", 1);
    assert_eq!(s.history.revisions.len(), 1);
    let shared = state(&mut s);
    request(&mut s, "step", "SMP-001", 1);
    assert_eq!(s.history.revisions.len(), 2);
    assert_eq!(json!(s.history.revisions[0]), shared["revisions"][0]);
    request(&mut s, "keepVersion", "", 0);
    request(&mut s, "step", "SMP-001", 1);
    assert_eq!(s.history.revisions.len(), 3);
    s = restart(&mut s);
    request(&mut s, "step", "SMP-001", -1);
    assert_eq!(s.history.revisions.len(), 4);
    let info = request(&mut s, "library", "", 0);
    assert!(
        info["rows"][0]["cards"]
            .as_str()
            .unwrap()
            .contains("Lancer Frame")
    );
    assert_eq!(info["rows"][0]["legal"], false);
    assert_eq!(info["rows"][0]["games"], 0);
}
fn restart(s: &mut Session) -> Session {
    let data = s.take_batch(0).unwrap();
    let mut fresh = start();
    request(
        &mut fresh,
        "loadJournal",
        std::str::from_utf8(&data[4..]).unwrap(),
        s.active as i32,
    );
    fresh
}
fn state(s: &mut Session) -> Value {
    request(s, "syncState", "", 0)
}
fn merge(s: &mut Session, v: &Value) {
    request(s, "merge", &v.to_string(), 0);
}
#[test]
fn profile_upgrade_and_undo_survive_restart() {
    let mut s = start();
    let device = state(&mut s)["deviceId"].clone();
    s = restart(&mut s);
    assert_eq!(state(&mut s)["deviceId"], device);
    assert!(state(&mut s)["decks"].as_array().unwrap().is_empty());
    let b = include_str!("../../../fixtures/kotlin-backup.json");
    request(&mut s, "load", b, 1);
    assert_eq!(s.active, 1);
    let expected = json!(s.library);
    request(&mut s, "deleteDeck", "", 0);
    s = restart(&mut s);
    assert_eq!(s.library.len(), 1);
    request(&mut s, "undoDelete", "", 0);
    assert_eq!(json!(s.library), expected);
    assert_eq!(s.active, 1);
    request(&mut s, "duplicate", "New copy", 0);
    assert_eq!(s.library.len(), 3);
    assert_eq!(s.library[2].1.entries, s.library[1].1.entries);
    assert_ne!(s.library[2].0, s.library[1].0);
}
#[test]
fn metadata_folders_and_versions() {
    let mut s = start();
    request(&mut s, "new", "Old", 0);
    request(
        &mut s,
        "metadata",
        r#"{"name":"New","tags":["blue","red"],"notes":"a\nb","folder":"Testing"}"#,
        0,
    );
    request(
        &mut s,
        "folder",
        r#"{"old":"Testing","name":"Favorites"}"#,
        0,
    );
    request(&mut s, "folder", r#"{"name":"Empty"}"#, 0);
    request(&mut s, "cover", "SMP-001", 0);
    s = restart(&mut s);
    assert_eq!(s.library[0].1.cover_card.as_deref(), Some("SMP-001"));
    assert_eq!(s.library[0].1.folder.as_deref(), Some("Favorites"));
    assert_eq!(state(&mut s)["keptFolders"], json!(["Empty", "Favorites"]));
    request(&mut s, "match", r#"{"result":"DRAW","opponent":"Blue"}"#, 0);
    request(&mut s, "step", "SMP-001", 1);
    let deck_id = s.library[0].0.clone();
    let v = request(&mut s, "versions", &deck_id, 0);
    assert_eq!(v["deckId"], deck_id);
    assert!(s.open_quantity_edit.is_none());
    let original = v["versions"].as_array().unwrap().last().unwrap();
    let arg = json!({"deckId":deck_id,"id":original["id"],"heads":v["heads"]}).to_string();
    let diff = request(&mut s, "versionChanges", &arg, 0);
    let review = request(&mut s, "versionReview", &arg, 0);
    assert_eq!(review["changes"], diff["changes"]);
    assert_eq!(review["deck"]["name"], "Old");
    assert_eq!(review["id"], original["id"]);
    assert_eq!(review["heads"], v["heads"]);
    request(&mut s, "restoreVersion", &arg, 0);
    let restored = &s.library[0].1;
    assert!(restored.entries.is_empty());
    assert_eq!(restored.name, "New");
    assert_eq!(restored.notes, "a\nb");
    assert_eq!(restored.tags, ["blue", "red"]);
    assert_eq!(restored.folder.as_deref(), Some("Favorites"));
    assert_eq!(restored.matches[0].opponent, "Blue");
    assert_eq!(restored.cover_card.as_deref(), Some("SMP-001"));
    assert!(s.request("restoreVersion", &arg, 0).is_err());
}
#[test]
fn card_actions_keep_variants_and_limits() {
    let mut s = start();
    let cat = s.catalog.as_mut().unwrap();
    let i = cat.card_index("SMP-001").unwrap();
    cat.cards[i]
        .variants
        .push(("SMP-001-ALT".into(), "asset".into()));
    request(&mut s, "side", "SMP-001", 1);
    request(
        &mut s,
        "printing",
        r#"{"id":"SMP-001","printing":"SMP-001-ALT"}"#,
        1,
    );
    let hit = request(&mut s, "search", "SMP-001", 1);
    assert_eq!(hit["cards"][0]["side"], 1);
    assert_eq!(hit["cards"][0]["art"], "asset");
    request(&mut s, "move", "SMP-001", -1);
    assert_eq!(
        s.library[0].1.entries[0].printing_id.as_deref(),
        Some("SMP-001-ALT")
    );
    for _ in 0..3 {
        request(&mut s, "step", "SMP-001", 1);
    }
    request(&mut s, "side", "SMP-001", 1);
    assert!(s.request("move", "SMP-001", -1).is_err());
    assert_eq!(s.library[0].1.count("MAIN"), 4);
    assert_eq!(s.library[0].1.count("CONSIDERING"), 1);
    request(&mut s, "move", "SMP-001", 1);
    let info = request(&mut s, "analysis", "", 0);
    assert_eq!(info["side"], 2);
    assert!(info["lines"].as_array().unwrap().len() > 1);
}
#[test]
fn grouped_heads_keep_deleted_branches_conflicts_and_order() {
    let mut source = start();
    request(&mut source, "new", "One", 0);
    request(&mut source, "new", "Two", 0);
    let mut fork = restart(&mut source);
    request(&mut fork, "deleteDeck", "", 0);
    request(&mut source, "step", "SMP-001", 1);
    merge(&mut source, &state(&mut fork));
    let info = source.library_info();
    let sync = source.history.state(&source.library);
    let groups = source.history.heads_by_deck();
    assert_eq!(groups.len(), 2);
    for (i, (key, _)) in source.library.iter().enumerate() {
        let expected = source.history.heads(key);
        assert_eq!(json!(groups[key.as_str()]), json!(expected));
        let ids = expected.iter().map(|r| &r.revision_id).collect::<Vec<_>>();
        assert_eq!(sync["decks"][i]["heads"], json!(ids));
        assert_eq!(info["rows"][i]["conflict"], i == 1);
        assert_eq!(
            info["rows"][i]["updated"],
            expected.iter().map(|r| r.created_at).max().unwrap()
        );
    }
    assert!(groups[source.library[1].0.as_str()][0].snapshot.deleted);
    assert!(source.request("export", "", 0).is_err());
}

#[test]
fn merge_is_idempotent_and_conflicting_games_are_combined() {
    let mut a = start();
    let mut b = start();
    request(&mut a, "new", "Team", 0);
    merge(&mut b, &state(&mut a));
    request(
        &mut a,
        "match",
        r#"{"result":"WIN","opponent":"A","wentFirst":true}"#,
        0,
    );
    request(&mut b, "match", r#"{"result":"DRAW","opponent":"B"}"#, 0);
    let other = state(&mut b);
    merge(&mut a, &other);
    merge(&mut a, &other);
    assert_eq!(a.history.revisions.len(), 3);
    assert!(a.request("step", "SMP-001", 1).is_err());
    let conflict = request(&mut a, "versions", "", 0);
    let choice = json!({"id":conflict["heads"][0],"heads":conflict["heads"]});
    request(&mut a, "resolve", &choice.to_string(), 0);
    assert_eq!(a.library[0].1.matches.len(), 2);
    merge(&mut b, &state(&mut a));
    assert_eq!(json!(a.library), json!(b.library));
    assert_eq!(request(&mut b, "versions", "", 0)["conflict"], false);
    let before = state(&mut b);
    let mut broken = before.clone();
    broken["revisions"][1]["snapshot"]["name"] = json!("collision");
    assert!(b.request("merge", &broken.to_string(), 0).is_err());
    assert_eq!(state(&mut b), before);
}
#[test]
fn mirror_preserves_prior_history_and_rejects_stale_request() {
    let mut a = start();
    let mut b = start();
    request(&mut a, "new", "Target", 0);
    request(&mut b, "new", "Previous", 0);
    let from = state(&mut a);
    let mut payload = json!({"revisions":from["revisions"],"state":from,"expectedRevisions":1});
    let before = state(&mut b);
    payload["state"]["decks"][0]["heads"] = json!(["nonexistent"]);
    assert!(b.request("mirror", &payload.to_string(), 0).is_err());
    assert_eq!(state(&mut b), before);
    payload["state"] = from;
    request(&mut b, "mirror", &payload.to_string(), 0);
    assert_eq!(json!(a.library), json!(b.library));
    assert_eq!(b.history.revisions.len(), 3);
    assert!(b.request("mirror", &payload.to_string(), 0).is_err());
    assert_eq!(b.history.revisions[0].snapshot.name, "Previous");
}
#[test]
fn private_archive_keeps_numeric_extensions_and_freezes_exported_edits() {
    let mut s = start();
    let settings = r#"{"settings.start":"DECKS"}"#;
    let empty = s.private_archive(catalog::SAMPLE, settings).unwrap();
    let read = |data: &[u8]| transfer::archive(std::str::from_utf8(data).unwrap()).unwrap();
    assert!(read(&empty).revisions.is_empty());

    let mut backup: Value =
        serde_json::from_str(include_str!("../../../fixtures/kotlin-backup.json")).unwrap();
    backup["decks"][0]["snapshot"]["ext"] = json!({"number":1.0, "id":u64::MAX});
    request(&mut s, "load", &backup.to_string(), 0);
    request(&mut s, "new", "雪", 0);
    request(&mut s, "step", "SMP-001", 1);
    assert!(s.open_quantity_edit.is_some());
    let data = s.private_archive(catalog::SAMPLE, settings).unwrap();
    let archive = read(&data);
    assert!(s.open_quantity_edit.is_none());
    assert_eq!(archive.settings["settings.start"], "DECKS");
    assert_eq!(json!(archive.kept_folders), json!(s.history.kept_folders));
    assert_eq!(json!(archive.revisions), json!(s.history.revisions));
    assert!(archive.revisions[0]["snapshot"]["ext"]["number"].is_f64());
    assert_eq!(archive.revisions[0]["snapshot"]["ext"]["id"], u64::MAX);
    let mut imported = start();
    request(
        &mut imported,
        "archive",
        std::str::from_utf8(&data).unwrap(),
        0,
    );
    assert_eq!(json!(imported.library), json!(s.library));
    request(&mut s, "step", "SMP-001", 1);
    assert_eq!(s.history.revisions.len(), archive.revisions.len() + 1);
}

#[test]
fn archive_reimport_isolated_and_all_history_roundtrips() {
    let mut a = start();
    let data = include_str!("../../../fixtures/kotlin-archive.json");
    let original: Value = serde_json::from_str(data).unwrap();
    request(&mut a, "archive", data, 0);
    assert_eq!(state(&mut a)["revisions"], original["revisions"]);
    request(&mut a, "archive", data, 0);
    a = restart(&mut a);
    assert_eq!(a.library.len(), 4);
    assert_eq!(
        a.history.revisions.len(),
        original["revisions"].as_array().unwrap().len() * 2
    );
    let mut archive = original;
    archive["revisions"] = state(&mut a)["revisions"].clone();
    assert_eq!(
        transfer::active_from_archive(&archive.to_string())
            .unwrap()
            .len(),
        4
    );
}

#[test]
fn prepare_skips_tiles_until_profile_loaded_and_details_are_lazy() {
    let mut s = Session::default();
    assert_eq!(request(&mut s, "prepare", catalog::SAMPLE, 0), json!({}));
    let page = request(&mut s, "restore", r#"{"name":"Saved"}"#, 0);
    assert_eq!(page["deck"]["name"], "Saved");
    let tile = &page["cards"][0];
    assert!(tile.get("text").is_none());
    assert!(tile.get("abilities").is_none());
    let id = tile["id"].as_str().unwrap();
    let detail = request(&mut s, "cardInfo", id, 0);
    assert_eq!(
        detail["text"],
        s.catalog.as_ref().unwrap().card(id).unwrap().display()
    );
}

#[test]
fn card_info_groups_corrected_abilities_and_keeps_printed_text() {
    let mut s = start();
    let card = &mut s.catalog.as_mut().unwrap().cards[0];
    let id = card.card_number.clone();
    card.text = "【Deploy】Draw 1 card.".into();
    let corrected = "【Activate･Action】【Once per Turn】①, rest this Unit：Draw 1 card.";
    card.corrected_text = Some(corrected.into());
    card.zones = vec!["Space".into(), "Earth".into()];
    let info = request(&mut s, "cardInfo", &id, 0);
    assert_eq!(info["text"], corrected);
    assert_eq!(
        info["abilities"],
        json!([{"title":"Activate · Action","limit":"Once per Turn","cost":"1","payment":"Rest this Unit","body":"Draw 1 card."}])
    );
    assert_eq!(
        info["errata"],
        "Shows corrected text. Printed: 【Deploy】 Draw 1 card."
    );
    assert_eq!(info["zones"], json!(["Space", "Earth"]));
}

#[test]
fn card_details_distinguish_required_costs_from_optional_payments_and_choices() {
    let rows = abilities::parse(
        "【Activate･Main】Rest this Base：Draw 1.\n\
         【Activate･Action】【Once per Turn】②, return this Unit to the deck: Draw 2.\n\
         【Attack】You may pay ①. If you do, draw 1.\n\
         【Main】/【Action】Choose one of the following effects：\n\
         ■Choose 1 Unit with<Blocker>.",
    );
    assert_eq!(rows[0].payment, "Rest this Base");
    assert!(rows[0].cost.is_empty());
    assert_eq!(rows[0].body, "Draw 1.");
    assert_eq!(rows[1].cost, "2");
    assert_eq!(rows[1].payment, "Return this Unit to the deck");
    assert_eq!(rows[1].body, "Draw 2.");
    assert!(
        rows[2..]
            .iter()
            .all(|row| row.cost.is_empty() && row.payment.is_empty())
    );
    assert_eq!(rows[2].body, "You may pay 1. If you do, draw 1.");
    assert_eq!(rows[3].title, "Main / Action");
    assert_eq!(rows[4].body, "• Choose 1 Unit with <Blocker>.");
}

#[test]
#[ignore = "requires the 1,300-card release catalog in local/catalog.json"]
fn all_card_details_preserve_rules_and_separate_activation_costs() {
    // Check the public cardInfo payload against the catalog independently of
    // the parser. Ignore layout punctuation, but preserve text and number order.
    fn content(text: &str) -> String {
        text.chars()
            .filter(|c| c.is_alphanumeric())
            .map(|c| match c {
                '①' => '1',
                '②' => '2',
                '③' => '3',
                '④' => '4',
                _ => c.to_ascii_lowercase(),
            })
            .collect()
    }
    let data = std::fs::read_to_string("../../local/catalog.json").unwrap();
    let mut s = Session::default();
    let catalog = request(&mut s, "init", &data, 0);
    let cards = catalog["cards"].as_array().unwrap();
    assert_eq!(cards.len(), 1300);
    let mut counts = [0; 4];
    for card in cards {
        let id = card["id"].as_str().unwrap();
        let info = request(&mut s, "cardInfo", id, 0);
        let rows = info["abilities"].as_array().unwrap();
        let lines: Vec<_> = info["text"]
            .as_str()
            .unwrap()
            .lines()
            .map(str::trim)
            .filter(|line| !line.is_empty() && *line != "-")
            .collect();
        assert_eq!(lines.len(), rows.len(), "{id}");
        for (line, row) in lines.into_iter().zip(rows) {
            let field = |name: &str| row[name].as_str().unwrap();
            let shown = ["title", "limit", "cost", "payment", "body"]
                .map(field)
                .concat();
            assert_eq!(content(line), content(&shown), "{id}");
            let cost = !field("cost").is_empty();
            let action = !field("payment").is_empty();
            let split = line
                .split_once(['：', ':'])
                .filter(|(_, effect)| !effect.trim().is_empty());
            assert_eq!(split.is_some(), cost || action, "{id}: {line}");
            if let Some((prefix, effect)) = split {
                assert_eq!(content(field("body")), content(effect), "{id}");
                assert_eq!(cost, prefix.contains(['①', '②', '③', '④']), "{id}");
            }
            counts[usize::from(cost) + 2 * usize::from(action)] += 1;
        }
    }
    // No activation cost, resource only, action only, both.
    assert_eq!(counts, [1786, 17, 31, 5]);
}

#[test]
fn grouped_edits_share_only_unchanged_revisions() {
    let mut s = start();
    request(&mut s, "new", "Some deck", 0);
    request(&mut s, "step", "SMP-001", 1);
    let prior = s.history.clone();
    request(&mut s, "step", "SMP-001", 1);
    assert!(std::sync::Arc::ptr_eq(
        &prior.revisions[0],
        &s.history.revisions[0]
    ));
    assert_eq!(prior.revisions[1].snapshot.count("MAIN"), 1);
    assert_eq!(s.history.revisions[1].snapshot.count("MAIN"), 2);
}

#[test]
fn resolving_excessive_conflicts_cannot_save_unreadable_history() {
    let mut s = start();
    request(&mut s, "new", "Original", 0);
    let first = &s.history.revisions[0];
    let mut branches = vec![];
    for i in 0..512 {
        let mut branch = json!(first);
        branch["revisionId"] = json!(format!("branch-{i}"));
        branches.push(branch);
    }
    merge(&mut s, &json!({"revisions": branches}));
    let versions = request(&mut s, "versions", "", 0);
    let choice = json!({"id":versions["heads"][0],"heads":versions["heads"]});
    assert!(s.request("resolve", &choice.to_string(), 0).is_err());
    assert_eq!(restart(&mut s).history.revisions.len(), 513);
}

#[test]
fn copied_decks_keep_cards_and_notes_without_sharing_match_history() {
    let mut s = start();
    assert!(s.request("shareCopy", "", 0).is_err());
    request(
        &mut s,
        "metadata",
        r#"{"name":"Team","folder":"Private","notes":"Playbook","tags":[]}"#,
        0,
    );
    request(
        &mut s,
        "match",
        r#"{"result":"WIN","opponent":"Opponent"}"#,
        0,
    );
    request(&mut s, "step", "SMP-001", 1);
    let source = json!(s.library[0].1);
    let copy = request(&mut s, "shareCopy", "", 0);
    assert!(copy["folder"].is_null());
    assert_eq!(copy["matches"], json!([]));
    assert_eq!(copy["notes"], "Playbook");
    assert_eq!(copy["entries"], source["entries"]);
    assert_eq!(source, json!(s.library[0].1));
    let archive = request(&mut s, "export", "", 0)["backup"]
        .as_str()
        .unwrap()
        .to_owned();
    let mut other = start();
    request(&mut other, "receiveCopies", &archive, 0);
    assert_eq!(json!(other.library[0].1), copy);
    request(&mut s, "duplicate", "Team (copy)", 0);
    assert!(s.library[1].1.matches.is_empty());
    assert_eq!(s.library[1].1.folder.as_deref(), Some("Private"));
    assert_eq!(json!(s.library[0].1), source);
}

#[test]
fn save_reuses_the_validated_journal_and_preserves_the_selected_deck() {
    let mut s = start();
    request(&mut s, "new", "One", 0);
    request(&mut s, "new", "Two", 0);
    let reply = request(&mut s, "step", "SMP-001", 1);
    assert_eq!(reply["active"], 1);
    assert!(s.pending_history.is_some());
    assert!(s.request("step", "SMP-002", -1).is_err());
    let bytes = s.take_batch(0).unwrap();
    assert!(s.pending_history.is_none());
    assert_eq!(s.take_batch(0).unwrap(), bytes);
    let mut fresh = start();
    request(
        &mut fresh,
        "loadJournal",
        std::str::from_utf8(&bytes[4..]).unwrap(),
        1,
    );
    let page = request(&mut fresh, "search", "", 1);
    assert!(fresh.pending_history.is_none());
    assert_eq!(page["deck"]["name"], "Two");
    assert_eq!(page["total"], 1);
}

#[test]
fn switch_builds_only_the_destination_view_without_mutating_history() {
    let mut s = start();
    request(&mut s, "new", "First", 0);
    request(&mut s, "step", "SMP-001", 1);
    request(&mut s, "side", "SMP-001", 1);
    request(&mut s, "side", "SMP-002", 1);
    request(&mut s, "step", "SMP-008", 1);
    request(&mut s, "new", "Next", 0);
    request(&mut s, "search", "Crimson", 0);
    let previous = s.take_batch(0).unwrap();
    let view =
        json!({"id":s.library[0].0,"query":"Orbital","filters":{"colors":["BLUE"],"sort":3}});
    assert!(s.request("switch", &view.to_string(), 1).is_err());
    assert_eq!(s.active, 1);
    assert_eq!(s.query, "Crimson");
    let page = request(&mut s, "switch", &view.to_string(), 0);
    assert_eq!(page["deckId"], view["id"]);
    assert!(page.get("ids").is_none());
    assert_eq!(page["deck"]["name"], "First");
    assert_eq!(page["cards"].as_array().unwrap().len(), 2);
    assert_eq!(page["cards"][0]["id"], "SMP-001");
    assert_eq!(page["cards"][0]["qty"], 1);
    assert_eq!(page["cards"][0]["side"], 1);
    assert_eq!(page["cards"][1]["id"], "SMP-002");
    assert_eq!(page["sideOrder"], json!([0, 1]));
    assert!(s.deck_only && s.pending_history.is_none());
    assert_eq!(s.take_batch(0).unwrap(), previous);
}

#[test]
fn startup_resolves_saved_id_with_fallback_to_the_atomic_profile() {
    let mut source = start();
    request(&mut source, "new", "First", 0);
    request(&mut source, "new", "Second", 0);
    let first = source.library[0].0.clone();
    let saved = serde_json::to_string(&source.history).unwrap();
    for (id, name) in [
        (first.as_str(), "First"),
        ("missing", "Second"),
        ("", "Second"),
    ] {
        let mut s = Session::default();
        request(&mut s, "prepare", catalog::SAMPLE, 0);
        assert_eq!(request(&mut s, "loadProfile", &saved, 1), json!({}));
        let page = request(
            &mut s,
            "startView",
            &json!({"id":id,"filters":{}}).to_string(),
            1,
        );
        assert_eq!(page["deck"]["name"], name);
        assert_eq!(page["cards"], json!([]));
        assert!(s.pending_history.is_none());
    }
    let mut legacy = Session::default();
    request(&mut legacy, "prepare", catalog::SAMPLE, 0);
    assert_eq!(
        request(&mut legacy, "restoreProfile", r#"{"name":"Legacy"}"#, 0),
        json!({})
    );
    let page = request(
        &mut legacy,
        "startView",
        r#"{"filters":{"types":["RESOURCE"]}}"#,
        0,
    );
    assert_eq!(page["deck"]["name"], "Legacy");
    assert_eq!(page["cards"].as_array().unwrap().len(), 2);
}

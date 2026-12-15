use crate::{
    catalog,
    store::{Result, Store, err},
    transfer,
};
use serde_json::json;
use std::{fs, io::Read, path::Path};

// Only publish a runnable copy after the entire imported history has been read back.
// A failed attempt leaves an isolated staging directory for diagnosis.
pub fn migrate(_: &Path, args: &[String]) -> Result<()> {
    let [input, destination] = args else {
        return Err("Usage: --migrate ARCHIVE NEW_FOLDER".into());
    };
    let dest = Path::new(destination);
    let mut text = String::new();
    fs::File::open(input)
        .map_err(err)?
        .take(transfer::MAX_BYTES as u64 + 1)
        .read_to_string(&mut text)
        .map_err(err)?;
    let archive = transfer::archive(&text)?;
    let catalog = catalog::check(&archive.catalog)?;
    let prefs = catalog::settings(&json!(archive.settings))?;
    let folders = serde_json::to_string(&archive.kept_folders).map_err(err)?;
    if dest.exists() {
        return Err("Choose a new folder for migration".into());
    }
    let staging = dest.with_file_name(format!(".lock-on-{}", crate::store::id()));
    fs::create_dir(&staging).map_err(err)?;
    let profile = staging.join("data/native-profile");
    {
        let db = Store::open(&profile, &[], None)?;
        for batch in archive.revisions.chunks(250) {
            let result = db.push(&json!({"revisions":batch}))?;
            if result["received"] != batch.len() {
                return Err("Revision count mismatch".into());
            }
        }
        db.set("folders", &folders)?;
        db.set("settings", &prefs.to_string())?;
        db.set("catalog", &catalog)?;
    }
    {
        let db = Store::open(&profile, &[], None)?;
        let mut cursor = 0;
        for batch in archive.revisions.chunks(250) {
            let page = db.pull(cursor, 250)?;
            if page["revisions"] != json!(batch) {
                return Err("Stored history differs from archive".into());
            }
            cursor = page["nextCursor"].as_i64().ok_or("No cursor")?;
        }
        if catalog::raw(&db)? != archive.catalog
            || catalog::prefs(&db)? != prefs
            || db.get("folders", "")? != folders
        {
            return Err("Profile verification failed".into());
        }
        catalog::load(&db)?;
        db.library()?;
    }
    fs::copy(
        std::env::current_exe().map_err(err)?,
        staging.join("Lock On.exe"),
    )
    .map_err(err)?;
    fs::rename(staging, dest).map_err(err)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn isolated_kotlin_migration() {
        let dir = std::env::temp_dir().join(crate::store::id());
        let args = [
            concat!(env!("CARGO_MANIFEST_DIR"), "/fixtures/kotlin-archive.json").into(),
            dir.to_string_lossy().into_owned(),
        ];
        migrate(&dir, &args).unwrap();
        assert!(dir.join("Lock On.exe").is_file());
        assert!(migrate(&dir, &args).is_err());
        let db = Store::open(&dir.join("data/native-profile"), &[], None).unwrap();
        let lib = db.library().unwrap();
        assert_eq!(lib.decks.len(), 2);
        assert!(lib.folders.contains(&"Empty".to_string()));
        let expected = transfer::decode(include_str!("../fixtures/kotlin-backup.json")).unwrap();
        for (id, deck) in expected {
            assert_eq!(
                json!(deck),
                json!(lib.decks.iter().find(|r| r.id == id).unwrap().deck)
            );
        }
    }
}

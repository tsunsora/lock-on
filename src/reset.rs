//! Reset the current installation only. Never recursively remove the data
//! directory: it also holds the offline card set and may contain user exports.
use crate::store::{Result, Store, err};
use sha2::{Digest, Sha256};
use std::{collections::HashSet, fs, path::Path};

fn exists(path: &Path, directory: bool) -> Result<bool> {
    let meta = match path.symlink_metadata() {
        Ok(meta) => meta,
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(false),
        Err(e) => return Err(err(e)),
    };
    #[cfg(windows)]
    let linked = std::os::windows::fs::MetadataExt::file_attributes(&meta) & 0x400 != 0;
    #[cfg(not(windows))]
    let linked = meta.is_symlink();
    if linked || (directory && !meta.is_dir()) || (!directory && !meta.is_file()) {
        return Err(format!("Unexpected file or link at {}", path.display()));
    }
    Ok(true)
}

fn clear_cache(dir: &Path, owned: impl Fn(&str) -> bool) -> Result<()> {
    if exists(dir, true)? {
        for entry in fs::read_dir(dir).map_err(err)? {
            let entry = entry.map_err(err)?;
            if entry.file_name().to_str().is_some_and(&owned) && exists(&entry.path(), false)? {
                fs::remove_file(entry.path()).map_err(err)?;
            }
        }
    }
    Ok(())
}

fn clear_downloads(base: &Path) -> Result<()> {
    // Downloaded artwork shares its cache with the files shipped in the MSI/ZIP.
    let catalog = base.join("catalog.json");
    if exists(&catalog, false)? {
        let data: serde_json::Value =
            serde_json::from_slice(&fs::read(catalog).map_err(err)?).map_err(err)?;
        if let Some(printings) = data["printings"].as_array() {
            let included: HashSet<_> = printings
                .iter()
                .filter_map(|p| p["artworkUrl"].as_str())
                .map(|url| format!("{:x}", Sha256::digest(url.as_bytes())))
                .collect();
            clear_cache(&base.join("artwork"), |name| {
                let name = name.strip_suffix(".tmp").unwrap_or(name);
                name.len() == 64
                    && name
                        .bytes()
                        .all(|c| c.is_ascii_hexdigit() && !c.is_ascii_uppercase())
                    && !included.contains(name)
            })?;
        }
    }
    let package = regex::Regex::new(
        r"^LockOn-[0-9]+\.[0-9]+\.[0-9]+-(windows\.(msi|zip|part)|setup\.(exe|part))$",
    )
    .unwrap();
    clear_cache(&base.join("app-updates"), |name| {
        name == "install-failed.txt" || package.is_match(name)
    })
}

pub(super) fn clear(db: &Store, profile: &Path) -> Result<()> {
    let base = profile.parent().ok_or("Missing data directory.")?;
    if !profile.ends_with("native-profile")
        || !exists(base, true)?
        || !exists(profile, true)?
        || !exists(&profile.join("native.sqlite"), false)?
    {
        return Err("Could not verify this profile.".into());
    }
    let files = [
        base.join("error.log"),
        profile.join("sync-error.log"),
        profile.join("tabs.json"),
    ];
    clear_downloads(base)?;
    db.reset(|| {
        for file in files {
            if exists(&file, false)? {
                fs::remove_file(file).map_err(err)?;
            }
        }
        Ok(())
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{model::Deck, store::id};
    use serde_json::json;

    #[test]
    fn reset_keeps_installed_cards_and_exports_without_reimporting_history() {
        let base = std::env::temp_dir().join(id());
        let profile = base.join("native-profile");
        let seed = [Deck {
            name: "First".into(),
            ..Default::default()
        }];
        let db = Store::open(&profile, &seed, None).unwrap();
        let old_id = db.get("id", "").unwrap();
        let mut edited = seed[0].clone();
        edited.name = "Edited".into();
        db.save(&db.library().unwrap().decks[0], &edited, true)
            .unwrap();
        db.pair("phone", "My phone", "secret").unwrap();
        for key in [
            "key",
            "cert",
            "appWindow",
            "settings",
            "welcomed",
            "catalog",
            "device",
        ] {
            db.set(key, "private").unwrap();
        }
        db.set("folders", r#"["Saved"]"#).unwrap();
        let legacy = base.join("rust-profile/lock-on.db");
        let art = base.join("artwork");
        let updates = base.join("app-updates");
        for dir in [&art, &updates, &base.join("rust-profile")] {
            fs::create_dir(dir).unwrap();
        }
        let bundled = art.join(format!("{:x}", Sha256::digest(b"bundled")));
        let keep = [
            legacy.clone(),
            profile.join("app.lock"),
            profile.join("backup.json"),
            base.join("export.png"),
            bundled,
            updates.join("notes.txt"),
            updates.join("another-setup.exe"),
            updates.join("LockOn-1.2.3-windows.exe"),
            art.join("other"),
        ];
        let remove = [
            profile.join("tabs.json"),
            profile.join("sync-error.log"),
            base.join("error.log"),
            art.join("a".repeat(64)),
            updates.join("LockOn-1.2.3-windows.part"),
            updates.join("LockOn-1.2.3-windows.msi"),
            updates.join("LockOn-1.2.3-setup.part"),
            updates.join("LockOn-1.2.3-setup.exe"),
        ];
        for file in keep.iter().chain(&remove) {
            fs::write(file, b"fixture").unwrap();
        }
        let catalog = json!({"printings":[{"artworkUrl":"bundled"}]}).to_string();
        fs::write(base.join("catalog.json"), &catalog).unwrap();
        clear(&db, &profile).unwrap();
        let fresh_id = db.get("id", "").unwrap();
        assert!(!fresh_id.is_empty() && old_id != fresh_id);
        assert!(db.authenticate("secret").unwrap().is_none());
        assert!(!db.changed(0).unwrap());
        assert!(db.versions("prototype-0", false).unwrap().is_empty());
        assert!(!db.has_catalog().unwrap());
        assert_eq!(db.get("welcomed", "false").unwrap(), "false");
        assert_eq!(db.get("appWindow", "").unwrap(), "");
        assert!(keep.iter().all(|p| fs::read(p).unwrap() == b"fixture"));
        assert!(remove.iter().all(|p| !p.exists()));
        assert_eq!(
            fs::read_to_string(base.join("catalog.json")).unwrap(),
            catalog
        );
        drop(db);
        // The old file isn't even a database. Opening it or seeding would fail this check.
        let reopened = Store::open(&profile, &seed, Some(&legacy)).unwrap();
        assert_eq!(reopened.get("id", "").unwrap(), fresh_id);
        let lib = reopened.library().unwrap();
        assert!(lib.decks.is_empty() && lib.folders.is_empty());
        assert!(reopened.peers().unwrap().is_empty());
        reopened.import(&seed).unwrap();
        assert_eq!(reopened.library().unwrap().decks.len(), 1);
    }

    #[test]
    fn sidecar_failure_rolls_back_the_library_and_pairings() {
        let profile = std::env::temp_dir().join(id()).join("native-profile");
        let deck = Deck {
            name: "Keep this deck".into(),
            ..Default::default()
        };
        let db = Store::open(&profile, &[deck], None).unwrap();
        let before = db.get("id", "").unwrap();
        db.pair("phone", "Example", "token").unwrap();
        fs::create_dir(profile.join("tabs.json")).unwrap();
        assert!(clear(&db, &profile).is_err());
        assert_eq!(db.get("id", "").unwrap(), before);
        let lib = db.library().unwrap();
        assert_eq!(lib.decks.len(), 1);
        assert_eq!(lib.decks[0].deck.name, "Keep this deck");
        assert_eq!(db.authenticate("token").unwrap().as_deref(), Some("phone"));
        assert!(profile.join("tabs.json").is_dir());
    }
}

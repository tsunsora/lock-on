use crate::{
    model::Catalog,
    store::{Result, Store, err},
};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use std::{fs, io::Read, path::Path, time::Duration};
pub const SAMPLE: &str = include_str!("../assets/sample-catalog.json");
pub const RULES: &str = include_str!("../assets/rulesets.json");
const MANIFEST: &str = "https://raw.githubusercontent.com/yzRobo/gcg-api/main/data/manifest.json";
const CARDS: &str = "https://raw.githubusercontent.com/yzRobo/gcg-api/main/data/cards.json";
pub fn settings(v: &Value) -> Result<Value> {
    let mut obj = serde_json::Map::new();
    for (k, value) in v.as_object().ok_or("Invalid settings")? {
        if let Some(s) = value.as_str()
            && (k.starts_with("settings.") || k == "showArtwork" || k == "ruleset")
        {
            obj.insert(k.clone(), json!(s));
        }
    }
    Ok(Value::Object(obj))
}
pub fn prefs(db: &Store) -> Result<Value> {
    serde_json::from_str(&db.get("settings", "{}")?).map_err(err)
}
pub fn system_accent() -> Option<u32> {
    #[cfg(windows)]
    {
        let abgr = windows_registry::CURRENT_USER
            .open(r"Software\Microsoft\Windows\DWM")
            .ok()?
            .get_u32("AccentColor")
            .ok()?;
        let rgb = abgr.swap_bytes() >> 8;
        return crate::theme::usable_seed(rgb).then_some(rgb);
    }
    #[cfg(not(windows))]
    None
}

pub struct Display {
    pub theme: String,
    pub start: String,
    pub black: bool,
    pub art: bool,
    pub system_light: bool,
    pub colors: crate::theme::Colors,
    pub scale: f32,
    pub auto_colors: bool,
}

pub fn load(db: &Store) -> Result<(Catalog, Display)> {
    let text = db.get("catalog", SAMPLE)?;
    let prefs = prefs(db)?;
    let mut c: Catalog = serde_json::from_str(&text).map_err(err)?;
    if c.rulesets.as_ref().is_none_or(Vec::is_empty) {
        c.rulesets = Some(
            serde_json::from_str::<Value>(RULES).map_err(err)?["rulesets"]
                .as_array()
                .cloned()
                .ok_or("Missing built-in rulesets")?,
        );
    }
    let display = apply_preferences(&mut c, &prefs)?;
    c.prepare();
    Ok((c, display))
}

// Preference edits do not invalidate printing hashes, the index or decoded artwork.
pub fn apply_preferences(c: &mut Catalog, prefs: &Value) -> Result<Display> {
    let list = c.rulesets.as_deref().unwrap_or_default();
    if let Some(r) = list
        .iter()
        .find(|r| r["id"] == prefs["ruleset"])
        .or(list.first())
    {
        c.rules = serde_json::from_value(r.clone()).map_err(err)?;
    }
    #[cfg(windows)]
    let system_light = windows_registry::CURRENT_USER
        .open(r"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize")
        .and_then(|key| key.get_u32("AppsUseLightTheme"))
        .unwrap_or(0)
        != 0;
    #[cfg(not(windows))]
    let system_light = false;
    Ok(Display {
        art: prefs["showArtwork"] != "false",
        black: prefs["settings.pureBlack"] == "true",
        theme: prefs["settings.theme"].as_str().unwrap_or("SYSTEM").into(),
        start: prefs["settings.start"].as_str().unwrap_or("DECKS").into(),
        auto_colors: prefs["settings.autoDeckColors"] != "false",
        scale: match prefs["settings.size"].as_str() {
            Some("SMALL") => 0.9,
            Some("LARGE") => 1.12,
            Some("LARGER") => 1.25,
            _ => 1.,
        },
        system_light,
        colors: crate::theme::Colors::from_preferences(prefs, system_accent),
    })
}
pub fn check(file: &Value) -> Result<String> {
    Catalog::checked(file, false)?;
    Ok(file.to_string())
}

#[test]
fn catalog_keeps_preference_field_type_checks() {
    for (key, value) in [
        ("theme", json!(0)),
        ("start", json!(true)),
        ("art", json!(1)),
        ("black", json!("no")),
    ] {
        let mut sample: Value = serde_json::from_str(SAMPLE).unwrap();
        sample[key] = value;
        assert!(check(&sample).is_err(), "{key}");
    }
}

#[test]
fn preference_changes_keep_card_data_and_replace_the_palette() {
    let mut c: Catalog = serde_json::from_str(SAMPLE).unwrap();
    c.prepare();
    let cards = c.cards.as_ptr();
    for (color, seed) in [("123456", 0x123456), ("abcdef", 0xabcdef)] {
        let prefs = json!({"settings.themeColor":color,"settings.theme":"LIGHT",
            "settings.pureBlack":"true","settings.size":"LARGE","showArtwork":"false"});
        let display = apply_preferences(&mut c, &prefs).unwrap();
        assert_eq!(display.colors.seed(), Some(seed));
        assert_eq!(display.theme, "LIGHT");
        assert!(display.black && !display.art);
        assert_eq!(display.scale, 1.12);
        assert_eq!(cards, c.cards.as_ptr());
    }
}

#[test]
fn check_catalog_header_and_limits_before_install() {
    let sample: Value = serde_json::from_str(SAMPLE).unwrap();
    assert_eq!(
        serde_json::from_str::<Value>(&check(&sample).unwrap()).unwrap(),
        sample
    );
    for (field, value) in [
        ("format", json!("lock-on-archive")),
        ("formatVersion", json!("1")),
        ("formatVersion", json!(0)),
        ("catalogId", json!(" ")),
        ("rules", json!({"maxColors":0})),
        ("rulesets", json!([{"restricted":{"SMP-001":-1}}])),
        ("rulesets", json!([{"mainDeckSize":5001}])),
    ] {
        let mut bad = sample.clone();
        bad[field] = value;
        assert!(check(&bad).is_err(), "{field}");
    }
}
pub fn raw(db: &Store) -> Result<Value> {
    serde_json::from_str(&db.get("catalog", SAMPLE)?).map_err(err)
}
pub fn metadata(db: &Store, loaded: &Catalog, generation: u64) -> Result<Value> {
    // Sync can replace the stored catalog before the next UI refresh.
    if generation != db.catalog_generation()? {
        return raw(db);
    }
    Ok(json!({
        "catalogId": loaded.catalog_id,
        "name": loaded.name,
        "version": loaded.version,
    }))
}
#[test]
fn metadata_uses_the_installed_generation() {
    let dir = std::env::temp_dir().join(crate::store::id());
    let db = Store::open(&dir, &[], None).unwrap();
    let (loaded, _) = load(&db).unwrap();
    let generation = db.catalog_generation().unwrap();
    let v = metadata(&db, &loaded, generation).unwrap();
    let sample = raw(&db).unwrap();
    assert!(v.get("cards").is_none());
    for key in ["catalogId", "name", "version"] {
        assert_eq!(v[key], sample[key]);
    }
    let replacement = json!({"catalogId":"new","name":"Replacement","version":42,"cards":[]});
    db.set("catalog", &replacement.to_string()).unwrap();
    let v = metadata(&db, &loaded, generation).unwrap();
    for key in ["catalogId", "name", "version"] {
        assert_eq!(v[key], replacement[key]);
    }
}
pub fn install(db: &Store, file: &Value) -> Result<()> {
    db.set("catalog", &check(file)?)
}
fn client() -> ureq::Agent {
    ureq::AgentBuilder::new()
        .https_only(true)
        // Limit a stalled connection, not a large card list on a slow one.
        .timeout_connect(Duration::from_secs(15))
        .timeout_read(Duration::from_secs(30))
        .build()
}
fn read(agent: &ureq::Agent, url: &str, limit: u64) -> Result<Vec<u8>> {
    if !url.starts_with("https://") {
        return Err("Use an HTTPS link".into());
    }
    let mut b = vec![];
    agent
        .get(url)
        .call()
        .map_err(err)?
        .into_reader()
        .take(limit + 1)
        .read_to_end(&mut b)
        .map_err(err)?;
    if b.len() as u64 > limit {
        return Err("Download too large".into());
    }
    Ok(b)
}
pub fn newer(current: u64) -> Result<bool> {
    let manifest: Value =
        serde_json::from_slice(&read(&client(), MANIFEST, 1024 * 1024)?).map_err(err)?;
    Ok(manifest["dataset_version"]
        .as_str()
        .unwrap_or_default()
        .split('-')
        .next()
        .unwrap_or_default()
        .parse::<u64>()
        .map_err(err)?
        > current)
}
pub fn fetch(url: &str) -> Result<Value> {
    let agent = client();
    let get = |link| -> Result<Value> {
        serde_json::from_slice(&read(&agent, link, 32 * 1024 * 1024)?).map_err(err)
    };
    if !url.is_empty() {
        return get(url);
    }
    let manifest = get(MANIFEST)?;
    let version = manifest["dataset_version"]
        .as_str()
        .unwrap_or_default()
        .split('-')
        .next()
        .unwrap_or_default()
        .parse()
        .map_err(err)?;
    convert(&get(CARDS)?, version)
}
pub use crate::catalog_format::convert;
pub fn art(file: &Value, dir: &Path) -> Result<String> {
    fs::create_dir_all(dir).map_err(err)?;
    let mut loaded = 0;
    let mut failed = 0;
    let agent = client();
    for p in file["printings"].as_array().ok_or("No artwork listed")? {
        let Some(url) = p["artworkUrl"].as_str() else {
            continue;
        };
        // Custom catalogs can reference arbitrary hosts. Only fetch official card art in bulk.
        if !url.starts_with("https://www.gundam-gcg.com/") {
            continue;
        }
        let path = dir.join(format!("{:x}", Sha256::digest(url.as_bytes())));
        if path.exists() {
            continue;
        }
        if let Ok(bytes) = read(&agent, url, 4 * 1024 * 1024)
            && image::guess_format(&bytes).is_ok()
        {
            crate::store::replace_file(&path, &bytes).map_err(err)?;
            loaded += 1;
        } else {
            failed += 1
        }
    }
    Ok(format!("{loaded} images cached · {failed} failed"))
}

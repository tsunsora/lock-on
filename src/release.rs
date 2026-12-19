//! Release metadata and verified downloads for the Rust app. The old Kotlin
//! compatibility manifest cannot be used to upgrade these packages.
use crate::{store::Result, update_install::Package};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{
    fs::{self, File},
    io::{Read, Write},
    path::{Path, PathBuf},
    time::Duration,
};

const API: &str = "https://api.github.com/repos/tsunsora/lock-on/releases/latest";
const ROOT: &str = "https://github.com/tsunsora/lock-on/releases/download";
const INVALID: &str = "GitHub did not return a complete, verifiable Windows release.";
const CORRUPT: &str = "The update failed verification. Download it again.";
const STORAGE: &str = "Could not save the update. Check free space and folder permissions.";
const NETWORK: &str = "Could not reach GitHub. Check your connection and try again.";
const MAX_BYTES: u64 = 1024 * 1024 * 1024;

fn version(s: &str) -> Option<[u16; 3]> {
    let mut parts = s.split('.');
    let mut out = [0; 3];
    for n in &mut out {
        let p = parts.next()?;
        if !p.bytes().all(|b| b.is_ascii_digit()) {
            return None;
        }
        *n = p.parse().ok()?;
    }
    parts.next().is_none().then_some(out)
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Asset {
    pub version: String,
    pub sha256: String,
    pub size: u64,
    name: String,
}

impl Asset {
    fn name(release: &str, kind: Package) -> String {
        format!("LockOn-{release}{}", kind.suffix())
    }

    // One upgrade can still arrive through the previous client's MSI updater.
    // Recognize that exact cached filename for cleanup only, never for launch.
    pub fn installed_file(&self, installed: &str, kind: Package) -> bool {
        self.version == installed
            && (self.valid_for("0.0.0", kind)
                || (kind == Package::Setup
                    && self.name == format!("LockOn-{installed}-windows.msi")))
    }

    pub fn valid_for(&self, installed: &str, kind: Package) -> bool {
        matches!((version(&self.version),version(installed)), (Some(new),Some(old)) if new > old)
            && self.name == Self::name(&self.version, kind)
            && self.sha256.len() == 64
            && self.sha256.bytes().all(|b| b.is_ascii_hexdigit())
            && (1..=MAX_BYTES).contains(&self.size)
    }
    fn url(&self) -> String {
        format!("{ROOT}/v{}/{}", self.version, self.name)
    }
    pub fn path(&self, dir: &Path) -> PathBuf {
        dir.join(&self.name)
    }
    // The same bounded hash check is used for the network and local cache.
    fn transfer(
        &self,
        mut src: impl Read,
        mut out: impl Write,
        progress: impl Fn(u8),
    ) -> Result<()> {
        let mut hash = Sha256::new();
        let mut block = vec![0; 64 * 1024];
        let mut bytes = 0_u64;
        let mut last = 0;
        loop {
            let n = src.read(&mut block).map_err(|_| NETWORK)?;
            if n == 0 {
                break;
            }
            bytes += n as u64;
            if bytes > self.size {
                return Err(CORRUPT.into());
            }
            hash.update(&block[..n]);
            out.write_all(&block[..n]).map_err(|_| STORAGE)?;
            let pct = (100 * bytes / self.size) as u8;
            if pct != last {
                progress(pct);
                last = pct;
            }
        }
        if bytes != self.size || format!("{:x}", hash.finalize()) != self.sha256 {
            return Err(CORRUPT.into());
        }
        Ok(())
    }
    pub fn cached(&self, dir: &Path) -> bool {
        let path = self.path(dir);
        fs::symlink_metadata(&path).is_ok_and(|m| m.is_file() && m.len() == self.size)
            && File::open(path).is_ok_and(|f| self.transfer(f, std::io::sink(), |_| {}).is_ok())
    }
    pub fn download(&self, dir: &Path, progress: impl Fn(u8)) -> Result<()> {
        fs::create_dir_all(dir).map_err(|_| STORAGE)?;
        let response = client(900).get(&self.url()).call().map_err(|_| NETWORK)?;
        if response.status() != 200
            || response
                .header("Content-Length")
                .is_some_and(|v| v.parse::<u64>().ok() != Some(self.size))
        {
            return Err(CORRUPT.into());
        }
        self.save(dir, response.into_reader(), progress)
    }
    fn save(&self, dir: &Path, src: impl Read, progress: impl Fn(u8)) -> Result<()> {
        let path = self.path(dir);
        let part = path.with_extension("part");
        // A new handle avoids truncating a linked file. Only publish complete bytes.
        if part.exists() {
            fs::remove_file(&part).map_err(|_| STORAGE)?;
        }
        let mut file = File::create_new(&part).map_err(|_| STORAGE)?;
        let result = self
            .transfer(src, &mut file, progress)
            .and_then(|_| file.sync_all().map_err(|_| STORAGE.into()));
        drop(file);
        let result = result.and_then(|_| fs::rename(&part, &path).map_err(|_| STORAGE.into()));
        if result.is_err() {
            let _ = fs::remove_file(&part);
        }
        result
    }
}

fn client(timeout: u64) -> ureq::Agent {
    ureq::AgentBuilder::new()
        .user_agent(concat!("Lock-On/", env!("CARGO_PKG_VERSION")))
        .https_only(true)
        .timeout_connect(Duration::from_secs(12))
        .timeout_read(Duration::from_secs(30))
        .timeout(Duration::from_secs(timeout))
        .build()
}

pub fn latest(installed: &str, kind: Package) -> Result<Option<Asset>> {
    let mut bytes = Vec::new();
    let response = client(25)
        .get(API)
        .set("Accept", "application/vnd.github+json")
        .call()
        .map_err(|e| match e {
            ureq::Error::Status(403 | 429, _) => {
                "GitHub is limiting update checks. Try again later."
            }
            _ => NETWORK,
        })?;
    const LIMIT: u64 = 1024 * 1024;
    response
        .into_reader()
        .take(LIMIT + 1)
        .read_to_end(&mut bytes)
        .map_err(|_| NETWORK)?;
    if bytes.len() as u64 > LIMIT {
        return Err(INVALID.into());
    }
    parse(&bytes, installed, kind)
}

fn parse(bytes: &[u8], installed: &str, kind: Package) -> Result<Option<Asset>> {
    #[derive(Deserialize)]
    struct Release {
        tag_name: String,
        draft: bool,
        prerelease: bool,
        assets: Vec<serde_json::Value>,
    }
    let release: Release = serde_json::from_slice(bytes).map_err(|_| INVALID)?;
    if release.draft || release.prerelease {
        return Err(INVALID.into());
    }
    let tag = release.tag_name.strip_prefix('v').ok_or(INVALID)?;
    if version(tag).ok_or(INVALID)? <= version(installed).ok_or(INVALID)? {
        return Ok(None);
    }
    let name = Asset::name(tag, kind);
    let mut matching = release.assets.iter().filter(|a| a["name"] == name);
    let item = matching.next().ok_or(INVALID)?;
    if matching.next().is_some() || item["state"] != "uploaded" {
        return Err(INVALID.into());
    }
    let asset = Asset {
        name,
        version: tag.to_owned(),
        size: item["size"].as_u64().ok_or(INVALID)?,
        sha256: item["digest"]
            .as_str()
            .and_then(|s| s.strip_prefix("sha256:"))
            .ok_or(INVALID)?
            .to_ascii_lowercase(),
    };
    if !asset.valid_for(installed, kind) || item["browser_download_url"] != asset.url() {
        return Err(INVALID.into());
    }
    Ok(Some(asset))
}

#[cfg(test)]
mod tests {
    use super::*;
    use Package::{Setup, Zip};
    use serde_json::{Value, json};

    fn fixture() -> Value {
        let files = [Setup,Zip].map(|kind| {
            let name=Asset::name("26.12.10",kind);
            json!({"name":name,"state":"uploaded","size":3,"digest":format!("sha256:{:x}",Sha256::digest(b"abc")),
                "browser_download_url":format!("{ROOT}/v26.12.10/{name}")})
        });
        json!({"tag_name":"v26.12.10","draft":false,"prerelease":false,"assets":files})
    }
    fn read(v: &Value, kind: Package) -> Result<Option<Asset>> {
        parse(&serde_json::to_vec(v).unwrap(), "26.12.9", kind)
    }
    #[test]
    fn numeric_versions_and_correct_distribution() {
        let input = fixture();
        assert_eq!(
            read(&input, Setup).unwrap().unwrap().name,
            "LockOn-26.12.10-setup.exe"
        );
        assert_eq!(
            read(&input, Zip).unwrap().unwrap().name,
            "LockOn-26.12.10-windows.zip"
        );
        for current in ["26.12.10", "27.1.1"] {
            assert_eq!(
                parse(&serde_json::to_vec(&input).unwrap(), current, Setup).unwrap(),
                None
            );
        }
    }
    #[test]
    fn installed_clients_require_setup_even_when_a_legacy_msi_is_listed() {
        let mut input = fixture();
        let mut msi = input["assets"][0].clone();
        let name = "LockOn-26.12.10-windows.msi";
        msi["name"] = json!(name);
        msi["browser_download_url"] = json!(format!("{ROOT}/v26.12.10/{name}"));
        input["assets"].as_array_mut().unwrap().insert(0, msi);
        let mut asset = read(&input, Setup).unwrap().unwrap();
        assert_eq!(asset.name, "LockOn-26.12.10-setup.exe");
        assert!(asset.installed_file("26.12.10", Setup));
        assert!(!asset.valid_for("26.12.9", Zip));
        asset.name = name.into();
        assert!(!asset.valid_for("26.12.9", Setup));
        assert!(asset.installed_file("26.12.10", Setup));
        assert!(!asset.installed_file("26.12.10", Zip));
        asset.name = format!("../{name}");
        assert!(!asset.installed_file("26.12.10", Setup));
        let setup = input["assets"][1].clone();
        input["assets"].as_array_mut().unwrap().push(setup);
        assert!(read(&input, Setup).is_err());
        input["assets"]
            .as_array_mut()
            .unwrap()
            .retain(|a| a["name"] != "LockOn-26.12.10-setup.exe");
        assert!(read(&input, Setup).is_err());
        assert!(read(&input, Zip).unwrap().is_some());
    }

    #[test]
    fn reject_untrusted_or_incomplete_metadata() {
        for tag in [
            "26.12.10",
            "v26.12.10-preview",
            "v26.12.11/../x",
            "v+27.1.1",
            "v27.1",
            "v27.1.1.1",
        ] {
            assert!(tag.strip_prefix('v').and_then(version).is_none());
        }
        for (key, value) in [
            ("draft", json!(true)),
            ("prerelease", json!(true)),
            ("tag_name", json!("26.12.10")),
        ] {
            let mut v = fixture();
            v[key] = value;
            assert!(read(&v, Setup).is_err());
        }
        for (key, value) in [
            ("state", json!("starter")),
            ("digest", Value::Null),
            ("digest", json!("sha256:bad")),
            ("size", json!(0)),
            ("size", json!(MAX_BYTES + 1)),
            (
                "browser_download_url",
                json!("https://example.org/setup.exe"),
            ),
            ("name", json!("lock-on-update.json")),
        ] {
            let mut v = fixture();
            v["assets"][0][key] = value;
            assert!(read(&v, Setup).is_err());
        }
        assert!(
            parse(
                include_bytes!("../packaging/lock-on-update.json"),
                "0.0.1",
                Zip
            )
            .is_err()
        );
    }
    #[test]
    fn partial_or_changed_downloads_never_replace_verified_package() {
        let dir = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        fs::create_dir(&dir).unwrap();
        let asset = read(&fixture(), Setup).unwrap().unwrap();
        asset.save(&dir, &b"abc"[..], |_| {}).unwrap();
        assert!(asset.cached(&dir));
        for invalid in ["abd", "abcd", "ab"] {
            assert!(asset.save(&dir, invalid.as_bytes(), |_| {}).is_err());
            assert!(asset.cached(&dir));
            assert!(!asset.path(&dir).with_extension("part").exists());
        }
        fs::write(asset.path(&dir), b"bad").unwrap();
        assert!(!asset.cached(&dir));
        fs::remove_file(asset.path(&dir)).unwrap();
        fs::remove_dir(dir).unwrap();
    }

    #[test]
    #[ignore = "downloads both Windows packages from the current stable GitHub release"]
    fn live_github_packages() {
        let dir = std::env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        for kind in [Setup, Zip] {
            let asset = latest("0.0.0", kind).unwrap().unwrap();
            asset.download(&dir, |_| {}).unwrap();
            assert!(asset.cached(&dir));
            println!("Verified {} ({} bytes)", asset.name, asset.size);
            fs::remove_file(asset.path(&dir)).unwrap();
        }
        fs::remove_dir(dir).unwrap();
    }
}

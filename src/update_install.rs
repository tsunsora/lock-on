//! Hand off a verified release only after the running app agrees to exit.
use std::path::Path;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum Package {
    Setup,
    Zip,
}

impl Package {
    pub(crate) fn suffix(self) -> &'static str {
        match self {
            Self::Setup => "-setup.exe",
            Self::Zip => "-windows.zip",
        }
    }
}

#[cfg(windows)]
use std::{env, fs, path::PathBuf};

#[cfg(windows)]
fn regular(path: &Path, directory: bool) -> bool {
    use std::os::windows::fs::MetadataExt;
    const REPARSE_POINT: u32 = 0x400;
    path.symlink_metadata().is_ok_and(|m| {
        m.file_attributes() & REPARSE_POINT == 0 && if directory { m.is_dir() } else { m.is_file() }
    })
}

#[cfg(windows)]
fn identify(exe: &Path, installed: &Path, marker: Option<&str>) -> Option<Package> {
    let root = exe.parent()?;
    if exe.file_name()? != "Lock On.exe"
        || !regular(exe, false)
        || !regular(root, true)
        || !regular(&root.join("data"), true)
        || !regular(&root.join("data/catalog.json"), false)
        || !regular(&root.join("Read me.txt"), false)
    {
        return None;
    }
    // The installed and portable builds have the same payload. A registry value
    // alone cannot tell us which copy a person opened.
    let root = root.canonicalize().ok()?;
    if installed.canonicalize().is_ok_and(|path| path == root) {
        return (marker == Some(env!("CARGO_PKG_VERSION"))).then_some(Package::Setup);
    }
    Some(Package::Zip)
}

#[cfg(windows)]
fn install_dir(registered: Option<String>, local_data: Option<PathBuf>) -> Option<PathBuf> {
    // Older MSIs wrote only Version. Never resolve a malformed registry
    // path relative to the directory from which Lock On was launched.
    let dir = match registered {
        Some(path) => PathBuf::from(path),
        None => local_data?.join("Programs/Lock On Native"),
    };
    dir.is_absolute().then_some(dir)
}

#[cfg(windows)]
pub(crate) fn installed_package() -> Option<Package> {
    let key = windows_registry::CURRENT_USER
        .open(r"Software\Lock On\Native")
        .ok();
    let read = |name: &str| key.as_ref()?.get_string(name).ok();
    let installed = install_dir(
        read("InstallDir"),
        env::var_os("LOCALAPPDATA").map(PathBuf::from),
    )?;
    identify(
        &env::current_exe().ok()?,
        &installed,
        read("Version").as_deref(),
    )
}

#[cfg(not(windows))]
pub(crate) fn installed_package() -> Option<Package> {
    None
}

#[cfg(windows)]
fn payload_name(file: &Path, package: Package) -> Option<&str> {
    let name = file.file_name()?.to_str()?;
    let mut parts = name
        .strip_prefix("LockOn-")?
        .strip_suffix(package.suffix())?
        .split('.');
    for _ in 0..3 {
        let component = parts.next()?;
        if component.is_empty() || !component.bytes().all(|b| b.is_ascii_digit()) {
            return None;
        }
    }
    parts.next().is_none().then_some(name)
}

#[cfg(windows)]
pub(crate) fn launch(
    package: Package,
    file: &Path,
    sha256: &str,
    reopen: bool,
) -> Result<(), String> {
    use std::{io::Write, os::windows::process::CommandExt, process::Command};
    let exe = env::current_exe().map_err(|e| e.to_string())?;
    let root = exe.parent().ok_or("Cannot locate Lock On.")?;
    let cache = root.join("data/app-updates");
    let name = payload_name(file, package).ok_or("Unexpected update filename.")?;
    let folder = cache.canonicalize().map_err(|_| "Missing update folder.")?;
    if installed_package() != Some(package)
        || !regular(&cache, true)
        || !regular(file, false)
        || file.parent().and_then(|dir| dir.canonicalize().ok()) != Some(folder)
        || sha256.len() != 64
        || !sha256.bytes().all(|b| b.is_ascii_hexdigit())
    {
        return Err("The update does not match this copy of Lock On. Download it again.".into());
    }
    let system = windows_registry::LOCAL_MACHINE
        .open(r"SOFTWARE\Microsoft\Windows NT\CurrentVersion")
        .and_then(|key| key.get_string("SystemRoot"))
        .map(|path| PathBuf::from(path).join("System32"))
        .map_err(|_| "Cannot locate the Windows system folder.")?;

    // A blocked helper or interrupted installation must not cause an
    // automatic install loop. Only the helper can clear this on success.
    let pending = cache.join(format!("{}.tmp", uuid::Uuid::new_v4()));
    fs::File::create_new(&pending)
        .and_then(|mut f| f.write_all(sha256.as_bytes()))
        .and_then(|_| fs::rename(&pending, cache.join("install-failed.txt")))
        .map_err(|_| "Cannot save the update status. Check the update folder permissions.")?;

    // The embedded commands are constant. Paths, hashes and process IDs
    // travel as data, even for portable folders containing shell characters.
    Command::new(system.join(r"WindowsPowerShell\v1.0\powershell.exe"))
        .current_dir(&system)
        .args([
            "-NoProfile",
            "-NonInteractive",
            "-WindowStyle",
            "Hidden",
            "-Command",
        ])
        .arg(include_str!("update_install.ps1"))
        .env("LOCKON_PARENT", std::process::id().to_string())
        .env("LOCKON_ROOT", root)
        .env("LOCKON_ASSET", name)
        .env("LOCKON_DIGEST", sha256)
        .env("LOCKON_REOPEN", if reopen { "1" } else { "0" })
        .creation_flags(0x08000000) // CREATE_NO_WINDOW
        .spawn()
        .map_err(|_| "Windows could not start the installer. Check Windows PowerShell.")?;
    Ok(())
}

#[cfg(not(windows))]
pub(crate) fn launch(_: Package, _: &Path, _: &str, _: bool) -> Result<(), String> {
    Err("This installer requires Windows.".into())
}

#[cfg(all(test, windows))]
mod tests {
    use super::*;

    #[test]
    fn helper_only_accepts_windows_assets_for_the_selected_package() {
        let zip = Path::new("LockOn-26.12.22-windows.zip");
        assert!(payload_name(zip, Package::Zip).is_some());
        assert!(payload_name(zip, Package::Setup).is_none());
        let setup = Path::new("LockOn-26.12.58-setup.exe");
        assert!(payload_name(setup, Package::Setup).is_some());
        assert!(payload_name(setup, Package::Zip).is_none());
        for other in [
            "LockOn-26..22-setup.exe",
            "LockOn-26.12.22.0-setup.exe",
            "LockOn-26.12.22-beta-setup.exe",
            "LockOn-26.12.22-windows.msi",
            "LockOn-26.12.22-windows.exe",
            "LockOn-26.12.22-setup.exe.part",
            "other.exe",
            "LockOn-26.12.22-android.apk",
            "arbitrary.msi",
        ] {
            assert!(payload_name(Path::new(other), Package::Setup).is_none());
        }
    }

    #[test]
    fn setup_prefers_the_registered_folder_and_supports_legacy_installs() {
        let local = PathBuf::from(r"C:\Users\Example\AppData\Local");
        let custom = r"D:\Card Games\Lock On\";
        assert_eq!(
            install_dir(Some(custom.into()), Some(local.clone())),
            Some(PathBuf::from(custom))
        );
        assert_eq!(
            install_dir(None, Some(local.clone())),
            Some(local.join("Programs/Lock On Native"))
        );
        for invalid in ["", ".", r"D:Lock On", r"\Lock On"] {
            assert_eq!(install_dir(Some(invalid.into()), Some(local.clone())), None);
        }
    }

    #[test]
    fn setup_needs_both_the_installed_path_and_the_current_registry_value() {
        let dir = env::temp_dir().join(uuid::Uuid::new_v4().to_string());
        fs::create_dir(&dir).unwrap();
        fs::create_dir(dir.join("data")).unwrap();
        let exe = dir.join("Lock On.exe");
        fs::write(&exe, []).unwrap();
        let current = Some(env!("CARGO_PKG_VERSION"));
        assert_eq!(identify(&exe, &dir, current), None);
        fs::write(dir.join("data/catalog.json"), b"{}").unwrap();
        fs::write(dir.join("Read me.txt"), []).unwrap();
        assert_eq!(identify(&exe, &dir, current), Some(Package::Setup));
        assert_eq!(identify(&exe, &dir, None), None);
        assert_eq!(identify(&exe, &dir, Some("0.0.0")), None);
        assert_eq!(
            identify(&exe, &dir.join("data"), current),
            Some(Package::Zip)
        );
        fs::remove_file(exe).unwrap();
        fs::remove_file(dir.join("Read me.txt")).unwrap();
        fs::remove_file(dir.join("data/catalog.json")).unwrap();
        fs::remove_dir(dir.join("data")).unwrap();
        fs::remove_dir(dir).unwrap();
    }
}

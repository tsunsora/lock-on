# Releasing Lock On

Build Windows and Android from the same reviewed commit on `main`. Use a new version and fresh output paths for each release. Never reuse a published tag.

## Version and prerequisites

1. Update the package versions in [Cargo.toml](Cargo.toml) and [android/core/Cargo.toml](android/core/Cargo.toml). Refresh both locks with Cargo and check that no unrelated dependency changes slipped in.
2. Set the matching version name and increment the version code in the [Android manifest](android/AndroidManifest.xml). Update the [release links](README.md#install) and [changelog](CHANGELOG.md). Check that [About Lock On](android/src/CatalogTools.java) displays the installed version. Preserve the Android package ID, signing lineage and Windows [installer upgrade identity](packaging/windows.wxs).
3. Use PowerShell 7.3 or later, stable Rust for Windows x64 MSVC, the Windows SDK and C++ build tools. Place WiX 3 in `build/wix311` or supply the directory with `-Wix`. Install the .NET 10 SDK to publish the self-contained x64 WinUI 3 setup program. For the APK, follow the [Android setup](android/README.md#build-on-windows).

## Offline files

A clean checkout includes a small sample catalog. For the full offline data, download the Windows portable ZIP from the [latest stable release](https://github.com/tsunsora/lock-on/releases/latest) and extract it to a fresh directory. Copy only `data/catalog.json` and `data/artwork/` into a new `local/` directory at the repository root. Keep the artwork filenames intact. The release catalog has 1,300 cards and 2,219 artwork files.

For a new catalog, use a disposable profile. The Windows executable's `--prepare` option fetches the current gcg-api catalog into the selected data directory. Set `LOCKON_LAB` to a fresh absolute directory first. Run the app with that directory selected and use **Settings → Data & updates → Card list → Manage → Download artwork**. Check image coverage, rules and card counts before using those two inputs. Keep profiles and signing materials private.

## Build and test

[CI](.github/workflows/ci.yml) runs both Rust test suites and the JVM tests on pull requests and pushes to `main`. It also builds a sample test APK for ARM64 and x86-64. Run the ignored full-catalog and live download tests locally. The Android journal test needs a device or emulator. Release packaging, release signing and upgrade checks remain local.

Run from the repository root with the offline files in place. Use the version of the built Windows executable for the ZIP and MSI filenames.

```powershell
cargo fmt --all --check
cargo fmt --manifest-path android/core/Cargo.toml --check
cargo test --release --locked
cargo test --locked --manifest-path android/core/Cargo.toml -- --include-ignored
cargo build --release --locked
$version = (Get-Item ./target/release/lock-on.exe).VersionInfo.ProductVersion
$zip = "./dist/LockOn-$version-windows.zip"
$msi = "./dist/LockOn-$version-windows.msi"
./packaging/package.ps1 -OutputPath $zip
./packaging/msi.ps1 -Zip $zip -OutputPath $msi
./packaging/check-update.ps1
dotnet run --project packaging/setup-tests -c Release -- --extract $msi
./packaging/setup.ps1 -Msi $msi -OutputPath "./dist/LockOn-$version-setup.exe"
```

The [portable packager](packaging/package.ps1) selects artwork by the SHA-256 of each catalog URL. Verify the file list and run the [desktop checks](docs/UI_PLAN.md) on disposable data. Use `msiexec /a` with a new target folder to inspect the MSI. For an unsigned installer, compare all extracted app files with the ZIP by hash. Test installation, shortcuts, upgrade and uninstall in an isolated Windows account.

### Windows setup

[Build the WinUI 3 setup EXE](packaging/setup.ps1) with one per-user MSI per version. The EXE includes that MSI, .NET and WinUI for offline installation on Windows 10 version 1809 or later. Windows Installer handles registration, file replacement, rollback and uninstall through Installed apps. Keep the original MSI for maintenance. Rebuilding it generates a different product ID.

Opening the EXE directly shows the setup wizard. The [in-app updater](src/update_install.rs) downloads the same EXE and checks its digest again after Lock On exits. **Restart and update** runs `--update` with progress and cancellation. The helper reopens the app on success or cancellation unless Windows needs a restart. **Automatic** runs `--update --silent` on exit and leaves Lock On closed. Both modes require a newer version in the registered installation’s update cache. The portable build continues to use the ZIP.

The [setup checks](packaging/setup-tests/Program.cs) cover install, update and repair choices, folder conflicts, profile locks, package integrity and progress. The optional `--extract` argument tests cancellation and completion through Windows Installer administrative extraction in fresh local folders. It leaves the current registration alone.

In a disposable Windows account, check the setup EXE in both light and dark themes. Verify that a clean install suggests `%LOCALAPPDATA%\Programs\Lock On`. Browse to an empty folder with spaces, toggle the shortcut and launch options, and install. Enter a deck. Run the same EXE again to test Repair. Run a newer build to test Update, including after manually removing the desktop shortcut. Confirm that the location, decks and shortcut choices survive and that setup blocks downgrades. Test cancel and retry. Check that starting setup with the app open asks you to close it.

Run the [MSI checks](packaging/check-msi.ps1) with the packaged installer in PowerShell. For example, run `./packaging/check-msi.ps1 -Msi $msi`. The script uses WiX 3's Windows Installer library in read-only sessions. It searches a scratch desktop and supplies test values for the prior installation. It checks which components the MSI selects without installing the app.

In a disposable Windows account, check the [setup screens](packaging/setup.wxi), Browse, Back, the confirmation summary and optional launch. On a fresh install the desktop option starts off. The Start menu entry is always installed. Choose a writable folder with spaces and verify the saved deck, update type and location after a restart. For the transition release, also test a `/passive` MSI upgrade from 26.12.57. Cover an existing shortcut, one deleted manually, and an upgrade from a version before 26.12.39. Verify the separate shortcut names with the Kotlin app present.

The MSI stores the installation folder beside the version in `HKCU\Software\Lock On\Native`. The [updater](src/update_install.rs) checks the path and version together. Keep the registered folder on upgrade. Versions before 26.12.39 used `%LOCALAPPDATA%\Programs\Lock On Native` without recording it. The deck profile lives under the program folder and stays outside the MSI file list.

### App update checks

The [handoff checks](packaging/check-update.ps1) run the Windows PowerShell helper with disposable stand-ins for setup and the app. They check restart, automatic installation, cancellation, failure, reboot, invalid downloads and portable replacement. Run `cargo test --locked --release release::tests::live_github_packages -- --ignored --nocapture` to download and verify the current setup EXE and ZIP without installing either.

On a disposable Windows account, test the upgrade from the transition release to a newer EXE using both update modes. Confirm a single relaunch after a manual update, no UI or relaunch on automatic exit, safe retry after cancellation and preservation of the profile, folder and desktop shortcut preference.

Run `./android/tests/check-updates.ps1` with a JDK to check Android release selection and download verification. Its desktop JSON test library is hash-checked. Test the real installation flow only on disposable profiles. Include a first upgrade from an older build, a restart with a verified download, cancellation, retry, profile retention and an offline check.

### Windows signing

The default build is unsigned. To sign the installer and its staged executable, pass `-SigningThumbprint` to [msi.ps1](packaging/msi.ps1) with a trusted code-signing certificate and its private key in the Windows Personal store. The script uses CurrentUser by default and accepts `-SigningStore LocalMachine`. It verifies the signatures and timestamps. The portable ZIP stays unchanged. Signing the MSI does not sign the outer setup EXE. Verify each published file separately.

### Android

Use `./android/build.ps1 -TestProfile -Emulator` to test a full offline APK with a separate app identity. To build the official signed app, the maintainer runs `./android/build.ps1 -Release -Emulator` with the private signing files configured outside version control.

The script reads `keystore.properties` at the repository root. It needs `storeFile`, `storePassword`, `keyAlias`, `keyPassword`, the corresponding `previousStoreFile`, `previousStorePassword`, `previousKeyAlias`, `previousKeyPassword` and `lineageFile`. Keep the signing keys and lineage private. Check the APK with `apksigner` for API 26–27 and 28–36. Compare both signing certificates with the prior release and test an upgrade with disposable decks.

## Publish

**One-time transition from 26.12.57.** Version 26.12.58 introduces the EXE updater and also needs the exact embedded MSI attached as `LockOn-<version>-windows.msi`. Earlier installed clients look only for that file on GitHub Latest. Publish all five assets together for this release. For subsequent versions keep the MSI internal and publish the four files below. Users who miss the transition can close Lock On and run the latest setup EXE once over the existing installation, without uninstalling.

1. Create a draft GitHub release for the reviewed commit. Use `v<version>` as the tag. Attach `LockOn-<version>-setup.exe`, `LockOn-<version>-windows.zip`, the signed `LockOn-<version>-android.apk` and the unchanged [compatibility manifest](packaging/lock-on-update.json). Include the extra MSI only for 26.12.58.
2. Check that each package has GitHub’s `sha256:` digest. Windows and Android use the latest stable release directly. List the setup EXE first and the portable ZIP second for Windows. If portable paths change, check the [updater file list](src/update_install.ps1) in the previous version.
3. Include installation, backup, signing and data attribution information. Compare the uploaded sizes and SHA-256 hashes with the local files.
4. Publish the approved release as Latest. Verify the tag, download every attached asset and compare hashes again. Check the [Latest compatibility feed](https://github.com/tsunsora/lock-on/releases/latest/download/lock-on-update.json) separately.

# Releasing Lock On

Build Windows and Android from the same reviewed commit on `main`. Use a new version and fresh output paths for each release. Never reuse a published tag.

## Version and prerequisites

1. Update the package versions in [Cargo.toml](Cargo.toml) and [android/core/Cargo.toml](android/core/Cargo.toml). Refresh both locks with Cargo and check that no unrelated dependency changes slipped in.
2. Set the matching version name and increment the version code in the [Android manifest](android/AndroidManifest.xml). Update the [release links](README.md#install) and [changelog](CHANGELOG.md). Check that [About Lock On](android/src/CatalogTools.java) displays the installed version. Preserve the Android package ID, signing lineage and Windows [installer upgrade identity](packaging/windows.wxs).
3. Use PowerShell 7.3 or later, stable Rust for Windows x64 MSVC, the Windows SDK and C++ build tools. Place WiX 3 in `build/wix311` or supply the directory with `-Wix`. Install the .NET 10 SDK to publish the self-contained x64 WinUI 3 setup program. For the APK, follow the [Android setup](android/README.md#build-on-windows).

## Offline files

A clean checkout includes a small sample catalog. For the full offline data, download the Windows portable ZIP from the [latest stable release](https://github.com/tsunsora/lock-on/releases/latest) and extract it to a fresh directory. Copy only `data/catalog.json` and `data/artwork/` into a new `local/` directory at the repository root. Keep the artwork filenames intact. The release catalog has 1,300 cards and 2,219 artwork files.

For a new catalog, use a disposable profile. The Windows executable's `--prepare` option fetches the current gcg-api catalog into the selected data directory. Set `LOCKON_LAB` to a fresh absolute directory first. Run the app with that directory selected and use **Settings → Data & updates → Card database → Download artwork**. Check image coverage, rules and card counts before using those two inputs. Keep profiles and signing materials private.

## Build and test

Run from the repository root with the offline files in place. Use the version of the built Windows executable for the ZIP and MSI filenames.

```powershell
cargo fmt --check
cargo fmt --manifest-path android/core/Cargo.toml --check
cargo test --release --locked
cargo test --locked --manifest-path android/core/Cargo.toml -- --include-ignored
cargo build --release --locked
$version = (Get-Item ./target/release/lock-on.exe).VersionInfo.ProductVersion
$zip = "./dist/LockOn-$version-windows.zip"
$msi = "./dist/LockOn-$version-windows.msi"
./packaging/package.ps1 -OutputPath $zip
./packaging/msi.ps1 -Zip $zip -OutputPath $msi
dotnet run --project packaging/setup-tests -c Release -- --extract $msi
./packaging/setup.ps1 -Msi $msi -OutputPath "./dist/LockOn-$version-setup.exe"
```

The [portable packager](packaging/package.ps1) selects artwork by the SHA-256 of each catalog URL. Verify the file list and run the [desktop checks](docs/UI_PLAN.md) on disposable data. Use `msiexec /a` with a new target folder to inspect the MSI. For an unsigned installer, compare all extracted app files with the ZIP by hash. Test installation, shortcuts, upgrade and uninstall in an isolated Windows account.

### Windows setup

Use the [WinUI 3 setup program](packaging/setup/SetupWindow.xaml) for interactive installs on Windows 10 version 1809 or later. [Build setup](packaging/setup.ps1) from the exact MSI that ships in the release. Building the MSI again generates a different product ID. The EXE contains the MSI, .NET and WinUI, so it works offline. The in-app updater continues to request the separate MSI. Both installers use one Windows registration and uninstall through Installed apps.

The [setup checks](packaging/setup-tests/Program.cs) cover install, update and repair choices, folder conflicts, profile locks, package integrity and progress. The optional `--extract` argument tests cancellation and completion through Windows Installer administrative extraction in fresh local folders. It leaves the current registration alone.

In a disposable Windows account, check the setup EXE in both light and dark themes. Browse to an empty folder with spaces, toggle the shortcut and launch options, and install. Enter a deck. Run the same EXE again to test Repair. Run a newer build to test Update, including after manually removing the desktop shortcut. Confirm that the location, decks and shortcut choices survive and that setup blocks downgrades. Test cancel and retry. Check that starting setup with the app open asks you to close it.

Run the [MSI checks](packaging/check-msi.ps1) with the packaged installer in PowerShell. For example, run `./packaging/check-msi.ps1 -Msi $msi`. The script uses WiX 3's Windows Installer library in read-only sessions. It searches a scratch desktop and supplies test values for the prior installation. It checks which components the MSI selects without installing the app.

In a disposable Windows account, check the [setup screens](packaging/setup.wxi), Browse, Back, the confirmation summary and optional launch. On a fresh install the desktop option starts off. The Start menu entry is always installed. Choose a writable folder with spaces and verify the saved deck, update type and location after a restart. Repeat with both an interactive upgrade and the updater's `/passive` installation. Cover an existing shortcut, one deleted manually, and an upgrade from a version before 26.12.39. Verify the separate shortcut names with the Kotlin app present.

The MSI stores the installation folder beside the version in `HKCU\Software\Lock On\Native`. The [updater](src/update_install.rs) checks the path and version together. Preserve the original default folder for earlier installations. The deck profile lives under the program folder and stays outside the MSI file list.

### App update checks

Run `cargo test --locked --release release::tests::live_github_packages -- --ignored --nocapture` for an online check of both public Windows packages. It downloads and verifies the current MSI and ZIP in a temporary directory without installing them. Run `./android/tests/check-updates.ps1` with a JDK to check Android release selection and download verification. Its desktop JSON test library is hash-checked. Test the real installation flow only on disposable profiles. Include a first upgrade from an older build, a restart with a verified download, cancellation, retry, profile retention and an offline check.

### Windows signing

The default build is unsigned. To sign the installer and its staged executable, pass `-SigningThumbprint` to [msi.ps1](packaging/msi.ps1) with a trusted code-signing certificate and its private key in the Windows Personal store. The script uses CurrentUser by default and accepts `-SigningStore LocalMachine`. It verifies the signatures and timestamps. The portable ZIP stays unchanged. Signing the MSI does not sign the outer setup EXE. Verify each published file separately.

### Android

Use `./android/build.ps1 -TestProfile -Emulator` to test a full offline APK with a separate app identity. To build the official signed app, the maintainer runs `./android/build.ps1 -Release -Emulator` with the private signing files configured outside version control.

The script reads `keystore.properties` at the repository root. It needs `storeFile`, `storePassword`, `keyAlias`, `keyPassword`, the corresponding `previousStoreFile`, `previousStorePassword`, `previousKeyAlias`, `previousKeyPassword` and `lineageFile`. Keep the signing keys and lineage private. Check the APK with `apksigner` for API 26–27 and 28–36. Compare both signing certificates with the prior release and test an upgrade with disposable decks.

## Publish

1. Create a draft GitHub release for the reviewed commit. Attach the Windows setup EXE, MSI, portable ZIP, signed Android APK and the [compatibility manifest](packaging/lock-on-update.json).
2. Keep the manifest unchanged for older clients. Windows and Android read the latest stable release directly. Use `v<version>` as the tag and name the packages `LockOn-<version>-setup.exe`, `LockOn-<version>-windows.msi`, `LockOn-<version>-windows.zip` and `LockOn-<version>-android.apk`. Each file needs GitHub’s `sha256:` digest. Publish them together. List only the setup EXE and portable ZIP for Windows in the README. Recommend the EXE first in release notes and keep the MSI attached for in-app updates. If portable paths change, check the [updater file list](src/update_install.ps1) in the previous version.
3. Include installation, backup, signing and data attribution information. Compare the uploaded sizes and SHA-256 hashes with the local files.
4. Publish the approved release as Latest. Verify the tag, download all five assets and compare hashes again. Check the [Latest compatibility feed](https://github.com/tsunsora/lock-on/releases/latest/download/lock-on-update.json) separately.

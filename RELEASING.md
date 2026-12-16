# Releasing Lock On

Build Windows and Android from the same reviewed commit on `main`. Use a new version and fresh output paths for each release. Never reuse a published tag.

## Version and prerequisites

1. Update the package versions in [Cargo.toml](Cargo.toml) and [android/core/Cargo.toml](android/core/Cargo.toml). Refresh both locks with Cargo and check that no unrelated dependency changes slipped in.
2. Set the matching version name and increment the version code in the [Android manifest](android/AndroidManifest.xml). Update the [release links](README.md#install) and [changelog](CHANGELOG.md). Check that [About Lock On](android/src/CatalogTools.java) displays the installed version. Preserve the Android package ID, signing lineage and Windows [installer upgrade identity](packaging/windows.wxs).
3. Use PowerShell 7.3 or later, stable Rust for Windows x64 MSVC, the Windows SDK and C++ build tools. Place WiX 3 in `build/wix311` or supply the directory with `-Wix`. For the APK, follow the [Android setup](android/README.md#build-on-windows).

## Offline files

A clean checkout includes a small sample catalog. For the full offline data, download the Windows portable ZIP from the [latest stable release](https://github.com/tsunsora/lock-on/releases/latest) and extract it to a fresh directory. Copy only `data/catalog.json` and `data/artwork/` into a new `local/` directory at the repository root. Keep the artwork filenames intact. The release catalog has 1,300 cards and 2,219 artwork files.

For a new catalog, use a disposable profile. The Windows executable's `--prepare` option fetches the current gcg-api catalog into the selected data directory. Set `LOCKON_LAB` to a fresh absolute directory first. Run the app with that directory selected and use **Settings → Data & updates → Card database → Download artwork**. Check image coverage, rules and card counts before using those two inputs. Keep profiles and signing materials private.

## Build and test

Run from the repository root with the offline files in place. Use the version in the manifest for output names.

```powershell
cargo fmt --check
cargo fmt --manifest-path android/core/Cargo.toml --check
cargo test --release --locked
cargo test --locked --manifest-path android/core/Cargo.toml -- --include-ignored
cargo build --release --locked
$version = ([xml](Get-Content android/AndroidManifest.xml -Raw)).manifest.versionName
$zip = "./dist/LockOn-$version-windows.zip"
$msi = "./dist/LockOn-$version-windows.msi"
./packaging/package.ps1 -OutputPath $zip
./packaging/msi.ps1 -Zip $zip -OutputPath $msi
```

The [portable packager](packaging/package.ps1) selects artwork by the SHA-256 of each catalog URL. Verify the file list and run the [desktop checks](docs/UI_PLAN.md) on disposable data. Use `msiexec /a` with a new target folder to inspect the MSI. For an unsigned installer, compare all extracted app files with the ZIP by hash. Test installation, shortcuts, upgrade and uninstall in an isolated Windows account.

### App update checks

Run `cargo test --locked --release release::tests::live_github_packages -- --ignored --nocapture` for an online check of both public Windows packages. It downloads and verifies the current MSI and ZIP in a temporary directory without installing them. Run `./android/tests/check-updates.ps1` with a JDK to check Android release selection and download verification. Its desktop JSON test library is hash-checked. Test the real installation flow only on disposable profiles. Include a first upgrade from an older build, a restart with a verified download, cancellation, retry, profile retention and an offline check.

### Windows signing

The default build is unsigned. To sign the installer and its staged executable, pass `-SigningThumbprint` to [msi.ps1](packaging/msi.ps1) with a trusted code-signing certificate and its private key in the Windows Personal store. The script uses CurrentUser by default and accepts `-SigningStore LocalMachine`. It verifies the signatures and timestamps. The portable ZIP stays unchanged.

### Android

Use `./android/build.ps1 -TestProfile -Emulator` to test a full offline APK with a separate app identity. To build the official signed app, the maintainer runs `./android/build.ps1 -Release -Emulator` with the private signing files configured outside version control.

The script reads `keystore.properties` at the repository root. It needs `storeFile`, `storePassword`, `keyAlias`, `keyPassword`, the corresponding `previousStoreFile`, `previousStorePassword`, `previousKeyAlias`, `previousKeyPassword` and `lineageFile`. Keep the signing keys and lineage private. Check the APK with `apksigner` for API 26–27 and 28–36. Compare both signing certificates with the prior release and test an upgrade with disposable decks.

## Publish

1. Create a draft GitHub release for the reviewed commit. Attach the Windows MSI, portable ZIP, signed Android APK and the [compatibility manifest](packaging/lock-on-update.json).
2. Keep the manifest unchanged for older clients. Windows and Android read the latest stable release directly. Use `v<version>` as the tag and name the packages `LockOn-<version>-windows.msi`, `LockOn-<version>-windows.zip` and `LockOn-<version>-android.apk`. Each file needs GitHub’s `sha256:` digest. Publish all three together. If portable paths change, check the [updater file list](src/update_install.ps1) in the previous version.
3. Include installation, backup, signing and data attribution information. Compare the uploaded sizes and SHA-256 hashes with the local files.
4. Publish the approved release as Latest. Verify the tag, download all four assets and compare hashes again. Check the [Latest compatibility feed](https://github.com/tsunsora/lock-on/releases/latest/download/lock-on-update.json) separately.

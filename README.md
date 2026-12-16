<div align="center">

<img src="assets/lock-on.png" width="112" alt="Lock On app icon">

# Lock On

### A Gundam Card Game deck builder for Windows and Android

Build decks, test opening hands, and keep your phone and computer in sync over your own Wi-Fi.<br>
No account, no cloud server, no ads.

[![Latest release](https://img.shields.io/github/v/release/tsunsora/lock-on?style=for-the-badge&label=Release&labelColor=1d2457&color=3ddbd9)](https://github.com/tsunsora/lock-on/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/tsunsora/lock-on/total?style=for-the-badge&label=Downloads&labelColor=1d2457&color=3b82f6)](https://github.com/tsunsora/lock-on/releases)
[![Platforms](https://img.shields.io/badge/Windows%20%C2%B7%20Android-4f8cff?style=for-the-badge&label=Platforms&labelColor=1d2457)](#install)

[![Rust](https://img.shields.io/badge/Rust-2024-b7410e?style=flat-square&logo=rust&logoColor=white)](Cargo.toml)
[![Slint](https://img.shields.io/badge/Windows-Slint-2370c0?style=flat-square)](src/ui.rs)
[![Android](https://img.shields.io/badge/Android-Rust%20%2B%20Java-16754c?style=flat-square&logo=android&logoColor=white)](android/README.md)

**[Install](#install)** · **[Using Lock On](#using-lock-on)** · **[Build from source](#build-from-source)** · **[Changelog](CHANGELOG.md)** · **[Report an issue](https://github.com/tsunsora/lock-on/issues)**

</div>

## Install

Choose a download from [GitHub Releases](https://github.com/tsunsora/lock-on/releases/latest). The Windows and Android releases include a card database and artwork for offline use.

| Platform | Download for 26.12.38 | How to run it |
| --- | --- | --- |
| Windows x64 | [Installer (.msi)](https://github.com/tsunsora/lock-on/releases/download/v26.12.38/LockOn-26.12.38-windows.msi) | Close Lock On and run the installer from your Windows account. |
| Windows x64 | [Portable (.zip)](https://github.com/tsunsora/lock-on/releases/download/v26.12.38/LockOn-26.12.38-windows.zip) | Extract the entire folder somewhere writable, then open **Lock On.exe**. |
| Android 8 and later | [Signed APK](https://github.com/tsunsora/lock-on/releases/download/v26.12.38/LockOn-26.12.38-android.apk) | Install the APK on an ARM64 or x86-64 device. |

**Upgrading from 26.12.20 or earlier?** Install this update manually once. The current Windows builds are unsigned, so Windows may show a SmartScreen warning.

Starting in 26.12.21, open **Settings → Data & updates → App updates** to check for a newer stable GitHub release. Daily checks are on by default. On Windows, choose **Download** and **Restart and update**, or enable **Update automatically** to install on exit. The MSI and portable builds keep their own installation type and profile. Android offers an optional download on unmetered networks and requires confirmation to install. The weekly card database check is separate.

**Upgrading from Lock On Native?** Back up your decks first. Use the same Windows account for an MSI upgrade or install the APK over the existing Android app. For portable upgrades, follow the [profile transfer steps](docs/RUST_MIGRATION.md) before first launch.

**Coming from the Kotlin app?** Keep the old app installed until you verify your decks. Save a backup from **Settings → Data & updates → Back up all decks** and follow the [migration guide](docs/RUST_MIGRATION.md#make-a-safe-copy). A regular backup includes current decks. Older versions stay in the original library.

## Using Lock On

- **Build a deck.** Create a deck in **Decks**, then search by name, card number or effect. Filter by color, cost or type, choose artwork and add cards to the main deck or side.
- **Test a list.** Check deck legality, review the level and cost curves, then practice an opening hand, mulligan and draws.
- **Keep a record.** Organize decks in folders, track match results and compare versions. Restoring a card list keeps your latest notes and match records.
- **Share a deck.** Export a text list, image, QR code or registration sheet. A copy sent through Sync includes notes and tags but omits the folder and match history.
- **Pair devices.** Connect both devices to the same network. Open **Sync** on Android and select the phone on Windows. Compare the six digits on both screens before approving. If discovery fails, use the desktop QR code or address.

Use **Merge** to exchange deck changes. Review conflicts when two devices edit the same deck independently. **Mirroring replaces the receiving library.** Back up both devices first.

## Build from source

The project uses Rust on both platforms. Windows has a Slint interface. Android uses a Rust library with Java views and Android platform services. The [legacy-kotlin branch](https://github.com/tsunsora/lock-on/tree/legacy-kotlin) preserves the previous implementation. Older release tags, including v26.12.19, predate the source migration. Use `main` for the Rust source.

### Windows

Install stable Rust for x64 MSVC, Visual Studio's C++ build tools and the Windows SDK. Run these commands from the repository root.

```powershell
cargo test --locked --release
cargo run --locked --release
```

A fresh build uses the [20-card sample](assets/sample-catalog.json). For the complete database, use **Settings → Data & updates** in the app or [prepare the offline files](RELEASING.md#offline-files) before first launch. The executable is `target/release/lock-on.exe`.

The development build uses `local/` for its data. Packaged builds use the `data/` folder next to the executable. Keep `native-profile/` private because it contains deck history and device pairing credentials.

### Android

The [Android build guide](android/README.md) covers the SDK, NDK, JDK and Rust targets. With those installed, run these commands in PowerShell 7.3 or later. The sample app uses a separate test profile.

```powershell
cargo test --locked --manifest-path android/core/Cargo.toml
./android/build.ps1 -Sample -TestProfile -Emulator
```

### Project map

| Area | Where to start |
| --- | --- |
| Shared Rust logic | [Card and deck models](src/model.rs), [deck rules](src/rules.rs), [backup formats](src/transfer.rs) |
| Windows | [App](src/main.rs), [Slint UI](src/ui.rs), [SQLite storage](src/store.rs), [sync host](src/sync.rs) |
| Android | [Rust library](android/core/src/lib.rs), [Android activity](android/src/MainActivity.java) |
| Development | [Architecture](docs/ARCHITECTURE.md), [UI checks](docs/UI_PLAN.md), [catalog format](docs/CATALOG_FORMAT.md), [packaging](RELEASING.md) |

## Credits

Lock On is an unofficial fan project, unaffiliated with Bandai. Gundam, card text and card images are copyright Bandai. The [card back](assets/gundam-card-back.webp) used on Windows and Android comes from the [official Gundam Card Game play guide](https://www.gundam-gcg.com/en/welcome/playguide.php). Card data comes from [gcg-api](https://gcgapi.com) under the [Open Database License 1.0](https://opendatacommons.org/licenses/odbl/1-0/).

The app uses [Quicksand](licenses/Quicksand-OFL.txt), [Lucide icons](licenses/Lucide-ISC.txt), [material-colors](licenses/material-colors-MIT.txt) and [WebP](licenses/libwebp-LICENSE.txt).

## 👀 Visitors

<div align="center">

[![Lock On visitor counter](https://count.getloli.com/@tsunsora-lock-on?theme=rule34&padding=8&offset=0&align=top&scale=1&pixelated=1&darkmode=auto)](https://count.getloli.com/)

<sub>Powered by [Moe Counter](https://github.com/journey-ad/Moe-Counter). This counts README image requests, not unique visitors; GitHub image caching can affect the total.</sub>

</div>

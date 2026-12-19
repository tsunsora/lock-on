<div align="center">

<img src="assets/lock-on.png" width="112" alt="Lock On app icon">

# Lock On

### A Gundam Card Game deck builder for Windows and Android

Build decks, test opening hands, and keep your phone and computer in sync over your own Wi-Fi.<br>
No account, no cloud server, no ads.

[![Latest release](https://img.shields.io/github/v/release/tsunsora/lock-on?style=for-the-badge&label=Release&labelColor=1d2457&color=3ddbd9)](https://github.com/tsunsora/lock-on/releases/latest)

**[Install](#install)** · **[Using Lock On](#using-lock-on)** · **[Build from source](#build-from-source)** · **[Changelog](CHANGELOG.md)** · **[Report an issue](https://github.com/tsunsora/lock-on/issues)**

</div>

## Install

Choose a download from [GitHub Releases](https://github.com/tsunsora/lock-on/releases/latest). The Windows and Android releases include a card database and artwork for offline use.

| Platform | Download for 26.12.57 | How to run it |
| --- | --- | --- |
| Windows x64 | [Setup (.exe)](https://github.com/tsunsora/lock-on/releases/download/v26.12.57/LockOn-26.12.57-setup.exe) | Recommended for Windows 10 version 1809 or later. Install, update or repair Lock On in one window. |
| Windows x64 | [Windows Installer (.msi)](https://github.com/tsunsora/lock-on/releases/download/v26.12.57/LockOn-26.12.57-windows.msi) | Use the classic Windows Installer wizard. This package also powers in-app updates. |
| Windows x64 | [Portable (.zip)](https://github.com/tsunsora/lock-on/releases/download/v26.12.57/LockOn-26.12.57-windows.zip) | Extract the entire folder somewhere writable, then open **Lock On.exe**. |
| Android 8 and later | [Signed APK](https://github.com/tsunsora/lock-on/releases/download/v26.12.57/LockOn-26.12.57-android.apk) | Install the APK on an ARM64 or x86-64 device. |

The setup EXE includes the MSI. You only need one installer. Close Lock On before starting. On a fresh install, choose a folder and an optional desktop shortcut. Updates keep your installation folder.

Windows builds are unsigned. Windows may show a SmartScreen warning.

### Updates and backups

Check for a stable release under **Settings → Data & updates → App updates** on Windows or **Settings → Data → App updates** on Android. Daily checks are on by default. Card database updates run on a separate weekly schedule.

- **Windows** keeps your installation type and profile. Removing the desktop shortcut leaves it off on subsequent updates. Choose **Download**, then **Restart and update**, or enable **Update automatically** to install on exit.
- **Android** can download updates on unmetered networks. Confirm installation when Android prompts you.

Before moving to another device or replacing a portable installation, [back up your decks and transfer your profile](docs/RUST_MIGRATION.md). Keep the original until you’ve checked your decks.

## Using Lock On

- **Build a deck.** Create a deck in **Decks**, then search by name, card number or effect. Filter by color, cost or type, choose artwork and add cards to the main deck or side.
- **Test a list.** Check deck legality, review the level and cost curves, then practice an opening hand, mulligan and draws.
- **Keep a record.** Organize decks in folders, track match results and compare versions. Restoring a card list keeps your latest notes and match records.
- **Share a deck.** Choose **More → Export** on phones or **Export** in the deck pane on larger screens. Share a text list, image or QR code, or print a registration sheet. A copy sent through Sync includes notes and tags but omits the folder and match history.
- **Pair devices.** Connect both devices to the same network. Open **Sync** on Android and select the phone on Windows. Compare the six digits on both screens before approving. If discovery fails, use the desktop QR code or address.

Use **Merge** to exchange deck changes. Review conflicts when two devices edit the same deck independently. **Mirroring replaces the receiving library.** Back up both devices first.

## Build from source

Windows and Android share Rust code for deck rules, card data and backups. Windows uses Slint. Android uses Java views and platform services backed by a Rust library.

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

Windows headings use Lock On UI, a [Quicksand](licenses/Quicksand-OFL.txt) variant with small adjustments at the baseline. Android and exported images use the original Quicksand font. The app also uses [Lucide icons](licenses/Lucide-ISC.txt), [material-colors](licenses/material-colors-MIT.txt) and [WebP](licenses/libwebp-LICENSE.txt).

## 👀 Visitors

<div align="center">

[![Lock On visitor counter](https://count.getloli.com/@tsunsora-lock-on?theme=rule34&padding=8&offset=0&align=top&scale=1&pixelated=1&darkmode=auto)](https://count.getloli.com/)

<sub>Powered by [Moe Counter](https://github.com/journey-ad/Moe-Counter). The counter tracks image requests. GitHub caches images, so the total can differ from the number of visitors.</sub>

</div>

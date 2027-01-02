# Lock On for Android

[Download the Android APK](https://github.com/tsunsora/lock-on/releases/latest) for Android 8 and later on ARM64 and x86-64. Install updates over the existing app to keep your decks. When changing devices, [back up your library](../docs/RUST_MIGRATION.md#make-a-safe-copy) first. See the [Windows build and project overview](../README.md).

## Using Lock On

- **Decks** opens the library. Tap the heading to pick or manage a folder. Use the paired arrows beside search to sort decks. The adjacent layout button switches between single covers and a compact list. Your choice is saved. Hold a deck to move it into a folder. The first launch includes a tour, available again under **Settings → General**.
- **Cards** is the standalone catalog. Search by name, effect or card number just above the bottom navigation. The match count stays visible as you type. Use the color swatches or **Types** to narrow results. Tap the sliders for stat ranges, sets, rarities and traits. Short landscape windows put these controls beside the cards. The results update while the sheet is open. Tap artwork for details.
- Open a deck for **Deck**, **Add cards** and **More**. Pick **Main** or **Side** before adding a card. On phones, Deck and Add cards share this choice for each deck. When the keyboard is open, the destination appears beside the result count. Tap the palette to follow compatible deck colors. Checks mark only the colors you choose yourself. The sliders highlight only when you set additional filters. Tap **Add**, then use − and + to change the quantity. Hold the Deck tab to switch layouts. **Settings → Editor** can change the order and pin Analysis and Test. Wide screens show the catalog beside the editor. The left selector controls where new copies go. The right selector controls which cards you see. Drag the divider to resize the panels.
- Tap the active **Decks** or **Cards** tab to return to the first row. In the phone editor, the same works for **Deck** and **Add cards**.
- After deleting a deck or moving it from the library, tap **Undo** in the notification to reverse the change. Tap **×** to dismiss it. You can still recover the most recent deletion from the library heading menu under **Undo last deletion**, even when the library is empty.
- Android opens one deck at a time. Go back to **Decks** to choose another. Main groups cards by type, then sorts by level, cost and card number. Side sorts by level and card number. Changing the sort in **Cards** or **Add cards** leaves your deck in that order.
- **Edit as text** keeps unfinished edits for each deck while the app is running, including when you switch tabs or rotate the screen. Review changes and apply them to save the deck. Undo edits discards the draft.
- In **Matches**, leave the turn order blank if you do not know it. Tap the selected order again to clear it before logging a result.
- Restoring an earlier list keeps the current name, folder, tags, notes, cover and match results.
- Open a card in Cards or the editor to read each ability with its cost and turn limit. Scroll down for traits, zones, link and set information. If a card has corrected rules, the printed wording follows the current text.
- Choose a printing for the deck, the side deck or both. You can preview art before adding the first copy. Tap the artwork in details to enlarge it. Drag a finger over the card to tilt it and release to let it settle. Tap outside or use Back to return. Choose **Settings → Theme → Animations → Reduced** to keep it still.
- Tap the deck name or cover to edit details. Tap the count and status area to see any issues. **Draft** means the deck only needs more cards. Open **More → Manage deck** for folders, duplication and deletion. Under **More**, open **Analysis** for deck composition and expand **Links** to see which units still need a matching pilot or **Test** to draw an opening hand, mulligan, set shields and practice draws. Matches and Versions are also available here.
- Choose **More → Export** to copy, save or share a list, image or QR code, or print a registration sheet. Tap an image or QR preview to enlarge it. Use **More → Edit as text** to edit the list. Wide screens put these tools in the deck pane and **Manage deck** in the header. To import another deck, choose **New deck → Import a list**, or open the menu on the library heading and select **Import deck**.
- The bottom bar extends behind the Android navigation controls. Select **Settings → Theme → Animations → Reduced** to turn off screen and popup transitions. A check marks the current choice in popups. Tap outside or use Back to keep it.
- Use **Settings → General → Open on** to choose your start screen. Choose a preset, **System** or a custom accent in **Settings → Theme → Theme color**.
- In **Settings → Data → Card list**, choose **Update card list** to review the latest list from gcg-api or **Download artwork** to save missing images for offline use. You can also import a list from a file or HTTPS link, export the current list as JSON, or restore the list included with the app. Review a replacement before tapping **Install**. To save decks, use **Backups & migration**.
- **Settings → Data → Updates → Lock On** checks for a newer stable GitHub release. Daily checks are on by default. Downloads are manual unless you enable automatic downloads on unmetered networks. Tap **Install update** and confirm in Android. If Android opens the per-app install permission, allow Lock On as a source, return and tap **Install update** again. If the update option is missing, install the latest APK manually.
- **Sync** connects to a Windows host on the local network. Open Sync on the phone and select it on the computer to receive a pairing invitation. You can also choose a nearby computer, **Scan QR code** or **Pair manually**. Compare the six digits on both devices before approving. Lock On pins the host certificate and protects pairing credentials using Android Keystore. Open Sync manually to merge or check incoming requests. Sending a copy omits the folder and match history. The copy still includes notes and tags. Mirroring can replace data on the receiving device. Use disposable profiles for testing.

## Backups and upgrades

Read the [backup and transfer guide](../docs/RUST_MIGRATION.md). From **Settings → Data → Backups & migration**, use a regular JSON backup for active decks or a private archive for history. Import once. Repeated imports add copies. **Save private archive** includes subsequent edits. **Save an original archive** retrieves the unchanged imported file. Private archives contain deleted data and are unencrypted. Keep an independent copy outside the app.

The [Rust core](core/src/lib.rs) shares Windows models, rules, list and backup formats, catalog parsing and practice logic. The [Android activity](src/MainActivity.java) uses a serial JNI queue and a [private SQLite journal](src/LibraryJournal.java). Upgrading reads an earlier single deck, v1 or v2 library and leaves the old data in place. The first successful commit completes migration. Older versions cannot read later changes, so export a backup before downgrading. Import files and combined active deck backups are limited to 32 MiB. The encoded history limit is 64 MiB. Unknown cards or incompatible decks may open read-only.

## Build on Windows

The Android app uses a [Rust library](core/Cargo.toml) and Java views. The [build script](build.ps1) compiles the library for each selected CPU architecture and assembles the APK with the Android SDK.

Install PowerShell 7.3 or later, Rust stable, JDK 21, Android SDK platform 36, build tools 36.0.0 and NDK 28.2.13676358. Set `JAVA_HOME` to your JDK directory and `ANDROID_HOME` to the SDK directory. You can also pass `-Sdk` or set `sdk.dir` in an untracked `local.properties` at the repository root.

### Try the bundled sample

Run these commands in PowerShell 7 from the repository root. The test app has its own package ID, `app.lockon.rustlab.qa`, so it can run alongside the official release. This build uses the [sample catalog](../assets/sample-catalog.json) and a debug key.

```powershell
rustup target add aarch64-linux-android x86_64-linux-android
cargo test --manifest-path android/core/Cargo.toml --locked
./android/build.ps1 -Sample -TestProfile -Emulator
```

The test command also runs the deck-core unit tests with the Android lockfile and features. The script verifies the APK signature and prints the output path. The first build writes `android/out/Lock-On-QA.apk`. Later builds preserve that file and write a new APK under a unique subdirectory in `android/out/`. Use the path printed by the current build. Omit `-Emulator` for an ARM64-only APK.

### Full catalog and releases

For the full offline build, [prepare the offline files](../RELEASING.md#offline-files) in `local/catalog.json` and the `local/artwork/` cache at the repository root, then omit `-Sample`. Use a fresh test profile when switching catalogs because decks reference specific card IDs. The additional catalog test expects the 1,300-card release catalog and runs with `cargo test --manifest-path android/core/Cargo.toml --locked -- --include-ignored`.

Official APKs use `app.lockon.rustlab` and the existing signing lineage. See the [release guide](../RELEASING.md) for release builds. Keep signing files and build outputs outside version control.

Contains data from gcg-api (https://gcgapi.com), made available under the Open Database License (ODbL) v1.0. Unaffiliated with Bandai. Card images and text are copyright Bandai.

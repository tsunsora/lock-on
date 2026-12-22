# Lock On architecture

[Windows](../src/main.rs) and [Android](../android/core/src/lib.rs) share Rust modules for catalog parsing, card search, deck rules, practice hands, lists and backup validation. The Android library imports the same files from [src](../src) and exposes the operations through JNI. Its [Java activity](../android/src/MainActivity.java) owns Android views, permissions, file pickers and lifecycle events. The Windows UI uses [Slint](../src/ui.rs) with a [native window](../src/window.rs).

## Local storage

- Windows opens a SQLite database in `native-profile/native.sqlite` under the active data directory. [Store](../src/store.rs) tracks revisions, parent links, settings and paired devices. A successful edit updates the cached record after commit if its generation and folder still match. A stale generation or a structural change triggers a library reload. The desktop app loads the installed catalog and uses a separate disk cache for artwork.
- The [Windows window state](../src/window/placement.rs) is stored under `appWindow` in the local profile database. On exit, including for in-app updates, the app saves the normal client size in logical pixels, the outer window position in signed desktop pixels and the maximized flag. Older profiles keep their saved size. If the saved title bar is off screen, Windows chooses a new position. The record stays out of backups and sync.
- Android stores private app data with atomic file updates. [History](../android/core/src/history.rs) manages deck revisions. The activity sends edits through a serial JNI queue and saves the validated journal. Opening another deck replaces the Android editor and stores the selected deck ID in private preferences. The next full save records the current selection and clears the preference. Startup falls back to the saved index when the ID is missing or no longer valid.
- The [catalog format](CATALOG_FORMAT.md) describes cards, printings and optional rulesets. Both apps can start with the bundled sample. The full release adds the card catalog and artwork for offline use.
- [Rules](../src/rules.rs) check decks against the selected ruleset. [Transfer validation](../src/transfer.rs) also allows incomplete decks and unknown card numbers so a saved list can move between different catalogs.

### Resetting a local profile

After explicit confirmation, Windows stops sync and skips the usual window save and install-on-exit. [Reset](../src/reset.rs) preserves the installed catalog, bundled artwork and separately saved files. [Store](../src/store.rs) clears revision edges, revisions, peers and configuration in one transaction, including the old pairing keys. It creates a new device ID in that transaction to prevent an automatic import from an older Rust profile. A reset sends no deck deletions to peers. Android asks the OS to clear this app's own data. Both platforms close the app and start fresh on the next launch.

## Versions

A revision holds a deck snapshot, a revision ID, the device that made it and its parent IDs. The parent links establish ordering across devices. A head is a revision with no successor. A deletion also has a revision, so an older copy can recognize it.

When separate devices edit the same version independently, both new heads remain available for review. Resolving a conflict creates a revision referencing the reviewed heads. If the heads change while the user is comparing versions, the app requires another review. Match records are combined by ID. Restoring an earlier card list keeps the current metadata and match records.

## Local network

The [Windows sync host](../src/sync.rs) listens for HTTPS requests on an available port from 53340 through 53349. Discovery uses the `_lockon._tcp.local.` service. Android can select a nearby computer, scan a QR code or enter the address manually. While Sync is open, the [Android client](../android/src/SyncTools.java) can also receive a desktop invitation. Both participants compare the displayed digits before confirming. See [Android transport](../android/src/SyncTransport.java) and [key storage](../android/src/SyncKeys.java).

| Operation | What changes |
| --- | --- |
| Send a copy | The recipient gets a separate deck. Notes and tags travel with the cards. The source folder and match history stay behind. |
| Merge | The peers exchange deck revisions in batches. Independent edits can require conflict review. Each device keeps its catalog. |
| Mirror | The receiving library is replaced by the sender's library. Back up both devices first. |

## Backup and recovery

A regular JSON backup carries current active decks. The private migration archive also includes history, deleted versions and conflicting revisions. Neither is a substitute for keeping pairing credentials private. The [migration guide](RUST_MIGRATION.md) covers importing each format and verifying the result. The [fixtures](../fixtures) contain synthetic examples for compatibility tests.

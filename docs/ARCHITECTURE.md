# Lock On architecture

[Windows](../src/main.rs) and [Android](../android/core/src/lib.rs) use [deck-core](../deck-core/src/lib.rs) for catalog parsing, search, deck rules, abilities, practice hands, list and image exports, backup validation and revision fingerprints. Each app supplies its list ordering and import checks. Windows keeps its display preferences and palette separate from the catalog. Android exposes operations through JNI. Its [Java activity](../android/src/MainActivity.java) owns Android views, permissions, file pickers and lifecycle events. The Windows UI uses [Slint](../ui/app.slint) with a [native window](../src/window.rs).

## Windows interface

[Startup](../src/main.rs) opens the profile and creates the main window. [Event wiring](../src/events.rs) connects Slint callbacks to [commands](../src/actions.rs), [navigation and tabs](../src/navigation.rs) and [deck editing](../src/editing.rs). [Rendering](../src/render.rs) builds the models that Slint displays.

[The build script](../build.rs) compiles [app.slint](../ui/app.slint) and embeds its images and font. The window owns navigation, shared focus and overlapping panels. It imports the [theme](../ui/theme.slint), [shared controls](../ui/controls.slint) and [screen components](../ui/), including the [empty library](../ui/empty-library.slint), [practice hand](../ui/practice.slint) and [welcome tour](../ui/tour.slint).

## Local storage

- Windows opens a SQLite database in `native-profile/native.sqlite` under the active data directory. [Store](../src/store.rs) tracks revisions, parent links, settings and paired devices. A successful edit updates the cached record after commit if its generation and folder still match. A stale generation or a structural change triggers a library reload. The desktop app loads the installed catalog and uses a separate disk cache for artwork.
- The [Windows window state](../src/window/placement.rs) is stored under `appWindow` in the local profile database. On exit, including for in-app updates, the app saves the normal client size in logical pixels, the outer window position in signed desktop pixels and the maximized flag. Older profiles keep their saved size. If the saved title bar is off screen, Windows chooses a new position. The record stays out of backups and sync.
- The Windows connection builds a temporary index of revision heads at startup. Triggers maintain it in the same transaction as each revision and parent link. This relies on the single profile writer and append-only graph. Reset clears the graph and index together.
- Android sends edits through a serial JNI queue. [History](../android/core/src/history.rs) keeps prior snapshots immutable except for the last unpublished group of quantity edits. [Rust](../android/core/src/journal.rs) validates the changed snapshot and accounts for the exact encoded size of the history and active backup. [LibraryJournal](../android/src/LibraryJournal.java) commits the new or amended revisions, metadata, selected index, settings and catalog path together in private SQLite storage. Large records span multiple rows for Android cursor compatibility. After a failed write the activity reloads the last commit.
- First launch after upgrade reads the previous private library and leaves the old files intact. Only a successful initial transaction makes the new database authoritative. Older app versions cannot see subsequent edits. Opening another deck records its ID and the current commit generation in private preferences. A later commit invalidates the hint. Startup uses the saved index when the hint is missing, stale or no longer valid.
- The [catalog format](CATALOG_FORMAT.md) describes cards, printings and optional rulesets. Both apps can start with the bundled sample. The full release adds the card catalog and artwork for offline use.
- [Rules](../deck-core/src/rules.rs) check decks against the selected ruleset. [Transfer validation](../deck-core/src/transfer.rs) also allows incomplete decks and unknown card numbers so a saved list can move between different catalogs.

### Browsing and editing

Windows caches library row summaries for the current library and catalog. The first search prepares the searchable fields. Android's [catalog page cache](../android/src/CatalogPages.java) runs on the serial JNI worker. When it has a complete set of card tiles, a search or sort can reuse them in the order returned by Rust. Even a cache hit rebinds the query so subsequent edits use the visible filters. Mutations invalidate the cached pages.

Practice checks the Main count and expanded card number size before shuffling. Both clients cap the pile at 5,000 cards and 32 MiB of card numbers. Larger decks remain available for backup and editing.

### Resetting a local profile

After explicit confirmation, Windows stops sync and skips the usual window save and install-on-exit. [Reset](../src/reset.rs) preserves the installed catalog, bundled artwork and separately saved files. [Store](../src/store.rs) clears revision edges, revisions, peers and configuration in one transaction, including the old pairing keys. It creates a new device ID in that transaction to prevent an automatic import from an older Rust profile. A reset sends no deck deletions to peers. Android asks the OS to clear this app's own data. Both platforms close the app and start fresh on the next launch.

## Versions

A revision holds a deck snapshot, a revision ID, the device that made it and its parent IDs. The parent links establish ordering across devices. A head is a revision with no successor. A deletion also has a revision, so an older copy can recognize it.

When separate devices edit the same version independently, both new heads remain available for review. Resolving a conflict creates a revision referencing the reviewed heads. If the heads change while the user is comparing versions, the app requires another review. Match records are combined by ID. Restoring an earlier card list keeps the current metadata and match records.

Windows reuses the version list during selection. Android loads [32 summaries at a time](../android/core/src/versions.rs) and fetches extra comparisons and confirmation details for the selected revision. Each request checks the original deck ID and ordered heads. Windows also checks the previous snapshot before saving because an unpublished autosave can change without changing its ID. Both clients compare card counts and artwork by section and card number.

## Local network

The [Windows sync host](../src/sync.rs) listens for HTTPS requests on an available port from 53340 through 53349. Discovery uses the `_lockon._tcp.local.` service. Android can select a nearby computer, scan a QR code or enter the address manually. While Sync is open, the [Android client](../android/src/SyncTools.java) can also receive a desktop invitation. Both participants compare the displayed digits before confirming. See [Android transport](../android/src/SyncTransport.java) and [key storage](../android/src/SyncKeys.java).

| Operation | What changes |
| --- | --- |
| Send a copy | The recipient gets a separate deck. Notes and tags travel with the cards. The source folder and match history stay behind. |
| Merge | The peers exchange deck revisions in batches. Independent edits can require conflict review. Each device keeps its catalog. |
| Mirror | The receiving library is replaced by the sender's library. Back up both devices first. |

On Android, select the paired computer and use **Receive deck copies** for a Windows send, or **Check computer requests** for a Windows merge or replacement. Selecting a nearby phone in Windows Send decks starts pairing first. Both devices still ask before saving copies. If Windows has forgotten the phone, open Sync on the phone and invite it again from Windows, or pair using the current QR code or address and code.

The phone checks a pending offer's ID again before accepting copies, starting a merge or applying the computer's library. The computer also checks a requested replacement before and after its approval dialog. Canceling stops a pending request. It cannot undo changes already saved. If the final acknowledgement fails, check both devices before resending copies.

When both peers support [incremental merge](../android/src/SyncMerge.java), they compare fingerprints of complete revisions, including parents and snapshot extensions. The [host](../src/store/merge.rs) identifies missing rows in each direction. Both peers recheck requested rows before sending them in journal order. A retry compares the actual histories again, so a missed acknowledgement or restored profile needs no saved checkpoint. Preparing the comparison still scans both histories. Older peers and oversized comparisons use full replay. Mirror always requires the complete source graph.

## Backup and recovery

A regular JSON backup carries current active decks. The private migration archive also includes history, deleted versions and conflicting revisions. Neither is a substitute for keeping pairing credentials private. The [migration guide](RUST_MIGRATION.md) covers importing each format and verifying the result. The [fixtures](../fixtures) contain synthetic examples for compatibility tests.

Producing a private archive ends any open autosave group. Later edits get new revision IDs so a second device can restore the archive and merge even if the original device kept editing before its first sync. Android passes encoded history through Java during export, full replay and mirroring to preserve numeric extension fields.

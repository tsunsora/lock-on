# Moving Lock On decks to Rust

The [current Windows and Android apps](https://github.com/tsunsora/lock-on/releases/latest) use Rust and the name Lock On. Both keep the profile locations used by Lock On Native 26.12.16. The older Kotlin apps use separate storage. Keep the old apps and backups until you verify your decks.

**Moving from Kotlin 26.12.14?** Start with [Make a safe copy](#make-a-safe-copy). A standard JSON backup carries the current snapshot of each visible deck. Earlier versions, deletions and unresolved alternatives stay on the original device.

**Already using Rust?** Install the new Android APK over Lock On Native or the published Lab preview. On Windows, close the app and back up your existing folder. If you installed with the MSI, run the new MSI for the same Windows account. If you use the ZIP, extract the new ZIP separately and copy the previous data/native-profile into its data folder before first launch. Keep the old folder and run one copy at a time. Never overwrite an existing profile.

## Preserve history with a private archive

Use these steps only if you have a private migration archive or your app offers that export. Kotlin 26.12.14 provides regular backups. Keep the original installation for history.

Finish edits and let any sync complete. On each compatible source device choose **Settings → Data & updates → Private migration archive → Save** (on narrow screens choose **Data**). Save files separately and privately. The unencrypted archive includes deleted decks, prior versions, conflict branches, origin IDs, empty folders, synchronized preferences and the catalog with printing metadata. Artwork bytes, local layout and tab state, update endpoints, peer credentials and cursors stay local. The exporter writes older snapshots using current defaults and puts parents before children.

**Choose one import method per destination.** Importing the regular backup as well as the archive duplicates decks. Both Rust readers accept files up to 32 MiB. Android also limits its combined active library to 32 MiB. Keep larger files intact for a future import.

### Windows

Extract the Windows ZIP. On 26.12.16, use the executable name `Lock On Native.exe` in the command below. From PowerShell in the extracted folder, use a new destination whose parent exists. For example, with the archive in Downloads, run

```powershell
& ".\Lock On.exe" --migrate "$HOME\Downloads\lock-on-archive.json" "$HOME\Lock On Migrated" | Out-Null
if ($LASTEXITCODE -ne 0) { throw "Migration failed. Check data\error.log and keep the source archive." }
```

Open the executable in the **new** folder. The importer creates a separate identity, checks the stored revisions, settings, folders and catalog after reopening SQLite, and refuses an existing destination. A failure may leave a private staging directory beside the destination. Keep it private. The new folder uses the archived catalog. To reuse bundled artwork, copy the extracted ZIP’s **data/artwork** directory into the new **data** folder before first launch. Avoid pairing or mirroring during verification.

### Android

Choose **Settings → Backups & migration → Import private archive**. Android adds decks and their revision history, including conflicting branches. Choose **Include settings** to apply the archived catalog and compatible preferences to the entire library. Choose **Decks only** to retain the current setup. Archives must contain an active deck. Unrecognized cards may make a deck read-only.

**Save library with history** exports the current private archive, including later edits. **Save an original archive** retrieves a retained import unchanged. Keep an independent copy outside the app. **Back up all decks** exports active snapshots only.

## Make a safe copy

1. Finish editing. On each Kotlin device, open **Settings → Data & updates → Back up all decks → Save**. Use separate dated filenames for PC and phone. Store these files privately because they contain personal notes and match records.
2. Check each library for **Needs review**. A backup includes only the displayed version of a conflicted deck. Keep the original app available to review every branch. If the devices differ, keep both exports and choose one as the starting library. Importing both can duplicate shared decks.
3. Record the number of decks, empty folders, selected ruleset and card database version. On Windows, you can also close Kotlin and make a private copy of the complete `%APPDATA%\LockOn` directory for recovery. Keep credentials private. On Android, leave `app.lockon` installed with its storage intact.
4. Open the Rust builds alongside Kotlin. Use a separate writable folder on Windows. Lock On for Android uses `app.lockon.rustlab`. Save a backup of any existing Rust decks and note how many examples or local decks are already present.
5. Import the same starting JSON file **once** on each target. Use **Settings → Data & updates → Restore backups as copies → Import** on Windows (**Settings → Import** in 26.12.16) and **Settings → Backups & migration → Import deck backup** on Android. Treat imported decks as independent copies. A second import can add duplicates. Text lists, QR codes and **Send decks** omit some information. Avoid **Take**, **Give** and **Make this device match** during the trial because they can replace a library.

## Check the result before switching

- [ ] Compare the number of new decks with the source count. Restart each build and check again. Check that existing target decks still open.
- [ ] Export the target library to a **new** file. Match each source snapshot to one exported copy, accounting for duplicate names. Ignore file timestamps, new local deck IDs and JSON field order. Compare the fields below, including data the screen cannot edit.
- [ ] Check a deck with the same card in the main and side sections, a resource card, alternate artwork, a cover, a folder, non-English notes and several results. Verify match order and unknown turn order. Test an incomplete deck as well as a legal one.
- [ ] Confirm that the target catalog contains the expected cards and printings. If art or a card is missing, check the exported IDs before editing. A missing image alone does not establish that a printing was lost.
- [ ] Try edits on a test copy. Reopen and export again. Verify that unrelated fields remain intact. Before relying on a return trip, import that export into an isolated Kotlin test profile.

If anything is missing, pause edits and keep both exports. Return to the untouched Kotlin library. To recover changes made only in Rust, use Kotlin’s deck import with the new JSON file in a separate test profile first. Kotlin creates a copy when a deck ID already exists. There is no automatic reconciliation of independently edited copies.

## What travels in version 1

The [backup reader](../src/transfer.rs) and [deck model](../src/model.rs) define the contract. The file identifies itself as `lock-on-backup` with `formatVersion` 1. Each item has a `deckId` and a `snapshot`.

| Data | Transfer and verification |
| --- | --- |
| Deck details | Preserve name, notes, format, tags, assigned folder and cover card. A deck’s format and the app’s selected ruleset are separate. |
| Card entries | Preserve card number, quantity, section and optional printing ID. Side is stored as `CONSIDERING`. Distinguish entries by section and card number. |
| Match log | Preserve each ID, time in milliseconds, win/loss/draw, opponent, nullable went-first value and notes in order. |
| Versions and conflicts | Only the current active snapshot travels. The file omits parent links, other heads, deletion records and sync cursors. Retain the original profile. |
| Folders and settings | Empty folders, catalog selection, rulesets, theme, editor layout, open tabs and other preferences are outside the file. Recreate supported choices separately. |
| Catalog and artwork | Install matching card data separately. The backup contains references. Android can use bundled or imported catalogs. Check the selected printing and artwork cache. |
| Device trust | Keep device identity, tokens, private keys and pairings on their original device. Pair afresh and compare the confirmation code on both screens. |

## Sync after migration

Start with one imported library and merge onto a clean partner. Open **Sync** on Android for pairing and manual merges. Compare the pairing code on both devices. Back up both libraries before mirroring because it replaces destination data.

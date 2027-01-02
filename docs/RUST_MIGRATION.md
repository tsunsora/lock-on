# Back up, transfer and restore Lock On decks

Use a [regular backup](#make-a-safe-copy) for active decks or a [private archive](#preserve-history-with-a-private-archive) to keep revision history. Save each device’s files separately and keep the original library until you verify the result.

## Update an existing installation

Download the [current release](https://github.com/tsunsora/lock-on/releases/latest). On Android, install the new APK over the existing app.

New Windows installations default to `%LOCALAPPDATA%\Programs\Lock On`. If you reinstall after uninstalling, setup can suggest the old Lock On Native folder to reconnect your saved decks.

On Windows, close the app and back up your existing folder. If you installed with the Windows setup EXE or MSI, run the latest setup EXE from the same Windows account. You can do this even if the in-app updater cannot find a newer version. Leave the existing app installed. Updates keep the installation folder because your decks live in its `data/native-profile` directory. This profile also remembers the last window size and whether the app was maximized. You can remove the desktop shortcut without losing access from the Start menu. If you use the ZIP, extract the new ZIP separately and copy the previous `data/native-profile` into its `data` folder before first launch. Keep the old folder and run one copy at a time. Never overwrite an existing profile.

## Preserve history with a private archive

Saving a private archive starts a new version on your next edit. This keeps the exported version available if you restore it on another device and merge the two libraries later.

Finish edits and let any sync complete. Save the archive outside the app.

- On Windows, choose **Settings → Data & updates → Private archive → Save archive**.
- On Android, choose **Settings → Data → Backups & migration → Save private archive**.

Keep archives private. They are unencrypted and can include deleted decks, prior versions, conflicting revisions, folders, synced preferences and the catalog. Artwork files, local layout, open tabs and pairing credentials stay on the device.

**Choose one import method per destination.** Importing the regular backup as well as the archive duplicates decks. Both Rust readers accept files up to 32 MiB. Android also limits its combined active library to 32 MiB. Keep larger files intact for a future import.

### Windows

Choose **Settings → Data & updates → Restore private archive → Restore**, review the decks and select **Restore copies**. Windows adds the decks, folders and revision history beside your current library. Your settings and card list stay the same.

To start a separate installation that also uses the archived settings and catalog, extract the Windows portable ZIP and open PowerShell in the extracted folder. Choose a new destination whose parent already exists. This example reads the archive from Downloads and creates a separate installation.

```powershell
& ".\Lock On.exe" --migrate "$HOME\Downloads\lock-on-archive.json" "$HOME\Lock On Migrated" | Out-Null
if ($LASTEXITCODE -ne 0) { throw "Migration failed. Check data\error.log and keep the source archive." }
```

Open the executable in the **new** folder. The importer creates a separate identity, checks the stored revisions, settings, folders and catalog after reopening SQLite, and refuses an existing destination. A failure may leave a private staging directory beside the destination. Keep it private. The new folder uses the archived catalog. To reuse bundled artwork, copy the extracted ZIP’s **data/artwork** directory into the new **data** folder before first launch. Avoid pairing or mirroring during verification.

### Android

Choose **Settings → Data → Backups & migration → Import private archive**. Android adds decks and their revision history, including conflicting branches. Choose **Include settings** to apply the archived catalog and compatible preferences to the entire library. Choose **Decks only** to retain the current setup. Archives must contain an active deck. Unrecognized cards may make a deck read-only.

**Save private archive** exports the current private archive, including later edits. **Save an original archive** retrieves a retained import unchanged. Keep an independent copy outside the app. **Back up all decks** exports active snapshots only.

## Make a safe copy

1. Finish editing and check for decks that need review. A regular backup saves only the displayed version of each active deck. Save a private archive first if you need other versions.
2. Choose **Back up all decks** under **Settings → Data & updates** on Windows or **Settings → Data → Backups & migration** on Android. Use separate dated filenames for each device. Keep these files private because they contain notes and match records.
3. Record the source and destination deck counts, folders, selected ruleset and database version. Back up the destination before importing.
4. Import the starting JSON file **once**. On Windows, use **Settings → Data & updates → Restore backups as copies → Import**. On Android, use **Settings → Data → Backups & migration → Import deck backup**. Each import adds independent copies. Avoid mirroring while checking the result.

If you’re moving from the Kotlin app, export from the original installation first. It uses a separate profile. For recovery, keep the original Android app (`app.lockon`) installed or close the Windows app and keep a private copy of `%APPDATA%\LockOn`.

## Check the result before switching

- [ ] Compare the number of new decks with the source count. Restart each build and check again. Check that existing target decks still open.
- [ ] Export the target library to a **new** file. Match each source snapshot to one exported copy, accounting for duplicate names. Ignore file timestamps, new local deck IDs and JSON field order. Compare the fields below, including data the screen cannot edit.
- [ ] Check a deck with the same card in the main and side sections, a resource card, alternate artwork, a cover, a folder, non-English notes and several results. Verify match order and unknown turn order. Test an incomplete deck as well as a legal one.
- [ ] Confirm that the target catalog contains the expected cards and printings. If art or a card is missing, check the exported IDs before editing. A missing image alone does not establish that a printing was lost.
- [ ] Try edits on a test copy. Reopen and export again. Verify that unrelated fields remain intact.

If anything is missing, pause edits and keep both exports. Check the original library before importing again. Independently edited copies do not reconcile automatically.

## What travels in version 1

The [backup reader](../deck-core/src/transfer.rs) and [deck model](../deck-core/src/model.rs) define the contract. The file identifies itself as `lock-on-backup` with `formatVersion` 1. Each item has a `deckId` and a `snapshot`.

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

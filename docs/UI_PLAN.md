# Checking the Lock On interface

Use the [screen map](UX_MAP.md) and [UX rules](UX_RULES.md) when changing a workflow. Check each platform against its [Windows](../README.md#using-lock-on) or [Android](../android/README.md#using-lock-on) controls.

## Interface sources

The [Slint components](../src/ui.rs) define the desktop layout. [Window integration](../src/window.rs) handles the Windows title bar, icon and native events. [Grid](../src/grid.rs) reuses card rows while [artwork](../src/art.rs) caches previews. [Background artwork loading](../src/view_art.rs) tracks the current page and card selection separately. The [assets](../assets) directory holds the app icons, outline icons, Quicksand font, sample cards and rulesets. Android uses [platform views](../android/src) backed by the [Rust core](../android/core/src).

## Shared icons

Compare the [SVGs](../assets) at toolbar size on light and dark surfaces. Keep a visible gap between the four squares in Grid and inside both circles in Filters. Check that the arrow and label in each sort menu change tint together. In Sync, select and clear a folder. Its name and count must stay put with only one checkmark when selected.

On Windows, hover over the icon buttons and check their labels. Inspect the close button on a moving deck tab, the folder menu and the quick filters at fractional display scales. On Android, check the search hints, dropdown arrows, current deck and both card viewer close controls at 320 dp. The inspector should show a single close mark.

## Windows walkthroughs

Build with `cargo build --locked --release`. For a full walkthrough, [prepare the offline files](../RELEASING.md#offline-files). Run each command with a separate scratch directory containing a copy of `catalog.json` and `artwork/`. Set `LOCKON_LAB` to that directory's absolute path for the current PowerShell session. Test modes load the six [fixture decks](../fixtures/seed.json) by default. Launching the app normally creates an empty library on first use.

To check window restoration, launch without arguments in one scratch profile. Resize the window, close it and reopen it. Verify the client size, then maximize and relaunch. Restore Down should return to the earlier size. Repeat after minimizing from both states, changing the app text size, and opening the same profile with an updated executable. Check display scaling separately with `SLINT_SCALE_FACTOR=1.25`. The walkthrough modes below use their own dimensions.

| Arguments to `target/release/lock-on.exe` | Checks |
| --- | --- |
| `--verify` | Text lists, editor, artwork after rapid navigation and printing changes, preferences, tabs, imports, backups, folder Undo, history, match records, export and sync selection. Look for `native-review/checks.txt` and a zero exit code. |
| `--review` | Capture the 1320 × 828 desktop walkthrough. Includes a simulated app download, resting and hovered cards in the first row, deck grid hover and the purple filter. |
| `--review --wide` | Capture the same screens at 1909 × 1010. Inspect the library header, rounded corners and spacing in the gallery. |
| `--review --small` | Capture the 990 × 680 compact layout in light mode. Set `SLINT_SCALE_FACTOR=1.5` to test 150% display scaling. |
| `--review --settings-review` | Start with a clean scratch profile. Check pointer and keyboard choices, Escape, rename validation, light and dark themes, the custom color field, zoom, motion, deck defaults, update switches, backup files and reset cancellation. Look for `settings-checks.txt`. The review supplies file destinations in the scratch directory. Add `--check-release` to check GitHub for updates without installing anything. |
| `--review --tab-review` | In a fresh scratch profile check `tabs-opening.png`, `tabs-switch.png`, `tabs-selected.png`, `tabs-closing.png` and `tabs-closed.png`. The selected deck should have a tinted background and accent text with no underline, including during switches. Verify closing an inactive tab, closing the last one, cycling, rapid reversals and Reduced Motion in `tab-checks.txt`. Repeat with `--small` for horizontal overflow and `--wide` for the wider strip. |
| `--review --resize-review` | Run on its own so other test windows don’t interrupt the drag. The walkthrough moves the editor divider between its limits. Check `gauge-full.png`, `gauge-half.png`, `gauge-over.png` and `gauge-empty.png` for the correct fill and a clear gap before Export on the first narrow frame. Repeat with `--small` and `--wide`. |
| `--review --toast-review` | Check save confirmations, repeated messages, automatic dismissal, folder Undo, the close button, long errors and Reduced Motion. Compare `toast-saved.png`, `toast-undo.png` and `toast-error.png` with `toast-clear.png` and `toast-end.png`. Repeat with `--small` for light mode. |
| `--review --motion-review` | Open artwork from the editor and browser. Exercise tilt, return, dismissal, overlapping hover previews, Reduced Motion and a scale change. Read `motion-checks.txt` and compare the face, turned, returned and reduced captures. |
| `--review --editor-timing` | Use the full catalog and the six example decks in a fresh scratch profile. The run checks that typing keeps the deck model, verifies each quantity change and records redraws in `actions.csv`. `HandlerUs` measures the action itself. The first `DrawUs` for a step measures the time from that action through the first completed redraw. On a direct first open, time the first deck frame separately from the first frame with `ResultsShown=true` and `Missing=0`. Check that tab switches always show both panes. On the final jump in each burst, time the first redraw with zero missing visible images. Run separately from other tests. |
| `--review --frame-review` | Record completed redraws without screenshot overhead in `frames.csv`. Compare the same machine, window and scale. Phases 1–6 alternate Cards and Decks, 7–8 open the editor and details, 9 moves the pointer for three seconds, and 10 lets the card settle. Phases 11–15 visit Decks, Sync, Settings, Cards and Settings. Phases 16–18 interrupt two changes in quick succession and end on Sync. Phases 19–20 visit Cards and Settings with Reduced Motion. Compare the first redraw in each phase for response time and subsequent intervals for smoothness. For steady tilt, skip the first 350 ms of phase 9. These timings measure app redraws and exclude display latency. |

Compare `welcome.png` through `tour-settings.png` for a stable footer and distinct illustrations. The first pass checks the empty-library launch condition, the example counter and the one-time marker. The final pass opens **Show again** in Settings, follows the keyboard and database round trip, fills the example deck, goes back, jumps between steps, picks Sky and Twilight and skips the tour. Inspect `tour-full.png`, `tour-sky.png` and `tour-twilight.png`. Repeat with no artwork to check card backs. Use a fresh scratch profile because this pass changes its theme.

When the first card in the deck has multiple printings, compare `detail.png` with `alternate-art.png`. The large artwork and thumbnail outline should change while the dialog stays open. The walkthrough selects the original printing again and clicks **Close**.

Compare `image-preview.png`, `full-image.png` and `image-zoom.png` with the 2160-pixel-wide `deck-export.png`. Verify that card corners are clean, quantities and printing numbers are clear, and the last row is centered. Check that the type counts and level chart exclude resources and side cards. Repeat with a long deck name, a selected printing and no local artwork. On Android, save **Export → Image** and check its 1200-pixel-wide PNG. Scan each saved QR to verify the name, printings and counts of main and resource cards.

In `library.png`, check one illustration per gallery tile with no overlapping cards or badges. The deck name and colors share the first row below the cover. Try a long title, a multicolor draft, a chosen cover and an alternate printing. When artwork is unavailable, check that the initials are centered in the tinted area. Switch to compact rows in `list.png` and confirm the smaller thumbnails and the deck menu still work.

Compare `library.png`, `general.png`, `sync.png` and `sync-send.png` locally. The sidebar heading and first button should line up. Check the rounded top corners and that Sync and Settings use the same column. The walkthrough selects both Sync sections and all four Settings sections. Check that Cards still uses the full width in `browse.png`. In `frames.csv`, `FrameLeft` should stay at 218 through phases 12 and 13. With Reduced Motion the content drift should stay at zero and the edge should go straight to its final position.

In the tab walkthrough, compare the `tabs-filters-*.png` frames. On opening and closing, the complete rows should slide behind the quick filters. The card grid should follow the same edge without a gap or jump. Check the stacked layout in `tabs-filters-stacked.png` and the end of a scrolled list in `tabs-filters-end.png`. The walkthrough also reverses a transition, checks that the grid and list reuse their card models, and switches tabs while opening the drawer. The destination tab should immediately show its own drawer state.

In `tabs-filters-range.png`, check that Levels 5–8 have distinct outlines and centered numbers. The walkthrough drags back to 5, toggles the endpoints, opens Set and Rarity, then clears the filters while preserving search. Check `tabs-filters-sets.png` and `tabs-filters-rarities.png` for menus that stay on screen and clear of their buttons. In `tabs-filters-choices.png`, both field names should stay visible with their values.

Try the drawer in the deck editor and in Cards with the details pane both open and closed. Below 620 logical pixels of catalog width, expect one row per stat. Tab to a stat row, move with Left or Right, then use Space or Enter to change the highlighted value. Type in Trait and verify that its clear button and the separate Clear filters action stay in place.

The Filters icon should keep the same shape and position. With Deck colors and a search the button stays neutral. Select Unit and check the tint with the drawer both open and closed. Remove Unit and verify the neutral button in `tabs-filters-reduced.png`. With Reduced Motion, both opening and closing should finish immediately.

Compare `grid-resting.png` and `grid-hover.png`. The card should lift with its top corners intact. Check the same edge in `deck-hover.png`, the single name in each row of `card-list.png` and the centered black initials in `color-filter.png`. In `update-progress.png`, the status, progress bar and percentage should have separate space. The simulated download stays offline.

Compare `hand.png`, `shields.png`, `draw.png` and `shields-hidden.png`. All six shields should show the [Gundam card back](../assets/gundam-card-back.webp) before and after keeping the hand. Reveal should show the faces and Hide should restore six identical backs without card names or stats.

Check `deck-grid.png` and `deck-hover.png` for 6 px between the resting card and its quantity controls, with no caption underneath. Keep names in `deck-list.png` and `detail.png`. The walkthrough clicks minus and plus on the first card when it has multiple legal copies, then scrolls down for `deck-end.png`. Repeat with side cards in the fixture and check that **To deck** clears the name on a card back.

Compare `color-filter.png` and `scrollbar-hover.png` in light and dark themes. The rounded scrollbar thumb grows from 4 px at rest to 6 px on hover and 8 px while pressed. Hover should reveal a faint rail and the theme accent without arrows, layout shifts or card previews. Keep the full 14 px hit area clear. The walkthrough drags the thumb down and back, scrolls the wheel over the bar and clicks the track to page down. Check that the bar disappears when the content fits. Check the horizontal bar on a card with many prints as well.

Check clearance in Cards, the editor, Analysis, Test and the export list. Verify that the compact editor still fits three deck columns, the last card is reachable and export dividers end before the track. With enough decks and folders to scroll both library panes, check the folder counts and menu buttons as well.

Repeat `--review` in a fresh scratch directory containing only `catalog.json`. Check the blue Gundam card backs in the grid, list and editor. Catalog tiles should keep names and stats clear of the emblem. Deck grid tiles show the name inside the back. Small thumbnails and the browser details panel show just the back when the name is already visible beside it. Compare with a full catalog to confirm that available faces still appear.

Leave `SLINT_BACKEND` unset for normal checks. Windows uses Skia with GPU acceleration where available and falls back to Skia on the CPU. To check the fallback separately, set `$env:SLINT_BACKEND = 'winit-skia-software'` in a separate PowerShell session and repeat the motion walkthrough. Both paths support rotation, scale and rendering at the display density.

The [viewer](../src/inspect.rs) projects the original artwork during movement and releases the temporary image at rest. Review long card names, filter wrapping, tabs, quantity controls, alternate artwork, the Settings sidebar, split editor and version comparisons. Inspect the native Windows title bar separately from the Slint snapshots. Check that the Lock On name starts at the left without a logo or empty icon slot. Verify the taskbar icon, caption buttons, right-click menu and Alt+Space in both themes and after maximizing and restoring. Keep captures private because they may include addresses and pairing codes.

## Delete all data

Use only new disposable profiles with synthetic decks and a backup saved separately. On Windows, review `settings-data.png` and `delete-data.png` in both themes. On Android, check the dialog with the keyboard open on a narrow device. Verify that empty, partial and lowercase input leave **Delete all data** disabled. Type **DELETE** and cancel, then repeat with Escape or Back. The next prompt should be empty. Check that the deck and settings survived.

On the disposable fixture, confirm once and relaunch. Verify an empty library, default settings, fresh sync identity, original offline cards and unchanged exported files. On Windows check that legacy decks do not reappear, existing backups still import and the prior window size is gone.

## Android walkthroughs

Build the [test app](../android/README.md#try-the-bundled-sample) and verify both themes, navigation, keyboard focus, card filters and the edit controls. Test multiple quick edits, close the app and reopen the deck. Check that restoring an older list preserves newer notes. Use separate test data for the full catalog.

In **Settings**, change a switch and cancel a choice. Check that the panel stays open and the selected value and switch state agree with the saved settings. Search Cards, choose Editor as the launch screen and change the theme, accent and interface size. Return to Cards and check the search. A fresh launch should open Editor. Try a custom color, reset it to Default and repeat at 320 dp with Larger text. Check dialog transitions with Full and Reduced motion, then cancel backup, update and deletion prompts.

On Android, open **Filters** and check that the panel slides up from the bottom. Drag across levels and check the live result count. Try Reset, Back, Show cards and an outside tap. Only extra filters should highlight the icon. Check that color swatches and Types appear once beside search. Verify a nonstandard color from an imported catalog stays available in Filters. Check the keyboard with the Trait field on a narrow screen. Repeat with Reduced Motion.

In the launcher, check the Lock On mark against its neighbors. Check that the same mark is sharp in the tour. On a 320 dp phone with Larger text, check New deck, the type selector and the sort label. Rotate a phone to 720 × 360 dp. Check the rail and catalog controls beside the results, then return to portrait. Open an empty side deck, tap Add cards in the navigation bar and check the destination before adding a copy.

Open **More → Export** and switch repeatedly between List, Image and QR code. Each populated format should have one Share action. Tap an image or QR preview to open it full size, then return. Check **Manage deck** for deck operations, and verify that pinned sections leave More. On a tablet, verify one Export tab and one management menu. Repeat with the main and side decks empty and check that the Add cards navigation action appears only once.

On a phone check Decks, Cards, Sync and Settings as full destinations. Open a deck, add main and side copies and swipe through pages in the configured order. Exercise More with and without Analysis and Test pinned. Browse Cards separately and verify its search and filters survive another trip through the editor. Search for a nonexistent card, switch to Decks and open a populated deck. It must show its artwork immediately. Open an empty deck, return to the populated deck, then revisit Cards and reset the search. Check that the empty message appears only when the current view has no results. Check a 320 dp phone with the keyboard visible. At 840 dp and above, resize the divider and filter the catalog. The deck must stay complete.

On an isolated Android QA profile, verify that dismissing a deck image and QR preview creates no PNG in the app cache. Save a deck image and check its full width and QR. Confirm a tab switch leaves the library file unchanged and restarting restores the selected deck. Make a deck edit and restart again to check the normal save path.

Open a second deck to reveal the tab strip. Open several more until the active tab scrolls into view. Switch in both directions, checking that the highlight follows the deck and each search is restored. Long-press an inactive tab to close it. Close down to one and check the strip collapses. Repeat with **Settings → Animations → Reduced**.

With the full catalog, add Ortega’s Rick Dom (ST06-007) to both deck sections. In card details, choose **Main** or **Side** and switch between ST06-007 and ST06-007_p1. The card details should stay open. Verify the preview and enlarged artwork, repeat in the other section, then try **Both** and the standard artwork. Close the dialog and check that the main deck still shows its own selection.

Check the largest interface size in both grid and list mode. Open Details and tap the artwork. Drag toward a corner, release and check that the face returns to its original position. Repeat with **Settings → Animations → Reduced** and confirm the card stays still. Check the hand fan in grid view, redraw, keep the hand, toggle shield visibility twice and draw another card. Check the blue Gundam backs on each hidden shield and during the hand flip. Use a deck with at least twelve main cards for that sequence.

With a disposable Windows profile, test pairing, declining a request, receiving a fresh invitation, merging and conflict review. Include physical devices and a Wi-Fi router when checking discovery. A forwarded emulator connection exercises the protocol without testing router discovery.

# Checking the Lock On interface

Use the [screen map](UX_MAP.md) and [UX rules](UX_RULES.md) when changing a workflow. The [legacy desktop screens](https://github.com/tsunsora/lock-on/tree/legacy-kotlin/desktopApp) are the reference for the Windows layout.

## Interface sources

The [Slint components](../src/ui.rs) define the desktop layout. [Window integration](../src/window.rs) handles the Windows title bar, icon and native events. [Grid](../src/grid.rs) reuses card rows while [artwork](../src/art.rs) caches previews. [Background artwork loading](../src/view_art.rs) tracks the current page and card selection separately. The [assets](../assets) directory holds the app icons, outline icons, Quicksand font, sample cards and rulesets. Android uses [platform views](../android/src) backed by the [Rust core](../android/core/src).

## Windows walkthroughs

Build with `cargo build --locked --release`. For a full walkthrough, [prepare the offline files](../RELEASING.md#offline-files). Run each command with a separate scratch directory containing a copy of `catalog.json` and `artwork/`. Set `LOCKON_LAB` to that directory's absolute path for the current PowerShell session. Test modes load the six [fixture decks](../fixtures/seed.json) by default. Launching the app normally creates an empty library on first use.

| Arguments to `target/release/lock-on.exe` | Checks |
| --- | --- |
| `--verify` | Text lists, editor, artwork after rapid navigation and printing changes, preferences, tabs, imports, backups, folder Undo, history, match records, export and sync selection. Look for `native-review/checks.txt` and a zero exit code. |
| `--review` | Capture the 1320 × 828 desktop walkthrough. Includes a simulated app download, resting and hovered cards in the first row, deck grid hover and the purple filter. |
| `--review --wide` | Capture the same screens at 1909 × 1010. Inspect the library header, rounded corners and spacing in the gallery. |
| `--review --small` | Capture the 990 × 680 compact layout in light mode. Set `SLINT_SCALE_FACTOR=1.5` to test 150% display scaling. |
| `--review --motion-review` | Open artwork from the editor and browser. Exercise tilt, return, dismissal, overlapping hover previews, Reduced Motion and a scale change. Read `motion-checks.txt` and compare the face, turned, returned and reduced captures. |
| `--review --frame-review` | Record completed redraws without screenshot overhead in `frames.csv`. Compare the same machine, window and scale. Phases 1–6 alternate Cards and Decks, 7–8 open the editor and details, 9 moves the pointer for three seconds, and 10 lets the card settle. Compare the first redraw in each phase for response time and subsequent intervals for smoothness. For steady tilt, skip the first 350 ms of phase 9. These timings measure app redraws and exclude display latency. |

Compare `grid-resting.png` and `grid-hover.png`. The card should lift with its top corners intact. Check the same edge in `deck-hover.png`, the single name in each row of `card-list.png` and the centered black initials in `color-filter.png`. In `update-progress.png`, the status, progress bar and percentage should have separate space. The simulated download stays offline.

Compare `color-filter.png` and `scrollbar-hover.png` for the resting and expanded scrollbar. Check clearance in Cards, the editor, Analysis, Test and the export list. The Windows scrollbar overlays the viewport. Keep the full 14 px track clear when it expands on hover. Verify that the compact editor still fits three deck columns, the last card is reachable and export dividers end before the track. With enough decks and folders to scroll both library panes, check the folder counts and menu buttons as well.

Repeat `--review` in a fresh scratch directory containing only `catalog.json`. Check the blue Gundam card backs in the grid, list and editor. Catalog tiles should keep names and stats clear of the emblem. Small thumbnails, the deck grid and the browser details panel should show just the back when the name is already visible beside it. Compare with a full catalog to confirm that available faces still appear.

Leave `SLINT_BACKEND` unset for normal checks. Windows uses Skia with GPU acceleration where available and falls back to Skia on the CPU. To check the fallback separately, set `$env:SLINT_BACKEND = 'winit-skia-software'` in a separate PowerShell session and repeat the motion walkthrough. Both paths support rotation, scale and rendering at the display density.

The [viewer](../src/inspect.rs) projects the original artwork during movement and releases the temporary image at rest. Review long card names, filter wrapping, tabs, quantity controls, alternate artwork, the Settings sidebar, split editor and version comparisons. Check the native caption, system controls and taskbar icon separately. Keep captures private because they may include addresses and pairing codes.

## Android walkthroughs

Build the [test app](../android/README.md#try-the-bundled-sample) and verify both themes, navigation, keyboard focus, card filters and the edit controls. Test multiple quick edits, close the app and reopen the deck. Check that restoring an older list preserves newer notes. Use separate test data for the full catalog.

Check the largest interface size in both grid and list mode. Open Details and tap the artwork. Drag toward a corner, release and check that the face returns to its original position. Repeat with **Settings → Animations → Reduced** and confirm the card stays still. Check the hand fan in grid view, redraw, keep the hand, toggle shield visibility twice and draw another card. Use a deck with at least twelve main cards for that sequence.

With a disposable Windows profile, test pairing, declining a request, receiving a fresh invitation, merging and conflict review. Include physical devices and a Wi-Fi router when checking discovery. A forwarded emulator connection exercises the protocol without testing router discovery.

# Lock On UX map

Use this map to check common tasks against the [Windows guide](../README.md#using-lock-on), [Android guide](../android/README.md#using-lock-on) and [UX rules](UX_RULES.md).

## Map

| Task | Windows | Android |
| --- | --- | --- |
| Find or create a deck | Decks, then an open deck tab | Decks, then open a deck |
| Add cards | Search beside the deck | Add cards → Main or Side, then search and tap Add |
| Review the list | Deck panel | Deck → Main or Side. Use All types to narrow the list. |
| Try an opening hand | Test | More → Test |
| Share a deck | Export | More → Export → choose a format → Share |
| Manage a deck | Deck menu | More → Manage deck on phones, header menu on wide screens |
| Pair or transfer | Sync | Sync |
| Update the app or catalog | Settings | Settings |

## Screens

### Welcome tour

An empty library opens the tour once on first launch. Replay it from **Settings → General → Welcome tour → Show again**. The six steps introduce Lock On, the offline card library, deck building, card search, device sync and theme selection. Closing **Card list** returns to the library step. The example counter only affects the practice deck. Windows applies theme choices immediately. On Android, Start building applies the chosen theme.

The footer stays in place. Use **Back**, **Next**, the step markers or the left and right arrow keys to move. **Skip tour**, Escape and **Start building** return to Decks. Reduced Motion keeps the same controls without the slide.

### Decks (top level)

Search by deck or card, browse folders and check which lists are legal. **New deck** starts an empty deck or imports a list. On Windows, the sidebar shows library and folder counts. Each gallery tile shows one cover with the deck colors beside the name. The menu holds actions for that deck.

Windows keeps open decks in tabs. Closing a tab leaves the saved deck in the library. Android opens one deck at a time. Return to Decks to choose another.

### Deck editor (level 2)

- **Build the list.** Search the catalog by name, card number or effect. Pick the main deck or side deck before adding cards. In the grid, quantity controls sit directly below the artwork. Use list view or open the card for its name.
- **Browse by keyboard on Windows.** Press Ctrl+F to search and Enter to focus the first result. Use the arrows, Home or End to move through matches, then Enter to inspect a card. In the editor, use + or − on the focused result to change its quantity. Sort and filter menus also accept the arrow keys, Enter and Escape.
- **Choose a printing.** Selecting alternate art updates the preview and keeps card details open. Windows can remember a printing for the next copy you add to the selected section. Android lets you pick an artwork for Main, Side or Both before or after adding a card. Set the deck cover from card details.
- **Check the list.** Review the main deck count, legality and level and cost curves. Open **Analysis → Links** to see matched units and missing pilots, even when the link count is zero. On Windows, select a unit to find compatible cards and open one for details. Your search and filters stay in place. The side deck stays separate from the main count.
- **Practice.** Draw five cards, optionally put the hand on the bottom of the deck and draw five more. Keep the hand to set six shields. Reveal or hide them and practice draws without editing the deck.
- **Track changes.** Record match results and compare saved versions. Restoring an earlier card list keeps current deck details and match records.
- **Share.** Export a list or image. The cover shows the deck name, colors, total cards and unique cards. Main deck cards appear in rows of five with color-coded quantities and printing numbers. The footer shows counts by card type and level. The QR code includes Main and resources and leaves out Side. Images are 2,160 pixels wide on Windows and 1,200 on Android.

### Compare versions (level 2)

If two devices edit the same deck independently, review the differences before choosing a version. Match records combine by ID. If the deck changes again during review, compare the new versions before resolving.

### Cards (top level)

Search, sort and filter the catalog. Open a card for its artwork, printings, stats, traits and rules text. Enlarge the artwork to inspect the card. Reduced Motion keeps it still. Use Settings to manage the card list and artwork.

### Sync (top level)

1. Connect both devices to the same network. Open **Sync** on Android and choose the phone on Windows. When Windows finds no devices, its Devices page shows a QR code, address and pairing code. On Android, choose **Scan QR code** or **Pair manually**.
2. Compare the six digits on both devices before confirming a pairing. Open **Sync** on Android to check requests and start a manual merge.
3. Choose the [transfer method](ARCHITECTURE.md#local-network) for the task. **Merge** exchanges revisions. **Send decks** creates separate copies with notes and tags, leaving folders and match history behind. **Mirror** replaces the receiving library. Back up both devices first.

### Settings (top level, beside Sync)
Windows uses a sidebar for General, Appearance, Deck editor and Data & updates. Android uses General, Theme, Editor and Data tabs on phones and a sidebar in wide windows.

- **General** includes the launch screen and device name. Windows also offers the welcome tour.
- **Appearance** controls the theme and animations.
- **Deck editor** controls deck preferences. On Windows, drag the divider to resize the catalog and deck panes.
- For updates, imports and artwork, use **Data & updates → Card list → Manage** on Windows or **Data → Card list** on Android. Review catalog changes before installing them. Use the [backup guide](RUST_MIGRATION.md) to save or restore decks.
- **Delete all data** sits below backup and restore in **Data & updates**. Explain what will be lost, require the exact word **DELETE** and a separate confirmation, and allow cancellation without changes. The app closes after confirmation. Reopen it with a fresh profile.
- **App updates** shows the installed version, checks [GitHub Releases](https://github.com/tsunsora/lock-on/releases/latest) daily or on demand and verifies the download. Windows can install on exit if enabled. Android offers unmetered downloads and shows a system installation prompt.

## Primary journeys

- **Build and test** a deck with an alternate printing, side cards and a selected cover. Check the list, try a redraw and open the exported image.
- **Switch decks** after a search. Return to the original tab and confirm that its filters and scroll position still make sense.
- **Recover an earlier list** on a disposable profile. Verify that the latest notes and match results survive.
- **Pair and merge** two disposable profiles. Edit the same deck on both before merging again and review the conflict.

For platform checks, see the [interface walkthroughs](UI_PLAN.md).

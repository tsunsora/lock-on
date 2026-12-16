# Lock On UX map

This map records the design targets from the [legacy app](https://github.com/tsunsora/lock-on/tree/legacy-kotlin). The Rust apps share the deck workflows, with different platform controls. See the [current Windows guide](../README.md#using-lock-on), [Android guide](../android/README.md#using-lock-on) and [UX rules](UX_RULES.md).

## Map

```mermaid
flowchart LR
    subgraph Top["Top level (tab row on desktop, docked bar on phones)"]
        D[Decks]
        C[Cards]
        S[Sync]
        ST[Settings]
    end

    D -->|tap deck| E[Deck editor]
    D -->|New deck| E
    D -->|New deck: paste a list| IMP{{Reads the list, opens the editor}}
    IMP -->|deck list| E
    D -->|deck menu| DM{{Rename / Move to folder / Tags / Duplicate / Export / Delete}}
    DM -->|Delete| UNDO([Snackbar: Undo])
    D -->|New folder| NF{{Name a folder and pick its decks}}
    D -->|"Needs review" deck| X[Compare versions]

    E -->|card body| CD{{Card details}}
    E -->|Export| EXP{{Export: List / Image / Mobile QR code}}
    E -->|Versions: older version| VC{{Compare with now, restore cards}}
    E -->|conflict banner| X
    X -->|Keep a version| E

    C -->|card body| CD

    S -->|desktop| QR[Pair a phone: QR + code]
    S -->|phone| SC[Scan QR / Enter address]
    QR --> CONF{{Confirm pairing dialog}}
    SC --> VER{{Verification code dialog}}
```

Rectangles are screens. Hexagons are sheets or dialogs that sit over the current screen. N2 forbids a third screen level, so anything deeper must be one of these.

## Screens

### Welcome tour (Windows)

An empty library opens the tour once on first launch. Replay it from **Settings → General → Welcome tour → Show again**. The six steps introduce Lock On, the offline card library, deck building, card search, device sync and theme selection. Closing **Card database** returns to the library step. The example counter only affects the practice deck. Theme choices apply immediately.

The footer stays in place. Use **Back**, **Next**, the step markers or the left and right arrow keys to move. **Skip tour**, Escape and **Start building** return to Decks. Reduced Motion keeps the same controls without the slide.

### Decks (top level)
- **Purpose:** find a deck and start working on it. On the desktop's wide windows this is the **Decks** tab, and each open deck has a tab beside it (N6).
- **Decks** show color initials, name, status and main deck count. Compact phone rows feature the cover illustration. Windows gallery tiles show one wide cover illustration with color markers beside the deck name. The phone gallery displays up to three cards with the chosen cover in front. Match results and the last edit appear when space allows. Desktop opens in a gallery when artwork is enabled. Phones open in compact rows. Without artwork, deck initials take the place of the cards. Switch views beside Sort without clearing search or changing folders.
- **Folders:** a list beside the decks on desktop (**All decks**, **Legal decks**, **Drafts**, each folder with its count, **No folder**, **New folder**), a menu in the heading on phones. The phone library has All, Legal and Drafts tabs. Their counts follow the search. Hold a deck on a phone to show folder drop targets.
  - **New folder** names the folder and can put decks in it in the same step; picking none makes an empty folder. A folder stays, even empty, until it is removed.
  - **Rename** and **Remove folder** are on the folder: its ⋮ button on hover or a right-click in the desktop list, or the folder menu on a phone while the folder is open. Removing asks first, says how many decks it holds, then only takes its decks out, with Undo.
  - **New deck** inside a folder puts the deck in it.
  - Drag a deck onto a folder, or onto **No folder**, to move it, with Undo. A mouse drags at once; a finger holds the deck first so the list still scrolls. Dropping on **New folder** opens it with that deck ticked.
  - Folders sync with the decks.
- **Actions:**
  - **New deck** sits beside search on desktop and beside the folder name on phones.
  - **New deck** names the deck, picks a folder (or a new one), and starts **Empty** or from **Paste a list**, which reads the list as you type, opens a file, and also takes a Lock On backup. **Back up all decks** is in Settings.
  - Search by deck name or by any card name or number, including the side deck (Ctrl+F on a computer). Sort by **Last edited**, **Name** or **Win rate**. Pick a folder or a status. **Drafts** includes decks awaiting conflict review.
  - Each tile's menu: Rename, Move to folder (pick a folder in use, or type a new one), Duplicate (keeps folder and cover, not matches), Export, Delete (with Undo).
- **Empty state** offers New deck, Paste a list and Get decks from a device. When a catalog is installed, tapping the card preview or Browse opens Cards. The shortcut works with artwork off too.

### Deck editor (level 2)
- **Header:**
  - name (tap to rename), color pips, legality tag, `Main n/50`
  - **Export**
  - a conflict banner when one exists
- Wide windows show card search beside a deck panel with a gauge, **Export**, **More** (Edit as text) and the **Deck · Analysis · Test · Matches · Versions** tabs. Phones and narrow windows use **Deck · Add · More**. More opens one card above the bar with Analysis, Test, Matches, Versions, Export and Edit as text. The bar stays active while the menu is open.
  1. **Add cards:** catalog search with filters, as a grid of whole cards (3 across on phones), with the deck count, outline and − / + under each card.
     - **Deck · Side deck** beside the search picks where + and dropped cards go.
     - Phone grids place **Add** or the quantity controls directly below the card. Names remain in list view, details and screen-reader labels. Each card gets **Max** at the copy limit and **Off-color** when it would add a third color. Adding to the side deck, the counts are side deck copies, and a card already in the deck is tagged **Deck n**.
     - **Deck colors** narrows the list to the deck's colors.
     - Sort by number, level, cost or name.
  2. **Deck** groups cards by type, then sorts by level and cost. A fixed row shows each group’s count. Tap a count to jump to that group or the side deck. Switch views here too. Desktop starts with a named list beside the catalog and phones start with whole cards. An explicit view preference in Settings wins on either device. In the Windows deck grid, quantity controls sit directly under the artwork. Names are available in the list, details and screen-reader labels. When artwork is unavailable, the name appears on the card back.
     - On phones the first legality problem opens Analysis. An empty deck offers **Add cards**.
     - The **Side deck** comes after the deck, never counted toward size, colors or legality. Each row has **To deck** (moves one copy in) and − / +.
     - Selecting a printing updates the preview without closing card details. On Windows, the selected thumbnail is outlined. If you select art before adding the card, the next copy you add to that section uses it. Use the card or deck list to adjust quantities and **Move 1 to side deck** or **Move 1 to deck** in details to move a copy.
     - On Android, card details include quantity controls for each section. Use **Printing** beside the move button for a section with copies. Choosing a printing closes the picker and updates both the preview and enlarged view.
     - In the card list, a card with side deck copies is tagged **Side n**.
     - Card details also offer **Use as deck cover**.
     - Notes go at the end.
  3. **Analysis:**
     - what keeps the deck from being legal, only while something does
     - **Burst**, **Blockers** and **Links** as three tiles. The chevron on **Links** opens the units and their compatible pilots.
     - **Level** and **Cost** curves with the average above the bars. The tallest bars use a stronger slate shade. Empty bins show zero.
     - one bar split by type with a legend, and one split by color
  4. **Test (sample hand):**
     - The opening hand deals 5 cards back first. Face-down cards and hidden shields use the same blue Gundam card back. Slide along the fan and lift your finger to inspect a card.
     - **Mulligan** puts all 5 cards on the bottom of the deck and draws 5 new cards. You can do this once.
     - **Keep hand** sets 6 shields and starts turn 1. **Reveal** and **Hide** turn the shields over.
     - **Draw card** adds one card and advances the turn. The hand and deck counts update with each draw.
     - **Restart** reshuffles the deck and deals a fresh opening hand.
  5. **Matches (win/loss log):**
     - The record and win rate sit above the ten most recent results, with the latest at the right. Turn order bars appear when players record who went first.
     - **Log a match:** an optional opponent (picked from earlier opponents or typed), **1st** or **2nd**, a note behind the pencil, then **Win**, **Loss** or **Draw** logs it in one tap
     - A bar per named opponent, then every game, newest first. Games without an opponent show their number. Tap a game to edit it or remove it with Undo.
     - Matches sync. When a conflict is settled, games logged on every device are kept.
  6. **Versions:**
     - **Current deck** shows main and side counts and the first three changes since the last version. Each row shows the card, section and quantity before and after. **Show all** expands longer lists. On phones, **Keep as a version** stays above the bottom bar.
     - Every older version newest first, with its device as an icon, time, card count, cards added and taken away, and **Renamed** or **Created**.
     - Edits join the current version until you choose **Keep as a version**, it syncs, or the deck sits for 30 minutes.
     - Opening a version shows in place what restoring would change, and **Restore these cards** brings them back with Undo. Name, notes, folder and matches stay as they are.
- **Export** opens on List with the exact plain text that Copy and Save file use. **Card list** switches the preview to thumbnails, quantities and numbers. Both previews and Image share the chosen order within card types. Image shows the main deck in rows of five with a cover, card counts, printing numbers and a level chart. The embedded QR code includes main and resource cards. The PNG is 2160 pixels wide on Windows and 1200 on Android. **View full size** opens the Windows zoom viewer. Phones also offer QR code for sharing the deck list.
- **Leaving:** back or the navigation, which saves first. On the desktop's wide windows there is no back button: click another tab or **Decks** (or press Esc) to leave the deck open in its tab, or close the tab.

### Compare versions (level 2)
- **Purpose:** settle a deck that was edited on two devices before they synced.
- **Shows:** one card per version, with the device, time, name, counts and per-card differences.
- **Action:** **Keep this version**, or **Delete the deck** if one side deleted it. This returns to the editor.

### Cards (top level)
- **Purpose:** browse and learn cards outside any deck.
- **Shows:** a search field with the card count, then one chip row (results, Filters, Sort, Grid/List, colors, types), as a gallery of whole cards or a list. On desktop, the **Tokens** menu collects the token and EX filters. Tapping a card opens its details in a side panel on desktop and a dialog on phones.
- **Card details:** artwork when the catalog has it (tap a printing to switch art), type and stats, corrected text, traits, zones, link, and printings.
- The catalog is managed from **Settings → Card database**, not from here, so the header has no actions.

**Settings → Card database** shows the installed catalog and, when a weekly background check finds a newer official list, a quiet *Card database update available* line (UX rule C1: no pop-up). **Manage card database** opens a dialog that:
  - shows the installed catalog: name, version, card count, where it came from, and when it was installed
  - has a **Show card artwork** switch (images are cached per device and never sync)
  - **Official card list:** **Download card database** (gcg-api, converted on the device), then **Check for updates** / **Download update**, with the gcg-api credit underneath
  - **Other sources:** an `https://` link to **Download**, then later **Check for update**, or **Import file**
  - offers **Restore sample**
  - always shows a preview before installing: an update or a replacement, warnings, and any cards your decks use that the new catalog lacks. **Update** / **Replace catalog** confirms, since this can't be undone (C2).

### Sync (top level)
The two pages are **Sync devices** (first) and **Send decks**. On Windows, choose **Devices** or **Send decks** in the left sidebar. The content column lines up with Settings.
- **Sync devices** (both devices):
  - this device's name with a slowly turning beacon: it can be found on the same Wi-Fi
  - **Paired devices** shows the last sync or error for each device. With one device, Sync now opens its options. With multiple devices, use Sync on the intended row. Active transfers show progress and the result.
  - **Sync** opens *Sync with Desk*: **Make this phone match Desk** (first, tinted), **Make Desk match this phone**, then under *Or keep both* **Merge both ways**. On a phone, a **Keep merging** switch per desktop (off for a newly paired one, so it can be matched first). **Forget device** is here too.
  - Either match asks *Replace everything on Desk?*, naming what is replaced and that decks only there are removed, with **Replace** or **Cancel** (C2).
  - **Nearby:** devices not paired yet, each *Tap to pair and sync*; once paired, the choice above opens by itself. A desktop shows *Waiting for Pixel to accept pairing…* with **Cancel** while it waits.
  - On desktop, **Show QR code and address** opens the connection details. On phones with a scanner, **Scan QR code** opens it directly. **Enter address** opens the manual form.
  - A sync started on the desktop waits for the phone (*Waiting for Pixel… Open Lock On on it.*, with **Cancel**). A phone asked to match the desktop shows *Make this phone match Desk?* with **Replace** or **Not now**; other requests run without asking.
- **Send decks** (both devices), LocalSend-style:
  - **Choose decks** opens a checklist. The selection shows a count and a Clear action. On phones, chosen decks scroll horizontally. A single folder has its own shortcut. With multiple folders, **Folders** lists each one and its count. If a selection exceeds 50 decks, the checklist lets you decide which decks to leave out.
  - Every Lock On device nearby is listed, paired or not (phones on a computer, computers on a phone), each with **Send**.
  - While the other device decides, the row reads *Waiting for Pixel to accept…* with **Cancel**. Then it reads *Pixel saved 2 decks.*, *Pixel declined.*, or why it failed.
  - The receiver sees *"Desk wants to send you 2 decks"*, listing each deck and its main deck count, with **Accept** or **Decline**. Accepted decks are added as new decks with their cards, notes, tags and cover. Folders and match logs stay with the sender.
- **Pairing dialogs:** on the desktop, *"Pixel wants to pair"* or *"Pixel accepted"* with the 6-digit number to compare; on a phone, *"[Computer] wants to pair"* when a computer invites it, and the number while the computer confirms.
- Outside this screen, a dot on the Sync tab marks a failed sync, and a snackbar such as *Up to date with Pixel 8: got 3 changes.* follows any sync that moved changes (C1).

### Settings (top level, beside Sync)
- **Purpose:** this device's preferences. Merging leaves them alone; making this device match another copies that device's over.
- **Layout** groups settings under General, Appearance, Deck editor, and Data & updates. Use the left sidebar on desktop or the General, Theme, Editor and Data tabs on phones. Each group keeps related controls together.
- **General:** **Open on** (Decks · Cards · Last screen), **Device name** with **Rename** (used from the next launch), **Welcome tour** with **Show again**.
- **Appearance:** **Theme** (System · Sky · Twilight), **Material You colors** (on by default: a full Material 3 scheme from the wallpaper or the system accent, UX rule V3a), **Theme color** (Lock On's own Sky and Twilight, ready-made colours or a hex colour, while Material You colors aren't in use; Material's baseline purple by default), **Color style** (Tonal spot · Neutral · Vibrant · Expressive, while Material You colors are in use), **Pure black** (the dark theme's ground in black; hidden while the theme is Sky), **Interface size** (Small · Default · Large · Larger, scaling everything together), **Animations** (System · Reduced · Full), **Show card artwork**.
- **Deck editor** offers **Bar order**, **Analysis and Test on the bar** and **Visible editor sections** on phones and narrow windows. Keep at least one section enabled. More disappears when all enabled sections are pinned. **Deck colors only** is always available. Wide windows can reset the divider between cards and deck.
- **Data:** **Card database** with **Manage**, the weekly card list check, **Back up all decks**.
- **App updates** shows the installed version, checks [GitHub Releases](https://github.com/tsunsora/lock-on/releases/latest) daily or on demand and verifies the download. Windows can install on exit if enabled. Android offers unmetered downloads and shows a system installation prompt.

## Primary journeys

1. **First deck on a phone:**
   1. Decks → **New deck** → name it.
   2. Editor opens on **Add cards**.
   3. Tap + until the header reads `Main 50/50`.
   4. Switch to **Test** to try hands.
   5. Back. It's already saved.
2. **Import a list from a friend:**
   1. Decks → **New deck** → **Paste a list**.
   2. The editor opens on the imported deck, with any unreadable lines reported.
3. **Phone to computer (first time), LocalSend-style:**
   1. Open Lock On on both, on the same Wi-Fi. Each appears in the other's **Nearby** list.
   2. Tap **Connect** on either device. If the computer started it, tap **Connect** on the phone too.
   3. The computer shows a 6-digit number, and so does the phone. If they match, click **Pair**.
   4. Sync starts at once and stays automatic while both are open.
   - Fallback when discovery is blocked:
   1. Desktop: **Sync**, which shows the QR code.
   2. Phone: **Sync** → **Scan QR code**.
   3. Desktop: confirm the codes match → **Pair**.
   4. The phone syncs right away.
   5. With both open, edits on either device appear on the other within seconds. **Sync now** is there when auto-sync is off.
   - Or, without the camera: the desktop shows under **Nearby desktops** on the phone → **Pair** → type the code.
4. **Edited on both devices:**
   1. The deck tile shows **Review** on wide windows and **Needs review** on phones.
   2. Open **Compare versions** → **Keep this version** → back in the editor.
5. **Give a friend a deck:**
   1. Both open Lock On on the same Wi-Fi and go to **Sync**.
   2. **Choose decks**, tick the decks, **Done**.
   3. Tap **Send** beside the friend's device. No pairing needed.
   4. The friend taps **Accept**, and the decks appear in their library as new decks.
6. **Remove a deck by mistake:** Delete → **Undo** in the snackbar.
7. **Build a side deck:**
   1. Switch the card list to **Side deck**, then + or drag cards in. Or open a card → side deck +, or **Move 1 to side deck** if it's already in the deck.
   2. It waits under Side deck without affecting legality.
   3. **To deck** brings a copy into the deck.
   4. Exported lists carry a `// Side deck` section; older lists with `// Considering` read back into it.

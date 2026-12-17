# Lock On UX rules

Every screen and change follows these rules. If a change breaks one, either fix the change or change the rule here first, with the reason.

These are design targets. For the controls available in each app, use the [screen map](UX_MAP.md) and [interface checks](UI_PLAN.md). The [unslop](https://github.com/heydamir/unslop) and [impeccable](https://github.com/pbakaus/impeccable) guides inform spacing, typography, controls and motion.

Sources and what we took from each are in [UX research](#research-behind-the-rules) at the end.

## 0. Direction

Lock On is a working tool first. In impeccable's terms every screen is an **Operate** surface: a player came to build or test a deck, so familiar controls, scanning and consistency come before expression, and the identity lives in type, palette, density and one signature. In unslop's terms the direction is:

- **Product.** A deck builder for the Gundam Card Game, on phone and desktop, that syncs between them without an account.
- **Character.** Calm, quick, a little playful.
- **World.** A dusk sky over a hangar, after Stella Sora's home screen and Nintendo's recent menus: night ink, teal instrument light, one gold for the lock-on.
- **Moments.** The cards, which are the one bright thing on any screen, and the Lock On moment when a deck becomes legal (V5).
- **Signature.** The Lock On reticle. It is the mark, the progress spinner, and the brackets that close when a deck becomes legal. Nothing else borrows its shape.

**Template check.** Cover the name: if a screen could belong to any other app, push the direction harder in its copy, its cards and its signature, not by adding decoration.

## 1. Navigation and structure

- **N1. Keep destinations stable.** Windows groups **Decks**, **Cards**, **Sync** and **Settings** before the open deck tabs. Android uses the same four main destinations. On a phone, opening a deck switches to **Deck**, **Add cards** and **More**. People can reorder these items and pin **Analysis** and **Test** in Settings. Keep the standalone catalog independent of the active deck.
- **N2. Two levels deep at most.** A destination's own screen counts as level one. A deck's editor or a conflict comparison counts as level two. Anything further opens as a sheet or dialog over level two, never a third screen. (Stella Sora is praised for having few nested menus.)
- **N3. Back always works and never loses work.** System back (including Android's predictive back gesture), the on-screen back arrow and Escape on desktop all leave the current screen, and edits are already saved when they do. On the desktop's tab row, Escape in a deck goes to Decks and leaves its tab open (N6). Nothing traps or hijacks the gesture.
- **N4. Wide windows split into panes instead of adding screens.** At 840 dp and wider, the editor has two areas: the card list and the deck. On phones the same views become tabs.
  - Width follows use. The card list gets about 60%. The deck panel gets the rest, and its tabs (**Deck**, **Analysis**, **Test**, **Matches**, **Versions**) hold everything about the deck, so nothing else takes width from building.
  - Give each Android action one visible control per task. On phones, use More for Export and deck management. A pinned tool leaves More. On wide screens, keep Export in the deck pane and management in the header. Each export format has one Share button.
  - On Windows, the deck panel opens with the gauge, Export and More above its tabs. The Deck tab starts straight on the list, under the first legality problem in words, which links to Analysis. The level curve lives in Analysis. Section counts stay above the list so any group is one tap away. The deck opens as a named list on desktop to distinguish it from the catalog. Phones start in card view. An explicit preference overrides both defaults.
  - Keep the search and scroll position when opening and closing card details.
  - The library lays decks out in a grid.
  - Reading screens such as Sync stay under about 980 dp wide.
  - Phones show three cards across.
  - **Space goes to cards.** Keep search, filters, sorting and the view switch close to the catalog. Make the main or side deck destination clear before adding cards. Keep the slider icon still. On Windows, slide the drawer out from under the quick filters and move the results with its lower edge. Reverse smoothly if the user toggles again. On Android, slide the panel up from the bottom and back down on dismissal. Reduced Motion skips both transitions. Highlight **Filters** only for explicit colors, types, stats, sets, rarities or traits. Deck colors, search, sorting and opening the panel all leave the button neutral on their own. Keep **Clear** on Windows and **Reset** on Android available for resettable choices even when Filters is neutral.
  - **Windows stat filters.** Keep adjacent values visibly separate while the whole row accepts a drag. Show each selected number with a tinted fill and outline. Stack the rows in a narrow catalog. Keep the Set and Rarity labels visible with their values and reserve room for Clear so the Trait field stays still.
  - Keep card details open when a printing changes. Update the selected preview and let the user return to the same place in the list.
  - Deck strips start at 48 dp on wide windows and 56 dp on phones. Rows grow to fit their controls and larger text. In tight side-deck rows, the move and quantity controls sit below the card name.
  - On phones, a screen's title shares its row with that screen's main action. Rarely used actions go in a ⋮ menu, or in Settings when they cover the whole app, like Back up all decks. Folders and tags share one row: phones pick a folder from the heading, whose menu lists every folder with its count, New folder, and Rename and Remove for the open one. While a deck is held, the folders spread out as chips so it can be dropped on one.
  - The test hand fans out in groups of up to ten cards. Keep the one-time mulligan explanation visible above **Mulligan** and **Keep hand**. On short screens the six shields appear after keeping the hand. Put **Restart** in the header, away from the two opening choices. Cards drawn later carry a *Draw n* tag in the corner that stays in view.
- **N5. Keep navigation in place.** Line up the Windows sidebars in Decks, Sync and Settings. Let Cards use the available width. Keep selected destinations visible during transitions.
  - **Windows uses the native title bar.** Match its colours to the app theme. Show the Lock On name by itself on the left. Keep the native system menu, minimise, maximise, restore and close controls, window dragging, double-click to maximise, resize edges and Snap. Other systems keep their own title bar.
  - Keep Android navigation within reach. Place phone search and quick filters above it in portrait and beside the grid in short landscape windows. Give each destination a label and honor the label visibility preference. Keep the deck count and Main or Side selection visible while adding cards. Keep the Main or Side destination beside the result count while typing. Center black initials on color swatches, mark selections with a check and name each color for screen readers.
- **N6. Open decks in tabs.** Switching decks should preserve each deck’s search, filters and position. Selecting an open deck should focus its existing tab.
  - On Windows, keep open decks together after the main destinations. On Android, keep the active deck visible as the strip fills up. Long-press an inactive tab to close it.
  - The editor's header (name, colours, legality) sits in its own row under the tabs. Deleting a deck closes its tab. New tabs rise and fade in. Closing a tab removes its actions immediately and lets the adjacent tabs fill the gap. The active desktop tab uses a tinted background and accent text without an underline. The editor fades in place when switching decks. Clicking the active tab keeps the current section and Undo.

## 2. Speed of building

- **S1. One tap per copy.** Adding or removing a copy is a single tap or click from both the card list and the deck list. Card details never sit between the person and a quantity change. (GNDM TCG Dex shipped "Quick Connect" so cards stop needing multiple taps.)
- **S2. Tap the card for details; buttons change counts.** The card body opens details, and the − and + buttons only change quantity. The two never swap places.
- **S3. Every rule limit is visible where you act.** In the card list, a phone grid offers **Add** for the first available copy and switches to quantity controls once added. Cards show a **Max** tag at its copy limit, and an **Off-color** tag when adding it would make a third color. The person learns the rule without trying and failing.
- **S4. Nothing blocks a save.** Illegal or incomplete decks save as drafts. Rules produce messages, never disabled buttons, with one exception: the main deck stops taking copies at a card's copy limit, so + (and To deck, and dropping a card on the deck) rests at Max. The side deck has no limit. A deck already over a limit is never trimmed; it only can't gain more until copies come out.
- **S5. Results update as you type.** Search and filters apply immediately, with no Search button, and the result count is always on screen.

## 3. Information and feedback

- **I1. Keep numbers steady.** Write counts as `current/limit` throughout the app, for example `Main 42/50`. Use tabular figures so the total stays in place as quantities change.
- **I2. Deck health in one line.** Every deck header shows its legal or draft state, its main-deck count, and its colors, with no scrolling needed.
- **I3. Explain the rule with the problem.** A legality message names the card, the count and the limit (*"Inferno Lancer has 5 copies; the limit is 4"*), never just *"Invalid deck."*
- **I4. Color is never the only signal.** Card colors always come with their name or initial, and status tags always include a word. Every round card badge uses black initials and cost numbers, including purple. Muted filters change the fill while keeping the same black text at 4.5:1 contrast or higher. Charts tell series apart by position or label as well as colour.
- **I5. Label every icon.** An icon on its own needs a text label next to it or an accessible description plus a tooltip on desktop. Navigation is never icon-only (N5). (A reviewer criticized Aniimo's controller menu for having "the most incomprehensible buttons for any given action.")
- **I6. One icon set.** Draw [outline icons](../assets) on a 24 × 24 canvas with a 2-unit stroke, round caps and joins, and no fill. Keep the paths in one styled group so [Android](../android/build.ps1) can use the same geometry as Windows. Match the label’s tint, including on selection. Check the gaps and alignment at 16, 18, 20 and 24 pixels in both themes.

## 4. Calm by default

- **C1. Keep status quiet.** Show transfer progress and failures in Sync. Reserve brief notifications for completed actions, errors and Undo. Keep the editor usable during background checks.
- **C2. Undo instead of "Are you sure?"** Reversible actions such as deleting a deck or clearing a section happen immediately and offer **Undo** in a snackbar. A confirmation dialog is only for actions undo can't reverse, such as forgetting a paired device or overwriting from a backup. A dialog is never the first answer to a task that could happen in place.
- **C3. One bulk action instead of many single ones.** When something applies to many items, offer it once, such as *Clear section* or *Sync now*. (Aniimo reviewers asked for a claim-all.)
- **C4. Pick from options, don't type.** Wherever a value comes from a known list, such as a card name, a color, a tag already in use or a ruleset, offer it as a choice. Typing is the fallback.
- **C5. Plain words.**
  - No exclamation marks, no greeting headlines (the welcome tour opens on *Lock On* and what it is), and no words that sell, such as *seamless*, *unlock*, *supercharge* or *magic*. Say what the thing does.
  - Titles, labels, buttons and one-line notices end without a period (*Deck list copied*, *Deleted Blue Red Aggro*); sentences in body text, and status and error lines from sync, rules and the card database, keep theirs.
  - Short labels: *Search*, not *Search anything…*. A placeholder may carry the result count (S5).
  - A change says what it compares to (*+2 wins vs last version*), and a number never stands alone without its label.
  - No *New*, *Beta* or *Pro* badges. Something new is announced once in the changelog.
  - A question in a dialog's title is not asked again underneath: the line under *Delete Blue Red Aggro?* says what happens next.
  - Buttons name their action (*Compare*, *Keep both*), never *OK* or *Yes*.

## 4a. States

Every screen is checked in all of its states, not only the full, happy one (impeccable's product floor).

- **E1. Every control has its states.** Rest, hover on desktop, pressed, keyboard focus and selected, plus disabled where an action is truly impossible (S4 still applies: rules never disable a save) and loading where it waits. One state looks the same on every control: hover and press are washes (K3), focus and selection are the selection line (V1).
- **E2. Loading keeps the shape.** Cards load into their drawn placeholder (V4a) and lists keep their rows, so nothing shifts when content arrives. The reticle spinner is for a whole operation, such as a sync or a card database download, never in the middle of content.
- **E3. Empty states teach.** An empty screen says in one line what goes there and offers the action that fills it: no decks shows **New deck**, a search with no results offers to clear the filters that hid them. No filler illustration.
- **E4. Real content in every check.** Screens are reviewed with long card and deck names, a 50-card deck, a deck with nothing in it, three-colour edge cases and the error states of sync and the card database (K7).

## 5. Look and feel

Lock On follows the philosophy of Nintendo's recent menus (Switch 2 era) inside Stella Sora's dusk: simple yet functional, removing anything uncomfortable before adding anything. A quiet sky frames calm, solid panels, with rounded type and rounded rectangles, and the cards are the one bright thing on a screen. That is unslop's "quiet chrome, rich moments" and impeccable's "brand lives in precise details": the chrome uses the ink ramp and one accent, and the colour belongs to the cards. Material 3 supplies behaviour, menus, text fields and accessibility. The deck-builder patterns come from the games players praise most: Hearthstone, Marvel Snap, Legends of Runeterra and Master Duel (see [research](#research-behind-the-rules)). See the [desktop interface](../src/ui.rs) and [Android views](../android/src/MainActivity.java).

- **V1. Solid panels over sky.**
  - Large panels are calm and solid: white by day and a raised step of the dusk ink at twilight. The sky frames them rather than showing through. Nothing is frosted or blurred.
  - Use a single, low-contrast line of even weight around a panel.
  - Use surface colours and hairlines to separate panels. Reserve shadows for menus, dialogs and notifications above the content.
  - Fills are flat. No gradient runs from one hue to another on a panel, a bar or a button, no text is filled with a gradient, and nothing glows behind content: a card's details show the card on the plain panel. A scrim that keeps text readable over art, the sky's tone shift (V7), the fade at the end of a sideways row and the working light of V5 (a directional gradient on things that are loading, syncing or filling) are the exceptions.
  - Use 14 dp corners on panels and 12 dp on tiles. Buttons use 10 dp corners on mobile and 8 dp on desktop so adjacent controls read as a group. Dialogs retain Material’s 28 dp corners.
  - An inset control 4 dp inside a track follows the outer radius minus 4 dp.
  - Use consistent buttons, tabs, chips and switches. Preserve the platform’s roles, focus behaviour, states, hit areas and accessibility semantics. Give dialogs a visible way to cancel or close.
  - **Selection.** Highlight the current destination and use a consistent accent for active controls. Combine the tint with an outline or check mark for selected filters.
  - **Selection outline (desktop):** one solid 2 dp line in the theme's accent, flush on the inside of the shape's edge, with no gap and no gradient. Cards, deck tiles, deck rows, printings, chips that are on, focused search fields and open versions all use it; colour dots wear it just outside the dot.
- **V2. Section headers.** The label in sentence case with its count beside it in the quieter ink, such as `Units 32`. No rules, sparkles or kicker labels above a heading. A count is never a tinted pill, and a tile of one number is its label and the number, with no icon, sparkline or mini chart to fill it (Analysis: Burst, Blockers, Links).
- **V2a. Type.**
  - Set headings and titles in Quicksand 700. Windows uses [Lock On UI](../assets/lock-on-ui-bold.ttf), a desktop variant of the same font with rounded strokes aligned to the baseline. Use bold system text for the centered color initials. Use the platform sans at 500 for labels and buttons and 400 for body copy. Dense toolbars stay quiet while deck names stand out. Use tabular figures for changing counts.
  - Use sentence case except for the short Library and Folders section labels. Nothing is set in capitals with wide tracking. Small text never gets negative tracking; labels may open slightly (0.2 sp).
  - No italic for emphasis in the interface.
  - Text sizes come from the Material type roles, never hand-picked per screen, and are in sp, so they follow the system's font size.
- **V3. Colour roles.**
  - **The neutrals are one ink ramp tinted toward the dusk.** Ground, panels, raised steps, hairlines and text all come from it. Light mode is a pale, quiet sky; dark mode is a deep dusk, never pure black unless Pure black is on (V3a). The tint is kept low so a surface reads as night or day first and blue second: at most 0.03 OKLCH chroma for the dark ground and panels, and 0.015 for the light ones. Cards lie directly on the sky, so it stays low in colour and well away from the card faces' brightness.
  - **Light mode.** Place white panels on a pale tinted ground and give tiles a 16% ink hairline. This separates artwork, titles and status from the background. Controls keep their own neutral fill.
  - **Three text roles:** primary (`onSurface`), secondary (`onSurfaceVariant`) and muted. Muted is for meta and captions only and still reaches 4.5:1. No fourth near-identical tint.
  - **Primary (teal)** is the one accent of the chrome. It means "you can act" or "selected": primary buttons, the selected tab, chip, segment and destination, **+**, and counts in the deck. It covers a few percent of a screen, never a whole region.
  - **Secondary (sky blue)** is for information, such as an info notice or a link, and never fills a control. Charts are one slate ramp, so a bar never reads as a card colour or an action.
  - **Tertiary (soft gold)** is for celebration only: a full gauge, a finished sync and the Lock On moment. There is one gold, #FFC34D, for every fill and for text at twilight. Text on a day panel uses the darker #9A6200, because the gold can't carry text on white.
  - **Errors** keep Material's error role, toned to sit in the palette.
  - **Card colours** are for card identity: cost orbs, the card faces and a deck tile's colour tint. They never colour chrome.
  - **The logo** keeps its own white tile and cobalt blue mark (V9), whatever the accent. It carries no label and sits apart from the nav, so it reads as the logo, not a button.
  - A full deck that needs review holds its gauge in slate rather than gold.
- **V3a. Material You colours, on by default.** Where the system has an accent colour, Lock On's palette is a full Material 3 scheme built from it, as the system's own apps build theirs: from the wallpaper on Android 12 and later, and from the accent colour on Windows, macOS and GNOME. Where the system has no accent, or **Material You colors** is turned off in Settings › Appearance, the scheme is built from the **Theme color**: Material's baseline purple (#6750A4, Tonal spot) by default, as in Metrolist, or one of the person's own. Sky and Twilight's own teal and dusk stay one tap away as the Lock On swatch. Pure black stays off and the Theme follows the system unless changed; the Theme choice still picks day or night either way.
  - **Material colour roles.** Use shared roles for text, controls, surfaces, outlines and errors. Check foreground contrast with system colours and custom accents.
  - **Lock On's own tones sit on Material's surface ladder**. At twilight the sky runs through the lowest surface steps and panels take `surfaceContainerHigh`, with `surfaceContainerHighest` for raised steps. By day the sky uses `surfaceContainerLow` under white panels (`surfaceContainerLowest`). The chosen option's thumb in a segmented control is the `secondaryContainer` with `onSecondaryContainer` text, as in Material's segmented buttons, and badges and zone chips use it too. Muted text runs from the outline toward `onSurfaceVariant` until it reaches 4.5:1 on the raised step. The dark ground is Material's: a near-black surface tinted toward the accent, darker than Twilight's dusk.
  - **Color style.** Settings › Appearance › **Color style** picks Material's scheme style: **Tonal spot** (the default and the system's own: a calm accent with quiet tinted surfaces), **Neutral** (almost grey), **Vibrant** (stronger colour in the accents and surfaces) or **Expressive** (the accent's hue turned for a livelier mix). Any style other than Tonal spot is built from the accent, even on Android. With Tonal spot or Neutral the sky stays within 0.035 OKLCH chroma, so the cards stay the brightest thing on a screen; Vibrant and Expressive are the person's choice to colour more.
  - **Pure black.** Settings › Appearance › **Pure black** (shown unless the theme is Sky) turns the dark theme's ground black, with Material You colours or Twilight, for OLED screens. The background, surface and lower surface steps go black. Panels keep their raised steps, so they still stand off the ground and the cards sit on black.
  - **Meanings stay put.** Celebration gold (tertiary), the card colours, the chart slates and the app icon's white and cobalt blue don't follow the accent, because each one says something. The error red comes from the scheme, and Material keeps it red whatever the accent.
  - **Readable whatever the accent.** Action labels, text on the ground and on panels, muted text, container text and the chosen option on its thumb all clear 4.5:1 in every style, with or without pure black.
  - **Theme color.** Whenever the system's accent isn't in use (Material You colors off, Android before 12, a system that names no accent, or an accent too grey to act as one: below 0.035 chroma, such as macOS's graphite), Settings › Appearance shows **Theme color**, and Settings says why under the switch. It offers Lock On's own Sky and Twilight (the default), six ready-made colours (purple, blue, green, rose, red and gold, from Material's sample seeds), in one row across the panel, and a hex field under them for any other colour; a typed colour is shown in the field rather than as a swatch. Each swatch is drawn from the scheme it makes, in the current theme and colour style: primary over the secondary and primary container. A colour picked here is built into a scheme exactly like an accent, in the chosen colour style and with pure black, and **Color style** shows while one is chosen. It never takes Android's own wallpaper scheme. A typed colour is taken however grey, since the person chose it. The theme colour syncs between devices with the other settings.
  - **No accent, no colour picked, no change.** With no accent in use and Lock On picked as the theme colour, Sky and Twilight's own colours show.
  - **It follows the system.** The accent, the system's schemes and the contrast setting are read at launch and whenever Lock On comes back to the front, and a change, including a new style or pure black, crossfades like a change of theme (V5). The launch screen's background is the app's own ground, so it follows the accent and pure black too, while the icon on it keeps its white and cobalt blue. Android's system splash takes the system's own Material You neutral for its ground, since the system draws it before Lock On runs.
- **V4. Card faces carry identity at a glance.** A tile always shows its cost (top-left). With artwork, the image sits over the drawn face, so a slow or broken link never leaves a blank.
  - A card without artwork gets a drawn face laid out like a printed card: the card's colour, a corner tab with the cost and the level under it, the type's line symbol where the art would be, and a deep band along the bottom with the name on up to two lines, the colour and type in words (*Blue unit*) and AP / HP. Words only ever sit on the deep tone, never on the bright face, so they read on every colour. The band is one height on every card, so symbols and bands line up across a grid.
  - Card types use the same outline weight as the rest of the toolbar. Use a shield for a unit, a person for a pilot, a bolt for a command, a castle for a base and a cube for a resource. Keep these silhouettes distinct at the smallest chip size.
  - Small faces drop what they can't hold: below 96 dp only the colour, the cost and the symbol; below 48 dp only the colour and the symbol.
- **V4a. Cards are never cropped where they are the subject.**
  - Grid tiles, the test hand, card details and printings show the whole card at its real 63:88 shape, with high-quality filtering. Cost and AP/HP are never covered.
  - The test hand's fan is the one place cards overlap, because a held hand reads as a hand. Each card's cost stays in view, the card under the pointer comes to the front, and a tap opens any card whole.
  - The editor banner and both deck galleries use a crop of a single cover illustration. Deck strips show a thumbnail. On phones, a row of decks without cover art uses initials in a compact layout.
  - Names aren't repeated under cards that already print them.
  - Cards without artwork get a drawn placeholder in the same shape, so grids never shift when images load.
- **V5. Motion explains and gives feedback, quietly.** Every animation answers *what changed*, *where did I go* or *what can I touch*, and none of it competes with the cards. Short distances, small scales, no visible bounce, and nothing shimmers or sparkles. Things that move are fluid springs: damped at 0.9, so a spring settles with weight but never bounces visibly, and a second tap mid-way redirects it with the speed it has instead of starting over. Colours and fades keep the timed curves. Check reduced motion and the default transitions on both platforms.
  - **After Gemini** ([Google Design, "Gemini AI visual design"](https://design.google/library/gemini-ai-visual-design)): motion is functional, every animation has a start that mirrors the action that caused it and a clear end, things that travel gather for a moment and then release, and energy has a direction. Lock On takes the movement and the working light from it, not its glow behind content or its blurred shapes.
  - **Timing.** Allow 90 ms for small exits, 140 ms for common changes, 190 ms for larger moves and up to 230 ms for panel entrances. Use a short ease-out for navigation. Stagger cards in a deal by 18 ms. In the enlarged viewer, follow the latest pointer or finger position with a critically damped spring that reaches 90% of a step in about 150 ms. Stop scheduling frames at rest.
  - **Android.** Keep the bottom dock and system controls on the same surface. Fade a stationary highlight under the selected icon. On press or hover, change the tint within the target and keep the label in place. Fade out the old page while the new page settles from 97.5% scale. Anchor small menus beside their row. Use a short fade and 95% to 100% scale for popups. Skip transitions with Reduced motion.
  - **Desktop.** The app notes where each press lands. A dialog or menu that a press opened grows out of that point from 80% of its size, clamped to its own edges, over 230 ms, and a deck opened from its tile grows out of the tile from 85% and goes back into it when you leave. Opened from the keyboard, they grow from their centre or drift in from the side as before.
  - **Working light:** while something works, its light has a direction, sharp and solid at the leading edge and diffusing toward the tail: the reticle spinner's arc, the band round a syncing device's rim, a transfer bar and its indeterminate sweep, and a deck gauge while it fills. Looking for devices sends soft rings rippling out from the reticle, like Gemini's listening waves. None of it plays at rest, and none of it sits behind cards.
  - **What moves:** transforms, opacity and colour. Width, height and position changes in layout glide only through the list and reveal helpers below, never by animating a size by hand.
  - **Predictive back (Android):** during the back gesture, the deck being left shrinks toward 90% and shifts with the finger, its corners rounding, and the tab beneath shows through. Letting go finishes the move from there; a cancelled gesture springs back to whole.
  - **Navigation:** going deeper drifts a short way forward, coming back drifts back, and switching tabs drifts the new screen in from the side of the tab picked while the old one gives way the other way. On phones the bar's teal plate travels to the new tab with its leading edge first and its tail catching up, so it stretches toward the tab and gathers there. Nothing plays on app start; the app loads straight into the task.
  - **Launch screen:** the app icon (the cobalt blue mark on its white disc) centred on the app's own ground, as Android's own splash screen draws it, with no ring, words or progress. It covers the app while the tabs and recent decks build and load their cards underneath, so the first look at each doesn't stutter, then the app opens from its mark, after Vanguard Energy's opening: the icon locks on, tightening to 40% and turning a quarter as it fades, the ground clears, the screens rise into place from a little below, and the navigation slides in last, within 430 ms, without blocking a touch. With motion reduced, skip the movement and finish any fade within 90 ms. On Android 12 and later the system's splash itself stays up until then, so there is only one launch screen, and plays the same exit; elsewhere, and on desktop, the app draws the same picture, with the title bar in its colour until it fades.
  - **Arriving and revealing:** dialogs and popups fade in while growing from just under their size. Banners and hints unfold into place and fold away, so what is below them glides instead of jumping. Swapped content, such as a stamp or a pair of buttons, fades through.
  - **States warm, never switch:** a gauge warms from teal to gold to red, and a picked item's light moves to it.
  - **Lists:** rows glide when cards are added, removed or regrouped.
  - **Numbers:** they roll up a short way when they grow and down when they shrink. A count that grows also nudges up in size by a few percent.
  - **Adding and removing:** the card or strip wears a solid 2 dp line, the same as selection, for about a third of a second: teal when a copy is added, red when one is removed. The count says the rest.
  - **Hover (desktop):** cards rise a few pixels and wear the selection line, with no shadow and no change of size. The card's drawing rises, not its hit area, so a pointer near the edge never flickers between hover and rest. Strips ease into their art. Buttons brighten a touch, and rows and tiles take a 4% ink wash. Resting on a card for a moment opens the whole card beside it, never over it.
  - **Charts:** bars grow into place.
  - **Test hand** cards arrive back first and turn face up. Shields only turn over on request. Reduced motion shows each final state immediately.
  - **Touch:** one answer everywhere, with a flat 8% ink wash over the thing's own shape, on at once and gone 90 ms after letting go, with no ripple, no circle and nothing that follows the finger. Tiles, cards and buttons also gather in to 97% while held and are released back when you let go. Keyboard focus is the selection line. Nothing on touch glows. Holding the export preview to open it uses the same wash and sink. A card held up to inspect is the one thing that tilts, because it follows the finger, with one solid rim in the card's colour. Phones give a light tick on each +/−.
  - **Legality feedback.** When a draft becomes legal, draw attention to the gauge and its label. Skip this animation when reopening a legal deck or switching to it.
  - **Loops:** nothing loops except progress, and progress uses the reticle spinner, or on a device tile that is syncing or sending, a band of light running round its rim. Looking for devices adds the listening rings. The sky is static.
  - **Reduced motion:** with the system's "Remove animations" setting on, every animation becomes an instant change or a very short fade. Tilt, bumps, the add and remove line, the listening rings, growing from a press and the Lock On moment's check, gold edge and bloom are skipped, but colour and state changes that confirm an action still show: the gauge still turns gold and the tag still reads *Legal*.
- **V6. Dark and light are equals.** Both themes use the same colour roles, and each is composed on its own, never inverted from the other. Contrast is at least 4.5:1 for text and 3:1 for large text, controls, icons, focus lines and tags, including text over the sky and over card art.
- **V7. Decoration is never the only signal, and rarely there at all.**
  - **The sky:** one quiet gradient from top to bottom, a tone shift within one colour of the ink ramp: pale grey-blue by day, deep dusk at twilight. Nothing glows or floats in it.
  - **The Lock On mark:** a bold ring with four short studs and a big center dot, all in one colour, thick enough to hold at 16 px. The app icon is flat: the mark in cobalt blue (#2F5FD0) on a single white tile, with no gradient, glow or shading. On Android 13 and later the themed icon is the mark alone, tinted by the system. The mark appears in the player card's badge and as the launcher icon. Face-down cards in practice use the [Gundam card back](../assets/gundam-card-back.webp).
  - **States that need attention,** a deck conflict and a failed sync, use the error role's tint, its icon and words that explain them (I4, T3). No coloured edge bar or stripe pattern marks them (K8).
  - All of these are original shapes, not official logos or artwork.
- **V8. Game deck-builder patterns.**
  - **Deck cards:** the deck list shows each card small and whole, at its real shape, grouped by type. A − count + plate sits underneath. Desktop fits as many 104 dp cards as the panel holds, with 40 dp targets. Phones show cards three across from about 390 dp. Give each a two-line name slot for legibility and 44 dp quantity targets.
  - **Card view** opens by default on phones. Desktop starts with a list of named strips beside the card gallery. Settings’ **Open decks as card images** overrides the device default. Change the current view beside the pinned section counts. Select a count to jump to a card type or to the side deck.
  - **Counts.** Show one readable quantity per card. Make the copy limit clear. Leave space between the art and the quantity controls.
  - **Gauges:** `Main 42/50` is a rounded bar, the one progress shape for a single goal. They're teal while filling, gold when full and legal, and red when over. A full draft or a deck awaiting conflict resolution stays slate so it cannot be mistaken for a legal deck. Nothing is drawn on the bar itself (K8).
  - **Level curve** lives in Analysis. Keep the section navigator in view while the deck scrolls.
  - **Analysis:** one main chart leads and is the biggest thing in the tab; the rest are smaller and of a different kind, such as number tiles or a short ranked list, never a second chart of the same size. Bars are slate, on a muted grid with muted labels.
  - **Deck tiles.** On phones in compact view, frame one illustration from the chosen cover so it stays recognizable at small sizes. Phone galleries show the chosen cover in front of two distinct main deck cards, with the deck colours behind them. The Windows gallery uses one wide illustration per tile and keeps colour initials on the solid row with the deck name. Use initials when artwork is unavailable. Desktop opens in gallery view with artwork. Phones open in compact rows. Show All, Legal and Drafts above the unfiled and filed decks together. Counts reflect the current search. The heading opens a folder menu. Keep the view switch beside Sort. State and main deck count stay visible on a solid surface. Reserve the gauge for editing so rows of legal decks do not compete with drafts.
  - **Hero banner:** the editor header is a solid strip with the cover art fading in from the right under a scrim, so the deck's name always sits on calm space.
- **V9. Keep navigation consistent with the theme** (N5).
  - **The brand** is the cobalt blue Lock On mark on white in both themes. Keep it on the launch screen, taskbar, installer and shortcuts. The Windows title bar and navigation row omit the logo. On other platforms the brand tile at the start of the band gives way to the back button inside a deck. Wide screens carry no page title beside the navigation. The selected item names the screen.
  - Set the selected destination apart with a tinted background and a readable label.
  - **Window controls** (N5, desktop) stay in the native title bar. Leave the caption buttons, hit targets, hover feedback and keyboard shortcuts to the operating system.
  - **Deck tabs** (N6) should remain distinct from the main destinations and use the theme accent for the current deck.

## 5a. Consistency (checked on every change)

Compare controls with the same purpose across screens. Look for off-scale spacing, inconsistent control states and decoration that could be mistaken for an action. Check the [Windows title bar guidance](https://learn.microsoft.com/en-us/WINDOWS/APPS/design/basics/titlebar-design) when changing window integration.

- **K1. One height per row.** Buttons, fields and icon buttons that share a row start at 48 dp on phones and 40 dp on desktop. Allow extra height for wrapped labels.
- **K2. Same rank, same size.** Controls of equal rank are equal in size. Rank shows through fill (teal, panel, text) and labels, never through sizes that drift apart.
- **K3. One control recipe on desktop.** Two heights: 40 dp with 8 dp corners for toolbars and buttons, 32 dp with 10 dp corners for chips and small icon buttons. Everything that isn't teal is one flat wash of ink, with no rim unless selected or focused. Hover is one step of fill and press another; nothing else changes. A thumb or button inside a track sits 4 dp in with 8 dp corners. The card list and the deck panel share one stepper: a control-height plate with − count + inside. Phones keep their own sizes.
- **K4. Icon-only actions have a body.** Back, Export, ⋮ and similar use a rounded square, never a bare glyph. Back sits 12–16 dp from the title beside it.
- **K5. Let the layout explain.** No subtitle under a screen title, no description under a setting whose name and options already say it, and one heading per group, not a heading over a single label. Words appear for news (an update, a pending name), problems (I3) and trust (T2), not to narrate what is on screen.
- **K6. Spacing on a 4 dp grid.** Gaps are 4, 8, 12, 16 or 24 dp, and similar gaps match across screens. Fixed heights and widths are multiples of 4 too. A 2 dp step is for nudges inside a small control. An odd value stays only where it centres or lines something up, or inside a drawn mark (the reticle, a card's face, a stroke). The saved deck image keeps its own measurements, which place counts against the card art. Space shows grouping: the gap inside a group is smaller than the gap between groups, and a heading sits closer to what it heads than to what is above it. Icons, labels and numbers each line up in one column.
- **K7. Check in pictures.** Review interface changes in both themes and at desktop and phone sizes. Run the [Windows walkthroughs](UI_PLAN.md) and check the affected flows on Android. For Windows, inspect the native caption and system menus separately.
- **K8. No stray marks.** Selection is a fill or the selection line, never an edge bar or underline. No coloured bar or stripe runs down the side of a card, row, banner or notice. No rule, sparkle or glow sits where it could be read as a control or a state: no lines under banners, nothing drawn on a gauge.
- **K9. The parts we didn't draw carry the theme too.** Text selection, the text cursor, scrollbars and keyboard focus take their colours from the palette, not from the platform's defaults.

## 6. Reach and input

- **R1. 48 dp touch targets** on Android, including quantity buttons, even when they look smaller, with at least 8 dp between neighbouring targets.
- **R2. Keyboard first on desktop.** `Ctrl+F` focuses search, `Esc` goes back, `Ctrl+W` and `Ctrl+Tab` work the deck tabs (N6), and `+` / `−` change the focused card's count. Every action also works with a mouse. A shortcut shown in the interface is a small keycap, like the `Ctrl F` in the search field.
- **R3. Thumb zone on phones.** Navigation, including the editor's sections, and primary actions (Keep / Draw, Sync now) sit in the lower half of the screen. In a populated library New deck sits beside the folder title, so a floating button never hides a deck's count or menu. The empty library keeps its actions at the bottom. A switch for a screen's own content (Sync's Devices / Send decks) sits directly above that content; navigation and the primary action stay in the lower half.
- **R4. Offline editing.** Deck building and practice work offline. Failed syncs or downloads must leave local decks usable.
- **R5. Edge to edge on phones.** The sky runs under the status and navigation bars, and content respects the system insets, the display cutout and the keyboard, so nothing hides behind them.
- **R6. Space around pinned actions.** Leave 24 dp from the bottom of the action row to the top of navigation, plus 12 dp above the row and 16 dp at the sides. Measure the gap from the painted controls. The navigation bar and gesture area occupy their own space. Above an open keyboard leave 12 dp. On short landscape screens place the Test and Matches actions beside the content when both fit.

## 7. Trust (sync and data)

- **T1. Never silently discard an edit.** Conflicting versions are kept and compared side by side, and the person chooses.
- **T2. Show where data lives.** Sync identifies this device and explains that the connection uses the local network without an account. The sync options describe what each direction transfers. This distinction matters because matching another device can also replace settings and the card list.
- **T3. Errors say what to do next.** *"Could not reach the desktop. Check that Lock On is open on it…"*, not error codes.
- **T4. No ads and no upsell.** These are the most common complaints in Gundam deck-builder store reviews.
- **T5. Make sync deliberate.** Show incoming requests in Sync. Distinguish a merge from sending a copy. Name the receiving device and explain what mirroring will replace before confirming.
- **T6. Seeing is not trusting.** Devices found on the network are listed with one tap to connect, but nothing pairs until a person on the computer confirms a 6-digit number that matches the phone's. Codes from QR or typing are optional extras, never the only safeguard.

---

## Research behind the rules

**Craft guides**

- [Lucide’s icon guide](https://lucide.dev/guide/design/icon-design-guide) and [Tabler Icons](https://github.com/tabler/tabler-icons) inform I6. Use open gaps and round joins. Give each action a distinct silhouette. Sort uses opposing arrows, Decks uses layers and Copy uses overlapping squares.
- The [UI UX Pro Max guidelines](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill/blob/main/src/ui-ux-pro-max/data/ux-guidelines.csv) inform the Android layout. Aim for 48 dp touch targets, keep focused fields above the keyboard and reflow labels before they clip.

- **unslop (Damir Sokolovsky, [heydamir/unslop](https://github.com/heydamir/unslop), CC BY 4.0)** turns generated-looking UI into a designed one by fixing spacing, colour, icons, copy, type, layout, details, visuals and motion, in that order, after writing a five-line direction.
  - Taken into Lock On: the direction (section 0) and the template check, quiet chrome with the colour in the cards, one tinted neutral ramp with a low chroma cap and three text roles (V3), one accent, no hue gradients, gradient text or glows (V1), flat logo (V7), sentence case, 400 to 600 weights and no italic (V2a), plain copy and no badges (C5), spacing that shows grouping (K6), charts with one lead (V8) and motion that never loops or bounces (V5).
- **impeccable (Paul Bakaus, [pbakaus/impeccable](https://github.com/pbakaus/impeccable), Apache 2.0)** is a design skill with a craft floor, product (Operate) rules, Android rules, and critique heuristics.
  - Taken into Lock On: Operate mode and "the brief wins" (section 0, and the navy choice), the states floor (section 4a), no modal as the first answer (C2), no side stripes or decorative glass (K8, V1), skinned controls that keep Material's semantics (V1), labelled navigation (N5), predictive back (N3), 8 dp between targets (R1), edge-to-edge insets (R5), sp type from the Material roles (V2a), themed platform surfaces (K9), a still hit area on hover and exits faster than entrances (V5), and the font-scale check (K7).

**Inspiration games**

- **Stella Sora (Yostar).** Reviewers praise a clean, modern, intuitive UI with clear labels, few nested menus and very smooth animation ([Game8 review](https://game8.co/articles/reviews/stella-sora-review)). Its "retro-future" look mixes fantasy characters with 90s-style tech, and its menus are compared to Persona 5 ([TapTap review](https://www.taptap.io/post/10565172)). Its run-based *Potentials* system offers a choice of three and saves good builds as reusable *Records* ([Game8](https://game8.co/articles/reviews/stella-sora-review), [Oslink guide](https://www.oslink.io/blog/guide/stella-sora-beginner-guide.html)).
  - Taken into Lock On: the dusk world (section 0), stylised details (V2, V7), shallow navigation (N2), clear labels (I5), purposeful motion (V5), and the sample hand's "draw and judge" loop.
- **Aniimo (Pawprint Studio).** One review praises a UI that is "clean and fast in design" with "clear and precise information", including showing which creature suits gliding, swimming or climbing ([GamingOnPhone](https://gamingonphone.com/reviews/aniimo-game-review/)). Others criticize a 16-icon menu, reward systems that "scream at you from multiple menus", constant interruptions, unclear button prompts, and having no claim-all ([Siliconera](https://www.siliconera.com/review-aniimo-is-a-constantly-distracting-experience/), [Lootlevelchill](https://lootlevelchill.com/reviews/aniimo-review/), [Dualshockers](https://www.dualshockers.com/aniimo-review/)).
  - Taken into Lock On: suitability tags (S3, from the gliding/swimming hints), and the anti-patterns behind N1, C1, C3 and I5.

**Game deck builders (for V1, V5 and V8)**

No published UI teardown of these deck builders turned up, so where no source is linked, the pattern comes from how the game behaves.

- **Hearthstone (Blizzard)** is widely called the friendliest digital card game UI, built to feel like a tactile physical box ([GDC 2015, "Hearthstone: How to Create an Immersive User Interface"](https://gdcvault.com/play/1022036/Hearthstone-How-to-Create-an), [collection manager](https://hearthstone.wiki.gg/wiki/Collection)).
  - Taken into Lock On: deck-list card strips with a cost gem and an art crop, hover lift, and deck boxes.
- **Marvel Snap (Second Dinner)** is praised for a clean mobile interface where every tap gets visual feedback ([MobileSyrup](https://mobilesyrup.com/2022/10/29/marvel-snap-mobile-game-review/), [GamersDecide](https://gamersdecide.com/articles/marvel-snap-review)).
  - Taken into Lock On: press and hover feedback, add and remove lines, and counts that nudge when they grow.
- **Legends of Runeterra (Riot)** shows copies as pips and lets region colours drive a deck's identity ([patch 0.9.1](https://invenglobal.com/articles/10550/patch-091-speeds-up-animations-introduces-jinx-and-garen-themed-boards-to-legends-of-runeterra), [deck building](https://invenglobal.com/articles/9832/guide-how-do-you-build-a-deck-in-legends-of-runeterra)).
  - Taken into Lock On: colour orbs and the card's own colour as its identity.
- **Yu-Gi-Oh! Master Duel (Konami)** is praised for fast filtering across thousands of cards ([Seafoam Gaming](https://seafoamgaming.com/2022/02/07/yu-gi-oh-master-duel-ios-xbox-series-x-switch-eshop-review/)).
  - Lock On already followed this with S5.
- **MTG Arena (Wizards)** is the counterexample, criticised for an editor where the big picture is hard to see ([Giant Bomb](https://giantbomb.com/users/7077/articles/some-thoughts-on-magic-the-gathering-arena)).
  - Taken into Lock On: its level curve beside the deck list.
- **Mecha HUDs:** *Gundam: Senjou no Kizuna II*'s cockpit HUD ([HUDS+GUIS](https://www.hudsandguis.com/home/2024/gundam-arcade)) and Hawken's grid-based HUDs with a single yellow accent ([HUDS+GUIS](https://www.hudsandguis.com/2013/11/27/hawken-mech-huds/)).
  - The Lock On reticle carries through to the app icon and progress indicator.
- **Stella Sora's home screen** informed the sky background and solid panels (V1).

**Other Gundam Card Game builders**

- **ExBurst.dev** ([deck builder](https://exburst.dev/gundam/deckbuilder)) puts the card list on the left with grid/list views, − / + and quick 1–4 buttons, and the deck on the right.
  - Sorting by level, ID, name, cost, AP, HP, price and rarity, with a group-by-type view.
  - Deck tabs for Stats, Considering, Notes, W/L% and Versions, plus a Warnings tab.
  - On mobile, Cards / Deck (n/50) / Warnings tabs, and keyboard shortcuts.
- **GNDM TCG Dex** ([App Store](https://apps.apple.com/us/app/gndm-tcg-dex/id6746962562)) has a card database with many filters, main and resource deck validation, deck links, text export, and a collection with prices.
  - Reviews complain about full-screen ads, restrictive search, stale card data and collection-filter bugs.
- **TCG Stacked** ([deck builder](https://www.tcgstacked.com/gundam/deck-builder)) groups by type with counts, and has deck price, format validation and export. It has no playtesting.
- **The official Teaching App** ([App Store](https://apps.apple.com/us/app/-/id6745876331)) builds decks by picking a deck color first.

**What players want, from listings, store reviews and feature sets.** Reddit couldn't be read directly, so this comes from what the tools compete on and what their reviews ask for:
- fast adding, with no multi-tap
- validation for both decks
- type grouping and sorting
- curve and type stats
- notes, versions, and a "considering" list
- text and link sharing
- a test hand, which none of the builders above offer
- collection and price information
- no ads

**Official setup rules used by the sample hand.** Draw 5, with one redraw that sends the hand to the bottom of the deck and draws 5 new cards. Then place the top 6 cards as shields, plus an EX Base, and an EX Resource for Player Two ([rules Q&A](https://gundam-gcg.com/en/pdf/rule-qa_en.pdf), [Play Guide](https://www.gundam-gcg.com/en/welcome/playguide.php)).

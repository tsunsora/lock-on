package app.lockon.ui.decks

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.lerp
import app.lockon.model.Card
import app.lockon.ui.components.CardFan
import app.lockon.ui.components.panelFill
import app.lockon.ui.components.CardArtwork
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import app.lockon.AppContainer
import app.lockon.model.CardColor
import app.lockon.model.DeckSection
import app.lockon.model.DeckSummary
import app.lockon.model.Ruleset
import app.lockon.platform.FileBridge
import app.lockon.platform.ageLabel
import app.lockon.rules.DeckValidator
import app.lockon.rules.MatchStats
import app.lockon.ui.AppState
import app.lockon.ui.Screen
import app.lockon.ui.Tab
import app.lockon.ui.components.CARD_ASPECT
import app.lockon.ui.components.ColorPips
import app.lockon.ui.components.ControlSize
import app.lockon.ui.components.DeckStatusLine
import app.lockon.ui.components.FadeSwap
import app.lockon.ui.components.GameButton
import app.lockon.ui.components.GameButtonStyle
import app.lockon.ui.components.GameDialog
import app.lockon.ui.components.GameMenu
import app.lockon.ui.components.GameMenuDivider
import app.lockon.ui.components.GameMenuItem
import app.lockon.ui.components.GlassIconButton
import app.lockon.ui.components.HairlineWidth
import app.lockon.ui.components.LineIcons
import app.lockon.ui.components.LocalArtwork
import app.lockon.ui.components.LocalNavClearance
import app.lockon.ui.components.LocalScreenShown
import app.lockon.ui.components.Motion
import app.lockon.ui.components.PillChip
import app.lockon.ui.components.PillSearchField
import app.lockon.ui.components.Reveal
import app.lockon.ui.components.ScreenHeader
import app.lockon.ui.components.SoftTile
import app.lockon.ui.components.VerticalScrollBar
import app.lockon.ui.components.ViewToggle
import app.lockon.ui.components.clearOfNav
import app.lockon.ui.components.collectWhileShown
import app.lockon.ui.components.desktopControls
import app.lockon.ui.components.fadeEnd
import app.lockon.ui.components.glassColors
import app.lockon.ui.components.motion
import app.lockon.ui.components.pressScale
import app.lockon.ui.components.pressWash
import app.lockon.ui.components.rememberPrefetchingGridState
import app.lockon.ui.components.selectionEdge
import app.lockon.ui.components.settleAlpha
import app.lockon.ui.io.NewDeckDialog
import app.lockon.ui.theme.LockOnShapes
import app.lockon.ui.theme.readableInk
import androidx.compose.ui.graphics.compositeOver
import app.lockon.ui.theme.TabularNumbers
import app.lockon.ui.theme.cardColor
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private sealed interface LibraryDialog {
    data object New : LibraryDialog
    data object Paste : LibraryDialog
    data class Rename(val deck: DeckSummary) : LibraryDialog
    data class Move(val deck: DeckSummary) : LibraryDialog
    data class Export(val deck: DeckSummary) : LibraryDialog
    /** [with] is a deck dropped on New folder, which goes into it. */
    data class NewFolder(val with: String? = null) : LibraryDialog
    data class RenameFolder(val folder: String) : LibraryDialog
    data class RemoveFolder(val folder: String, val decks: Int) : LibraryDialog
}

/** Which decks the library shows. A folder filters one list rather than opening a screen (UX rule N2). */
private sealed interface FolderFilter {
    data object All : FolderFilter
    data object Legal : FolderFilter
    data object Drafts : FolderFilter
    data object Unfiled : FolderFilter
    data class Named(val name: String) : FolderFilter

    fun matches(deck: DeckSummary, legal: Set<String>) = when (this) {
        Legal -> deck.deckId in legal
        Drafts -> deck.deckId !in legal
        All -> true
        Unfiled -> deck.snapshot.folder == null
        is Named -> deck.snapshot.folder == name
    }
}

@Composable
fun DeckLibraryScreen(container: AppContainer, state: AppState, files: FileBridge) {
    // While a deck is open this screen is kept out of sight, and takes up the deck's saves when it shows again.
    val decks by container.decks.liveDecks.collectWhileShown<List<DeckSummary>?>(null)
    val keptFolders by container.decks.keptFolders.collectAsState(initial = emptyList())
    val cards by container.catalog.cards.collectAsState()
    val ruleset by container.catalog.ruleset.collectAsState()
    var dialog by remember { mutableStateOf<LibraryDialog?>(null) }
    var folderFilter by remember { mutableStateOf<FolderFilter>(FolderFilter.All) }
    var search by remember { mutableStateOf("") }
    val scope = state.appScope

    val list = decks
    val legalIds = remember(list, cards, ruleset) {
        list.orEmpty().filter { !it.hasConflict && DeckValidator.validate(it.snapshot, cards, ruleset).isLegal }
            .mapTo(mutableSetOf()) { it.deckId }
    }
    // Folders holding decks, plus the empty ones this device keeps.
    val folders = remember(list, keptFolders) {
        val counts = list.orEmpty().mapNotNull { it.snapshot.folder }.groupingBy { it }.eachCount()
        (counts + keptFolders.filter { it !in counts }.associateWith { 0 }).toList().sortedBy { it.first.lowercase() }
    }
    val unfiled = list.orEmpty().count { it.snapshot.folder == null }
    // Every way of removing a folder asks first.
    val removeFolder: (String) -> Unit = { name ->
        dialog = LibraryDialog.RemoveFolder(name, folders.firstOrNull { it.first == name }?.second ?: 0)
    }
    val renameFolder: (String) -> Unit = { dialog = LibraryDialog.RenameFolder(it) }
    // Deleting a deck happens at once and offers Undo, so it never asks first (UX rule C2).
    val deleteDeck: (DeckSummary) -> Unit = { deck ->
        scope.launch {
            container.decks.delete(deck.deckId)
            state.notify("Deleted ${deck.snapshot.name}", "Undo") {
                scope.launch { container.decks.restore(deck.deckId, deck.snapshot) }
            }
        }
    }
    // A folder goes when it is removed, here or by its last deck moving out on another device; then show every deck.
    LaunchedEffect(folders, unfiled) {
        val f = folderFilter
        if ((f is FolderFilter.Named && folders.none { it.first == f.name }) || (f == FolderFilter.Unfiled && unfiled == 0)) {
            folderFilter = FolderFilter.All
        }
    }
    // Moves happen at once with Undo, from the Move dialog or a drop on a folder (UX rule C2).
    fun move(deck: DeckSummary, folder: String?) {
        val previous = deck.snapshot.folder
        if (folder == previous) return
        scope.launch {
            val saved = container.decks.moveToFolder(listOf(deck.deckId), folder)
            val message = if (saved == null) "Took ${deck.snapshot.name} out of its folder" else "Moved ${deck.snapshot.name} to $saved"
            state.notify(message, "Undo") { scope.launch { container.decks.moveToFolder(listOf(deck.deckId), previous) } }
        }
    }
    val drag = remember {
        DeckDrag { deck, spot ->
            when (spot) {
                is DeckDropSpot.Folder -> move(deck, spot.name)
                DeckDropSpot.NewFolder -> dialog = LibraryDialog.NewFolder(with = deck.deckId)
            }
        }
    }
    // A filed deck can be dropped on No folder even when no other deck is unfiled.
    val showUnfiled = unfiled > 0 || drag.deck?.snapshot?.folder != null

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val showPlus = maxWidth >= 352.dp && LocalDensity.current.fontScale <= 1.2f
        val roomForTitle = maxWidth >= 1140.dp && LocalDensity.current.fontScale <= 1.2f
        val searchHint = when {
            wide && maxWidth >= 1260.dp && LocalDensity.current.fontScale <= 1.1f -> "Search decks, card names or numbers"
            wide -> "Search decks or cards"
            maxWidth >= 360.dp && LocalDensity.current.fontScale <= 1.15f -> "Deck or card"
            else -> "Search"
        }
        val showSortLabel = maxWidth >= 960.dp
        var deckSort by rememberSaveable { mutableStateOf(DeckSort.LAST_EDITED) }
        Column(Modifier.fillMaxSize()) {
            val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
            // Keep independent choices when a window crosses the breakpoint.
            var wideGallery by rememberSaveable { mutableStateOf<Boolean?>(null) }
            var narrowGallery by rememberSaveable { mutableStateOf(false) }
            val gallery = if (wide) wideGallery ?: LocalArtwork.current.hasArtwork else narrowGallery
            if (wide) ScreenHeader("Decks")
            else Row(
                Modifier.fillMaxWidth().clearOfNav().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (list.isNullOrEmpty()) {
                    Text("Decks", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
                } else {
                    Box(Modifier.weight(1f)) {
                        FolderHeading(list.size, folders, unfiled, showUnfiled, folderFilter, onSelect = { folderFilter = it },
                            onNewFolder = { dialog = LibraryDialog.NewFolder() }, onRename = renameFolder, onRemove = removeFolder)
                    }
                    GameButton("New deck", onClick = { dialog = LibraryDialog.New }, icon = if (showPlus) LineIcons.Plus else null)
                }
            }
            // This screen stays built while hidden, so only Ctrl+F presses made while it shows count.
            val focusSeen = remember { intArrayOf(state.searchFocusRequests) }
            LaunchedEffect(state.searchFocusRequests) {
                if (state.searchFocusRequests != focusSeen[0]) {
                    focusSeen[0] = state.searchFocusRequests
                    if (state.current == null && state.tab == Tab.DECKS) runCatching { searchFocus.requestFocus() }
                }
            }
            Row(Modifier.fillMaxSize()) {
                if (wide && !list.isNullOrEmpty()) {
                    FolderRail(
                        total = list.size, legal = legalIds.size, folders = folders, unfiled = unfiled, showUnfiled = showUnfiled, selected = folderFilter, drag = drag,
                        onSelect = { folderFilter = it }, onNewFolder = { dialog = LibraryDialog.NewFolder() },
                        onRename = renameFolder, onRemove = removeFolder,
                    )
                }
                Box(Modifier.weight(1f).fillMaxSize()) {
                    Column(Modifier.fillMaxSize()) {
                        if (!list.isNullOrEmpty()) {
                            FadeSwap(!wide && drag.deck != null, contentAlignment = Alignment.CenterStart) { dragging ->
                                if (dragging) Row(
                                    Modifier.fillMaxWidth().fadeEnd().horizontalScroll(rememberScrollState()).padding(start = 16.dp, end = 40.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FolderChips(
                                        folders = folders, showUnfiled = showUnfiled, selected = folderFilter, drag = drag,
                                        onSelect = { folderFilter = it }, onNewFolder = { dialog = LibraryDialog.NewFolder() },
                                        onRename = renameFolder, onRemove = removeFolder,
                                    )
                                } else Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (roomForTitle) Text(
                                        when (val filter = folderFilter) {
                                            FolderFilter.All -> "All decks"
                                            FolderFilter.Legal -> "Legal decks"
                                            FolderFilter.Drafts -> "Drafts"
                                            FolderFilter.Unfiled -> "No folder"
                                            is FolderFilter.Named -> filter.name
                                        },
                                        Modifier.widthIn(max = 190.dp).padding(end = 8.dp),
                                        style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    PillSearchField(
                                        search, { search = it }, placeholder = searchHint,
                                        modifier = Modifier.weight(1f).focusRequester(searchFocus),
                                        onClear = if (search.isEmpty()) null else ({ search = "" }),
                                        shortcut = if (wide) "Ctrl F" else null,
                                    )
                                    Box {
                                        var sortMenu by remember { mutableStateOf(false) }
                                        if (showSortLabel) {
                                            GameButton(deckSort.label, onClick = { sortMenu = true }, style = GameButtonStyle.SECONDARY,
                                                icon = LineIcons.Sort, trailingIcon = LineIcons.Chevd, compact = true)
                                        } else GlassIconButton(LineIcons.Sort, "Sort: ${deckSort.label}", { sortMenu = true })
                                        GameMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                            DeckSort.entries.forEach { option ->
                                                GameMenuItem(option.label, onClick = { deckSort = option; sortMenu = false }, selected = option == deckSort)
                                            }
                                        }
                                    }
                                    ViewToggle(gallery, { if (wide) wideGallery = it else narrowGallery = it })
                                    if (wide) GameButton("New deck", onClick = { dialog = LibraryDialog.New }, icon = LineIcons.Plus, compact = true)
                                }
                            }
                        }
                        when {
                            list == null -> Unit
                            list.isEmpty() -> NoDecks(
                                onNew = { dialog = LibraryDialog.New },
                                onPaste = { dialog = LibraryDialog.Paste },
                                onFromDevice = { state.select(Tab.SYNC) },
                                catalog = cards,
                                onBrowse = { state.select(Tab.CARDS) },
                            )
                            else -> {
                                // Searching and changing folders preserve the order, even for tied records.
                                val sorted = remember(list, deckSort) { deckSort.sorted(list) }
                                val results = remember(sorted, search, cards) {
                                    val query = search.trim()
                                    if (query.isEmpty()) sorted else sorted.filter { it.snapshot.matchesSearch(query, cards) }
                                }
                                if (!wide && drag.deck == null && folderFilter !is FolderFilter.Named && folderFilter != FolderFilter.Unfiled) {
                                    val legalCount = remember(results, legalIds) { results.count { it.deckId in legalIds } }
                                    LibraryTabs(results.size, legalCount, folderFilter) { folderFilter = it }
                                }
                                val shown = remember(results, folderFilter, legalIds) {
                                    if (folderFilter == FolderFilter.All) results else results.filter { folderFilter.matches(it, legalIds) }
                                }
                                Reveal(shown.isEmpty()) {
                                    val emptyFolder = folderFilter is FolderFilter.Named && list.none { folderFilter.matches(it, legalIds) }
                                    Text(
                                        if (emptyFolder) "This folder is empty. Create a deck while it's open, or move one here from a deck's menu."
                                        else if (search.isNotBlank()) "No matching decks. Try another deck name, card name or card number."
                                        else if (folderFilter == FolderFilter.Legal) "No legal decks yet. Open a draft to see what it needs."
                                        else "All your decks are legal.",
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                                val gridState = rememberPrefetchingGridState()
                                // A new deck (made, imported or duplicated) lands at the top, but the grid holds on to
                                // the deck it showed first and would leave the new one above the view. It scrolls up to it.
                                // Decks only revealed by a cleared search or another folder were there all along, so it
                                // tracks the whole library, not what is shown.
                                val seen = remember { mutableSetOf<String>() }
                                // A deck made while this screen was out of sight (its editor opens over it) arrives as
                                // the screen comes back, still faded out, so the grid is simply there, as it used to be.
                                val away = remember { booleanArrayOf(false) }
                                if (!LocalScreenShown.current) away[0] = true
                                LaunchedEffect(list) {
                                    val hadSome = seen.isNotEmpty()
                                    val added = list.map { it.deckId }.filter { it !in seen }
                                    seen += added
                                    val fresh = shown.indexOfFirst { it.deckId in added }
                                    val wasAway = away[0]
                                    away[0] = false
                                    if (hadSome && fresh >= 0) { if (wasAway) gridState.scrollToItem(fresh) else gridState.animateScrollToItem(fresh) }
                                }
                                Box(Modifier.weight(1f).fillMaxWidth()) {
                                    LazyVerticalGrid(
                                        state = gridState,
                                        columns = GridCells.Adaptive(when { !wide -> 460.dp; gallery -> 284.dp; else -> 320.dp }),
                                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp + LocalNavClearance.current),
                                        verticalArrangement = Arrangement.spacedBy(if (wide || gallery) 12.dp else 9.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        items(shown, key = { it.deckId }) { deck ->
                                            val colors = remember(deck, cards) {
                                                deck.snapshot.entries.filter { it.section == DeckSection.MAIN }.flatMap { cards[it.cardNumber]?.colors.orEmpty() }.toSet()
                                            }
                                            val legal = deck.deckId in legalIds
                                            val cover = remember(deck, cards) { deckPreview(deck.snapshot, cards) }
                                            // Derived, so a drag starting recomposes only the row it picked up.
                                            val held by remember(deck.deckId) { derivedStateOf { drag.deck?.deckId == deck.deckId } }
                                            DeckRow(
                                                // The held deck stays in place, faded, while its plate follows the pointer.
                                                Modifier.animateItem().deckDragSource(deck, drag).settleAlpha(if (held) 0.45f else 1f),
                                                deck, legal, colors, ruleset, cover, compact = !gallery,
                                                onOpen = { state.open(if (deck.hasConflict) Screen.Conflict(deck.deckId) else Screen.DeckEditor(deck.deckId)) },
                                                onRename = { dialog = LibraryDialog.Rename(deck) },
                                                onMove = { dialog = LibraryDialog.Move(deck) },
                                                onDuplicate = { scope.launch { container.decks.duplicate(deck.deckId); state.notify("Deck duplicated") } },
                                                onExport = { dialog = LibraryDialog.Export(deck) },
                                                onDelete = { deleteDeck(deck) },
                                            )
                                        }
                                    }
                                    VerticalScrollBar(gridState, Modifier.align(Alignment.TopEnd))
                                }
                            }
                        }
                    }
                }
            }
        }
        DeckDragGhost(drag, { deckCover(it.snapshot, cards) }, Modifier.matchParentSize())
    }

    when (val d = dialog) {
        null -> Unit
        // A deck made while a folder is open starts in that folder.
        LibraryDialog.New, LibraryDialog.Paste -> NewDeckDialog(
            container, files, state, onDismiss = { dialog = null },
            folders = folders.map { it.first }, folder = (folderFilter as? FolderFilter.Named)?.name,
            startPasting = d == LibraryDialog.Paste,
        )
        is LibraryDialog.Rename -> TextPromptDialog("Rename deck", "Deck name", d.deck.snapshot.name, confirm = "Rename", onDismiss = { dialog = null }) { name ->
            dialog = null
            if (name.isNotBlank()) scope.launch { container.decks.save(d.deck.deckId, d.deck.snapshot.copy(name = name.trim()), d.deck.headRevisionId) }
        }
        is LibraryDialog.Move -> MoveToFolderDialog(
            current = d.deck.snapshot.folder, folders = folders.map { it.first }, onDismiss = { dialog = null },
        ) { folder ->
            dialog = null
            move(d.deck, folder)
        }
        is LibraryDialog.NewFolder -> TextPromptDialog("New folder", "Folder name", "", confirm = "Create", onDismiss = { dialog = null }) { name ->
            dialog = null
            if (name.isNotBlank()) scope.launch {
                val saved = container.decks.moveToFolder(listOfNotNull(d.with), name.trim())
                folderFilter = saved?.let { FolderFilter.Named(it) } ?: FolderFilter.All
            }
        }
        is LibraryDialog.RenameFolder -> TextPromptDialog("Rename folder", "Folder name", d.folder, confirm = "Rename", onDismiss = { dialog = null }) { name ->
            dialog = null
            scope.launch { container.decks.renameFolder(d.folder, name)?.let { folderFilter = FolderFilter.Named(it) } }
        }
        // Removing a folder only unfiles its decks; it asks first, since an empty folder can't come back, and still offers Undo.
        is LibraryDialog.RemoveFolder -> GameDialog(
            onDismissRequest = { dialog = null },
            title = "Remove ${d.folder}?",
            text = {
                Text(
                    when (d.decks) {
                        0 -> "This folder is empty. It will be removed."
                        1 -> "The folder will be removed. Its deck stays in your library, in no folder."
                        else -> "The folder will be removed. Its ${d.decks} decks stay in your library, in no folder."
                    },
                )
            },
            confirmButton = {
                GameButton("Remove", compact = true, onClick = {
                    dialog = null
                    scope.launch {
                        val moved = container.decks.removeFolder(d.folder)
                        state.notify("Removed folder ${d.folder}", "Undo") {
                            scope.launch { container.decks.moveToFolder(moved, d.folder) }
                        }
                    }
                })
            },
            dismissButton = { GameButton("Cancel", onClick = { dialog = null }, style = GameButtonStyle.GHOST, compact = true) },
        )
        is LibraryDialog.Export -> DeckExportDialog(d.deck.snapshot, cards, ruleset, files, state, onDismiss = { dialog = null })
    }
}

/** The orders the deck grid can take. */
internal enum class DeckSort(val label: String) {
    LAST_EDITED("Last edited"), NAME("Name"), WIN_RATE("Win rate");

    fun sorted(decks: List<DeckSummary>): List<DeckSummary> = when (this) {
        LAST_EDITED -> decks.sortedByDescending { it.updatedAt }
        NAME -> decks.map { it to it.snapshot.name.lowercase() }.sortedBy { it.second }.map { it.first }
        WIN_RATE -> decks.map { it to (MatchStats.tally(it.snapshot.matches).winRate ?: -1) }
            .sortedByDescending { it.second }.map { it.first }
    }
}

/** Desktop folder list beside the decks (UX rule N4). */
@Composable
private fun FolderRail(
    total: Int,
    legal: Int,
    folders: List<Pair<String, Int>>,
    unfiled: Int,
    showUnfiled: Boolean,
    selected: FolderFilter,
    drag: DeckDrag,
    onSelect: (FolderFilter) -> Unit,
    onNewFolder: () -> Unit,
    onRename: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val over = drag.over
    Column(
        Modifier.width(if (desktopControls) 218.dp else 254.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainer)
            .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        @Composable
        fun Heading(text: String) {
            Text(text, Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Heading("LIBRARY")
        FolderItem("All decks", total, selected == FolderFilter.All, dropOver = false, Modifier, icon = LineIcons.Decks) { onSelect(FolderFilter.All) }
        FolderItem("Legal decks", legal, selected == FolderFilter.Legal, false, Modifier, icon = LineIcons.Check) { onSelect(FolderFilter.Legal) }
        FolderItem("Drafts", total - legal, selected == FolderFilter.Drafts, false, Modifier, icon = LineIcons.Edit) { onSelect(FolderFilter.Drafts) }
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(HairlineWidth).background(glassColors().line))
        Heading("FOLDERS")
        folders.forEach { (name, count) ->
            val spot = DeckDropSpot.Folder(name)
            FolderContextMenu(name, onRename, onRemove) { openMenu ->
                FolderItem(name, count, selected == FolderFilter.Named(name), over == spot, Modifier.deckDropSpot(drag, spot), onMenu = openMenu) {
                    onSelect(FolderFilter.Named(name))
                }
            }
        }
        Reveal(folders.isNotEmpty() && showUnfiled) {
            val spot = DeckDropSpot.Folder(null)
            FolderItem("No folder", unfiled, selected == FolderFilter.Unfiled, over == spot, Modifier.deckDropSpot(drag, spot)) {
                onSelect(FolderFilter.Unfiled)
            }
        }
        // Dropping a deck here names a new folder and puts that deck in it.
        GameButton(
            "New folder", onClick = onNewFolder, style = if (over == DeckDropSpot.NewFolder) GameButtonStyle.PRIMARY else GameButtonStyle.GHOST,
            icon = LineIcons.Plus, compact = true, modifier = Modifier.padding(top = 4.dp).deckDropSpot(drag, DeckDropSpot.NewFolder),
        )
    }
}

/**
 * A folder in the rail. The selected one is a teal pill, like every other selected pill (UX rule
 * V3); the rest are bare text that tints on hover. The pill's shape alone marks it: no edge bar.
 * A deck held over it lights it the same way, so the drop target reads as the choice.
 * A mouse can reveal the menu on hover. Tablets keep the action visible.
 */
@Composable
private fun FolderItem(
    label: String, count: Int, selected: Boolean, dropOver: Boolean, modifier: Modifier,
    onMenu: (() -> Unit)? = null, icon: ImageVector = LineIcons.Folder, onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val fill by animateColorAsState(
        when {
            selected || dropOver -> scheme.primary.copy(alpha = 0.14f)
            hovered -> scheme.onSurface.copy(alpha = 0.07f)
            else -> Color.Transparent
        },
        motion(Motion.SHORT), label = "folder",
    )
    val lit = selected || dropOver
    val face = fill.compositeOver(scheme.surfaceContainerHighest)
    val ink = if (lit) readableInk(scheme.primary, face) else scheme.onSurface
    val quiet = if (lit) ink else readableInk(scheme.onSurfaceVariant, face)
    Row(
        modifier.fillMaxWidth().height(ControlSize).clip(LockOnShapes.button).background(fill)
            .hoverable(interaction)
            .selectable(selected, interaction, indication = null, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(18.dp), tint = ink)
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = ink, modifier = Modifier.weight(1f))
        if (!desktopControls && onMenu != null) {
            Text("$count", style = MaterialTheme.typography.labelLarge.merge(TabularNumbers), color = quiet)
        }
        // Fades across rather than swapping under the pointer.
        FadeSwap(onMenu != null && (hovered || !desktopControls), contentAlignment = Alignment.CenterEnd) { menu ->
            if (menu && onMenu != null) {
                val target = if (desktopControls) 32.dp else ControlSize
                Icon(
                    LineIcons.More, contentDescription = "Actions for $label", tint = ink,
                    modifier = Modifier.size(target).clip(LockOnShapes.button).clickable(role = Role.Button, onClick = onMenu)
                        .padding((target - 20.dp) / 2),
                )
            } else {
                Text("$count", style = MaterialTheme.typography.labelLarge.merge(TabularNumbers), color = quiet)
            }
        }
    }
}

/**
 * Right-clicking a folder opens Rename and Remove folder where the pointer is. [content] gets a
 * way to open the same menu from a button, which hangs it under the folder's end.
 */
@Composable
private fun FolderContextMenu(name: String, onRename: (String) -> Unit, onRemove: (String) -> Unit, content: @Composable (openMenu: () -> Unit) -> Unit) {
    var menuAt by remember { mutableStateOf<Offset?>(null) }
    var width by remember { mutableStateOf(0) }
    var height by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    Box(
        Modifier.onSizeChanged { width = it.width; height = it.height }.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                        event.changes.forEach { it.consume() }
                        menuAt = event.changes.first().position
                    }
                }
            }
        },
    ) {
        content { menuAt = Offset(width - with(density) { 180.dp.toPx() }, height.toFloat()) }
        val at = menuAt ?: Offset.Zero
        // The menu hangs from the item's bottom edge, so lift it back up to the click.
        GameMenu(
            expanded = menuAt != null, onDismissRequest = { menuAt = null },
            offset = with(density) { DpOffset(at.x.toDp(), (at.y - height).toDp()) },
        ) {
            GameMenuItem("Rename", onClick = { menuAt = null; onRename(name) })
            GameMenuDivider()
            GameMenuItem("Remove folder", onClick = { menuAt = null; onRemove(name) }, icon = LineIcons.Trash, danger = true)
        }
    }
}

/** One-tap status filters for the whole library, counted after applying the search. */
@Composable
private fun LibraryTabs(total: Int, legal: Int, selected: FolderFilter, onSelect: (FolderFilter) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tabs = listOf(
        Triple(FolderFilter.All, "All", total),
        Triple(FolderFilter.Legal, "Legal", legal),
        Triple(FolderFilter.Drafts, "Drafts", total - legal),
    )
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        tabs.forEach { (filter, label, count) ->
            val active = selected == filter
            Box(Modifier.weight(1f).heightIn(min = if (desktopControls) 44.dp else ControlSize)
                .selectable(active, role = Role.Tab) { onSelect(filter) }, contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = if (active) scheme.primary else scheme.onSurfaceVariant)
                    Text(count.toString(), style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                        color = if (active) scheme.primary else scheme.onSurfaceVariant)
                }
                Box(Modifier.fillMaxWidth().align(Alignment.BottomCenter).height(if (active) 2.dp else HairlineWidth)
                    .background(if (active) scheme.primary else glassColors().line))
            }
        }
    }
}

/** The heading opens the folder picker and offers rename and remove for the active folder. */
@Composable
private fun FolderHeading(
    total: Int,
    folders: List<Pair<String, Int>>,
    unfiled: Int,
    showUnfiled: Boolean,
    selected: FolderFilter,
    onSelect: (FolderFilter) -> Unit,
    onNewFolder: () -> Unit,
    onRename: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val label = when (selected) {
        FolderFilter.All, FolderFilter.Legal, FolderFilter.Drafts -> "Decks"
        FolderFilter.Unfiled -> "No folder · $unfiled"
        is FolderFilter.Named -> "${selected.name} · ${folders.firstOrNull { it.first == selected.name }?.second ?: 0}"
    }
    var expanded by remember { mutableStateOf(false) }
    val close: () -> Unit = { expanded = false }
    Row(
        Modifier.heightIn(min = 48.dp).clip(LockOnShapes.button).clickable(role = Role.Button, onClickLabel = "Choose folder") { expanded = true },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(LineIcons.Chevd, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    GameMenu(expanded = expanded, onDismissRequest = close) {
        GameMenuItem("All decks · $total", onClick = { onSelect(FolderFilter.All); close() }, selected = selected !is FolderFilter.Named && selected != FolderFilter.Unfiled)
        if (folders.isNotEmpty()) GameMenuDivider()
        folders.forEach { (name, count) ->
            GameMenuItem("$name · $count", onClick = { onSelect(FolderFilter.Named(name)); close() }, selected = selected == FolderFilter.Named(name))
        }
        if (showUnfiled && folders.isNotEmpty()) {
            GameMenuItem("No folder · $unfiled", onClick = { onSelect(FolderFilter.Unfiled); close() }, selected = selected == FolderFilter.Unfiled)
        }
        GameMenuDivider()
        GameMenuItem("New folder", onClick = { close(); onNewFolder() }, icon = LineIcons.Folderplus)
        (selected as? FolderFilter.Named)?.let { open ->
            GameMenuItem("Rename ${open.name}", onClick = { close(); onRename(open.name) }, icon = LineIcons.Edit)
            GameMenuItem("Remove ${open.name}", onClick = { close(); onRemove(open.name) }, icon = LineIcons.Trash, danger = true)
        }
    }
}

@Composable
private fun FolderChips(
    folders: List<Pair<String, Int>>,
    showUnfiled: Boolean,
    selected: FolderFilter,
    drag: DeckDrag,
    onSelect: (FolderFilter) -> Unit,
    onNewFolder: () -> Unit,
    onRename: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val over = drag.over
    if (folders.isNotEmpty()) {
        PillChip(selected = selected == FolderFilter.All, onClick = { onSelect(FolderFilter.All) }, label = { Text("All decks") })
        folders.forEach { (name, count) ->
            val spot = DeckDropSpot.Folder(name)
            FolderContextMenu(name, onRename, onRemove) {
                PillChip(
                    selected = selected == FolderFilter.Named(name) || over == spot, onClick = { onSelect(FolderFilter.Named(name)) },
                    label = { Text("$name · $count") }, modifier = Modifier.deckDropSpot(drag, spot),
                )
            }
        }
        if (showUnfiled) {
            val spot = DeckDropSpot.Folder(null)
            PillChip(
                selected = selected == FolderFilter.Unfiled || over == spot, onClick = { onSelect(FolderFilter.Unfiled) },
                label = { Text("No folder") }, modifier = Modifier.deckDropSpot(drag, spot),
            )
        }
    }
    // Stays an assist chip, lighting up only while a deck is held over it.
    FadeSwap(over == DeckDropSpot.NewFolder, Modifier.deckDropSpot(drag, DeckDropSpot.NewFolder)) { lit ->
        if (lit) PillChip(
            selected = true, onClick = onNewFolder, label = { Text("New folder") },
            leadingIcon = { Icon(LineIcons.Plus, contentDescription = null) },
        ) else {
            val press = remember { MutableInteractionSource() }
            AssistChip(
                onClick = onNewFolder, label = { Text("New folder") },
                leadingIcon = { Icon(LineIcons.Plus, contentDescription = null) },
                modifier = Modifier.pressScale(press), interactionSource = press,
            )
        }
    }
}

/** Pick a folder already in use, or type a new one (UX rule C4). */
@Composable
private fun MoveToFolderDialog(current: String?, folders: List<String>, onDismiss: () -> Unit, onMove: (String?) -> Unit) {
    // null is "No folder" and "" is the typed new folder; anything else names an existing folder.
    var choice by remember { mutableStateOf(current) }
    var typed by remember { mutableStateOf("") }
    GameDialog(
        onDismissRequest = onDismiss,
        title = "Move to folder",
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                (listOf("No folder" to null) + folders.map { it to it } + ("New folder" to "")).forEach { (label, value) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(choice == value, role = Role.RadioButton) { choice = value },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(choice == value, onClick = null, modifier = Modifier.padding(12.dp))
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Reveal(choice == "") {
                    OutlinedTextField(
                        typed, { typed = it }, label = { Text("Folder name") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            GameButton("Move", onClick = { onMove(if (choice == "") typed else choice) }, enabled = choice != "" || typed.isNotBlank(), compact = true)
        },
        dismissButton = { GameButton("Cancel", onClick = onDismiss, style = GameButtonStyle.GHOST, compact = true) },
    )
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DeckRow(
    modifier: Modifier,
    deck: DeckSummary,
    legal: Boolean,
    colors: Set<CardColor>,
    ruleset: Ruleset,
    cover: List<Pair<Card, String?>>,
    compact: Boolean,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val press = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val hovered by press.collectIsHoveredAsState()
    val panel = glassColors().strong
    val count = deck.snapshot.count(DeckSection.MAIN)
    val record = remember(deck.snapshot.matches) { MatchStats.tally(deck.snapshot.matches) }
    val shape = LockOnShapes.tile
    val phoneRow = compact && !desktopControls
    val size = if (desktopControls) 32.dp else ControlSize
    val tile = modifier.fillMaxWidth().selectionEdge(shape, scheme.primary, hovered).clip(shape)
        .background(panel).border(HairlineWidth, glassColors().line, shape)
        .clickable(interactionSource = press, indication = pressWash(shape, hover = false), onClick = onOpen)

    @Composable
    fun Details(body: Modifier) {
        Column(
            body.padding(start = if (phoneRow) 12.dp else 14.dp, end = 8.dp, top = if (phoneRow) 2.dp else 6.dp, bottom = if (phoneRow) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(if (phoneRow) 2.dp else 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(deck.snapshot.name, Modifier.weight(1f),
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, color = scheme.onSurface)
                Box {
                    Icon(LineIcons.More, contentDescription = "Deck actions", tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(size).clip(LockOnShapes.button)
                            .clickable(role = Role.Button) { menu = true }.padding((size - 20.dp) / 2))
                    GameMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        GameMenuItem("Rename", onClick = { menu = false; onRename() })
                        GameMenuItem("Move to folder", onClick = { menu = false; onMove() })
                        GameMenuItem("Duplicate", onClick = { menu = false; onDuplicate() })
                        GameMenuItem("Export deck", onClick = { menu = false; onExport() })
                        GameMenuDivider()
                        GameMenuItem("Delete", onClick = { menu = false; onDelete() }, icon = LineIcons.Trash, danger = true)
                    }
                }
            }
            DeckFacts(
                Modifier.fillMaxWidth().padding(end = 8.dp),
                lead = {
                    FadeSwap(Triple(legal, deck.hasConflict, count - ruleset.mainDeckSize)) { (isLegal, review, over) ->
                        DeckStatusLine(isLegal, review = review, over = over, extras = listOf("$count/${ruleset.mainDeckSize}"))
                    }
                },
                age = ageLabel(deck.updatedAt),
                record = if (phoneRow) null else record.winRate?.let { record.score to "$it%" },
            )
            if (phoneRow) {
                // Keep the colour initials together even when a long record needs its own line.
                FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ColorPips(colors, Modifier.align(Alignment.CenterVertically).padding(end = 5.dp), size = 17.dp)
                    record.winRate?.let { rate ->
                        Row(Modifier.align(Alignment.CenterVertically), horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(LineIcons.Trophy, null, Modifier.size(14.dp), tint = scheme.onSurfaceVariant)
                            Text("${record.score} · $rate%", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
    if (compact) {
        val coverWidth = if (phoneRow) 94.dp else 110.dp
        // Match the illustration to the row even when a deck name wraps.
        Box(tile) {
            Box(Modifier.matchParentSize()) {
                DeckShowcase(deck.snapshot.name, colors, cover, panel, Modifier.width(coverWidth).fillMaxHeight(), compact = true)
            }
            Details(Modifier.fillMaxWidth().padding(start = coverWidth))
        }
    } else Column(tile) {
        DeckShowcase(deck.snapshot.name, colors, cover, panel, Modifier.fillMaxWidth().height(128.dp), compact = false)
        Details(Modifier.fillMaxWidth())
    }
}

/** Before the first deck: what goes here and the ways to get one. */
@Composable
fun NoDecks(
    onNew: () -> Unit, onPaste: () -> Unit, onFromDevice: () -> Unit,
    catalog: Map<String, Card> = emptyMap(), onBrowse: () -> Unit = {},
) {
    val phone = LocalNavClearance.current > 0.dp
    val picks = remember(catalog) {
        val playable = catalog.values.filter { !it.type.isResource && !it.type.isToken }.sortedBy { it.cardNumber }
        (playable.distinctBy { it.colors.firstOrNull() } + playable).distinctBy { it.cardNumber }.take(3).map { it to null }
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = LocalNavClearance.current)) {
        val showFan = maxHeight >= 440.dp && maxWidth >= 288.dp && LocalArtwork.current.hasArtwork && picks.isNotEmpty()
        val size = if (maxHeight < 540.dp || maxWidth < 360.dp) 68.dp else 96.dp
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            contentAlignment = if (phone) Alignment.BottomCenter else Alignment.Center) {
            Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (catalog.isNotEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().clip(LockOnShapes.tile).background(panelFill())
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onBrowse).padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (showFan) CardFan(picks, size, spread = 0.68f, tilt = 12f, sideDrop = 12.dp)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Browse ${catalog.size} cards", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Icon(LineIcons.Chev, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                SoftTile(Modifier.fillMaxWidth(), solid = true, padding = 20.dp) {
                    Text("Your first deck", style = MaterialTheme.typography.titleLarge)
                    Text("Start from scratch or bring in an existing deck.", Modifier.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    GameButton("New deck", onClick = onNew, Modifier.fillMaxWidth(), icon = LineIcons.Plus)
                    GameButton("Paste a list", onClick = onPaste, Modifier.fillMaxWidth(), style = GameButtonStyle.SECONDARY, icon = LineIcons.Paste)
                    GameButton("Get decks from a device", onClick = onFromDevice, Modifier.fillMaxWidth(), style = GameButtonStyle.SECONDARY, icon = LineIcons.Sync)
                }
            }
        }
    }
}

/**
 * Layout priority is status, match record, then age. Keep each fact intact or hide it.
 */
@Composable
private fun DeckFacts(modifier: Modifier, lead: @Composable () -> Unit, age: String, record: Pair<String, String>?) {
    val scheme = MaterialTheme.colorScheme
    Layout(
        content = {
            Box { lead() }
            Text(age, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            if (record != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val style = MaterialTheme.typography.labelMedium.merge(TabularNumbers)
                    Icon(LineIcons.Trophy, null, Modifier.size(14.dp), tint = scheme.onSurfaceVariant)
                    Text(record.first, style = style, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                    Text("·", style = style, color = app.lockon.ui.components.mutedInk(), maxLines = 1)
                    Text(record.second, style = style, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
            }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val gap = 12.dp.roundToPx()
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        // Preserve status and match results ahead of recency on narrow screens.
        val leadPlaced = measurables[0].measure(loose)
        val recordPlaced = measurables.getOrNull(2)?.measure(loose)
            ?.takeIf { leadPlaced.width + gap + it.width <= constraints.maxWidth }
        val used = leadPlaced.width + (recordPlaced?.let { gap + it.width } ?: 0)
        val agePlaced = measurables[1].measure(loose).takeIf { used + gap + it.width <= constraints.maxWidth }
        val height = maxOf(leadPlaced.height, agePlaced?.height ?: 0, recordPlaced?.height ?: 0).coerceAtLeast(constraints.minHeight)
        layout(constraints.maxWidth, height) {
            leadPlaced.placeRelative(0, (height - leadPlaced.height) / 2)
            recordPlaced?.placeRelative(leadPlaced.width + gap, (height - recordPlaced.height) / 2)
            agePlaced?.placeRelative(constraints.maxWidth - agePlaced.width, (height - agePlaced.height) / 2)
        }
    }
}

/**
 * Lays a whole card out larger than this space, so the space shows only its illustration: [side] of
 * the card's width is cut from each side, past the cost and the set code, and [top] of its height from
 * the top, leaving the bottom edge above the name.
 * Laying it out at that size also decodes it at that size, so the crop stays sharp.
 */
internal fun Modifier.cardCrop(side: Float, top: Float): Modifier = layout { measurable, constraints ->
    val width = (constraints.maxWidth / (1f - 2f * side)).roundToInt()
    val height = (width / CARD_ASPECT).roundToInt()
    val card = measurable.measure(Constraints.fixed(width, height))
    layout(constraints.maxWidth, constraints.maxHeight) { card.place(-(width * side).roundToInt(), -(height * top).roundToInt()) }
}

/** Frame the illustration above the rules text. Allow extra height for long names and large type. */
private fun Modifier.coverPortrait(): Modifier = layout { measurable, constraints ->
    val w = constraints.maxWidth
    val h = constraints.maxHeight
    val width = maxOf(w / 0.60f, h * CARD_ASPECT / 0.43f).roundToInt()
    val height = (width / CARD_ASPECT).roundToInt()
    val card = measurable.measure(Constraints.fixed(width, height))
    layout(w, h) { card.place((w - width) / 2, (h / 2f - height * 0.265f).roundToInt()) }
}

/** Let the cards extend below the fold while keeping the top edge and the illustration visible. */
@Composable
private fun DeckShowcase(name: String, colors: Set<CardColor>, cover: List<Pair<Card, String?>>, panel: Color, modifier: Modifier, compact: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val hues = colors.sortedBy { it.ordinal }.map { cardColor(it) }
    val first = hues.firstOrNull() ?: scheme.primary
    val last = hues.lastOrNull() ?: first
    val backdrop = Brush.linearGradient(listOf(lerp(panel, first, 0.38f), lerp(panel, first, 0.12f), lerp(panel, last, 0.36f)))
    val artwork = LocalArtwork.current
    val lead = cover.firstOrNull()?.let { artwork.urlFor(it.first.cardNumber, it.second) }
    val portrait = compact && !desktopControls
    val showCards = if (portrait) lead != null else artwork.hasArtwork && cover.isNotEmpty()
    Box(modifier.clipToBounds().background(backdrop).drawBehind {
        val spacing = 9.dp.toPx()
        var x = 0f
        while (x < size.width + size.height) {
            drawLine(scheme.onSurface.copy(alpha = 0.045f), Offset(x, 0f), Offset(x - size.height, size.height))
            x += spacing
        }
    }) {
        if (showCards && !portrait) CardFan(
            cards = cover,
            cardWidth = if (compact) 60.dp else 104.dp,
            modifier = Modifier.matchParentSize().wrapContentSize(Alignment.TopCenter, unbounded = true)
                .padding(top = if (compact) 10.dp else 13.dp),
            spread = if (compact) 0.38f else 0.66f, tilt = if (compact) 10f else 13f,
            sideDrop = if (compact) 9.dp else 14.dp, elevation = 5.dp,
        ) else {
            val initials = remember(name) {
                name.split(' ').filter(String::isNotBlank).take(2).joinToString("") { it.take(1) }.uppercase()
            }
            Text(initials, Modifier.align(Alignment.Center).padding(bottom = if (compact && desktopControls && colors.isNotEmpty()) 23.dp else 0.dp),
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displayMedium,
                color = scheme.onSurface, maxLines = 1)
            // Leave the initials behind the artwork for slow loads and missing cached files.
            if (portrait && lead != null) CardArtwork(lead, null, Modifier.matchParentSize().coverPortrait(), ContentScale.FillBounds) { }
        }
        if (colors.isNotEmpty() && !portrait) {
            ColorPips(colors, Modifier.align(if (compact && !showCards) Alignment.BottomCenter else Alignment.BottomStart).padding(8.dp)
                .background(scheme.surfaceContainer, LockOnShapes.pill).padding(4.dp),
                size = when { !compact || colors.size <= 3 -> 18.dp; colors.size == 4 -> 15.dp; else -> 11.dp })
        }
    }
}

@Composable
fun TextPromptDialog(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    GameDialog(
        onDismissRequest = onDismiss,
        title = title,
        text = { OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { GameButton(confirm, onClick = { onConfirm(text) }, compact = true) },
        dismissButton = { GameButton("Cancel", onClick = onDismiss, style = GameButtonStyle.GHOST, compact = true) },
    )
}

package app.lockon.ui.decks
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import app.lockon.ui.components.HairlineWidth
import androidx.compose.animation.core.spring
import app.lockon.ui.components.Springs
import app.lockon.ui.components.LocalReduceMotion
import app.lockon.ui.components.CardTagFill
import app.lockon.ui.components.CardTagInk
import app.lockon.ui.components.CardTagLine
import app.lockon.ui.components.Reveal
import app.lockon.ui.components.FadeSwap
import app.lockon.ui.components.fadeOnChange
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import app.lockon.ui.components.LineIcons
import app.lockon.ui.components.revealOut
import app.lockon.ui.components.revealIn
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import app.lockon.ui.components.SlidingPages
import app.lockon.ui.components.LocalTopBand
import app.lockon.ui.components.Accent
import app.lockon.ui.components.GlassIconButton
import app.lockon.ui.components.PlainIconButton
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.lockon.ui.components.FloatingPillNav
import app.lockon.ui.components.floatingPillWidth
import app.lockon.ui.components.LocalNavClearance
import app.lockon.ui.components.navClearance
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import app.lockon.ui.components.BottomItem
import app.lockon.ui.components.ProgressGauge
import app.lockon.ui.components.GameMenu
import app.lockon.ui.components.GameMenuItem
import app.lockon.ui.components.LegalStamp
import app.lockon.ui.components.ViewToggle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import app.lockon.data.EditorMoreItem
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import app.lockon.ui.components.collectIsPressedHeld
import androidx.compose.foundation.layout.size
import app.lockon.ui.components.DeckCard
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import app.lockon.ui.components.glassColors
import app.lockon.ui.components.Motion
import app.lockon.ui.components.motion

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.Tab
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lockon.AppContainer
import app.lockon.model.Card as GameCard
import app.lockon.model.CardColor
import app.lockon.model.CardType
import app.lockon.model.DeckEntry
import app.lockon.model.DeckSection
import app.lockon.model.Ruleset
import app.lockon.model.DeckSnapshot
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import app.lockon.model.DeckVersion
import app.lockon.model.MatchRecord
import app.lockon.platform.formatTimestamp
import app.lockon.data.DeckRepository
import app.lockon.data.EditorBarItem
import app.lockon.data.EditorBarOrder
import kotlin.time.Clock
import kotlin.uuid.Uuid
import app.lockon.platform.FileBridge
import app.lockon.rules.DeckValidator
import app.lockon.ui.AppState
import app.lockon.ui.Screen
import app.lockon.ui.cards.CardLists
import app.lockon.ui.cards.CardSearchPanel
import app.lockon.ui.cards.DeckControls
import app.lockon.ui.cards.CardDrag
import app.lockon.ui.cards.CardDragGhost
import app.lockon.ui.cards.cardDropTarget
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import app.lockon.ui.components.Badge
import app.lockon.ui.components.LockIndicator
import app.lockon.ui.components.RollingNumber
import app.lockon.ui.components.ColorPips
import app.lockon.ui.components.SectionHeader
import app.lockon.ui.components.CardDetailDialog
import app.lockon.ui.components.CardImage
import app.lockon.ui.components.EmptyState
import app.lockon.ui.components.Panel
import app.lockon.ui.theme.LockOnShapes
import androidx.compose.ui.graphics.Brush
import app.lockon.ui.components.CardArtwork
import app.lockon.ui.components.DeckStrip
import app.lockon.ui.components.GameButton
import app.lockon.ui.components.GameButtonStyle
import app.lockon.ui.components.PillTabs
import app.lockon.ui.components.LocalArtwork
import app.lockon.ui.components.PlateStepper
import app.lockon.rules.LegalityMessage
import app.lockon.platform.isMobile
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.BoxWithConstraints
import app.lockon.ui.components.clearOfNav
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.produceState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import app.lockon.platform.resizeHorizontalPointer
import app.lockon.ui.components.VerticalScrollBar
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import app.lockon.ui.components.rememberPrefetchingListState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import app.lockon.ui.components.fadeEnd

private const val AUTOSAVE_DELAY_MS = 400L

/** One editor save at a time, across decks, in the order they were asked for. */
private val EditorSaves = Mutex()

/** The card list's share of the wide editor's width, until the person drags the divider. */
private const val DEFAULT_SPLIT = 0.615f
private val SPLIT_HANDLE = 10.dp
private val MIN_CARDS_WIDTH = 360.dp
private val MIN_DECK_WIDTH = 380.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DeckEditorScreen(container: AppContainer, state: AppState, files: FileBridge, lists: CardLists, deckId: String, wide: Boolean, startTab: Int = 0) {
    // Coming from the library the deck is already loaded, so the whole editor draws on the first frame,
    // before the screen starts sliding in, instead of halfway through it.
    val cached = remember(deckId) { container.decks.cachedDeck(deckId) }
    var loaded by remember(deckId) { mutableStateOf(cached != null) }
    // The deck as saved. Each save changes it, so nothing here reads it whole while composing: only
    // the parts that seldom change, or the editor would build itself again after every save.
    val summary = produceState(cached, deckId) { container.decks.liveDeck(deckId).collect { value = it; loaded = true } }
    val missing by remember(deckId) { derivedStateOf { summary.value == null } }
    val hasConflict by remember(deckId) { derivedStateOf { summary.value?.hasConflict == true } }
    val cards = lists.cards
    val printings by container.catalog.printings.collectAsState()
    val ruleset by container.catalog.ruleset.collectAsState()
    val autoDeckColors by container.settings.autoDeckColors.collectAsState()
    val barOrder by container.settings.editorBar.collectAsState()
    val barExtras by container.settings.barExtras.collectAsState()
    val moreHidden by container.settings.moreHidden.collectAsState()
    val devices by container.devices.pairedDevices.collectAsState(initial = emptyList())
    var history by remember(deckId) { mutableStateOf<List<DeckVersion>>(emptyList()) }

    // The editor works on a local draft and autosaves it. Changes that arrive by sync replace the
    // draft only when nothing local is waiting to be saved.
    var draft by remember(deckId) { mutableStateOf(cached?.snapshot) }
    var saved by remember(deckId) { mutableStateOf(cached?.snapshot) }
    // The revision the draft builds on, so an edit that syncs in meanwhile becomes a conflict, not lost.
    var base by remember(deckId) { mutableStateOf(cached?.headRevisionId) }
    LaunchedEffect(deckId) {
        snapshotFlow { summary.value }.collect { incoming ->
            if (incoming != null && (draft == null || draft == saved)) { draft = incoming.snapshot; saved = incoming.snapshot; base = incoming.headRevisionId }
        }
    }
    // Saves run one at a time in the order they were asked for. Two launched together could otherwise
    // land out of order, and the older copy, read back as the deck, would drop the newer change.
    fun persist(snapshot: DeckSnapshot, from: String?) {
        state.appScope.launch(start = CoroutineStart.UNDISPATCHED) { EditorSaves.withLock { container.decks.save(deckId, snapshot, from) } }
    }
    LaunchedEffect(draft) {
        val toSave = draft ?: return@LaunchedEffect
        if (toSave == saved) return@LaunchedEffect
        delay(AUTOSAVE_DELAY_MS)
        val from = base
        persist(toSave, from)
        saved = toSave
    }
    // Saves without the autosave pause, for changes too important to sit in the draft.
    fun saveNow(next: DeckSnapshot) {
        draft = next
        val from = base
        persist(next, from)
        saved = next
    }
    DisposableEffect(deckId) {
        onDispose { draft?.takeIf { it != saved }?.let { last -> persist(last, base) } }
    }

    // The editor fills in over its first frames: its frame, then the deck, then the card list. Each
    // is a large first composition, and together they held one frame for over 100 ms (several
    // hundred the first time), freezing the library as it faded out. The screen fades in after a
    // delay, so the steps land before it shows.
    var stage by remember(deckId) { mutableIntStateOf(0) }
    LaunchedEffect(deckId) { while (stage < 2) withFrameNanos { stage++ } }

    val deck = draft
    // Still loading: show nothing rather than a moment of "Deck not found".
    if (!loaded && deck == null) return
    if (missing && deck == null) {
        EmptyState("Deck not found", "It may have been deleted on another device.") {
            GameButton("Back", onClick = state::goBack, style = GameButtonStyle.GHOST, compact = true)
        }
        return
    }
    if (deck == null) return
    val legality = remember(deck, cards, ruleset) { DeckValidator.validate(deck, cards, ruleset) }
    // The editor stays built while hidden (KeptScreens), so only Ctrl+F presses made while this deck
    // shows reach its search.
    val focusSeen = remember(deckId) { intArrayOf(state.searchFocusRequests) }
    // Whether this deck is the one open, and how it was opened. Derived, so the editor builds itself again
    // only when that changes for this deck: every editor kept built reads it, and read plainly each of
    // them rebuilt whenever any screen opened or closed, in the frame its animation starts on.
    val showingAt by remember(deckId) { derivedStateOf { (state.current as? Screen.DeckEditor)?.takeIf { it.deckId == deckId } } }
    if (showingAt != null) focusSeen[0] = state.searchFocusRequests
    val haptics = LocalHapticFeedback.current
    var wasLegal by remember(deckId) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(legality.isLegal) {
        if (wasLegal == false && legality.isLegal) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        wasLegal = legality.isLegal
    }

    var detail by remember { mutableStateOf<GameCard?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    // Wide windows edit the deck as text in a dialog; phones have a page for it under More.
    var editingText by remember { mutableStateOf(false) }

    // Changes read the draft itself, not this composition's copy, so quick taps never lose a copy
    // and the card list's controls stay the same object from one change to the next.
    // Read through state, so the card list's drag, made once per deck, always adds under the current rules.
    val rulesNow = rememberUpdatedState(ruleset)
    // Adding stops at the card's copy limit, wherever the copy comes from: +, a drop or To deck.
    // The side deck has no limit. A deck already over one keeps its copies until they're taken out.
    fun limitIn(card: GameCard, section: DeckSection) = if (section == DeckSection.SIDE) null else copyLimit(card, rulesNow.value)

    // Art picked in card details for a card not in the deck yet: its first copy, from +, a drop or
    // the side deck, comes in as that printing. Kept for this deck while the editor is open.
    var pickedArt by remember(deckId) { mutableStateOf(mapOf<String, String>()) }

    fun change(card: GameCard, delta: Int, section: DeckSection = DeckSection.playedIn(card)) {
        val current = draft ?: return
        val next = current.adjusted(card.cardNumber, section, delta, limitIn(card, section))
        val art = pickedArt[card.cardNumber]
        draft = if (art != null && current.quantityOf(card.cardNumber, section) == 0 && next.quantityOf(card.cardNumber, section) > 0) {
            next.withQuantity(card.cardNumber, section, next.quantityOf(card.cardNumber, section), art)
        } else next
    }

    fun move(card: GameCard, toSide: Boolean) {
        val current = draft ?: return
        val played = DeckSection.playedIn(card)
        draft = if (toSide) current.move(card.cardNumber, played, DeckSection.SIDE)
        else current.move(card.cardNumber, DeckSection.SIDE, played, limit = limitIn(card, played))
    }

    // A list edited as text replaces the deck. A text list names cards, not their art, so cards
    // still in the deck keep the printing they had.
    fun applyList(edited: DeckSnapshot) {
        val current = draft ?: return
        val art = current.entries.associate { (it.cardNumber to it.section) to it.printingId }
        draft = current.copy(
            name = edited.name,
            entries = edited.entries.map { it.copy(printingId = it.printingId ?: art[it.cardNumber to it.section]) },
        )
    }

    // Where the card list's + and dropped cards go: the deck, or the side deck beside it.
    val addToSide = rememberSaveable(deckId) { mutableStateOf(false) }
    fun addTarget(card: GameCard) = if (addToSide.value) DeckSection.SIDE else DeckSection.playedIn(card)

    // Main-deck colors, kept as one object while they stay the same so the card list can skip
    // recomposing when a change doesn't touch them.
    val colorsNow = remember(deck.entries, cards) {
        buildSet {
            for (entry in deck.entries) if (entry.section == DeckSection.MAIN) addAll(cards[entry.cardNumber]?.colors.orEmpty())
        }
    }
    val deckColors = remember(colorsNow) { colorsNow }

    // The phone editor's tab (0 Deck, 1 Add cards, then Analysis, Test, Matches, Versions, Export, Edit as text).
    var phoneTab by rememberSaveable(deckId) { mutableStateOf(startTab) }
    // Whole small cards or denser strips in the deck list; phones switch it from the bar's ⋮ menu.
    // Until then a deck follows the setting.
    val deckAsCards by container.settings.deckAsCards.collectAsState()
    var cardViewChoice by rememberSaveable(deckId) { mutableStateOf<Boolean?>(null) }
    val cardView = cardViewChoice ?: deckAsCards
    var deckMenu by remember { mutableStateOf(false) }
    // The wide deck panel's tab (Deck, Analysis, Test, Matches, Versions); phones use their own tab row.
    var deckTab by rememberSaveable(deckId) { mutableStateOf(if (startTab >= 2) startTab - 1 else 0) }

    Column(Modifier.fillMaxSize()) {
        // Header: a hero banner with the cover art behind it. Who the deck is sits on the left, its
        // health is grouped on the right (UX rule I2).
        val cover = remember(deck, cards) { deckCover(deck, cards) }
        val mainCount = deck.count(DeckSection.MAIN)
        val holdGauge = hasConflict || (!legality.isLegal && mainCount == ruleset.mainDeckSize)
        val showProblem = (if (wide) deckTab else phoneTab) == 0 && deck.entries.isNotEmpty() && !legality.isLegal
        DeckBanner(cover, wide) {
            // On wide windows the whole header sits in the band between the floating navigation
            // plates, so the editor spends no extra row on it (UX rule N5).
            BoxWithConstraints(Modifier.fillMaxWidth().clearOfNav()) {
            val roomy = maxWidth >= 1000.dp
            // A tight band stacks the name over the state, so the deck's problem still has room in words.
            val oneLine = wide && maxWidth >= 560.dp
            Row(
                // Stacked in a tight band, the two lines stand taller than the nav pill, so they keep their own air.
                Modifier.fillMaxWidth().padding(start = if (wide) 0.dp else 12.dp, end = if (wide) 8.dp else 12.dp,
                    top = if (!wide || !oneLine) 8.dp else 0.dp, bottom = if (!wide) 4.dp else if (!oneLine) 8.dp else 0.dp)
                    .then(if (wide) Modifier.align(Alignment.CenterStart) else Modifier),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // A solid round button, so the way out reads as a control rather than a stray glyph.
                // Wide windows go back from the player card in the corner instead.
                if (!wide) {
                    GlassIconButton(LineIcons.Back, "Back to decks", state::goBack)
                    Spacer(Modifier.width(16.dp))
                }
                @Composable
                fun NameAndState(content: @Composable () -> Unit) =
                    if (oneLine) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
                    else Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
                NameAndState {
                    // The name itself opens Rename; wide windows add a quiet pencil beside it as the hint.
                    Row(
                        Modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = "Rename deck") { renaming = true }
                            .padding(end = if (wide && roomy) 8.dp else 0.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(deck.name, style = MaterialTheme.typography.titleLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        // A tight band gives the pencil's room to the name, which still opens Rename.
                        if (wide && roomy) Icon(LineIcons.Edit, contentDescription = null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FadeSwap(deckColors) { ColorPips(it, size = 22.dp) }
                        // The state alone; Analysis has the rest.
                        // The tag turns over and lights for the Lock On moment; keyed by deck, so opening
                        // another deck never plays it.
                        key(deckId) { LegalStamp(legality.isLegal) }
                        if (wide) DeckProblemLine(
                            if (showProblem) legality.errors else emptyList(),
                            onOpenAnalysis = { deckTab = 1 }, Modifier.weight(1f),
                        )
                    }
                }
            }
            }
            // A phone needs the full line to explain a draft, especially with multiple colors.
            if (!wide && showProblem) DeckProblemLine(legality.errors, onOpenAnalysis = { phoneTab = 2 },
                Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = 44.dp), lines = 2)
            if (!wide) Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 0.dp, bottom = 2.dp).heightIn(min = 26.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProgressGauge("Main deck", mainCount, ruleset.mainDeckSize, Modifier.weight(1f),
                    compact = true, hold = holdGauge, inline = true, numberLast = true)
            }
        }
        AnimatedVisibility(hasConflict, enter = revealIn(), exit = revealOut()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                // The error tint, its icon and the words say it; no stripe runs down its side (UX rules V7, K8).
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(LineIcons.Alert, contentDescription = "Conflict", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                    Text("This deck was changed on two devices. Both versions are kept.", Modifier.weight(1f).padding(12.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                    GameButton("Compare", onClick = { state.open(Screen.Conflict(deckId)) }, style = GameButtonStyle.GHOST, compact = true)
                }
            }
        }

        // Tapping the open tab again on phones takes its list back to the top.
        var deckToTop by remember(deckId) { mutableIntStateOf(0) }
        var cardsToTop by remember(deckId) { mutableIntStateOf(0) }
        // The editor stays built after you leave (KeptScreens), so each time the deck opens again both
        // lists start back at the top and it opens on the tab asked for: the deck itself, unless the deck
        // is brand new and goes to Add cards. It jumps while the screen is still faded out, so nothing shows it.
        var opened by remember(deckId) { mutableIntStateOf(0) }
        val showing = showingAt != null
        LaunchedEffect(showing) {
            val at = showingAt ?: return@LaunchedEffect
            // Back by its tab (desktop), it is as it was left.
            if (at.keepPlace) return@LaunchedEffect
            opened++
            phoneTab = at.startTab
            deckTab = if (at.startTab >= 2) at.startTab - 1 else 0
        }
        // One split for every deck, kept across launches. Each editor drags its own copy so a drag only
        // relays out, and takes up the saved one whenever any editor or Settings changes it.
        val split = remember { mutableFloatStateOf(container.settings.editorSplit.value ?: DEFAULT_SPLIT) }
        LaunchedEffect(Unit) { container.settings.editorSplit.collect { split.floatValue = it ?: DEFAULT_SPLIT } }
        val deckList: @Composable (Modifier) -> Unit = { modifier ->
            DeckList(
                deck, cards, ruleset, modifier, compact = wide,
                cardView = cardView, onCardView = { cardViewChoice = it },
                onAddCards = if (wide) null else ({ phoneTab = 1 }),
                scrollToTop = deckToTop,
                jumpToTop = opened,
                onCardClick = { detail = it },
                onChange = { card, delta -> change(card, delta) },
                onSideChange = { card, delta -> change(card, delta, DeckSection.SIDE) },
                onMoveToDeck = { move(it, toSide = false) },
                onNotes = { notes -> draft = draft?.copy(notes = notes) },
            )
        }
        // Copies by section and card number, looked up per card instead of scanning the deck.
        val counts = remember(deck.entries) {
            deck.entries.groupBy { it.section }.mapValues { (_, entries) -> entries.groupingBy { it.cardNumber }.fold(0) { n, e -> n + e.quantity } }
        }
        val countsNow = rememberUpdatedState(counts)
        val colorsNowState = rememberUpdatedState(deckColors)
        // One set of controls for the editor's life. They read the counts through state, so a change
        // recomposes only the cards whose numbers or tags moved, not the whole card list.
        // Wide windows show the card list and the deck side by side, so a card can be dragged across.
        val cardDrag = remember(deckId) { CardDrag { card -> change(card, 1, addTarget(card)) } }
        val controls = remember(deckId, ruleset, wide) {
            fun copies(card: GameCard, section: DeckSection = DeckSection.playedIn(card)) = countsNow.value[section]?.get(card.cardNumber) ?: 0
            DeckControls(
                quantity = { card -> copies(card, addTarget(card)) },
                // Rule limits shown where you act (UX rule S3), before anything goes wrong.
                tag = { card -> FitTags(card, copies(card), copies(card, DeckSection.SIDE), addToSide.value, colorsNowState.value, ruleset) },
                change = { card, delta -> change(card, delta, addTarget(card)) },
                // The side deck is never checked, so its counts show no limit.
                limit = { card -> if (addToSide.value) null else copyLimit(card, ruleset) },
                drag = if (wide) cardDrag else null,
            )
        }
        val search: @Composable (Modifier) -> Unit = { modifier ->
            BoxWithConstraints(modifier) {
                @Composable
                fun AddTo(tabs: Modifier) {
                    PillTabs(listOf("Deck", "Side"), if (addToSide.value) 1 else 0, { addToSide.value = it == 1 }, tabs, soft = true, icons = if (wide) listOf(LineIcons.List, LineIcons.Side) else null, flush = true, bare = !wide)
                }
                // A wide card list fits the switch in the search row, so the cards get a row's height back (UX
                // rule N4, space goes to cards). Below this width the search would lose its placeholder to the
                // row's chips, so it rides above. Phones give it a row of its own beside Deck colors.
                CardSearchPanel(
                    lists.addable, onCardClick = { detail = it }, modifier = Modifier.fillMaxSize(),
                    focusRequests = focusSeen[0], deckColors = deckColors, maxColors = ruleset.maxColors.takeIf { autoDeckColors }, wide = wide,
                    controls = controls, scrollToTop = cardsToTop, jumpToTop = opened,
                    leading = { AddTo(Modifier.width(IntrinsicSize.Max)) },
                    leadingAbove = wide && maxWidth < 760.dp,
                )
            }
        }
        val analysis: @Composable (Modifier) -> Unit = { modifier -> DeckAnalysisPanel(deck, cards, legality, modifier) }
        val test: @Composable (Modifier) -> Unit = { modifier -> SampleHandPanel(deck, cards, modifier) }
        val matchLog: @Composable (Modifier) -> Unit = { modifier ->
            // Opponents named on any deck, most played first. Read here, where the log shows, and not by
            // the editor itself: every deck's save would otherwise build every open editor again.
            val allDecks by container.decks.liveDecks.collectAsState(initial = emptyList())
            val opponents = remember(allDecks) {
                allDecks.flatMap { d -> d.snapshot.matches.map { it.opponent.trim() } }.filter { it.isNotEmpty() }
                    .groupBy { it.lowercase() }.values.sortedByDescending { it.size }.map { it.last() }
            }
            MatchLogPanel(
                deck.matches, opponents, modifier,
                // Games read the draft itself, not this composition's copy, and save at once rather
                // than after the autosave pause: a phone is often locked or put away right after a tap.
                onLog = { result, opponent, wentFirst, notes ->
                    val match = MatchRecord(Uuid.random().toString(), Clock.System.now().toEpochMilliseconds(), result, opponent, wentFirst, notes)
                    draft?.let { saveNow(it.copy(matches = it.matches + match)) }
                },
                // An edited game gets a new id, so syncing reads it as the old game removed and a new one
                // logged, and a device that still has the old copy can't win the merge with it.
                onEdit = { before, after ->
                    draft?.let { current ->
                        val edited = after.copy(id = Uuid.random().toString(), playedAt = before.playedAt)
                        if (current.matches.any { it.id == before.id }) saveNow(current.copy(matches = DeckRepository.mergeMatches(current.matches.filterNot { it.id == before.id } + edited)))
                    }
                },
                onDelete = { match ->
                    draft?.let { saveNow(it.copy(matches = it.matches.filterNot { m -> m.id == match.id })) }
                    state.notify("Removed a ${match.result.label.lowercase()}", "Undo") {
                        draft?.let { saveNow(it.copy(matches = DeckRepository.mergeMatches(it.matches + match))) }
                    }
                },
            )
        }
        val versions: @Composable (Modifier) -> Unit = { modifier ->
            // Loaded only while the panel shows: reading the history decodes every version.
            LaunchedEffect(summary.value) { history = container.decks.history(deckId) }
            VersionsPanel(
                history, deck, cards, { deviceLabel(it, container.identity.deviceId, devices) },
                fromPhone = { id -> if (id == container.identity.deviceId) isMobile else devices.firstOrNull { it.deviceId == id }?.role != app.lockon.sync.DeviceRole.HOST },
                modifier = modifier,
                onKeep = {
                    val keeping = deck
                    saved = keeping
                    state.appScope.launch {
                        container.decks.keepVersion(deckId, keeping)
                        state.notify("Version kept. Your next change starts a new one.")
                    }
                },
                onRestore = { version ->
                    val before = deck.entries
                    draft = deck.copy(entries = version.snapshot.entries)
                    state.notify("Restored the cards from ${formatTimestamp(version.createdAt)}", "Undo") {
                        draft = draft?.copy(entries = before)
                    }
                },
            )
        }

        if (wide) {
            // Two areas, so most of the window is cards and the deck being built (UX rule N4): the card
            // list, and one deck panel whose tabs hold the analysis, test hand, matches and versions.
            Box(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
            // The gap between the two areas is a handle: dragging it trades width between them.
            val density = LocalDensity.current
            val usable = (maxWidth - SPLIT_HANDLE).coerceAtLeast(0.dp)
            fun clampSplit(f: Float): Float {
                if (usable <= MIN_CARDS_WIDTH + MIN_DECK_WIDTH) return f
                return f.coerceIn(MIN_CARDS_WIDTH / usable, 1f - MIN_DECK_WIDTH / usable)
            }
            // Both areas follow the pointer while the divider is dragged. The split is read only when
            // the card list is measured, so a drag relays out the two areas and recomposes neither.
            // The pointer keeps the resize arrows over the whole editor until it lets go.
            var resizing by remember { mutableStateOf(false) }
            // Where the pointer has taken the divider, which may be past where the areas stop it.
            // Plain values, not state: the drag writes them several times a frame and nothing should observe that.
            val pointerX = remember { FloatArray(1) }
            val pointerMoved = remember { Channel<Unit>(Channel.CONFLATED) }
            fun saveSplit(value: Float?) = state.appScope.launch { container.settings.setEditorSplit(value) }
            fun followPointer() {
                val usablePx = with(density) { usable.toPx() }
                if (usablePx > 0f) split.floatValue = clampSplit(pointerX[0] / usablePx)
            }
            // The split follows the pointer at most once a frame, and only when it moved. On desktop each
            // pointer event lays the window out again, so moving the split on every event laid out the
            // whole editor several times a frame.
            LaunchedEffect(resizing, usable, density) {
                if (resizing) for (moved in pointerMoved) withFrameNanos { followPointer() }
            }
            Row(Modifier.fillMaxSize().pointerHoverIcon(if (resizing) resizeHorizontalPointer else PointerIcon.Default, overrideDescendants = resizing)) {
                Panel(
                    Modifier.fillMaxHeight().layout { measurable, constraints ->
                        val width = (usable * clampSplit(split.floatValue)).roundToPx()
                        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        layout(width, placeable.height) { placeable.place(0, 0) }
                    },
                ) { if (stage >= 2) search(Modifier.fillMaxSize()) }
                SplitHandle(
                    onDragStart = { resizing = true; pointerX[0] = with(density) { (usable * clampSplit(split.floatValue)).toPx() } },
                    onDrag = { dx -> pointerX[0] += dx; pointerMoved.trySend(Unit) },
                    onDragEnd = { resizing = false; followPointer(); saveSplit(split.floatValue) },
                    onReset = { split.floatValue = DEFAULT_SPLIT; saveSplit(null) },
                )
                // The deck panel takes dropped cards, and its rim lights up while one is held over it.
                val dropRim by animateColorAsState(
                    when {
                        cardDrag.overTarget -> MaterialTheme.colorScheme.primary
                        cardDrag.card != null -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                        else -> Color.Transparent
                    },
                    motion(Motion.SHORT), label = "drop-rim",
                )
                Panel(Modifier.weight(1f).fillMaxSize().cardDropTarget(cardDrag)
                    .border(BorderStroke(2.dp, dropRim), LockOnShapes.panel)) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ProgressGauge("Main deck", mainCount, ruleset.mainDeckSize, Modifier.weight(1f).padding(end = 8.dp),
                                compact = true, hold = holdGauge, inline = true)
                            GlassIconButton(LineIcons.Export, "Export", { exporting = true }, compact = true)
                            Box {
                                GlassIconButton(LineIcons.More, "More", { deckMenu = true }, compact = true)
                                GameMenu(expanded = deckMenu, onDismissRequest = { deckMenu = false }) {
                                    GameMenuItem("Edit as text", onClick = { deckMenu = false; editingText = true }, icon = LineIcons.Edit)
                                }
                            }
                        }
                        PillTabs(
                            listOf("Deck", "Analysis", "Test", "Matches", "Versions"), deckTab, { deckTab = it }, fill = true,
                            icons = listOf(LineIcons.List, LineIcons.Chart, LineIcons.Play, LineIcons.Trophy, LineIcons.Versions),
                        )
                        if (stage >= 1) SlidingPages(deckTab, Modifier.fillMaxSize()) { page ->
                            when (page) {
                                0 -> deckList(Modifier.fillMaxSize())
                                1 -> analysis(Modifier.fillMaxSize())
                                2 -> test(Modifier.fillMaxSize())
                                3 -> matchLog(Modifier.fillMaxSize())
                                else -> versions(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
            }
            CardDragGhost(cardDrag, Modifier.matchParentSize())
            }
        } else {
            // The sections float in a pill over the content, which scrolls underneath it.
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // Pages slide in the bar's order, as Settings sets it.
                val pages = phonePages(barSlots(barOrder, EditorMoreItem.entries - moreHidden, barExtras))
                if (stage >= 1) SlidingPages(pages.indexOf(phoneTab), Modifier.fillMaxSize()) { position ->
                    when (pages.getOrElse(position) { 0 }) {
                        0 -> deckList(Modifier.fillMaxSize())
                        1 -> search(Modifier.fillMaxSize())
                        2 -> Titled("Analysis") { analysis(Modifier.fillMaxSize()) }
                        3 -> Titled("Test") { test(Modifier.fillMaxSize()) }
                        4 -> Titled("Matches") { matchLog(Modifier.fillMaxSize()) }
                        5 -> Titled("Versions") { versions(Modifier.fillMaxSize()) }
                        6 -> DeckExportPanel(deck, cards, ruleset, files, state, Modifier.fillMaxSize())
                        else -> DeckTextEditor(deck, cards, printings, onApply = ::applyList, Modifier.fillMaxSize())
                    }
                }
                EditorNav(
                    phoneTab, barOrder, EditorMoreItem.entries - moreHidden, barExtras, cardView,
                    onSelect = {
                        when {
                            it != phoneTab -> phoneTab = it
                            it == 0 -> deckToTop++
                            it == 1 -> cardsToTop++
                        }
                    },
                    onCardView = { cardViewChoice = it; phoneTab = 0 },
                )
            }
        }
    }

    detail?.let { card ->
        val section = DeckSection.playedIn(card)
        val side = deck.quantityOf(card.cardNumber, DeckSection.SIDE)
        val cardPrintings = printings[card.cardNumber].orEmpty()
        val inDeck = deck.quantityOf(card.cardNumber, section)
        // Copies are added and taken out with − / + in the card list and the deck list, not here. The
        // printings choose the art the deck uses: for copies already in, in the deck and the side deck,
        // and otherwise for the first copy added.
        val inSections = listOf(section, DeckSection.SIDE).filter { deck.quantityOf(card.cardNumber, it) > 0 }
        CardDetailDialog(
            card, cardPrintings, onDismiss = { detail = null },
            chosenPrinting = pickedArt[card.cardNumber].takeIf { inSections.isEmpty() }
                ?: deck.entries.firstOrNull { it.cardNumber == card.cardNumber && it.section in inSections }?.printingId,
            onChoosePrinting = if (cardPrintings.size > 1) { id ->
                pickedArt = pickedArt + (card.cardNumber to id)
                draft = inSections.fold(deck) { d, s -> d.withQuantity(card.cardNumber, s, d.quantityOf(card.cardNumber, s), id) }
            } else null,
        ) {
            BoxWithConstraints {
                // Phones: the buttons say less.
                val narrow = maxWidth < 280.dp
                val sideBySide = maxWidth >= 440.dp
                Column {
                    // The library shows the deck by this card instead of its highest-level Unit.
                    val canCover = inDeck > 0 || deck.coverCard == card.cardNumber
                    Reveal(side > 0 || inDeck > 0 || canCover) {
                        FlowRow(if (sideBySide) Modifier.offset(x = (-14).dp) else Modifier.padding(top = if (narrow) 0.dp else 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FadeSwap(if (side > 0) 1 else if (inDeck > 0) 2 else 0) { way ->
                                when (way) {
                                    1 -> GameButton(if (narrow) "1 to deck" else "Move 1 to deck", onClick = { move(card, toSide = false) }, style = GameButtonStyle.GHOST, compact = true)
                                    2 -> GameButton(if (narrow) "1 to side" else "Move 1 to side deck", onClick = { move(card, toSide = true) }, style = GameButtonStyle.GHOST, compact = true)
                                }
                            }
                            if (canCover) {
                                val isCover = deck.coverCard == card.cardNumber
                                val label = when {
                                    narrow -> if (isCover) "Remove cover" else "Set as cover"
                                    else -> if (isCover) "Stop using as deck cover" else "Use as deck cover"
                                }
                                GameButton(label, onClick = { draft = deck.copy(coverCard = if (isCover) null else card.cardNumber) }, style = GameButtonStyle.GHOST, compact = true)
                            }
                        }
                    }
                }
            }
        }
    }
    if (renaming) {
        TextPromptDialog("Rename deck", "Deck name", deck.name, "Rename", onDismiss = { renaming = false }) {
            renaming = false
            if (it.isNotBlank()) draft = deck.copy(name = it.trim())
        }
    }
    if (exporting) {
        DeckExportDialog(
            deck, cards, ruleset, files, state, onDismiss = { exporting = false },
        )
    }
    if (editingText) {
        DeckTextDialog(deck, cards, printings, onApply = ::applyList, onDismiss = { editingText = false })
    }
}

@Composable
private fun DeckList(
    deck: DeckSnapshot,
    cards: Map<String, GameCard>,
    ruleset: Ruleset,
    modifier: Modifier,
    /** Slimmer strips for wide windows. */
    compact: Boolean,
    /** Whole small cards rather than strips. */
    cardView: Boolean,
    onCardView: (Boolean) -> Unit,
    /** Opens the card list; phones only, where it is a separate tab. */
    onAddCards: (() -> Unit)?,
    /** Goes up by one each time the list should go back to the top. */
    scrollToTop: Int,
    /** Goes up by one each time the list should be at the top at once, without scrolling there. */
    jumpToTop: Int,
    onCardClick: (GameCard) -> Unit,
    onChange: (GameCard, Int) -> Unit,
    onSideChange: (GameCard, Int) -> Unit,
    onMoveToDeck: (GameCard) -> Unit,
    onNotes: (String) -> Unit,
) {
    // Grouped by card type like a printed list, each under a HUD header with its count (UX rule V2).
    val groups = remember(deck, cards) {
        val order = compareBy<DeckEntry>({ cards[it.cardNumber]?.level ?: 99 }, { cards[it.cardNumber]?.cost ?: 99 }, { it.cardNumber })
        val main = deck.entries.filter { it.section == DeckSection.MAIN }
        val byType = CardType.entries.filter { !it.isResource }.map { type ->
            "${type.label}s" to main.filter { cards[it.cardNumber]?.type == type }.sortedWith(order)
        } + ("Unknown cards" to main.filter { cards[it.cardNumber] == null })
        byType.filter { it.second.isNotEmpty() }
    }
    val gap = 8.dp
    val listState = rememberPrefetchingListState()
    LaunchedEffect(scrollToTop) { if (scrollToTop > 0) listState.animateScrollToItem(0) }
    LaunchedEffect(jumpToTop) { if (jumpToTop > 0) listState.requestScrollToItem(0) }
    val side = remember(deck, cards) {
        deck.entries.filter { it.section == DeckSection.SIDE }.sortedWith(compareBy({ cards[it.cardNumber]?.level ?: 99 }, { it.cardNumber }))
    }
    BoxWithConstraints(modifier) {
    // The end padding clears the scroll bar's lane so section counts don't sit under it.
    // Phones keep three across down to about 390 dp, like the card list, instead of two large cards.
    val columns = ((maxWidth - 28.dp + gap) / ((if (compact) 104.dp else 112.dp) + gap)).toInt().coerceAtLeast(2)
    // The first heading lives in the pinned navigator. Later headings each occupy a lazy item.
    val sections = remember(groups, columns, cardView, side) {
        var index = 0
        groups.mapIndexed { position, (label, entries) ->
            val section = DeckJump(label, entries.sumOf { it.quantity }, index)
            index += (if (position == 0) 0 else 1) + if (cardView) (entries.size + columns - 1) / columns else entries.size
            section
        } + DeckJump("Side deck", side.sumOf { it.quantity }, index)
    }
    Column(Modifier.fillMaxSize()) {
        if (groups.isNotEmpty()) DeckNavigator(sections, listState, compact, cardView, onCardView, narrow = this@BoxWithConstraints.maxWidth < 360.dp)
    Box(Modifier.fillMaxWidth().weight(1f)) {
    LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = PaddingValues(start = 8.dp, end = 20.dp, top = 0.dp, bottom = 8.dp + LocalNavClearance.current),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (deck.entries.isEmpty()) {
            item(key = "empty-deck", contentType = "empty") {
                Column(
                    Modifier.animateItem().fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LockIndicator(locked = false, size = 72.dp)
                    Text("No cards yet", style = MaterialTheme.typography.titleLarge)
                    Text(
                        if (compact) "Drag a card here or click + to add a copy. A deck needs 50 cards in up to two colors."
                        else "Tap + on any card to add a copy. A deck needs 50 cards in up to two colors.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (onAddCards != null) GameButton("Add cards", onClick = onAddCards, icon = LineIcons.Plus, modifier = Modifier.padding(top = 6.dp))
                }
            }
        } else if (deck.count(DeckSection.MAIN) == 0) {
            item(key = "empty-main", contentType = "empty-main") {
                Row(Modifier.animateItem().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Add Units, Pilots, Commands and Bases from the card list.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (onAddCards != null) GameButton("Add cards", onClick = onAddCards, style = GameButtonStyle.GHOST, compact = true)
                }
            }
        }
        for ((position, group) in groups.withIndex()) {
            val (label, entries) = group
            if (position > 0) item(key = "header-$label", contentType = "header") {
                SectionHeader(label, Modifier.animateItem().padding(horizontal = if (compact) 8.dp else 0.dp, vertical = 6.dp)
                    .solidOnPhone(!compact), readout = sections[position].count.toString())
            }
            if (cardView) {
                // Whole cards, small, a row at a time so the list stays lazy (UX rule V4a).
                // Rows keep their place by position: keyed by their first card, adding one card gave every
                // later row a new key, so each was thrown away and built again, images and all.
                val rows = entries.chunked(columns)
                items(rows.size, key = { i -> "row-$label-$i" }, contentType = { "card-row" }) { i ->
                    val row = rows[i]
                    Row(Modifier.animateItem().fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { entry ->
                            val card = cards[entry.cardNumber]
                            if (card != null) {
                                DeckCard(
                                    card, entry.quantity, entry.printingId, onClick = { onCardClick(card) },
                                    onMinus = { onChange(card, -1) }, onPlus = { onChange(card, 1) },
                                    modifier = Modifier.weight(1f), limit = copyLimit(card, ruleset), target = if (compact) 40.dp else 44.dp,
                                )
                            } else {
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    CardImage(null, Modifier.fillMaxWidth())
                                    Text("×${entry.quantity}", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else items(entries, key = { "${it.section}-${it.cardNumber}" }, contentType = { "strip" }) { entry ->
                val card = cards[entry.cardNumber]
                DeckStrip(
                    card, entry.quantity, entry.printingId, onClick = { card?.let(onCardClick) }, modifier = Modifier.animateItem(), compact = compact,
                ) {
                    if (card != null) {
                        PlateStepper(entry.quantity, card.name, onMinus = { onChange(card, -1) }, onPlus = { onChange(card, 1) },
                            limit = copyLimit(card, ruleset))
                    } else {
                        Text("×${entry.quantity}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 12.dp))
                    }
                }
            }
        }
        item(key = "side-header", contentType = "side-header") {
            Column(Modifier.animateItem()) {
            SectionHeader(
                "Side deck", Modifier.padding(start = if (compact) 8.dp else 0.dp, end = if (compact) 8.dp else 0.dp, top = 24.dp).solidOnPhone(!compact),
                readout = "${side.sumOf { it.quantity }}",
            )
            Text(
                if (side.isEmpty()) {
                    if (compact) "Cards kept beside the deck. Switch the card list to Side deck, then add cards with + or by dragging."
                    else "Cards kept beside the deck. In Add cards, tap Side deck beside the gauge, then add cards with +."
                }
                else "Not counted toward the deck or its legality.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            }
        }
        items(side, key = { "side-${it.cardNumber}" }, contentType = { "side-strip" }) { entry ->
            val card = cards[entry.cardNumber]
            DeckStrip(
                card, entry.quantity, entry.printingId, onClick = { card?.let(onCardClick) }, // Modulated rather than an offscreen layer, which each strip would redraw while scrolling.
                modifier = Modifier.animateItem().graphicsLayer { alpha = 0.82f; compositingStrategy = CompositingStrategy.ModulateAlpha }, compact = compact,
            ) {
                if (card != null) {
                    // One tap per copy (UX rule S1): move one into the deck, or change the side deck's count.
                    // On phones an arrow, so the card's name keeps its room; its label is still read out.
                    // A card at its copy limit in the deck has no room for another, so To deck rests.
                    val room = copyLimit(card, ruleset)?.let { deck.quantityOf(card.cardNumber, DeckSection.playedIn(card)) < it } ?: true
                    if (LocalTopBand.current.height == 0.dp) PlainIconButton(onClick = { onMoveToDeck(card) }, enabled = room) {
                        Icon(LineIcons.Chevu, contentDescription = "Move one ${card.name} to the deck", tint = if (room) Accent else Accent.copy(alpha = 0.38f))
                    }
                    else GameButton("To deck", onClick = { onMoveToDeck(card) }, style = GameButtonStyle.GHOST, compact = true, enabled = room)
                    PlateStepper(entry.quantity, card.name, onMinus = { onSideChange(card, -1) }, onPlus = { onSideChange(card, 1) })
                } else {
                    Text("×${entry.quantity}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 12.dp))
                }
            }
        }
        item(key = "notes", contentType = "notes") {
            var editing by remember { mutableStateOf(false) }
            // The button opens into the field rather than swapping for it.
            Crossfade(deck.notes.isBlank() && !editing, Modifier.animateItem().animateContentSize(motion()), animationSpec = motion(), label = "notes") { empty ->
                if (empty) {
                    GameButton("Add notes", onClick = { editing = true }, style = GameButtonStyle.GHOST, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp), compact = true)
                } else {
                    OutlinedTextField(
                        value = deck.notes, onValueChange = onNotes,
                        label = { Text("Notes") },
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        minLines = 3,
                    )
                }
            }
        }
    }
    VerticalScrollBar(listState, Modifier.align(Alignment.TopEnd))
    }
    }
    }
}

private data class DeckJump(val label: String, val count: Int, val index: Int)

@Composable
private fun DeckNavigator(
    sections: List<DeckJump>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    compact: Boolean,
    cardView: Boolean,
    onCardView: (Boolean) -> Unit,
    narrow: Boolean,
) {
    var requested by remember(sections) { mutableStateOf<Int?>(null) }
    val active by remember(listState, sections) {
        derivedStateOf {
            // The last headings can share one viewport. They cannot all scroll to the top.
            requested?.takeIf { i ->
                !listState.canScrollForward && listState.layoutInfo.visibleItemsInfo.any { it.index == sections[i].index }
            } ?: sections.indexOfLast { it.index <= listState.firstVisibleItemIndex }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = if (compact) 6.dp else 0.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val scroll = rememberScrollState()
        Row(Modifier.weight(1f).then(if (scroll.canScrollForward) Modifier.fadeEnd() else Modifier)
            .horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            sections.forEachIndexed { i, section ->
                val selected = i == active
                val scheme = MaterialTheme.colorScheme
                Row(Modifier.heightIn(min = if (compact) 36.dp else 44.dp)
                    .clip(LockOnShapes.button)
                    .background(if (selected) scheme.primary.copy(alpha = 0.14f) else Color.Transparent)
                    .selectable(selected, role = Role.Tab) {
                        requested = i
                        listState.requestScrollToItem(section.index)
                    }.padding(horizontal = if (narrow) 5.dp else 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (narrow) 3.dp else 5.dp)) {
                    Text(if (i == sections.lastIndex) "Side" else section.label, style = MaterialTheme.typography.labelLarge,
                        color = if (selected) scheme.primary else scheme.onSurface)
                    RollingNumber(section.count, MaterialTheme.typography.labelLarge.merge(app.lockon.ui.theme.TabularNumbers),
                        if (selected) scheme.primary else scheme.onSurfaceVariant)
                }
            }
        }
        ViewToggle(cardView, onCardView, small = true, tall = true)
    }
}

/** The first problem opens Analysis. On desktop reserve its inline space even as it fades. */
@Composable
private fun DeckProblemLine(errors: List<LegalityMessage>, onOpenAnalysis: () -> Unit, modifier: Modifier, lines: Int = 1) {
    val hasProblem = errors.isNotEmpty()
    val shown by animateFloatAsState(if (hasProblem) 1f else 0f, motion(), label = "problem")
    // The last problem stays while the line fades out.
    val last = remember { arrayOf("" to 0) }
    if (hasProblem) last[0] = errors.first().text to errors.size - 1
    val (text, more) = last[0]
    val color = MaterialTheme.colorScheme.error
    Row(
        modifier.graphicsLayer { alpha = shown }.clip(LockOnShapes.button)
            .clickable(enabled = hasProblem, onClickLabel = "Open analysis", onClick = onOpenAnalysis).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f, fill = false), color, style = MaterialTheme.typography.bodySmall, maxLines = lines, overflow = TextOverflow.Ellipsis)
        if (more > 0) Text("+$more", color = color, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        if (hasProblem) Icon(LineIcons.Chev, null, Modifier.size(16.dp), tint = color)
    }
}

/**
 * "Off-color" when a card would add a third color (UX rule S3), and the
 * count in whichever of the deck and side deck the card list isn't adding to. The copy limit has no
 * tag here: the card says Max in its name strip (see [CardTile]).
 */
@Composable
private fun FitTags(card: GameCard, quantity: Int, side: Int, addingToSide: Boolean, deckColors: Set<CardColor>, ruleset: Ruleset) {
    val c = MaterialTheme.colorScheme
    val banned = card.cardNumber in ruleset.banned
    val offColor = card.colors.isNotEmpty() && (deckColors + card.colors).size > ruleset.maxColors
    // The tag fades in when another takes its place or one appears; a count going up doesn't refade it.
    val kind = when {
        banned -> 1
        addingToSide -> if (quantity > 0) 2 else 0
        offColor -> 3
        side > 0 -> 4
        else -> 0
    }
    if (kind == 0) { Box(Modifier.fadeOnChange(kind)); return }
    Box(Modifier.fadeOnChange(kind)) {
        when (kind) {
            1 -> Badge("Banned", c.errorContainer, c.onErrorContainer)
            2 -> Badge("Deck $quantity", CardTagFill, CardTagInk, outline = CardTagLine)
            3 -> Badge("Off-color", c.surfaceVariant, c.onSurfaceVariant)
            else -> Badge("Side $side", CardTagFill, CardTagInk, outline = CardTagLine)
        }
    }
}

/**
 * The phone editor bar's buttons, left to right, as the editor tab each opens, with null for More (UX
 * rule N5): Deck, Add and More in the [order] Settings sets, with Analysis and Test just before More
 * unless Settings leaves them out of [more].
 */
private fun barSlots(order: EditorBarOrder, more: List<EditorMoreItem>, extras: Boolean): List<Int?> = order.items.flatMap {
    when (it) {
        EditorBarItem.DECK -> listOf(0)
        EditorBarItem.ADD -> listOf(1)
        // Analysis and Test sit in the More menu unless Settings gives them buttons of their own here.
        EditorBarItem.MORE -> listOfNotNull(
            2.takeIf { extras && EditorMoreItem.ANALYSIS in more }, 3.takeIf { extras && EditorMoreItem.TEST in more },
        ) + listOf(null)
    }
}

/** The phone editor's tabs, left to right, in the bar's [slots], with More's sections (7 down to 2) at More, so pages slide the way the bar reads. */
private fun phonePages(slots: List<Int?>): List<Int> = slots.flatMap { tab ->
    if (tab != null) listOf(tab) else (7 downTo 2).filter { it !in slots }
}

/** Which of the bar's buttons a phone editor tab belongs to, counted from the left: its own, or More. */
private fun phoneNavItem(tab: Int, slots: List<Int?>): Int = slots.indexOf(tab).takeIf { it >= 0 } ?: slots.indexOf(null)

/** The copy limit for a card under [ruleset]: restricted, resource or the normal maximum. */
private fun copyLimit(card: GameCard, ruleset: Ruleset): Int? =
    ruleset.restricted[card.cardNumber] ?: if (card.type.isResource) ruleset.resourceMaxCopies else ruleset.maxCopies

/** The editor's hero banner: the deck's cover art fades in behind the header from the right. */
@Composable
private fun DeckBanner(cover: DeckCover?, wide: Boolean, content: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val art = cover?.let { LocalArtwork.current.urlFor(it.card.cardNumber, it.printingId) }
    val surface = scheme.background
    Box(Modifier.fillMaxWidth().background(surface).clipToBounds()) {
        if (art != null) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterEnd) {
            // Limit both the decode size and how far art can spread beneath the controls.
            Box(Modifier.fillMaxHeight().width(if (wide) 340.dp else 164.dp).clipToBounds()) {
                CardArtwork(art, null, Modifier.matchParentSize().cardCrop(side = 0.17f, top = if (wide) 0.19f else 0.08f),
                    ContentScale.FillBounds) { }
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    0f to surface, 0.5f to surface.copy(alpha = 0.83f), 1f to surface.copy(alpha = 0.7f),
                )))
                if (!wide) Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0.35f to Color.Transparent, 0.75f to surface,
                )))
            }
        }
        Column(Modifier.windowInsetsPadding(ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Top))) { content() }
    }
}

/**
 * The divider between the card list and the deck: drag to resize, double-click to reset. A pill grip
 * sits in the gap, and turns the accent colour while hovered or dragged.
 */
@Composable
private fun SplitHandle(onDragStart: () -> Unit, onDrag: (Float) -> Unit, onDragEnd: () -> Unit, onReset: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val start by rememberUpdatedState(onDragStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val reset by rememberUpdatedState(onReset)
    val scheme = MaterialTheme.colorScheme
    val active = dragging || hovered
    val grip by animateColorAsState(if (active) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.3f), motion(Motion.SHORT))
    Box(
        Modifier.width(SPLIT_HANDLE).fillMaxHeight()
            .hoverable(interaction)
            .pointerHoverIcon(resizeHorizontalPointer)
            .semantics { contentDescription = "Resize the card list and the deck" }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true; start() },
                    onDragEnd = { dragging = false; end() },
                    onDragCancel = { dragging = false; end() },
                ) { change, dx -> change.consume(); drag(dx) }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { reset() }) },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(4.dp).height(56.dp).clip(RoundedCornerShape(2.dp)).background(grip))
    }
}

/**
 * The editor's sections on phones, at the bottom in thumb reach (UX rules N5, R3): Deck, Add and More by
 * default; Settings can put them in any [order], and with [extras] Analysis and Test get buttons of their own
 * just before More. More opens a grid of the rest of the [more] sections (Analysis and Test unless they're on
 * the bar, Matches, Versions, Export and Edit as text, less any Settings leaves out), and lights while one of them is open. Holding Deck switches the deck list between cards and a list.
 * Swiping along the bar moves between Add cards and Deck. [tab] and [onSelect] use the editor's tab numbers (0 Deck, 1 Add cards).
 */
@Composable
private fun BoxScope.EditorNav(
    tab: Int,
    order: EditorBarOrder,
    more: List<EditorMoreItem>,
    extras: Boolean,
    cardView: Boolean,
    onSelect: (Int) -> Unit,
    onCardView: (Boolean) -> Unit,
) {
    var moreOpen by remember { mutableStateOf(false) }
    val currentTab by rememberUpdatedState(tab)
    val slots = remember(order, more, extras) { barSlots(order, more, extras) }
    val currentSlots by rememberUpdatedState(slots)
    // Sections with a button of their own leave the More menu.
    val inMenu = more.filter { it.tab !in slots }
    val menuTiles: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            inMenu.chunked(MORE_COLUMNS).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { item ->
                        MoreTile(item, selected = tab == item.tab, Modifier.weight(1f)) { moreOpen = false; onSelect(item.tab) }
                    }
                    repeat(if (inMenu.size > MORE_COLUMNS) MORE_COLUMNS - row.size else 0) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    val select by rememberUpdatedState(onSelect)
    // How far a swipe along the bar must travel before it switches.
    val swipe = with(LocalDensity.current) { 40.dp.toPx() }
    // A dim over the screen but under the bar, so the menu and the button that opened it stand out. This
    // box starts below the deck's header, so the dim is painted up past its top edge to cover that too.
    val dim by animateFloatAsState(if (moreOpen) 0.45f else 0f, motion(Motion.SHORT), label = "more-dim")
    Spacer(Modifier.matchParentSize().drawBehind {
        if (dim > 0f) {
            val above = 400.dp.toPx()
            drawRect(Color.Black.copy(alpha = dim), Offset(0f, -above), Size(size.width, size.height + above))
        }
    })
    if (isMobile) MoreTapCatcher(moreOpen, onDismiss = { moreOpen = false })
    BoxWithConstraints(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .pointerInput(Unit) {
                // One switch per swipe, pushing the pages along like a pager: a swipe left opens the
                // button to the right, a swipe right the one to the left, stepping over More (never into it).
                var travelled = 0f
                var switched = false
                detectHorizontalDragGestures(
                    onDragStart = { travelled = 0f; switched = false },
                ) { change, dx ->
                    change.consume()
                    travelled += dx
                    if (switched) return@detectHorizontalDragGestures
                    val step = when {
                        travelled < -swipe -> 1
                        travelled > swipe -> -1
                        else -> return@detectHorizontalDragGestures
                    }
                    val items = currentSlots
                    var slot = phoneNavItem(currentTab, items) + step
                    while (slot in items.indices && items[slot] == null) slot += step
                    val target = items.getOrNull(slot)
                    if (target != null) { switched = true; moreOpen = false; select(target) }
                }
            },
    ) {
        val buttons = mapOf(
            // The three dots are far narrower than their box, so only their own width counts, or the label looks off centre.
            EditorBarItem.MORE to BottomItem("More") {
                Box(Modifier.width(8.dp), contentAlignment = Alignment.Center) {
                    Icon(LineIcons.More, contentDescription = null, modifier = Modifier.requiredSize(20.dp))
                }
            },
            EditorBarItem.ADD to BottomItem("Add") { Icon(LineIcons.Plus, contentDescription = null) },
            // Holding Deck flips the deck list between cards and a text list, and opens it.
            EditorBarItem.DECK to BottomItem(
                "Deck",
                onLongClick = { onCardView(!cardView); onSelect(0) },
                onLongClickLabel = if (cardView) "Show as list" else "Show as cards",
            ) { Icon(LineIcons.List, contentDescription = null, modifier = Modifier.size(20.dp)) },
        )
        FloatingPillNav(
            slots.map { slot ->
                when (slot) {
                    null -> buttons.getValue(EditorBarItem.MORE)
                    0 -> buttons.getValue(EditorBarItem.DECK)
                    1 -> buttons.getValue(EditorBarItem.ADD)
                    2 -> BottomItem("Analysis") { MoreIcon(2) }
                    else -> BottomItem("Test") { MoreIcon(3) }
                }
            },
            // More lights up while its menu is open, and the pill goes back when it closes.
            selected = if (moreOpen) slots.indexOf(null) else phoneNavItem(tab, slots),
            // The bar stays live under the open menu: More closes it again, and any other button closes it
            // and opens its own section in the same tap.
            onSelect = {
                val slot = slots[it]
                if (slot == null) moreOpen = !moreOpen else { moreOpen = false; onSelect(slot) }
            },
            widest = EDITOR_NAV_WIDTH,
        )
        // As wide as the pill and opening 8 dp above it, so every section is a short thumb move away.
        val pillWidth = floatingPillWidth(maxWidth, EDITOR_NAV_WIDTH)
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = navClearance() + 1.dp).width(pillWidth)) {
            GameMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }, modifier = Modifier.width(pillWidth)) {
                menuTiles(Modifier.padding(horizontal = 4.dp))
            }
        }
    }
    // Phones: the same floating card, drawn in the screen rather than in a pop-up window, so the bar under it
    // stays live (More closes it, Add and Deck open their section in one tap) while a tap anywhere else closes it.
    if (isMobile) PhoneMoreMenu(moreOpen) { pillWidth ->
        menuTiles(Modifier.width(pillWidth).padding(8.dp))
    }
}

/** A section of the phone editor under its name, since the bar shows only the open section's name. */
@Composable
private fun Titled(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Text(title, Modifier.padding(start = 16.dp, top = 4.dp), style = MaterialTheme.typography.titleLarge)
        content()
    }
}

/** Tiles per row in the More menu: six sections fit in two rows. */
private const val MORE_COLUMNS = 3

/** A phone editor section's icon, the same on its More tile and on the bar while it is open; the menu glyph for the others. */
@Composable
private fun MoreIcon(tab: Int) {
    when (tab) {
        2 -> Icon(LineIcons.Chart, contentDescription = null, modifier = Modifier.size(20.dp))
        3 -> Icon(LineIcons.Play, contentDescription = null, modifier = Modifier.size(20.dp))
        4 -> Icon(LineIcons.Trophy, contentDescription = null, modifier = Modifier.size(20.dp))
        5 -> Icon(LineIcons.Versions, contentDescription = null, modifier = Modifier.size(20.dp))
        6 -> Icon(LineIcons.Export, contentDescription = null)
        7 -> Icon(LineIcons.Edit, contentDescription = null)
        else -> Icon(LineIcons.More, contentDescription = null)
    }
}

/** One section in the More menu: its icon over its name, teal while it is the open one, washed on hover and press like a menu row. */
@Composable
private fun MoreTile(item: EditorMoreItem, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tone = if (selected) Accent else MaterialTheme.colorScheme.onSurface
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedHeld()
    val wash = when {
        pressed -> 0.20f
        hovered -> 0.12f
        selected -> 0.10f
        else -> 0f
    }
    val fill by animateColorAsState(tone.copy(alpha = wash), motion(Motion.SHORT), label = "more-tile")
    Column(
        modifier.heightIn(min = 72.dp).clip(LockOnShapes.tile).background(fill)
            .hoverable(interaction)
            .selectable(selected, interaction, indication = null, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        // The glyphs come in two sizes, so a fixed box keeps every label on the same line.
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalContentColor provides tone) { MoreIcon(item.tab) }
        }
        Text(item.label, color = tone, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/**
 * Under the phone's open More menu and its bar: Back, or a tap on the dimmed screen, closes the menu and
 * reaches nothing beneath. It is laid out before the bar, so the bar's buttons, drawn over it, keep their taps.
 */
@Composable
private fun BoxScope.MoreTapCatcher(open: Boolean, onDismiss: () -> Unit) {
    val dismiss by rememberUpdatedState(onDismiss)
    app.lockon.platform.PlatformBackHandler(enabled = open, onBack = onDismiss)
    if (open) {
        // Reaches up over the deck's header, as the dim does.
        Box(
            Modifier.matchParentSize()
                .layout { measurable, constraints ->
                    val above = 400.dp.roundToPx()
                    val placeable = measurable.measure(constraints.copy(minHeight = constraints.maxHeight + above, maxHeight = constraints.maxHeight + above))
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, -above) }
                }
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); dismiss() } },
        )
    }
}

/**
 * The phone's More menu: the floating card it always was, as wide as the bar's pill and just above it, with
 * the menu's corners, hairline and shadow, growing out of the bar. It is drawn in the editor's own layout, not
 * in a pop-up window, so the bar keeps taking taps (see [MoreTapCatcher] for the rest of the screen).
 */
@Composable
private fun BoxScope.PhoneMoreMenu(open: Boolean, content: @Composable (Dp) -> Unit) {
    val reduce = LocalReduceMotion.current
    val g = glassColors()
    BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = navClearance() + 8.dp), contentAlignment = Alignment.BottomCenter) {
        val pillWidth = floatingPillWidth(maxWidth, EDITOR_NAV_WIDTH)
        val origin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
        androidx.compose.animation.AnimatedVisibility(
            visible = open,
            enter = if (reduce) androidx.compose.animation.fadeIn(tween(90))
                else androidx.compose.animation.fadeIn(tween(Motion.SHORT)) +
                    androidx.compose.animation.scaleIn(spring(Springs.DAMPING, Springs.DEFAULT), initialScale = 0.85f, transformOrigin = origin),
            exit = if (reduce) androidx.compose.animation.fadeOut(tween(90))
                else androidx.compose.animation.fadeOut(tween(Motion.SHORT)) +
                    androidx.compose.animation.scaleOut(tween(Motion.SHORT, easing = Motion.emphasizedAccelerate), targetScale = 0.85f, transformOrigin = origin),
        ) {
            Box(
                Modifier.shadow(10.dp, LockOnShapes.tile).clip(LockOnShapes.tile)
                    .background(g.strong.compositeOver(MaterialTheme.colorScheme.background))
                    .border(BorderStroke(HairlineWidth, g.line), LockOnShapes.tile)
                    // Taps between the tiles land on the card, not on the dimmed screen behind it.
                    .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } },
            ) { content(pillWidth) }
        }
    }
}

/** The editor's bar holds only three items, so it stays short enough to cross with one thumb. */
private val EDITOR_NAV_WIDTH = 480.dp

/** On phones a label over the deck's cards sits on a solid plate, so only cards lie on the sky (UX rules N4, V3). */
@Composable
private fun Modifier.solidOnPhone(phone: Boolean): Modifier =
    if (!phone) this else clip(LockOnShapes.button).background(app.lockon.ui.components.glassColors().strong).padding(horizontal = 12.dp, vertical = 8.dp)

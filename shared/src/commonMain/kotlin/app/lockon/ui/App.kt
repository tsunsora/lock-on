package app.lockon.ui

import app.lockon.ui.components.takeThemeFrame
import app.lockon.ui.components.turnTheme
import app.lockon.ui.components.DialogStage
import app.lockon.ui.components.DialogStageHost
import app.lockon.ui.components.LocalDialogStage
import app.lockon.ui.components.takesThemeFrame
import app.lockon.ui.components.LineIcons
import app.lockon.ui.components.LocalScreenShown
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import app.lockon.ui.settings.SettingsScreen
import app.lockon.data.MotionChoice
import app.lockon.data.StartChoice
import app.lockon.data.ThemeChoice
import androidx.compose.ui.unit.Density
import app.lockon.ui.components.FloatingPillNav
import app.lockon.ui.components.LocalNavClearance
import app.lockon.ui.components.LocalChromeHeight
import app.lockon.ui.components.ControlSize
import app.lockon.ui.components.navClearance
import app.lockon.ui.components.PillNavBar
import app.lockon.ui.components.PillNavHeight
import app.lockon.ui.components.BottomItem
import app.lockon.ui.components.glass
import app.lockon.ui.components.glassColors
import app.lockon.ui.components.Accent
import app.lockon.ui.components.OnAccent
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.SolidColor
import app.lockon.ui.components.TopBand
import app.lockon.ui.components.LocalTopBand
import app.lockon.ui.components.ScreenHeader
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import app.lockon.ui.components.isTwilight
import app.lockon.ui.components.lighten
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarDuration
import app.lockon.ui.components.GameToastHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import app.lockon.AppContainer
import app.lockon.platform.FileBridge
import app.lockon.sync.SyncController
import app.lockon.ui.cards.CardBrowserScreen
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import app.lockon.ui.components.ArtworkSource
import app.lockon.ui.components.ArtworkTimers
import app.lockon.ui.components.collectWhileShown
import app.lockon.ui.components.LocalArtworkTimers
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import app.lockon.ui.components.LocalReduceMotion
import app.lockon.ui.components.Motion
import app.lockon.ui.components.TouchOrigin
import app.lockon.ui.components.Springs
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.animation.core.spring
import app.lockon.ui.components.recordTouchOrigin
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import app.lockon.ui.components.LocalArtwork
import app.lockon.ui.components.ArtworkLoads
import app.lockon.ui.components.LockOnMark
import app.lockon.ui.components.artworkImageLoader
import app.lockon.ui.components.artworkHttpClient
import app.lockon.ui.components.LocalArtworkStore
import app.lockon.data.ArtworkStore
import coil3.compose.setSingletonImageLoaderFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.key
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import app.lockon.ui.decks.ConflictScreen
import app.lockon.ui.decks.DeckEditorScreen
import app.lockon.ui.decks.DeckLibraryScreen
import app.lockon.ui.sync.SyncScreen
import app.lockon.ui.sync.SyncPrompts
import app.lockon.ui.theme.LockOnTheme
import app.lockon.ui.theme.LockOnShapes
import app.lockon.ui.components.SkyBackground
import androidx.compose.animation.core.animateDpAsState
import app.lockon.ui.components.PillShape
import app.lockon.ui.components.motion
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.lockon.ui.components.collectIsPressedHeld

private fun Tab.icon(): ImageVector = when (this) {
    Tab.DECKS -> app.lockon.ui.components.LineIcons.Decks
    Tab.CARDS -> app.lockon.ui.components.LineIcons.Cards
    Tab.SYNC -> LineIcons.Sync
    Tab.SETTINGS -> LineIcons.Settings
}

/** Shared root for Android and desktop. Wide windows get a side rail and multi-pane editors. */
@Composable
fun LockOnApp(
    container: AppContainer,
    state: AppState,
    sync: SyncController,
    files: FileBridge,
    /** Folder where card images are kept for offline use; they never sync. */
    artworkDir: String,
    dark: Boolean? = null,
    /** From the system's "remove animations" setting; turns motion into instant changes. */
    reduceMotion: Boolean = false,
    /** Desktop's own title bar, drawn into the top band; null keeps the system's (and on phones). */
    chrome: WindowChrome? = null,
    /** The window has Lock On's own title bar, which carries the mark and name, so the top band shows no brand. */
    titleBar: Boolean = false,
    /** Lets the empty part of desktop's row of tabs move the window. */
    tabRowDrag: Modifier = Modifier,
    /** Hears the theme's background colour, for the window behind the app. */
    windowBackground: (Color) -> Unit = {},
) {
    val settings = container.settings
    val themeChoice by settings.theme.collectAsState()
    val motionChoice by settings.motion.collectAsState()
    val navLabels by settings.navLabels.collectAsState()
    val interfaceSize by settings.size.collectAsState()
    // Open where the person asked to, unless the caller already chose a place.
    remember {
        if (state.tab == Tab.DECKS && state.current == null) {
            when (settings.start.value) {
                StartChoice.DECKS -> Unit
                StartChoice.CARDS -> state.tab = Tab.CARDS
                StartChoice.LAST -> Tab.entries.firstOrNull { it.name == settings.lastTab.value }
                    // Sync with its button hidden is opened on purpose, from Settings, so the app doesn't reopen there.
                    ?.takeUnless { it == Tab.SYNC && !settings.syncShown.value }?.let { state.tab = it }
            }
        }
    }
    remember { state.restoreTabs(settings.deckTabs.value) }
    if (state.keepsTabs) LaunchedEffect(Unit) { snapshotFlow { state.deckTabs.toList() }.collect { settings.setDeckTabs(it) } }
    LaunchedEffect(state.tab) { settings.setLastTab(state.tab.name) }
    val reduce = when (motionChoice) {
        MotionChoice.SYSTEM -> reduceMotion
        MotionChoice.REDUCED -> true
        MotionChoice.FULL -> false
    }
    val systemDark = isSystemInDarkTheme()
    val useDark = dark ?: when (themeChoice) {
        ThemeChoice.SYSTEM -> systemDark
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    val base = LocalDensity.current
    val density = remember(base, interfaceSize) { Density(base.density * interfaceSize.scale, base.fontScale) }
    val stage = remember { if (app.lockon.platform.isMobile) null else DialogStage() }
    // A change of theme keeps the window's last frame in the old one, to fade away over the new. Waits for
    // that frame at most briefly, since a minimised window draws none.
    // Material You colours (UX rule V3a) turn the same way when the accent or the setting changes.
    val look = app.lockon.ui.theme.themeLook(settings)
    var shownDark by remember { mutableStateOf(useDark) }
    var shownLook by remember { mutableStateOf(look) }
    LaunchedEffect(useDark, look) {
        if (useDark == shownDark && look == shownLook) return@LaunchedEffect
        if (stage != null && !reduce) {
            stage.takeThemeFrame()
            stage.turnTheme { shownDark = useDark; shownLook = look }
        } else { shownDark = useDark; shownLook = look }
    }
    CompositionLocalProvider(LocalReduceMotion provides reduce, LocalDensity provides density, LocalDialogStage provides stage, app.lockon.ui.components.LocalNavLabels provides navLabels) {
    ArtworkProvider(container, artworkDir) {
    LockOnTheme(shownDark, shownLook) {
        val background = MaterialTheme.colorScheme.background
        SideEffect { windowBackground(background) }
        val snackbars = remember { SnackbarHostState() }
        val syncStatus by sync.status.collectAsState()
        // The destinations with a button in the navigation; Sync can be hidden in Settings.
        val syncShown by settings.syncShown.collectAsState()
        val navTabs = remember(syncShown) { if (syncShown) Tab.entries else Tab.entries - Tab.SYNC }
        // Only the counts, so saving a deck or loading cards doesn't recompose the whole app.
        val rootFocus = remember { FocusRequester() }
        LaunchedEffect(state.notice) {
            val notice = state.notice ?: return@LaunchedEffect
            state.notice = null
            val result = snackbars.showSnackbar(
                notice.message, actionLabel = notice.actionLabel,
                duration = if (notice.actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) notice.action?.invoke()
        }
        // Syncs that moved changes, auto-sync included, say so wherever you are (C1).
        LaunchedEffect(sync) { sync.notices.collect { state.notify(it) } }
        LaunchedEffect(Unit) { runCatching { rootFocus.requestFocus() } }
        // The launch screen stays up until the decks are in and the screens under it, tabs and recent
        // decks' editors, have drawn their cards, so the first look at each doesn't stutter.
        // Deck editors kept built, so opening one of these decks shows it at once; [recentDecks] is
        // most recently opened first and decides which editor goes when there are too many.
        val keptDecks = remember { mutableStateListOf<Screen.DeckEditor>() }
        val recentDecks = remember { mutableListOf<String>() }
        val openDeck = state.current as? Screen.DeckEditor
        LaunchedEffect(openDeck) {
            val open = openDeck ?: return@LaunchedEffect
            recentDecks.remove(open.deckId)
            recentDecks.add(0, open.deckId)
            if (keptDecks.none { it.deckId == open.deckId }) keptDecks += open
            // An open tab's editor stays, so the tab keeps its place.
            while (keptDecks.size > KeptDeckLimit) {
                keptDecks.remove(keptDecks.filter { it.deckId !in state.deckTabs }.maxByOrNull { recentDecks.indexOf(it.deckId) } ?: break)
            }
        }
        // Screens built under the launch screen so far. All of them at once took the first frame well over
        // a second, so they build one a frame; the launch screen doesn't move, so no held-up frame shows.
        val warmed = remember { mutableStateListOf<Any>() }
        // Read in each screen's layer only, so switching it redraws without recomposing or relaying out.
        val warmSettled = remember { mutableStateOf(false) }
        if (!state.booted) LaunchedEffect(Unit) {
            withTimeoutOrNull(BootLimit) {
                // The launch screen draws first, so the window opens on it.
                repeat(2) { withFrameNanos { } }
                // The decks changed most recently are the likeliest to be opened: build their editors too.
                val recent = container.decks.liveDecks.first().filterNot { it.snapshot.deleted }
                    .sortedByDescending { it.updatedAt }.take(KeptDeckLimit).map { it.deckId }
                // A deck already open is kept already; a second editor would draw beneath the first.
                val fresh = recent.filter { id -> keptDecks.none { it.deckId == id } }
                recentDecks += fresh
                keptDecks += fresh.map { Screen.DeckEditor(it) }
                // The tab that opens first goes first. Each screen starts loading its card images as it builds.
                for (tab in listOf(state.tab) + (Tab.entries - state.tab)) {
                    warmed += tab
                    withFrameNanos { }
                }
                for (id in recent) {
                    warmed += id
                    withFrameNanos { }
                }
                // Wait until no image has been loading for a moment, since more start as each screen fills in.
                while (true) {
                    ArtworkLoads.inFlight.first { it == 0 }
                    if (withTimeoutOrNull(BootQuietTime) { ArtworkLoads.inFlight.first { it > 0 } } == null) break
                }
            }
            // Ready: it goes now, with no minimum.
            // A last frame or two with every screen as it looks once it has arrived: fully opaque, not
            // sliding. A first open draws that too, after its fade, and paid for it the first time.
            warmSettled.value = true
            repeat(2) { withFrameNanos { } }
            state.booted = true
        }
        // The opening (LaunchOpening): one clock, from the moment the app has booted, that the launch
        // screen's exit and the screens' arrival both read while drawing, so it costs no recomposition.
        // A rebuilt screen (the state outlives it) starts already open.
        val opening = remember { Animatable(if (state.booted) 1f else 0f) }
        LaunchedEffect(state.booted) {
            if (state.booted) opening.animateTo(1f, tween(if (reduce) LaunchOpening.REDUCED_MS else LaunchOpening.MS, easing = LinearEasing))
        }
        val openingNow by remember { derivedStateOf { state.booted && opening.value < 1f } }
        // Reduced motion keeps only the fades.
        val travel = if (reduce) 0f else 1f
        // At most weekly, only for people on the official card list, and only while checks are on.
        LaunchedEffect(Unit) {
            if (settings.catalogChecks.value) state.appScope.launch {
                runCatching { container.catalogUpdater.quietWeeklyCheck(kotlin.time.Clock.System.now().toEpochMilliseconds()) }
            }
        }

        // Whether the decks are in tabs: wide desktop windows (UX rule N6). Set as the window is laid out.
        val tabsShown = remember { booleanArrayOf(false) }
        // A deleted deck's tab goes. Only a deck seen before counts as deleted once it's missing, since
        // this list trails a deck just made by a moment; at launch it decides which tabs come back.
        if (state.keepsTabs) LaunchedEffect(Unit) {
            var known: Set<String>? = null
            container.decks.liveDecks.collect { all ->
                val live = all.filterNot { it.snapshot.deleted }.map { it.deckId }.toSet()
                state.dropTabs((known ?: state.deckTabs.toSet()) - live, show = tabsShown[0])
                known = live
            }
        }
        // Moving between tabs drops the keyboard focus of the deck left behind, which would take what's
        // typed next, and keeps the shortcuts working when the thing that had it has gone.
        fun onTabs(move: AppState.() -> Unit) { state.move(); runCatching { rootFocus.requestFocus() } }

        // Every press is noted on its way down, so what it opens can grow out of it (UX rule V5).
        Box(Modifier.fillMaxSize().recordTouchOrigin()) {
        BoxWithConstraints(
            Modifier.fillMaxSize()
                // Desktop shortcuts (UX rule R2): Ctrl+F searches cards, Esc goes back, Ctrl+W closes a deck's
                // tab and Ctrl+Tab moves along them.
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        event.key == Key.F && (event.isCtrlPressed || event.isMetaPressed) -> {
                            // Decks has its own search; everywhere else it means the cards.
                            if (state.current == null && state.tab != Tab.CARDS && state.tab != Tab.DECKS) state.select(Tab.CARDS)
                            state.requestSearchFocus(); true
                        }
                        tabsShown[0] && !state.touring && event.key == Key.W && (event.isCtrlPressed || event.isMetaPressed) -> {
                            val id = state.openDeckId
                            if (id != null) onTabs { closeTab(id) }
                            id != null
                        }
                        tabsShown[0] && !state.touring && event.key == Key.Tab && event.isCtrlPressed -> {
                            val step = if (event.isShiftPressed) -1 else 1
                            onTabs { cycleTabs(step) }; true
                        }
                        event.key == Key.Escape && state.canGoBack -> { state.goBack(); true }
                        else -> false
                    }
                }
                .focusRequester(rootFocus)
                .focusable()
                .then(if (stage != null) Modifier.takesThemeFrame(stage) else Modifier),
        ) {
            val wide = maxWidth >= 840.dp
            val tabs = wide && state.keepsTabs && app.lockon.ui.components.desktopControls
            SideEffect { tabsShown[0] = tabs }
            @Composable
            fun TabIcon(tab: Tab) {
                // The only status signal outside its screen (UX rule C1): a dot when sync failed.
                if (tab == Tab.SYNC) {
                    BadgedBox(badge = {
                        androidx.compose.animation.AnimatedVisibility(
                            syncStatus.isError,
                            enter = fadeIn(motion()) + androidx.compose.animation.scaleIn(motion(), initialScale = 0.6f),
                            exit = fadeOut(motion(Motion.SHORT)),
                        ) { Badge() }
                    }) { Icon(tab.icon(), contentDescription = null) }
                } else {
                    Icon(tab.icon(), contentDescription = null)
                }
            }
            var band by remember { mutableStateOf(TopBand()) }
            // Desktop draws its own title bar (UX rule N5). The top band is the bar: its drag area wraps
            // the screens and only acts on presses nothing else takes. Narrower windows have no band, so
            // the controls share the screen header's row, which leaves them room at its end.
            val caption = if (wide) band.height.takeIf { it > 0.dp } ?: 88.dp else CaptionHeight
            SkyBackground(if (chrome != null) chrome.dragArea(Modifier.fillMaxSize(), caption) else Modifier.fillMaxSize()) {
            var controlsWidth by remember { mutableStateOf(0.dp) }
            val statusBarInsets = ScaffoldDefaults.contentWindowInsets.only(WindowInsetsSides.Top)
            Scaffold(
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
                // Snackbars sit just above the nav bar: the docked one on phones, the floating pill in narrow windows.
                snackbarHost = { GameToastHost(snackbars, Modifier.padding(bottom = if (wide) 0.dp else if (app.lockon.platform.isMobile) navClearance() else navClearance() - 12.dp)) },
                // Desktop navigation floats over each screen's header (below); phones keep it docked at the
                // bottom, in thumb reach (UX rule N5).
                // Screens clear the status bar themselves, so the deck banner's art can reach under it.
                // Below 840 dp the bottom bar clears the gesture area itself, its surface running on under it,
                // and screens keep clear of both through LocalNavClearance; padding here too left a black strip under the bar.
                contentWindowInsets = ScaffoldDefaults.contentWindowInsets.only(
                    if (wide) WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom else WindowInsetsSides.Horizontal,
                ),
            ) { padding ->
                Row(Modifier.fillMaxSize().padding(padding)) {
                    Box(Modifier.fillMaxSize()) {
                    // Screens rise into place from a little below and a little smaller as the app opens.
                    // Only once booted: while warming they must draw as they will look (KeptScreens).
                    val arrive = if (!openingNow) Modifier else Modifier.graphicsLayer {
                        val e = LaunchOpening.screens(opening.value)
                        alpha = (LaunchOpening.part(opening.value, .14f, .62f) * 2.5f).coerceAtMost(1f)
                        val scale = 1f - .03f * (1f - e) * travel; scaleX = scale; scaleY = scale
                        translationY = 28.dp.toPx() * (1f - e) * travel
                    }
                    Box(Modifier.fillMaxSize().padding(top = if (tabs) TabRowHeight else 0.dp).then(arrive)) {
                    CompositionLocalProvider(LocalTopBand provides if (tabs) UnderTabs else if (wide) band else TopBand(end = if (chrome != null) controlsWidth else 0.dp), LocalNavClearance provides if (wide) 0.dp else navClearance(), app.lockon.ui.components.LocalToastShowing provides (app.lockon.ui.components.LocalToastShowing.current || snackbars.currentSnackbarData != null)) {
                        // Tabs are built once and kept: switching only shows a screen that's already laid
                        // out, with its cards drawn. They fade through each other (UX rule V5).
                        // During a back gesture the tab beneath the deck shows through, ready for when the gesture finishes.
                        KeptScreens(Tab.entries, if (state.current == null || state.backProgress > 0f) state.tab else null, state.booted, warmed, warmSettled, drift = true) { tab ->
                            Column(Modifier.fillMaxSize().windowInsetsPadding(statusBarInsets)) {
                                when (tab) {
                                    Tab.DECKS -> DeckLibraryScreen(container, state, files)
                                    Tab.CARDS -> CardBrowserScreen(container, state, wide)
                                    Tab.SYNC -> {
                                        ScreenHeader("Sync")
                                        // The shared, already decoded list: this tab stays composed, and the
                                        // unshared flow decoded every deck on the UI thread after each save.
                                        val all by container.decks.liveDecks.collectWhileShown(emptyList())
                                        val decks = remember(all) { all.filterNot { it.snapshot.deleted } }
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                            Box(Modifier.widthIn(max = 1240.dp)) { SyncScreen(
                                                sync, container.identity.deviceName, decks, container.catalog.cards.collectAsState().value,
                                                sending = state.syncSending, onSendingChange = { state.syncSending = it },
                                            ) }
                                        }
                                    }
                                    Tab.SETTINGS -> {
                                        ScreenHeader("Settings")
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                            Box(Modifier.widthIn(max = 1240.dp)) { SettingsScreen(container, state, files) }
                                        }
                                    }
                                }
                            }
                        }
                        // Decks drift in from the side and back out as you leave, so motion says where you
                        // went (UX rule V5). A deck opened for the first time builds as it arrives.
                        val decksShown = if (openDeck == null || keptDecks.any { it.deckId == openDeck.deckId }) keptDecks.toList() else keptDecks + openDeck
                        KeptScreens(decksShown.map { it.deckId }, openDeck?.deckId, state.booted, warmed, warmSettled, slide = true, back = state) { id ->
                            DeckEditorScreen(container, state, files, id, wide, decksShown.firstOrNull { it.deckId == id }?.startTab ?: 0)
                        }
                        val reduce = LocalReduceMotion.current
                        AnimatedContent(
                            targetState = state.current as? Screen.Conflict,
                            modifier = Modifier.fillMaxSize(),
                            transitionSpec = {
                                val dir = if (targetState != null) 1 else -1
                                if (reduce) fadeIn(tween(90)) togetherWith fadeOut(tween(90))
                                else (slideInHorizontally(tween(Motion.LONG, easing = Motion.release)) { dir * it / 20 } +
                                    fadeIn(tween(Motion.MEDIUM, delayMillis = Motion.SHORT / 2))) togetherWith
                                    (slideOutHorizontally(tween(Motion.SHORT, easing = Motion.emphasizedAccelerate)) { -dir * it / 30 } +
                                        fadeOut(tween(Motion.SHORT)))
                            },
                            label = "conflict",
                        ) { conflict ->
                            // No bottom bar shows here, so on phones it keeps clear of the gesture area itself.
                            if (conflict != null) Box(Modifier.windowInsetsPadding(statusBarInsets).padding(top = if (tabs) 0.dp else LocalTopBand.current.height)
                                .then(if (wide) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)))) {
                                ConflictScreen(container, state, conflict.deckId, wide)
                            }
                        }
                    }
                    }
                    // Phones: the bar docked at the bottom edge (a floating pill in narrow desktop windows). Inside
                    // a deck the editor shows its own sections there instead, and back returns here (UX rules N3, N5).
                    // It sinks away as a deck opens while the editor's own bar fades in, so there is never
                    // a moment with no bar.
                    if (!wide) {
                        val reduce = LocalReduceMotion.current
                        // Named in full: this Box sits in a Row, whose own AnimatedVisibility would be picked.
                        androidx.compose.animation.AnimatedVisibility(
                            visible = state.current == null,
                            // Last in the opening: the bar slides up from the bottom edge.
                            modifier = Modifier.align(Alignment.BottomCenter).then(if (!openingNow) Modifier else Modifier.graphicsLayer {
                                val e = LaunchOpening.navigation(opening.value)
                                alpha = e
                                translationY = 32.dp.toPx() * (1f - e) * travel
                            }),
                            enter = if (reduce) fadeIn(tween(90)) else fadeIn(tween(Motion.MEDIUM)) + slideInVertically(tween(Motion.MEDIUM, easing = Motion.release)) { it / 4 },
                            exit = if (reduce) fadeOut(tween(90)) else fadeOut(tween(Motion.MEDIUM)) + slideOutVertically(tween(Motion.MEDIUM, easing = Motion.emphasizedAccelerate)) { it / 4 },
                        ) {
                            Box(Modifier.fillMaxWidth()) {
                                FloatingPillNav(navTabs.map { tab -> BottomItem(tab.label) { TabIcon(tab) } }, navTabs.indexOf(state.tab)) {
                                    state.select(navTabs[it])
                                }
                            }
                        }
                    }
                    if (chrome != null && !wide) {
                        val density = LocalDensity.current
                        Box(Modifier.align(Alignment.TopEnd).padding(top = 11.dp, end = 8.dp)
                            .onSizeChanged { controlsWidth = with(density) { it.width.toDp() } + 8.dp }) {
                            // In the header's row, so as tall as its buttons rather than the nav pill.
                            CompositionLocalProvider(LocalChromeHeight provides ControlSize) { chrome.controls() }
                        }
                    }
                    // Another device asking to send decks or pair, over whichever screen is open.
                    SyncPrompts(sync)
                    if (wide) {
                        val density = LocalDensity.current
                        // Last in the opening: the navigation drops in from the top edge.
                        Box(if (!openingNow) Modifier else Modifier.graphicsLayer {
                            val e = LaunchOpening.navigation(opening.value)
                            alpha = e
                            translationY = -20.dp.toPx() * (1f - e) * travel
                        }) {
                        if (tabs) DeckTabRow(
                            container, state, navTabs - Tab.DECKS, icon = { TabIcon(it) }, act = ::onTabs,
                            trailing = chrome?.controls, brand = !titleBar, modifier = tabRowDrag,
                        ) else FloatingTopNav(
                            navTabs, state.tab, state::select, icon = { TabIcon(it) },
                            back = when (state.current) { null -> null; is Screen.Conflict -> "Back"; else -> "Decks" }, onBack = state::goBack,
                            trailing = chrome?.controls, brand = !titleBar) { start, end, height ->
                            band = with(density) { TopBand(height.toDp(), start.toDp(), end.toDp()) }
                        }
                        }
                    }
                    }
                }
            }
            // A fresh install gets the welcome tour once the launch screen has gone.
            val welcomed by settings.welcomed.collectAsState()
            LaunchedEffect(state.booted) { if (state.booted && !welcomed) state.touring = true }
            AnimatedVisibility(state.touring, enter = fadeIn(motion()), exit = fadeOut(motion(Motion.SHORT))) {
                WelcomeTour(container, state, trailing = chrome?.controls) {
                    state.touring = false
                    state.select(Tab.DECKS)
                    state.appScope.launch { settings.setWelcomed() }
                }
            }
            // Where the system's own splash is still up over the app (Android), that one covers it instead and
            // plays the same exit itself (MainActivity); otherwise the app opens from this one's mark.
            if (!state.systemSplash && (!state.booted || openingNow)) {
                LaunchSplash(leaving = if (state.booted) ({ opening.value }) else null, trailing = chrome?.controls)
            }
            }
        }
        // Beside the root rather than inside it: a theme change's picture holds the root's layers, so
        // drawing that picture from within them would draw itself forever.
        if (stage != null) DialogStageHost(stage)
        }
    }
}
}
}

/** The launch screen never shows longer than this, whatever is still loading. */
private val BootLimit = 8.seconds
private val BootQuietTime = 250.milliseconds

/** How many deck editors stay built; opening a deck beyond these drops the one opened longest ago. */
private const val KeptDeckLimit = 4

/**
 * Screens composed once and kept: the tabs, and the editors of recently opened decks. Only [shown]
 * (and a screen still fading out) is measured, placed and drawn, so a kept screen costs nothing per
 * frame; showing it again needs no new composition, which is what made a first look at Cards or a
 * deck stutter. While not [booted], each screen in [warmed] lays out and draws under the opaque launch
 * screen, so its cards fill in and their images are decoded and on the GPU before anyone looks. They draw at
 * half opacity, and sliding screens part way through their slide, the way a crossfade draws them,
 * and for their last frames fully shown ([warmSettled]), since the GPU sets each of those up slowly
 * the first time; a fully transparent layer wouldn't draw at all. [slide] drifts screens in from the
 * side as they show and back out as they go.
 */
@Composable
private fun <K : Any> KeptScreens(
    keys: List<K>, shown: K?, booted: Boolean, warmed: List<Any>, warmSettled: State<Boolean>,
    slide: Boolean = false, drift: Boolean = false,
    /** For screens a back gesture can leave: the shown one follows the gesture's progress. */
    back: AppState? = null,
    content: @Composable (K) -> Unit,
) {
    val reduce = LocalReduceMotion.current
    // With [drift], screens side by side (the tabs): the new one drifts in from the side of the tab that
    // was picked and the old one gives way the other way, so the screen moves the way the pill did.
    val lastShown = remember { arrayOfNulls<Any>(1) }
    val direction = if (!drift || shown == null) 0f else remember(shown) {
        val from = keys.indexOf(lastShown[0])
        val to = keys.indexOf(shown)
        lastShown[0] = shown
        if (from < 0 || to < 0) 0f else kotlin.math.sign((to - from).toFloat())
    }
    val directions = keys.map { k -> key(k) { remember { floatArrayOf(0f) } } }
    // Where on screen the press that showed each screen landed, if one did: a sliding screen opens out
    // of that point and goes back into it (Gemini: motion starts where the hand did and ends there).
    val origins = keys.map { k -> key(k) { remember { arrayOfNulls<Offset>(1) } } }
    // Whether desktop's tabs showed or hid each screen: then it only fades, since it came from nowhere.
    val fades = keys.map { k -> key(k) { remember { booleanArrayOf(false) } } }
    val (shows, laidOut) = keys.mapIndexed { i, k ->
        key(k) {
            val show = remember { Animatable(0f) }
            val origin = origins[i]
            val drifts = directions[i]
            val fade = fades[i]
            LaunchedEffect(k == shown, reduce) {
                if (k == shown) origin[0] = TouchOrigin.fresh()
                // A screen arriving starts whole, whatever a finished back gesture left behind.
                if (k == shown && back != null) back.backProgress = 0f
                drifts[0] = if (k == shown) direction else -direction
                fade[0] = back?.fromTab == true
                // Fluid springs (after Material 3 Expressive): a quick tap back and forth redirects a screen
                // with the speed it has instead of starting it over. The new screen waits a couple of
                // frames, timed by the frame clock, so the old one has begun to go.
                if (k == shown && !reduce) repeat(2) { withFrameNanos { } }
                show.animateTo(
                    if (k == shown) 1f else 0f,
                    when {
                        reduce -> tween(90)
                        k == shown -> spring(Springs.DAMPING, Springs.SLOW)
                        else -> spring(1f, if (drift) Springs.DEFAULT else Springs.FAST)
                    },
                )
            }
            // Whether the screen takes part in layout changes only when a fade starts or ends; reading the
            // fade's value in measure instead would measure every screen again on each frame of the fade.
            // A screen about to show is laid out at once, in the frame that answers the click, though it
            // stays clear until the old screen has begun to go: placing a whole screen takes several
            // frames' worth of time, and part way into the old screen's fade that showed as a hitch.
            val chosen = rememberUpdatedState(k == shown)
            show to remember { derivedStateOf { chosen.value || show.value > 0f } }
        }
    }.unzip()
    // Not state: read only while drawing, by which time each screen has been placed.
    val placed = remember { HashMap<Any, LayoutCoordinates>() }
    Layout(
        content = {
            keys.forEachIndexed { i, k ->
                key(k) {
                    // Under the launch screen: half way through a show, then as it ends (see [warmSettled]).
                    fun shownBy() = if (booted) shows[i].value else if (warmSettled.value) 1f else 0.5f
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shownBy() }.then(
                        // The slide moves the screen's picture as it is drawn, inside the fade. Moving the
                        // layer itself made Compose work out where everything in the screen now was, on
                        // every frame of the slide. The layer beneath keeps the screen's own drawing as it
                        // is, so a frame of the slide draws that picture again a little further along.
                        // Opened by a press, it grows out of the point pressed instead, the same way.
                        if (slide || drift) Modifier.onPlaced { placed[k] = it }.drawWithContent {
                            val p = shownBy().coerceIn(0f, 1f)
                            val from = if (slide && p < 1f) origins[i][0]?.let { o -> placed[k]?.takeIf { it.isAttached }?.screenToLocal(o) } else null
                            // A back gesture under way: the screen shrinks toward 90% and shifts with the
                            // finger, its corners rounding, as Android's predictive back draws it.
                            val b = back?.backProgress ?: 0f
                            when {
                                // The screen being left keeps that shape as it fades, once the gesture has finished.
                                b > 0f -> {
                                    val s = 1f - 0.1f * b
                                    val dx = (if (back!!.backFromLeft) 1f else -1f) * 8.dp.toPx() * b
                                    val corner = 28.dp.toPx() * b
                                    translate(left = dx) {
                                        scale(s, s) {
                                            clipPath(androidx.compose.ui.graphics.Path().apply {
                                                addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, androidx.compose.ui.geometry.CornerRadius(corner)))
                                            }) { this@drawWithContent.drawContent() }
                                        }
                                    }
                                }
                                p >= 1f || fades[i][0] -> drawContent()
                                from != null && from.isSpecified -> {
                                    val s = 0.85f + 0.15f * p
                                    scale(s, s, pivot = from) { this@drawWithContent.drawContent() }
                                }
                                drift -> {
                                    val dx = directions[i][0] * (1f - p) * size.width / 10f
                                    if (dx == 0f) drawContent() else translate(left = dx) { this@drawWithContent.drawContent() }
                                }
                                else -> translate(left = (1f - p) * size.width / 20f) { this@drawWithContent.drawContent() }
                            }
                        }.graphicsLayer { } else Modifier,
                    )) {
                        if (booted || k in warmed) CompositionLocalProvider(LocalScreenShown provides (k == shown)) { content(k) }
                    }
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val placeables = measurables.mapIndexed { i, m -> if (!booted || laidOut[i].value) m.measure(constraints) else null }
        layout(constraints.maxWidth, constraints.maxHeight) { placeables.forEach { it?.place(0, 0) } }
    }
}

/**
 * Sets up the image loader and tells every card view where its artwork is. With artwork on, every
 * card image not yet on this device downloads in the background, once, so cards work offline.
 */
@Composable
fun ArtworkProvider(container: AppContainer, artworkDir: String, content: @Composable () -> Unit) {
    val store = remember(artworkDir) { ArtworkStore(artworkDir, ::artworkHttpClient) }
    setSingletonImageLoaderFactory { context -> artworkImageLoader(context, store) }
    val printings by container.catalog.printings.collectAsState()
    val showArtwork by container.catalog.showArtwork.collectAsState()
    val artwork = remember(printings, showArtwork) { ArtworkSource(showArtwork, printings) }
    LaunchedEffect(store, printings, showArtwork) { if (showArtwork) store.downloadAll(printings.values.flatten()) }
    val scope = rememberCoroutineScope()
    val timers = remember { ArtworkTimers(scope) }
    CompositionLocalProvider(LocalArtwork provides artwork, LocalArtworkStore provides store, LocalArtworkTimers provides timers, content = content)
}

/**
 * Desktop navigation floats over each screen's header (UX rules N5, V9): the player card at the
 * top-left and a glass tray of destination medallions at the top-right, as on a game's home screen.
 */
@Composable
private fun FloatingTopNav(
    tabs: List<Tab>,
    selected: Tab,
    onSelect: (Tab) -> Unit,
    icon: @Composable (Tab) -> Unit,
    /** Inside a deck: what the player card goes back to; null shows the brand. */
    back: String?,
    onBack: () -> Unit,
    /** The window controls on desktop, just right of the pill, so the band keeps clear of them too. */
    trailing: (@Composable () -> Unit)?,
    /** False where the window's title bar already names the app: the corner then holds only the way back. */
    brand: Boolean,
    /** Reports, in pixels, the room the plates take at the start and end, and the band's height. */
    onMeasured: (start: Int, end: Int, height: Int) -> Unit,
) {
    var start by remember { mutableStateOf(IntSize.Zero) }
    var end by remember { mutableStateOf(IntSize.Zero) }
    val style = previewHeader ?: if (app.lockon.ui.components.desktopControls) HeaderStyle.Compact else HeaderStyle.Roomy
    val margin = with(LocalDensity.current) { 12.dp.roundToPx() }
    LaunchedEffect(start, end) {
        if (start != IntSize.Zero && end != IntSize.Zero) {
            onMeasured(start.width + margin * 2, end.width + margin * 2, maxOf(start.height, end.height) + margin * 2)
        }
    }
    Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(12.dp)) {
        // As tall as the nav pill, so the brand or the smaller back button lines up with its middle.
        Box(Modifier.align(Alignment.TopStart).height(style.pill).onSizeChanged { start = it }, contentAlignment = Alignment.CenterStart) {
            PlayerCard(back, onBack, style, brand)
        }
        Row(
            Modifier.align(Alignment.TopEnd).onSizeChanged { end = it },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillNavBar(
                tabs.map { tab -> BottomItem(tab.label) { icon(tab) } }, tabs.indexOf(selected), { onSelect(tabs[it]) },
                labels = true, height = style.pill, itemHeight = style.item, iconSize = style.icon,
            )
            trailing?.invoke()
        }
    }
}

/** The title bar's own row on desktop windows too narrow for the top band. */
/** How far down the drag area reaches on narrow windows: the screen header's row. */
private val CaptionHeight = 64.dp

private val TrayShape = RoundedCornerShape(24.dp)

/**
 * The sizes of the top band's pieces (UX rule N5). [pill] is the nav pill's height, [item] its lit
 * item's and [icon] its icons'. [tile] is the logo tile beside the name and [back] the back button
 * it turns into inside a deck.
 */
class HeaderStyle(val pill: Dp, val item: Dp, val icon: Dp, val tile: Dp, val back: Dp) {
    companion object {
        /** Wide touch screens: the phone's nav pill, with every label showing. */
        val Roomy = HeaderStyle(pill = PillNavHeight, item = 42.dp, icon = 22.dp, tile = 44.dp, back = 44.dp)
        /** Desktop: the pill and the back button are as tall as the toolbar buttons under them (UX rule K1). */
        val Compact = HeaderStyle(pill = 40.dp, item = 32.dp, icon = 18.dp, tile = 32.dp, back = 40.dp)
    }
}

/**
 * For image tests: draws the top band in this style instead of the platform's own, so a render can
 * show the roomy band on a computer. Set it before composing and clear it after; the app never sets it.
 */
var previewHeader: HeaderStyle? by mutableStateOf(null)

/**
 * The brand as a player card: a ringed badge with the Lock On mark overlapping a glass name plate.
 * Inside a deck it becomes the way out ([back] names where it goes): the reticle turns into an
 * arrow, the name gives way to [back], and the whole plate is the button, so going back keeps the
 * corner people look to for it. Under Lock On's own title bar, which already carries the mark and
 * name, there is no [brand] and the corner stays empty until a deck opens.
 */
@Composable
private fun PlayerCard(back: String?, onBack: () -> Unit, style: HeaderStyle, brand: Boolean) {
    val accent = Accent
    val scheme = MaterialTheme.colorScheme
    // Kept while the plate turns back into the brand, so the label fades out rather than vanishing.
    var lastBack by remember { mutableStateOf("Decks") }
    if (back != null) lastBack = back
    val turn by animateFloatAsState(if (back != null) 1f else 0f, motion(Motion.LONG), label = "player-card-back")
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedHeld()
    val live = back != null
    val squish by animateFloatAsState(if (live && pressed) 0.96f else 1f, motion(Motion.SHORT), label = "player-card-press")
    val ring by animateColorAsState(if (live && hovered && !app.lockon.ui.components.desktopControls) accent.copy(alpha = 0.7f) else Color.Transparent, motion(Motion.SHORT), label = "player-card-ring")
    val slim = style.tile < 44.dp
    val shift = if (slim) 4.dp else 6.dp
    val textStyle = if (slim) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge
    Box(
        Modifier.graphicsLayer { scaleX = squish; scaleY = squish }
            .then(
                if (live) Modifier.hoverable(interaction)
                    .clickable(interaction, indication = null, role = Role.Button, onClickLabel = "Back to ${back.lowercase()}", onClick = onBack)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .semantics { contentDescription = "Back to ${back.lowercase()}" }
                else Modifier,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        // It stays while it fades, so the plate gives way to the back label rather than vanishing.
        if (brand && turn < 1f) Box(
            Modifier
                .graphicsLayer { alpha = 1f - turn }
                .shadow(10.dp, NamePlate, ambientColor = glassColors().shade, spotColor = glassColors().shade)
                .glass(NamePlate, strong = true)
                .border(1.dp, ring, NamePlate)
                .padding(start = shift + style.tile + 12.dp, end = if (slim) 16.dp else 24.dp, top = if (slim) 8.dp else 12.dp, bottom = if (slim) 8.dp else 12.dp),
        ) {
            // Both names are laid out at once, so the plate keeps one width and nothing beside it moves.
            Text(
                "Lock On", style = textStyle, color = scheme.onSurface, letterSpacing = 0.2.sp,
                modifier = Modifier.graphicsLayer { alpha = 1f - turn; translationY = -turn * 10.dp.toPx() },
            )
            Text(
                lastBack, style = textStyle, color = if (hovered && live) scheme.primary else scheme.onSurface,
                letterSpacing = 0.2.sp,
                modifier = Modifier.graphicsLayer { alpha = turn; translationY = (1f - turn) * 10.dp.toPx() },
            )
        }
        // Without a brand the button is all there is here, and its width is the room every screen's header
        // leaves for it (the top band). It takes the width it is heading for at once and grows into it:
        // growing the band with it built and laid out every screen again on each frame of the change.
        val settled = if (live) style.back else style.tile
        Box(Modifier.then(if (brand) Modifier else Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(settled.roundToPx(), placeable.height) { placeable.place(0, 0) }
        }).graphicsLayer {
            translationX = if (brand) (1f - turn) * shift.toPx() else 0f
            // Without a brand there is nothing here until a deck opens, when the back button fades in.
            if (!brand) alpha = turn
        }) { LevelBadge(turn, ring, live && hovered, live && pressed, style.tile + (style.back - style.tile) * turn, brand) }
    }
}

private val NamePlate = RoundedCornerShape(18.dp)

/** The Lock On mark on its rounded tile, in the theme's colours. */
@Composable
internal fun BrandTile(size: Dp) {
    val shape = RoundedCornerShape(size * 0.3f)
    Box(
        // The app icon's white and cobalt blue, whatever the accent (UX rule V7).
        Modifier.size(size).clip(shape).background(AppIconTile),
        contentAlignment = Alignment.Center,
    ) { LockOnMark(size = size * 0.52f, reticleColor = AppIconMark) }
}

/** The logo tile in the header. As [turn] goes to 1 the mark spins away and a back arrow spins in where it was. */
@Composable
private fun LevelBadge(turn: Float, ring: Color, hovered: Boolean, pressed: Boolean, size: Dp, brand: Boolean) {
    val desktop = app.lockon.ui.components.desktopControls
    val plain by animateColorAsState(
        if (desktop) app.lockon.ui.components.neutralFill(hovered, pressed) else glassColors().strong,
        motion(Motion.SHORT), label = "back-fill",
    )
    val ink = androidx.compose.ui.graphics.lerp(AppIconMark, MaterialTheme.colorScheme.onSurface, turn)
    val shape = RoundedCornerShape(if (size < 44.dp) 12.dp else 14.dp)
    Box(
        Modifier.size(size).shadow(4.dp, shape, ambientColor = glassColors().shade, spotColor = glassColors().shade)
            .clip(shape)
            // Going back, the flat tile turns to a plain button. Each layer goes once the other has fully
            // taken over: a tile left under the fill would tint the fill's anti-aliased corners.
            .then(if (turn > 0f || !brand) Modifier.background(plain) else Modifier)
            .then(if (turn < 1f && brand) Modifier.background(AppIconTile.copy(alpha = 1f - turn)) else Modifier)
            // The logo is flat, with no rim; only a state's ring outlines it. By day the white tile on the pale sky
            // takes the panels' hairline, so its edge still shows.
            .then(
                if (ring != Color.Transparent) Modifier.border(1.5.dp, ring, shape)
                else if (!app.lockon.ui.components.isTwilight()) Modifier.border(app.lockon.ui.components.HairlineWidth, glassColors().line, shape)
                else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (brand) LockOnMark(
            size = size * 0.56f, reticleColor = ink,
            modifier = Modifier.graphicsLayer { alpha = 1f - turn; rotationZ = turn * 90f; scaleX = 1f - turn * 0.4f; scaleY = 1f - turn * 0.4f },
        )
        Icon(
            LineIcons.Back, contentDescription = null, tint = ink,
            modifier = Modifier.size(if (size < 44.dp) 20.dp else 22.dp).graphicsLayer { alpha = turn; rotationZ = (turn - 1f) * 90f; scaleX = 0.6f + turn * 0.4f; scaleY = 0.6f + turn * 0.4f },
        )
    }
}



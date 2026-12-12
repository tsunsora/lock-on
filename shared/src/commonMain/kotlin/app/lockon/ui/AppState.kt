package app.lockon.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.lockon.platform.isMobile
import kotlinx.coroutines.CoroutineScope

enum class Tab(val label: String) { DECKS("Decks"), CARDS("Cards"), SYNC("Sync"), SETTINGS("Settings") }

sealed interface Screen {
    /** [startTab] is the phone tab to open on: 0 Deck, 1 Add cards, 2 Analysis, 3 Test, 4 Matches, 5 Versions. */
    data class DeckEditor(
        val deckId: String,
        val startTab: Int = 0,
        /** Shown from its tab on desktop: the editor comes back as it was left instead of opening afresh. */
        val keepPlace: Boolean = false,
    ) : Screen
    data class Conflict(val deckId: String) : Screen
}

/** How many decks can be open in tabs at once. */
const val MAX_DECK_TABS = 12

/** A snackbar message, optionally with one action such as Undo (UX rule C2). */
data class Notice(val message: String, val actionLabel: String? = null, val action: (() -> Unit)? = null)

/**
 * Navigation state. [appScope] outlives screens, so a save started as someone leaves the editor
 * still finishes.
 */
class AppState(
    val appScope: CoroutineScope,
    /** Whether opened decks stay open in [deckTabs]: on desktop only. */
    val keepsTabs: Boolean = !isMobile,
) {
    var tab by mutableStateOf(Tab.DECKS)
    val stack = mutableStateListOf<Screen>()
    var notice by mutableStateOf<Notice?>(null)
    /** Sync shows Send decks, or Sync devices when false. */
    var syncSending by mutableStateOf(false)
    /** False while the launch screen covers the app and its screens fill in underneath. */
    var booted by mutableStateOf(false)
    /**
     * True while the system's own splash screen is held up over the app (Android 12 and later), so the
     * app draws no launch screen of its own beneath it; the platform takes that splash down once [booted].
     */
    var systemSplash by mutableStateOf(false)
    /** True while the welcome tour shows over the app: on a fresh install, or replayed from Settings. */
    var touring by mutableStateOf(false)
    /** Which of the tour's stops is showing. */
    var tourStop by mutableIntStateOf(0)
    /** Bumped by Ctrl+F; the visible card search takes focus when it changes. */
    var searchFocusRequests by mutableIntStateOf(0)
        private set

    /**
     * How far a predictive back gesture has got, 0 to 1, while one is under way (Android). The screen
     * being left shrinks and shifts with the finger and the one beneath shows through, so letting go
     * finishes a move already in progress (UX rule N3).
     */
    var backProgress by mutableFloatStateOf(0f)
    /** Whether that gesture started at the left edge. */
    var backFromLeft by mutableStateOf(true)

    val current: Screen? get() = stack.lastOrNull()
    val canGoBack: Boolean get() = stack.isNotEmpty()

    fun open(screen: Screen) {
        fromTab = false
        if (keepsTabs && screen is Screen.DeckEditor) {
            addTab(screen.deckId)
            // Decks sit side by side in their tabs, never one over another.
            if (current is Screen.DeckEditor) stack.removeAt(stack.lastIndex)
        }
        stack.add(screen)
    }
    /** The in-window editor menu gets Escape before the editor itself. */
    internal var dismissEditorMenu: (() -> Unit)? = null

    fun goBack() {
        dismissEditorMenu?.let { it(); return }
        fromTab = false
        stack.removeLastOrNull()
    }
    // Clearing a list that is already empty still counts as a change to it, and everything that reads
    // [current] would build itself again on every switch of tab.
    fun select(tab: Tab) { fromTab = false; this.tab = tab; if (stack.isNotEmpty()) stack.clear() }

    /** The decks open in tabs beside Home, left to right (desktop, UX rule N6). */
    val deckTabs = mutableStateListOf<String>()
    /** The deck whose tab is current: the editor showing, or the one beneath a comparison. */
    val openDeckId: String? get() = (stack.lastOrNull { it is Screen.DeckEditor } as Screen.DeckEditor?)?.deckId
    /** Whether the tabs made the last move between screens, which then fade instead of drifting. */
    var fromTab = false
        private set

    /** A new tab goes beside the current deck's, or at the end. Past [MAX_DECK_TABS] the oldest other one closes. */
    private fun addTab(deckId: String) {
        if (deckId in deckTabs) return
        val at = deckTabs.indexOf(openDeckId)
        deckTabs.add(if (at >= 0) at + 1 else deckTabs.size, deckId)
        while (deckTabs.size > MAX_DECK_TABS) deckTabs.remove(deckTabs.first { it != deckId && it != openDeckId })
    }

    /** Shows the deck in [deckId]'s tab as it was left. Leaving it goes Home, wherever it was picked from. */
    fun showTab(deckId: String) {
        if ((current as? Screen.DeckEditor)?.deckId == deckId) return
        select(Tab.DECKS)
        stack.add(Screen.DeckEditor(deckId, keepPlace = true))
        fromTab = true
    }

    /** Shows Home, the page of every deck; the tabs stay open. */
    fun showHome() { select(Tab.DECKS); fromTab = true }

    /** Closes [deckId]'s tab. Closing the current one shows the tab to its right, else to its left, else Home. */
    fun closeTab(deckId: String) {
        val at = deckTabs.indexOf(deckId)
        if (at < 0) return
        val showing = openDeckId == deckId
        deckTabs.removeAt(at)
        if (!showing) return
        val next = deckTabs.getOrNull(at) ?: deckTabs.getOrNull(at - 1)
        if (next != null) showTab(next) else showHome()
    }

    /** Moves [step] along Home and the tabs, round the ends. Cards, Sync and Settings count as Home. */
    fun cycleTabs(step: Int) {
        val next = (deckTabs.indexOf(openDeckId) + 1 + step).mod(deckTabs.size + 1)
        if (next == 0) showHome() else showTab(deckTabs[next - 1])
    }

    /** Opens the tabs left open last time. */
    fun restoreTabs(deckIds: List<String>) {
        if (keepsTabs && deckTabs.isEmpty()) deckTabs += deckIds.distinct().take(MAX_DECK_TABS)
    }

    /** Drops the tabs of deleted decks. Where the tabs [show], a deck being looked at gives way as if its tab closed. */
    fun dropTabs(deckIds: Set<String>, show: Boolean) {
        for (id in deckTabs.filter { it in deckIds }) if (show) closeTab(id) else deckTabs.remove(id)
    }

    fun notify(message: String) { notice = Notice(message) }
    fun notify(message: String, actionLabel: String, action: () -> Unit) { notice = Notice(message, actionLabel, action) }
    fun requestSearchFocus() {
        dismissEditorMenu?.invoke()
        searchFocusRequests++
    }
}

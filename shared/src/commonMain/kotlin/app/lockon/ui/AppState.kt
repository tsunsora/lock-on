package app.lockon.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope

enum class Tab(val label: String) { DECKS("Decks"), CARDS("Cards"), SYNC("Sync"), SETTINGS("Settings") }

sealed interface Screen {
    /** [startTab] is the phone tab to open on: 0 Deck, 1 Add cards, 2 Analysis, 3 Test, 4 Matches, 5 Versions. */
    data class DeckEditor(val deckId: String, val startTab: Int = 0) : Screen
    data class Conflict(val deckId: String) : Screen
}

/** A snackbar message, optionally with one action such as Undo (UX rule C2). */
data class Notice(val message: String, val actionLabel: String? = null, val action: (() -> Unit)? = null)

/**
 * Navigation state. [appScope] outlives screens, so a save started as someone leaves the editor
 * still finishes.
 */
class AppState(val appScope: CoroutineScope) {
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

    fun open(screen: Screen) { stack.add(screen) }
    fun goBack() { stack.removeLastOrNull() }
    // Clearing a list that is already empty still counts as a change to it, and everything that reads
    // [current] would build itself again on every switch of tab.
    fun select(tab: Tab) { this.tab = tab; if (stack.isNotEmpty()) stack.clear() }
    fun notify(message: String) { notice = Notice(message) }
    fun notify(message: String, actionLabel: String, action: () -> Unit) { notice = Notice(message, actionLabel, action) }
    fun requestSearchFocus() { searchFocusRequests++ }
}

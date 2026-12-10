package app.lockon.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lockon.AppContainer
import app.lockon.ui.components.Accent
import app.lockon.ui.components.BottomItem
import app.lockon.ui.components.HoverTooltip
import app.lockon.ui.components.InsetControlShape
import app.lockon.ui.components.LineIcons
import app.lockon.ui.components.LocalReduceMotion
import app.lockon.ui.components.Motion
import app.lockon.ui.components.OnAccent
import app.lockon.ui.components.PillNavBar
import app.lockon.ui.components.TopBand
import app.lockon.ui.components.collectIsPressedHeld
import app.lockon.ui.components.fadeEnd
import app.lockon.ui.components.fadeStart
import app.lockon.ui.components.motion
import app.lockon.ui.components.neutralWash
import app.lockon.ui.theme.LockOnShapes
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The height of desktop's row of tabs: a control's height with 8 dp above and below. */
val TabRowHeight = 56.dp

/** The header row of a screen under the tabs: the window's full width, in line with the panels below it. */
internal val UnderTabs = TopBand(height = 36.dp, start = 16.dp, end = 12.dp, ownRow = true)

/** A deck's tab is this wide while there's room, and shrinks with its neighbours down to [MinTabWidth]. */
private val MaxTabWidth = 180.dp
private val MinTabWidth = 92.dp
private val TabGap = 4.dp

/**
 * Desktop's top row (UX rule N6): Home, which holds every deck, then a tab for each open deck, with
 * the rest of the navigation at the end. [modifier] goes on the whole row, whose empty part moves the window.
 */
@Composable
internal fun DeckTabRow(
    container: AppContainer,
    state: AppState,
    /** The destinations in the pill. Home stands in for Decks. */
    destinations: List<Tab>,
    icon: @Composable (Tab) -> Unit,
    /** Runs a move between tabs. */
    act: (AppState.() -> Unit) -> Unit,
    /** The window controls, where the app draws them in its own top row. */
    trailing: (@Composable () -> Unit)?,
    /** Shows the logo, where no title bar of Lock On's own already does. */
    brand: Boolean,
    modifier: Modifier = Modifier,
) {
    val style = HeaderStyle.Compact
    // The names alone, so saving a deck doesn't build the row again.
    val names by produceState(emptyMap<String, String>(), container) {
        container.decks.liveDecks.map { all -> all.associate { it.deckId to it.snapshot.name } }.distinctUntilChanged().collect { value = it }
    }
    val open = state.openDeckId
    Row(
        Modifier.fillMaxWidth().height(TabRowHeight).then(modifier).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TabGap),
    ) {
        if (brand) Box(Modifier.padding(end = 4.dp)) { BrandTile(style.tile) }
        TopTab("Home", selected = if (state.current == null) state.tab == Tab.DECKS else open == null, onSelect = { act { showHome() } }, home = true)
        BoxWithConstraints(Modifier.weight(1f).padding(end = 12.dp)) {
            val tabs = state.deckTabs
            val count = tabs.size
            val width = if (count == 0) MaxTabWidth else ((maxWidth - TabGap * (count - 1)) / count).coerceIn(MinTabWidth, MaxTabWidth)
            val scroll = rememberScrollState()
            // The open deck's tab is never out of sight.
            val density = LocalDensity.current
            val at = tabs.indexOf(open)
            val reduce = LocalReduceMotion.current
            LaunchedEffect(at, count, scroll.maxValue) {
                if (at < 0 || scroll.maxValue == 0) return@LaunchedEffect
                val start = with(density) { ((width + TabGap) * at).roundToPx() }
                val end = start + with(density) { width.roundToPx() }
                val to = when {
                    start < scroll.value -> start
                    end > scroll.value + scroll.viewportSize -> end - scroll.viewportSize
                    else -> return@LaunchedEffect
                }
                if (reduce) scroll.scrollTo(to) else scroll.animateScrollTo(to)
            }
            Row(
                Modifier.then(if (scroll.canScrollForward) Modifier.fadeEnd() else Modifier)
                    .then(if (scroll.canScrollBackward) Modifier.fadeStart() else Modifier)
                    // A plain mouse wheel scrolls the tabs sideways.
                    .pointerInput(scroll) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Scroll) {
                                    scroll.dispatchRawDelta(event.changes.first().scrollDelta.y * 48.dp.toPx())
                                }
                            }
                        }
                    }
                    .horizontalScroll(scroll),
                horizontalArrangement = Arrangement.spacedBy(TabGap),
            ) {
                tabs.forEach { id ->
                    key(id) {
                        TopTab(
                            names[id].orEmpty(), selected = id == open, onSelect = { act { showTab(id) } },
                            onClose = { act { closeTab(id) } }, modifier = Modifier.width(width),
                        )
                    }
                }
            }
        }
        PillNavBar(
            destinations.map { tab -> BottomItem(tab.label) { icon(tab) } },
            // Home and the decks are lit in their tabs instead.
            if (state.current == null) destinations.indexOf(state.tab) else -1,
            { i -> act { select(destinations[i]) } },
            labels = true, height = style.pill, itemHeight = style.item, iconSize = style.icon,
        )
        trailing?.invoke()
    }
}

/** One tab: Home, or an open deck, which a × (on hover, or while open) or a middle-click closes. */
@Composable
private fun TopTab(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    home: Boolean = false,
    onClose: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedHeld()
    val fill by animateColorAsState(if (selected) Accent else neutralWash(hovered, pressed), motion(Motion.SHORT), label = "tab-fill")
    val ink by animateColorAsState(if (selected) OnAccent else scheme.onSurface.copy(alpha = 0.85f), motion(Motion.SHORT), label = "tab-ink")
    // The × takes its room from the name only while it shows.
    val closable = onClose != null && (hovered || selected)
    // A name that doesn't fit shows whole in a tooltip.
    var cut by remember { mutableStateOf(false) }
    val close by rememberUpdatedState(onClose)
    val tab = @Composable {
        Row(
            modifier.height(HeaderStyle.Compact.pill).clip(LockOnShapes.button).background(fill)
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.type == PointerEventType.Press && event.buttons.isTertiaryPressed) close?.invoke()
                        }
                    }
                }
                .hoverable(interaction)
                .selectable(selected, interaction, indication = null, role = Role.Tab, onClick = onSelect)
                .padding(start = 12.dp, end = if (home) 16.dp else if (closable) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (home) 8.dp else 4.dp),
        ) {
            if (home) Icon(LineIcons.Home, contentDescription = null, Modifier.size(HeaderStyle.Compact.icon), tint = ink)
            Text(
                label, style = MaterialTheme.typography.labelLarge, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                onTextLayout = { cut = it.hasVisualOverflow },
                modifier = if (home) Modifier else Modifier.weight(1f),
            )
            if (closable) CloseTab("Close $label", ink) { close?.invoke() }
        }
    }
    if (home) tab() else HoverTooltip(label, enabled = cut, tab)
}

@Composable
private fun CloseTab(label: String, ink: Color, onClose: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier.size(24.dp).clip(InsetControlShape)
            .background(if (hovered) ink.copy(alpha = 0.16f) else Color.Transparent)
            .hoverable(interaction)
            // The keyboard closes a tab with Ctrl+W.
            .focusProperties { canFocus = false }
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClose)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(LineIcons.X, contentDescription = null, Modifier.size(16.dp), tint = ink) }
}

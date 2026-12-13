package app.lockon.ui.decks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lockon.model.Card
import app.lockon.model.DeckSection
import app.lockon.model.DeckSnapshot
import app.lockon.model.DeckVersion
import app.lockon.platform.dayAndTimeLabel
import app.lockon.rules.DeckDiff
import app.lockon.ui.components.CardImage
import app.lockon.ui.components.CostOrb
import app.lockon.ui.components.GameButton
import app.lockon.ui.components.GameButtonStyle
import app.lockon.ui.components.glassColors
import app.lockon.ui.components.LineIcons
import app.lockon.ui.components.LocalNavClearance
import app.lockon.ui.components.LocalTopBand
import app.lockon.ui.components.motion
import app.lockon.ui.components.panelFill
import app.lockon.ui.components.rememberPrefetchingListState
import app.lockon.ui.components.SectionHeader
import app.lockon.ui.components.SoftTile
import app.lockon.ui.components.VerticalScrollBar
import app.lockon.ui.theme.cardColor
import app.lockon.ui.theme.LockOnShapes
import app.lockon.ui.theme.onCardColor
import app.lockon.ui.theme.TabularNumbers

/**
 * The deck's saved versions, newest first. The top row is the version being edited; opening an older
 * one compares it with the deck now and can bring its cards back. Name, notes, folder and matches
 * are left alone.
 */
@Composable
fun VersionsPanel(
    versions: List<DeckVersion>,
    current: DeckSnapshot,
    cards: Map<String, Card>,
    deviceLabel: (String) -> String,
    fromPhone: (String) -> Boolean,
    modifier: Modifier = Modifier,
    onKeep: () -> Unit,
    onRestore: (DeckVersion) -> Unit,
) {
    var open by remember { mutableStateOf<String?>(null) }
    val listState = rememberPrefetchingListState()
    // On a phone the versions read as one solid panel, and keeping one stays above the bar under the thumb.
    val phone = LocalTopBand.current.height == 0.dp
    val fill = panelFill()
    val previous = versions.getOrNull(1)?.snapshot
    val changes = remember(previous, current) { previous?.let { DeckDiff.cards(it, current) }.orEmpty() }
    var showAll by remember { mutableStateOf(false) }
    Column(modifier) {
    Box(Modifier.weight(1f).fillMaxWidth()) {
    LazyColumn(Modifier.fillMaxSize(), listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = if (phone) 8.dp else 16.dp, bottom = if (phone) 8.dp else 16.dp + LocalNavClearance.current),
        verticalArrangement = Arrangement.spacedBy(if (phone) 0.dp else 8.dp)) {
        item(key = "now") {
            SoftTile(Modifier.fillMaxWidth(), solid = phone) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Current deck", style = MaterialTheme.typography.titleMedium)
                        Text("${current.count(DeckSection.MAIN)} main · ${current.count(DeckSection.SIDE)} side", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!phone) GameButton("Keep as a version", onClick = onKeep, compact = true)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                val summary = when {
                    previous == null -> "Keep a version to compare future edits."
                    changes.isEmpty() -> "Same cards as version ${versions.size - 1}"
                    else -> "Changes since version ${versions.size - 1}"
                }
                Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (change in if (showAll) changes else changes.take(3)) {
                    val card = cards[change.cardNumber]
                    val delta = change.after - change.before
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CardImage(card, Modifier.width(32.dp), shadow = false)
                        Column(Modifier.weight(1f)) {
                            Text(card?.name ?: change.cardNumber, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val section = if (change.section == DeckSection.SIDE) "Side deck" else "Main deck"
                            Text("$section · ${change.before} to ${change.after}", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(if (delta > 0) "+$delta" else "−${-delta}", style = MaterialTheme.typography.titleMedium.merge(TabularNumbers),
                            color = if (delta > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    }
                }
                if (changes.size > 3) GameButton(if (showAll) "Show fewer" else "Show all ${changes.size} changes",
                    onClick = { showAll = !showAll }, Modifier.fillMaxWidth(), style = GameButtonStyle.SECONDARY)
            }
        }
        if (previous != null) item(key = "history") {
            SectionHeader("Earlier versions", Modifier.padding(top = 16.dp, bottom = 8.dp), readout = "${versions.size - 1}")
        }
        itemsIndexed(versions.drop(1), key = { _, v -> v.revisionId }) { index, version ->
            val older = versions.getOrNull(index + 2)?.snapshot
            val isOpen = open == version.revisionId
            val corner = LockOnShapes.tileRadius
            val top = if (index == 0) corner else 0.dp
            val end = if (index == versions.size - 2) corner else 0.dp
            val strong = glassColors().strong
            val openFill by androidx.compose.animation.animateColorAsState(if (isOpen) strong else strong.copy(alpha = 0f), motion(), label = "version-open")
            val opening by androidx.compose.animation.core.animateFloatAsState(if (isOpen) 1f else 0f, motion(), label = "version-chevron")
            Column(
                Modifier.animateItem().fillMaxWidth()
                    .then(if (phone) Modifier.background(fill, RoundedCornerShape(top, top, end, end)).padding(top = if (index == 0) 8.dp else 0.dp, bottom = if (index == versions.size - 2) 8.dp else 0.dp) else Modifier)
                    .clip(LockOnShapes.tile)
                    .background(openFill)
                    .then(if (isOpen) Modifier.border(if (phone) 1.dp else app.lockon.ui.components.SelectionEdgeWidth, if (phone) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f) else MaterialTheme.colorScheme.primary, LockOnShapes.tile) else Modifier)
                    ,
            ) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClickLabel = if (isOpen) "Close" else "Compare with the deck now") { open = if (isOpen) null else version.revisionId }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(if (fromPhone(version.originDeviceId)) LineIcons.Phone else LineIcons.Desktop, deviceLabel(version.originDeviceId), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    val note = when {
                        older == null -> "Created"
                        older.name != version.snapshot.name -> "Renamed"
                        else -> ""
                    }
                    // Under the time, one line says what the version holds and what changed against the one before
                    // it, in words: "50 cards · +1 −1 vs previous" (UX rule C5).
                    Column(Modifier.weight(1f)) {
                        // A stable number, oldest first, so two versions saved the same minute still read apart.
                        Text("Version ${versions.size - 1 - index} · ${dayAndTimeLabel(version.createdAt)}", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Changes(older, version.snapshot, note)
                    }
                    Icon(LineIcons.Chev, contentDescription = null, Modifier.size(20.dp).rotate(90f * opening), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                app.lockon.ui.components.Reveal(isOpen) { Compared(version, current, cards) { open = null; onRestore(version) } }
            }
        }
    }
    VerticalScrollBar(listState, Modifier.align(Alignment.TopEnd))
    }
    if (phone) Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = LocalNavClearance.current + 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        GameButton("Keep as a version", onClick = onKeep, Modifier.weight(1f).heightIn(min = 48.dp))
    }
    }
}

/** A version's main-deck size, and the copies added and taken away since [before], the version under it. */
@Composable
private fun Changes(before: DeckSnapshot?, after: DeckSnapshot, note: String) {
    val changes = remember(before, after) { if (before == null) emptyList() else DeckDiff.cards(before, after) }
    val added = changes.sumOf { (it.after - it.before).coerceAtLeast(0) }
    val removed = changes.sumOf { (it.before - it.after).coerceAtLeast(0) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelMedium
    val figures = style.merge(TabularNumbers)
    val count = after.count(DeckSection.MAIN)
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (note.isNotEmpty()) Text("$note ·", style = style, color = quiet, maxLines = 1)
        Text("$count", style = figures, color = quiet, maxLines = 1)
        Text(if (count == 1) "card" else "cards", style = style, color = quiet, maxLines = 1)
        if (before != null) {
            Text("·", style = style, color = app.lockon.ui.components.mutedInk(), maxLines = 1)
            if (added == 0 && removed == 0) Text("same cards as previous", style = style, color = quiet, maxLines = 1)
            else {
                if (added > 0) Text("+$added", style = figures, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                if (removed > 0) Text("−$removed", style = figures, color = MaterialTheme.colorScheme.error, maxLines = 1)
                Text("vs previous", style = style, color = quiet, maxLines = 1)
            }
        }
    }
}

/** What restoring [version] would change in the deck now, and the button that does it. */
@Composable
private fun Compared(version: DeckVersion, current: DeckSnapshot, cards: Map<String, Card>, onRestore: () -> Unit) {
    val changes = remember(version, current) { DeckDiff.cards(current, version.snapshot) }
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (changes.isEmpty()) Text("Same cards as now.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        changes.forEach { change ->
            val card = cards[change.cardNumber]
            val by = change.after - change.before
            Row(
                Modifier.fillMaxWidth().clip(LockOnShapes.button).border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), LockOnShapes.button).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CostOrb(card?.cost, cardColor(card?.colors?.firstOrNull()), onCardColor(card?.colors?.firstOrNull()), size = 24.dp)
                Text(card?.name ?: change.cardNumber, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                if (change.section == DeckSection.SIDE) Text("Side", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (by > 0) "+$by" else "−${-by}", style = MaterialTheme.typography.labelLarge.merge(TabularNumbers), color = if (by > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
        }
        if (changes.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.CenterEnd) {
            GameButton("Restore these cards", onClick = onRestore, icon = LineIcons.Undo, compact = true)
        }
    }
}

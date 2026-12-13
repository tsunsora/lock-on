package app.lockon.ui.decks

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.lockon.model.Card
import app.lockon.model.CardType
import app.lockon.model.DeckSnapshot
import app.lockon.rules.DeckAnalysis
import app.lockon.rules.DeckLegality
import app.lockon.rules.Severity
import app.lockon.ui.components.CardImage
import app.lockon.ui.components.isTwilight
import app.lockon.ui.components.LineIcons
import app.lockon.ui.components.LocalNavClearance
import app.lockon.ui.components.LocalTopBand
import app.lockon.ui.components.MiniCurve
import app.lockon.ui.components.PillSegmented
import app.lockon.ui.components.revealIn
import app.lockon.ui.components.revealOut
import app.lockon.ui.components.SoftTile
import app.lockon.ui.components.VerticalScrollBar
import app.lockon.ui.theme.cardColor
import app.lockon.ui.theme.LockOnShapes
import app.lockon.ui.theme.TabularNumbers
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeckAnalysisPanel(deck: DeckSnapshot, cards: Map<String, Card>, legality: DeckLegality, modifier: Modifier = Modifier) {
    val stats = remember(deck, cards) { DeckAnalysis.stats(deck, cards) }
    val scroll = rememberScrollState()
    Box(modifier) {
    var showLinks by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + LocalNavClearance.current),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // What keeps the deck from being legal, in words, only while something does.
        app.lockon.ui.components.RevealValue(legality.messages.takeIf { it.isNotEmpty() }) { messages -> AnalysisTile(Modifier.fillMaxWidth()) {
            messages.forEach { message ->
                Text(
                    message.text, style = MaterialTheme.typography.bodyMedium,
                    color = if (message.severity == Severity.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Burst", stats.burstCount, Modifier.weight(1f).fillMaxHeight())
            val largeText = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.2f
            StatTile("Blockers", stats.blockerCount, Modifier.weight(if (largeText) 1.3f else 1f).fillMaxHeight())
            StatTile("Links", stats.linkPairs.size, Modifier.weight(1f).fillMaxHeight(),
                expanded = showLinks, onClick = if (stats.linkPairs.isEmpty()) null else ({ showLinks = !showLinks }))
        }
        // Which Unit each Pilot links to, under the count that opens it.
        AnimatedVisibility(showLinks && stats.linkPairs.isNotEmpty(), enter = revealIn(), exit = revealOut()) {
            AnalysisTile(Modifier.fillMaxWidth()) {
                stats.linkPairs.forEach { (unit, pilots) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CardImage(unit, Modifier.width(32.dp), shadow = false)
                        Column(Modifier.weight(1f)) {
                            Text(unit.name, style = MaterialTheme.typography.titleSmall)
                            Text(pilots.joinToString { it.name }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        // One main chart, the tallest thing on the screen, switching between the cost and level curves, so
        // neither loses its numbers. The busiest column uses the stronger end of the slate scale.
        if (stats.costCurve.isNotEmpty() || stats.levelCurve.isNotEmpty()) AnalysisTile(Modifier.fillMaxWidth()) {
            var levelSelected by rememberSaveable { mutableStateOf(false) }
            val byLevel = stats.costCurve.isEmpty() || (levelSelected && stats.levelCurve.isNotEmpty())
            // Few cards cost more than 5, so they share a bar.
            val high = stats.costCurve.filter { it.first >= 5 }.sumOf { it.second }
            val costs = stats.costCurve.filter { it.first < 5 } + if (high > 0) listOf(5 to high) else emptyList()
            val curve = if (byLevel) stats.levelCurve else stats.costCurve
            val average = curve.sumOf { it.first * it.second }.toFloat() / curve.sumOf { it.second }.coerceAtLeast(1)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (byLevel) "Average level" else "Average cost", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${(average * 10).roundToInt() / 10f}", style = MaterialTheme.typography.headlineSmall.merge(TabularNumbers))
                }
                if (stats.costCurve.isNotEmpty() && stats.levelCurve.isNotEmpty()) {
                    PillSegmented(listOf("Cost", "Level"), if (byLevel) 1 else 0, { levelSelected = it == 1 }, Modifier.widthIn(max = 328.dp).fillMaxWidth(0.54f))
                }
            }
            androidx.compose.animation.Crossfade(byLevel, animationSpec = app.lockon.ui.components.motion(), label = "curve") { level ->
                MiniCurve(if (level) stats.levelCurve else costs, Modifier.fillMaxWidth().padding(top = 8.dp),
                    suffixLast = if (!level && high > 0) "+" else "")
            }
        }
        // Tokens only show when a deck has one by mistake, which legality already flags.
        val types = CardType.entries.filter { !it.isResource }.mapNotNull { type -> stats.typeCounts[type]?.takeIf { it > 0 }?.let { type to it } }
        if (types.isNotEmpty() || stats.colorCounts.isNotEmpty()) AnalysisTile(Modifier.fillMaxWidth()) {
            if (types.isNotEmpty()) {
                Text("Card types", style = MaterialTheme.typography.titleSmall)
                // Four distinct slate steps, each at least 3:1 on the tile, so every part holds as a flat fill
                // with no line round it (V1, V6). No text sits on a fill.
                val shades = if (isTwilight()) TwilightTypeShades else DayTypeShades
                SplitBar(types.mapIndexed { i, (_, count) -> Segment(count, shades.getOrElse(i) { shades.last() }) })
                Legend(types.mapIndexed { i, (type, count) -> "$count ${type.label}${if (count == 1) "" else "s"}" to shades.getOrElse(i) { shades.last() } })
            }
            if (stats.colorCounts.isNotEmpty()) {
                Text("Colors", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = if (types.isNotEmpty()) 8.dp else 0.dp))
                val colors = stats.colorCounts.entries.sortedBy { it.key.ordinal }
                SplitBar(colors.map { (color, count) -> Segment(count, cardColor(color)) })
                Legend(colors.map { (color, count) -> "${color.label} $count" to cardColor(color) })
            }
        }
    }
    VerticalScrollBar(scroll, Modifier.align(Alignment.TopEnd))
    }
}

/** A [SoftTile], solid on a phone where it sits on the sky rather than on a panel. */
@Composable
private fun AnalysisTile(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    SoftTile(modifier, solid = LocalTopBand.current.height == 0.dp, content = content)

/** Links is the only count that opens a list of cards. */
@Composable
private fun StatTile(label: String, value: Int, modifier: Modifier, expanded: Boolean = false, onClick: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val control = if (onClick == null) Modifier else Modifier.clickable(
        role = androidx.compose.ui.semantics.Role.Button,
        onClickLabel = if (expanded) "Hide linked pilots" else "Show linked pilots", onClick = onClick,
    )
    SoftTile(modifier.clip(LockOnShapes.tile).then(control), solid = LocalTopBand.current.height == 0.dp, padding = 12.dp) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            app.lockon.ui.components.RollingNumber(value, MaterialTheme.typography.titleLarge.merge(TabularNumbers), modifier = Modifier.weight(1f))
            if (onClick != null) Icon(LineIcons.Chev, null, Modifier.size(18.dp).rotate(if (expanded) -90f else 90f), tint = scheme.primary)
        }
    }
}

/**
 * The card type split's slate steps, the most common type strongest. Each step reaches 3:1 on its tile (the
 * darkest at twilight and the lightest by day are the closest), so none needs an outline to hold.
 */
private val TwilightTypeShades = listOf(Color(0xFFC5CDEB), Color(0xFFA4AED2), Color(0xFF8794BB), Color(0xFF6F7CA7))
private val DayTypeShades = listOf(Color(0xFF253461), Color(0xFF42517B), Color(0xFF5E6D93), Color(0xFF7887A9))

private class Segment(val size: Int, val color: Color)

/** White cards need an edge against a light panel, both on the chart and in the key. */
@Composable
private fun Modifier.swatch(color: Color, shape: RoundedCornerShape): Modifier {
    val fill = clip(shape).background(color)
    return if (color == cardColor(app.lockon.model.CardColor.WHITE) && !isTwilight())
        fill.border(1.dp, MaterialTheme.colorScheme.outline, shape) else fill
}

/** One 12 dp bar split by share with 2 dp gaps. The legend under it names each part, so no text sits on a fill. */
@Composable
private fun SplitBar(segments: List<Segment>) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(12.dp).clip(RoundedCornerShape(6.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        segments.forEach { segment ->
            // A new share moves the bar's split rather than redrawing it.
            val share by androidx.compose.animation.core.animateFloatAsState(segment.size.toFloat(), app.lockon.ui.components.motion(app.lockon.ui.components.Motion.LONG), label = "split")
            Box(
                Modifier.weight(share.coerceAtLeast(0.01f)).fillMaxHeight().swatch(segment.color, RoundedCornerShape(2.dp)),
            )
        }
    }
}

/** A split bar's legend, two to a row: a swatch in the part's exact colour, then its words and count. */
@Composable
private fun Legend(entries: List<Pair<String, Color>>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        entries.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { (text, color) ->
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(12.dp).swatch(color, RoundedCornerShape(4.dp)))
                        Text(text, style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), maxLines = 1)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

package app.lockon.ui.components
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.runtime.Stable
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.drawText
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.ui.unit.DpOffset
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lockon.ui.theme.LockOnShapes
import app.lockon.ui.theme.LocalTones
import app.lockon.ui.theme.SuitColors
import app.lockon.ui.theme.TabularNumbers
import app.lockon.ui.theme.ChartSlate
import app.lockon.ui.theme.ChartSlateTwilight
import androidx.compose.ui.graphics.drawscope.translate
import app.lockon.platform.imageBitmapOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidatePlacement
import androidx.compose.ui.unit.Constraints
import androidx.compose.runtime.State
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.requireDensity
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.onLongClick
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

// The shared toolkit (UX rules V1, V8, V9): a quiet sky backdrop, solid panels, rounded buttons,
// chips and tabs, flat colour dots, and the hover and add-card feedback that answers each change.
// Every animation respects reduced motion.

/** True on the twilight (dark) theme; panels and their edges are tuned per theme. */
@Composable
@ReadOnlyComposable
fun isTwilight(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Quiet text, a step below [androidx.compose.material3.ColorScheme.onSurfaceVariant]: a count of 0, Max, separators. */
@Composable
@ReadOnlyComposable
fun mutedInk(): Color = LocalTones.current.mutedInk

/** The action and selection colour: teal. Lit pills use it with [OnAccent] text. */
val Accent: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
val OnAccent: Color @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary

/** Soft gold for celebration only: a full gauge, a legal deck, the Lock On moment. */
val Gold = SuitColors.vFinYellow

/**
 * A panel's colours for the current theme (named for the glass they once were): its fill, a stronger
 * fill for small controls, the one hairline round it, and the colour of the shadow under things that float.
 * The hairline is the theme's ink at a tenth, the same all the way round: an edge, not a highlight.
 * The shadow is ink too, so nothing casts a coloured one.
 */
data class GlassColors(val fill: Color, val strong: Color, val line: Color, val shade: Color)

@Composable
@ReadOnlyComposable
fun glassColors(): GlassColors = LocalTones.current.let { GlassColors(it.panelFill, it.panelStrong, it.line, it.shade) }

/** How thick a panel's hairline is. */
val HairlineWidth = 1.dp

/** A painted sky and the theme it was painted for. */
private class SkyPaint(val width: Int, val height: Int, val image: ImageBitmap, val stops: List<Color>)

/**
 * The sky painted last, or being painted. Skies the same size share it: screens shown side by side
 * would each otherwise paint their own, which on a phone just starting up takes long enough to
 * notice. Racing it only paints one twice.
 */
@Volatile private var lastSky: Deferred<SkyPaint>? = null
@Volatile private var lastSkyKey: List<Any>? = null

@OptIn(DelicateCoroutinesApi::class)
private suspend fun paintedSky(width: Int, height: Int, stops: List<Color>): SkyPaint {
    val key = listOf(width, height, stops)
    val shared = lastSky?.takeIf { lastSkyKey == key }
    if (shared != null) return shared.await()
    // Not tied to whichever screen asked first, since others may be waiting for it when that one goes.
    val painting = GlobalScope.async(Dispatchers.Default) { SkyPaint(width, height, imageBitmapOf(paintSky(width, height, stops), width, height), stops) }
    lastSkyKey = key
    lastSky = painting
    return painting.await()
}

/**
 * The sky behind every screen: one quiet gradient from top to bottom, with nothing glowing or
 * floating in it (UX rule V7). It is painted per pixel by [paintSky] so it never bands; [onPainted]
 * hears when the painted sky first draws.
 */
@Composable
fun SkyBackground(modifier: Modifier = Modifier, onPainted: (() -> Unit)? = null, content: @Composable BoxScope.() -> Unit) {
    // The theme's sky, which Material You colours tint (UX rule V3a).
    val stops = LocalTones.current.sky
    var area by remember { mutableStateOf(IntSize.Zero) }
    // Painting takes a few dozen milliseconds, so it runs off the main thread. While a window is being
    // resized the last sky stretches to fit, and the sky repaints once the size settles.
    val sky by produceState<SkyPaint?>(null, area, stops) {
        if (area.width <= 0 || area.height <= 0) return@produceState
        if (value?.stops == stops) delay(80)
        val scale = minOf(1f, 4096f / maxOf(area.width, area.height))
        val pw = (area.width * scale).roundToInt().coerceAtLeast(1)
        val ph = (area.height * scale).roundToInt().coerceAtLeast(1)
        value = paintedSky(pw, ph, stops)
    }
    Box(
        modifier.background(MaterialTheme.colorScheme.background).onSizeChanged { area = it }.drawBehind {
            val painted = sky?.takeIf { it.stops == stops }
            if (painted != null) {
                drawImage(painted.image, dstSize = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt()), filterQuality = FilterQuality.Low)
                onPainted?.invoke()
            } else {
                drawRect(Brush.verticalGradient(stops))
            }
        },
        content = content,
    )
}

/**
 * A solid panel: its fill and one hairline round it, clipped to [shape].
 */
@Composable
fun Modifier.glass(shape: Shape = LockOnShapes.panel, strong: Boolean = false): Modifier {
    val g = glassColors()
    // Calm and solid, as in Nintendo's menus: the sky frames the panels instead of showing through them.
    val fill = if (strong) SolidColor(g.strong) else SolidColor(g.fill)
    return clip(shape)
        .background(fill)
        .border(BorderStroke(HairlineWidth, g.line), shape)
}

/** A panel's hairline on its own, for surfaces that draw their own fill (art banners, dialogs). */
@Composable
fun Modifier.glassFrame(shape: Shape = LockOnShapes.panel): Modifier =
    border(BorderStroke(HairlineWidth, glassColors().line), shape)

/** A large solid panel (UX rule V1). */
@Composable
fun GlassPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.glass()) { content() }
}

/** The shape of tabs, stamps and menu rows: a button's rounded rectangle, named for the pill it once was. */
val PillShape: Shape = LockOnShapes.button

enum class GameButtonStyle { PRIMARY, SECONDARY, GHOST }

/**
 * A game button: a rounded rectangle. Primary is solid teal; secondary is a soft ink fill; ghost is
 * teal text. Hover brightens a touch, press sinks a hair. [outline] draws
 * a rim that sinks with the face; a border put on [modifier] would stay behind and leave a gap.
 */
@Composable
fun GameButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: GameButtonStyle = GameButtonStyle.PRIMARY,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    large: Boolean = false,
    compact: Boolean = false,
    tone: Color? = null,
    onTone: Color? = null,
    trailingIcon: ImageVector? = null,
    outline: Color? = null,
    ink: Color? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val g = glassColors()
    val accent = tone ?: Accent
    val onAccent = onTone ?: OnAccent
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedHeld()
    val squish by animateFloatAsState(if (pressed) (if (desktopControls) PressScale else 0.96f) else 1f, motion(Motion.SHORT), label = "button-press")
    // A press dims the face a touch as it sinks, so a tap reads even on a wide button whose scale barely shows.
    val dim by animateFloatAsState(if (pressed && enabled) 1f else 0f, motion(Motion.SHORT), label = "button-dim")
    val shape = LockOnShapes.button
    val on = hovered && enabled
    val fillTarget: Color
    val contentTarget: Color
    when {
        !enabled -> { fillTarget = scheme.onSurface.copy(alpha = 0.06f); contentTarget = scheme.outline }
        style == GameButtonStyle.PRIMARY -> { fillTarget = lighten(accent, if (on) 0.1f else 0f); contentTarget = onAccent }
        // A soft fill in the ink colour; hover deepens it.
        style == GameButtonStyle.SECONDARY -> {
            fillTarget = if (desktopControls) neutralFill(hovered, pressed) else scheme.onSurface.copy(alpha = if (on) (if (isTwilight()) 0.12f else 0.16f) else if (isTwilight()) 0.07f else 0.115f)
            contentTarget = ink ?: scheme.onSurface
        }
        else -> { fillTarget = accent.copy(alpha = if (on) 0.10f else 0f); contentTarget = accent }
    }
    // Turning on or off, changing style and hovering all ease, so a button that wakes up is seen to.
    val fill by animateColorAsState(fillTarget, motion(Motion.SHORT), label = "button-fill")
    val content by animateColorAsState(contentTarget, motion(Motion.SHORT), label = "button-ink")
    val rim = Color.Transparent
    Box(
        modifier
            .heightIn(min = if (large) 56.dp else if (desktopControls) ControlSize else if (compact) 40.dp else 44.dp)
            .graphicsLayer {
                scaleX = squish; scaleY = squish
            }
            .clip(shape)
            .background(fill)
            .drawWithContent { drawContent(); if (dim > 0f) drawRect(Color.Black.copy(alpha = 0.08f * dim)) }
            .border(BorderStroke(1.dp, outline ?: rim), shape)
            .hoverable(interaction, enabled)
            .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = if (large) 24.dp else if (compact) 16.dp else 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        // A label that changes (Copy to Copied, Hide to Show) fades across, so the change is seen.
        androidx.compose.animation.Crossfade(text to icon, Modifier.animateContentSize(motion(Motion.MEDIUM)), animationSpec = motion(Motion.MEDIUM), label = "button-label") { (label, glyph) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (glyph != null) Icon(glyph, contentDescription = null, tint = content, modifier = Modifier.size(if (large) 22.dp else 18.dp))
                // Two lines at most, centred, so a long label wraps instead of being cut off.
                Text(
                    label, color = content, maxLines = 2, textAlign = TextAlign.Center,
                    style = if (large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                )
                if (trailingIcon != null) Icon(trailingIcon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * An icon-only action as a round glass button, the same 44 dp as [GameButton] and the search field,
 * so a header row of mixed controls lines up (UX rule V1). [label] is read out and is the tooltip's
 * text on desktop (I5). Over art, [onArt] makes the disc a little more solid so the icon stays clear.
 * [compact] shrinks it to a chip's height, for a row of chips.
 */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val g = glassColors()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedHeld()
    val squish by animateFloatAsState(if (pressed) (if (desktopControls) PressScale else 0.94f) else 1f, motion(Motion.SHORT), label = "icon-press")
    // Hover eases in rather than switching, like the buttons beside it.
    // One flat wash with no rim on every device (UX rule K3), so back, sort and filter read as one family.
    val disc by animateColorAsState(neutralFill(hovered, pressed), motion(Motion.SHORT), label = "icon-disc")
    val ring = Color.Transparent
    val glyph by animateColorAsState(if (hovered && !desktopControls) scheme.primary else tint, motion(Motion.SHORT), label = "icon-tint")
    val small = if (desktopControls) SmallControlShape else RoundedCornerShape(10.dp)
    Box(
        modifier
            .size(if (compact) 32.dp else ControlSize)
            .graphicsLayer { scaleX = squish; scaleY = squish }
            .clip(if (compact) small else LockOnShapes.button)
            .background(disc)
            .border(BorderStroke(1.dp, ring), if (compact) small else LockOnShapes.button)
            .hoverable(interaction)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = glyph, modifier = Modifier.size(if (compact) 18.dp else if (desktopControls) 20.dp else 22.dp))
    }
}

/**
 * The name of an icon-only control as a small tooltip while the pointer rests on it (UX rule I5). Touch
 * screens never hover, so on phones it shows only on a long press, where the control has none of its own.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HoverTooltip(label: String, enabled: Boolean = true, content: @Composable () -> Unit) {
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = { PlainTooltip { Text(label) } },
        state = androidx.compose.material3.rememberTooltipState(),
        enableUserInput = enabled,
        content = content,
    )
}

/** The one height for buttons, fields and icon buttons that share a row. A pointer needs less than a thumb. */
val ControlSize get() = if (app.lockon.platform.isMobile || previewPhoneControls) 44.dp else 40.dp

/**
 * For image tests on a computer: draws phone controls, so a phone-sized render shows what a phone shows.
 * Set it before composing and clear it after; the app never sets it.
 */
var previewPhoneControls = false

/** Desktop draws every control from one recipe (UX rule K3); phones keep the look they were reviewed in. */
internal val desktopControls get() = !app.lockon.platform.isMobile && !previewPhoneControls

/** How far a control sinks when pressed on desktop. */
internal const val PressScale = 0.97f

/** Desktop's second control height, for chips and small icon buttons. */
val SmallControlSize = 32.dp
internal val SmallControlShape = RoundedCornerShape(10.dp)

/** The corners of a thumb or button inset 4 dp inside a [LockOnShapes.button], so the two curves stay parallel. */
internal val InsetControlShape = RoundedCornerShape(8.dp)

/**
 * Desktop's one neutral look, for anything that isn't teal: a flat wash of ink, one step deeper on hover
 * and another when pressed, with no rim. See-through, so it can sit on another wash; on its own, use [neutralFill].
 * By day it is a little deeper, so a control still reads as one on a white panel.
 */
@Composable
fun neutralWash(hovered: Boolean = false, pressed: Boolean = false): Color {
    val dark = isTwilight()
    val alpha = when {
        pressed -> if (dark) 0.18f else 0.20f
        hovered -> if (dark) 0.14f else 0.16f
        else -> if (dark) 0.08f else 0.115f
    }
    return MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
}

/** [neutralWash] on the panel colour, so a control looks the same on a panel and stays solid directly on the sky. */
@Composable
fun neutralFill(hovered: Boolean = false, pressed: Boolean = false): Color = neutralWash(hovered, pressed).compositeOver(panelFill())

/**
 * Pill tabs on a glass track: the selected tab is a teal pill. They scroll when the track is
 * narrower than its tabs, or share the width equally with [fill].
 */
@Composable
fun PillTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, fill: Boolean = false, soft: Boolean = false, icons: List<ImageVector>? = null, flush: Boolean = false, itemHeight: Dp = ControlSize, bare: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    // Icons give way to the words when the row gets too narrow for both.
    val iconRoom = with(androidx.compose.ui.platform.LocalDensity.current) { 440.dp.toPx() }
    var showIcons by remember { mutableStateOf(true) }
    val accent = if (soft) softThumb() else Accent
    val onAccent = if (soft) softThumbInk() else OnAccent
    val thumbShape = if (desktopControls) InsetControlShape else LockOnShapes.button
    val thumbRadius = if (desktopControls) 8.dp else 10.dp
    val trackFill = if (desktopControls) neutralWash() else scheme.onSurface.copy(alpha = if (isTwilight()) 0.09f else 0.13f)
    val track = if (fill) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState())
    // Where each tab sits in the row, so one teal pill can slide between them (the tabs differ in width).
    // Only the draw reads them, so a resize moves the pill with its tab instead of recomposing the
    // tabs and springing after it.
    val spots = remember(labels.size) { Array(labels.size) { mutableStateOf<Pair<Float, Float>?>(null) } }
    // The pill glides along the tab indices; a screen opens with its tab already lit, since the slot
    // starts at the selection.
    val slot by animateFloatAsState(selected.toFloat(), glide(), label = "tab-slide")
    val placed by remember(spots, selected) { derivedStateOf { spots.getOrNull(selected)?.value != null } }
    Box(modifier.fillMaxWidth().then(if (icons != null && fill) Modifier.onSizeChanged { showIcons = it.width >= iconRoom } else Modifier).then(if ((flush && desktopControls) || bare) Modifier else Modifier.padding(horizontal = 8.dp, vertical = 8.dp))) {
        Row(
            track.clip(LockOnShapes.button).background(trackFill).padding(horizontal = 4.dp).drawBehind {
                if (spots.isEmpty()) return@drawBehind
                val s = slot.coerceIn(0f, spots.lastIndex.toFloat())
                val lo = floor(s).toInt()
                val a = spots[lo].value ?: return@drawBehind
                val b = spots.getOrNull(ceil(s).toInt())?.value ?: a
                val f = s - lo
                val px = a.first + (b.first - a.first) * f
                val pw = a.second + (b.second - a.second) * f
                if (pw > 0f) drawRoundRect(accent, Offset(px, 4.dp.toPx()), Size(pw, size.height - 8.dp.toPx()), CornerRadius(thumbRadius.toPx()))
            },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            labels.forEachIndexed { i, label ->
                val isSelected = i == selected
                val interaction = remember { MutableInteractionSource() }
                val hovered by interaction.collectIsHoveredAsState()
                val bg by animateColorAsState(
                    when {
                        // Until the sliding pill knows where the tabs are, the chosen tab lights itself.
                        isSelected && !placed -> accent
                        hovered && !isSelected -> scheme.onSurface.copy(alpha = 0.07f)
                        else -> Color.Transparent
                    },
                    motion(Motion.SHORT), label = "tab",
                )
                val text by animateColorAsState(if (isSelected) onAccent else scheme.onSurfaceVariant, motion(Motion.MEDIUM), label = "tab-text")
                Box(
                    // The whole height of the track takes the tap; the thumb inside it is 8 dp shorter.
                    (if (fill) Modifier.weight(1f) else Modifier).height(itemHeight)
                        .onPlaced { spots.getOrNull(i)?.value = it.positionInParent().x to it.size.width.toFloat() }
                        .hoverable(interaction)
                        .selectable(isSelected, interaction, indication = null, role = Role.Tab) { onSelect(i) }
                        .padding(vertical = 4.dp).clip(thumbShape).background(bg)
                        .padding(horizontal = if (icons != null && fill) 4.dp else 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val glyph = icons?.getOrNull(i)
                        if (glyph != null && showIcons) Icon(glyph, contentDescription = null, Modifier.size(16.dp), tint = text)
                        Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, color = text)
                    }
                }
            }
        }
    }

}

/**
 * A deck gauge (UX rule I1): label, count over limit, and a rounded bar. Teal while filling, with
 * its leading edge strongest, gold when exactly full, red when over. The colour and the number say
 * it; nothing is drawn on the bar.
 */
@Composable
fun ProgressGauge(label: String, count: Int, limit: Int, modifier: Modifier = Modifier, compact: Boolean = false, hold: Boolean = false, inline: Boolean = false, numberLast: Boolean = false, numberSlot: Dp? = null) {
    val scheme = MaterialTheme.colorScheme
    val fraction by animateFloatAsState((count.toFloat() / limit.coerceAtLeast(1)).coerceIn(0f, 1f), motion(Motion.LONG), label = "gauge")
    // One value for the gauge's state, 0 filling, 1 exactly full, 2 over, so the teal warms to gold
    // (and gold to red) instead of switching, with a single animation per gauge.
    val tone by animateFloatAsState(
        when { count > limit -> 2f; count == limit && !hold -> 1f; else -> 0f }, motion(Motion.MEDIUM), label = "gauge-tone",
    )
    val accent = Accent
    val gold = if (isTwilight()) Gold else scheme.tertiary
    val numberColor = if (tone <= 1f) androidx.compose.ui.graphics.lerp(scheme.onSurface, gold, tone)
        else androidx.compose.ui.graphics.lerp(gold, scheme.error, tone - 1f)
    val slate = if (isTwilight()) ChartSlateTwilight else ChartSlate
    val fillingBrush = SolidColor(if (hold) slate else accent)
    val fullBrush = SolidColor(Gold)
    val error = scheme.error
    // By day a slightly deeper track, so a full gold bar still reads as a shape on white (UX rule V3).
    val track = LocalTones.current.track
    // Inline gauges carry no label row, so the number names what it counts: "Main 42/50" (UX rule I1).
    val short = if (label.startsWith("Main")) "Main" else label
    @Composable
    fun Number() {
        if (inline) Text(short, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1,
            modifier = Modifier.padding(end = 4.dp, bottom = 3.dp))
        RollingNumber(count, (if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge).merge(TabularNumbers),
            numberColor, Modifier.bumpOnIncrease(count))
        Text("/$limit", style = MaterialTheme.typography.labelMedium.merge(TabularNumbers), color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 3.dp))
    }
    @Composable
    fun Bar(barModifier: Modifier) {
        Canvas(barModifier.height(if (compact && !inline) 6.dp else 8.dp)) {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            if (fraction > 0f) {
                val bar = Size(size.width * fraction, size.height)
                // While filling, the fill is a directional gradient, solid at its leading edge and softer
                // behind it, so it reads as heading for the limit (UX rule V5, working light).
                val fillingBrush = if (hold) fillingBrush else cometBrush(accent, 0f, bar.width, tail = 0.55f)
                // The next state's fill is laid over the last one as the tone moves between them.
                when {
                    tone <= 0f -> drawRoundRect(fillingBrush, size = bar, cornerRadius = r)
                    tone < 1f -> {
                        drawRoundRect(fillingBrush, size = bar, cornerRadius = r)
                        drawRoundRect(fullBrush, size = bar, cornerRadius = r, alpha = tone)
                    }
                    tone == 1f -> drawRoundRect(fullBrush, size = bar, cornerRadius = r)
                    else -> {
                        drawRoundRect(fullBrush, size = bar, cornerRadius = r)
                        drawRoundRect(error, size = bar, cornerRadius = r, alpha = (tone - 1f).coerceAtMost(1f))
                    }
                }
            }
        }
    }
    if (inline) Row(
        modifier.widthIn(min = 112.dp).semantics(mergeDescendants = true) { contentDescription = "$label: $count of $limit" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!numberLast) { Row(verticalAlignment = Alignment.Bottom) { Number() }; Spacer(Modifier.width(8.dp)) }
        Bar(Modifier.weight(1f))
        // A fixed slot, when given, keeps every row's gauge ending at the same x whatever its count.
        if (numberLast) { Spacer(Modifier.width(8.dp)); Box(if (numberSlot != null) Modifier.width(numberSlot) else Modifier, contentAlignment = Alignment.CenterEnd) { Row(verticalAlignment = Alignment.Bottom) { Number() } } }
    } else Column(modifier.widthIn(min = 112.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(bottom = 2.dp))
            Number()
        }
        Bar(Modifier.fillMaxWidth())
    }
}

/** A round cost mark, flat in the card's colour like [ColorDot]; [outlined] keeps a white card's mark visible on a light row. */
@Composable
fun CostOrb(value: Int?, color: Color, onColor: Color, modifier: Modifier = Modifier, size: Dp = 32.dp, outlined: Boolean = false, text: String? = null) {
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    Box(modifier.size(size).clip(CircleShape).background(color).then(if (outlined) Modifier.border(1.dp, line, CircleShape) else Modifier)) {
        CenteredGlyph(text ?: value?.toString() ?: "–", onColor, (size.value * 0.46f).sp)
    }
}

/**
 * Fades the last [width] of a sideways-scrolling row to nothing, so a row cut off at the edge
 * shows there is more instead of slicing a chip in half (UX rule N4). Put it before the scroll.
 */
fun Modifier.fadeEnd(width: Dp = 40.dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black), startX = size.width - width.toPx(), endX = size.width),
                blendMode = BlendMode.DstOut)
        }

/** [fadeEnd] at the other end, for a row scrolled along from its start. */
fun Modifier.fadeStart(width: Dp = 40.dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), startX = 0f, endX = width.toPx()), blendMode = BlendMode.DstOut)
        }

/** Whether the pointer is over an element marked with [Modifier.hoverState]. */
@Stable
class HoverState {
    var hovered by mutableStateOf(false)
        internal set
}

/**
 * Tracks the pointer over this element in [state]. Unlike `collectIsHoveredAsState`, it starts no
 * coroutine until a pointer first arrives, so tiles scrolling through a grid cost nothing extra.
 */
fun Modifier.hoverState(state: HoverState): Modifier = pointerInput(state) {
    awaitPointerEventScope {
        while (true) {
            when (awaitPointerEvent().type) {
                PointerEventType.Enter -> state.hovered = true
                PointerEventType.Exit -> state.hovered = false
            }
        }
    }
}

/**
 * Hover lift for cards and tiles on desktop: rises a little and wears the selection outline, with no
 * shadow and no change of size. Press sinks it a hair. Phones never hover, so they only get the press. A modifier node
 * rather than `composed`, so a grid of cards scrolling into view builds no extra state per card.
 */
fun Modifier.hoverLift(
    interaction: MutableInteractionSource,
    shape: Shape,
    edge: Color,
    lift: Dp = 3.dp,
): Modifier = hoverable(interaction) then HoverLiftElement(interaction, shape, edge, lift)

private data class HoverLiftElement(
    val interaction: MutableInteractionSource,
    val shape: Shape,
    val edge: Color,
    val lift: Dp,
) : ModifierNodeElement<HoverLiftNode>() {
    override fun create() = HoverLiftNode(interaction, shape, edge, lift)
    override fun update(node: HoverLiftNode) = node.update(interaction, shape, edge, lift)
}

internal class HoverLiftNode(
    private var interaction: MutableInteractionSource,
    private var shape: Shape,
    private var edge: Color,
    private var lift: Dp,
) : Modifier.Node(), LayoutModifierNode, PointerInputModifierNode, CompositionLocalConsumerModifierNode, DrawModifierNode {
    private val hover = Animatable(0f)
    private val press = Animatable(1f)
    private var hovered = false
    private var watching: Job? = null

    // Nothing starts until a pointer arrives. On desktop every coroutine a tile starts is posted to
    // the window's event queue, so a grid scrolling in rows of tiles that only watch would drop frames.
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Main) return
        if (watching == null) watch()
        when (pointerEvent.type) {
            PointerEventType.Enter -> setHovered(true)
            PointerEventType.Exit -> setHovered(false)
        }
    }

    override fun onCancelPointerInput() = setHovered(false)

    override fun onDetach() { watching = null; hovered = false }

    // A lazy grid reuses this node for another card, which starts at rest.
    override fun onReset() {
        hovered = false
        // Most reused tiles are already at rest, and starting a coroutine for each costs frames.
        if (isAttached && (hover.value != 0f || press.value != 1f)) coroutineScope.launch { hover.snapTo(0f); press.snapTo(1f) }
    }

    fun update(interaction: MutableInteractionSource, shape: Shape, edge: Color, lift: Dp) {
        if (interaction != this.interaction) { watching?.cancel(); watching = null }
        this.interaction = interaction; this.shape = shape; this.edge = edge; this.lift = lift
        invalidatePlacement()
        invalidateDraw()
    }

    private fun setHovered(on: Boolean) {
        if (on == hovered || !isAttached) return
        hovered = on
        val reduce = currentValueOf(LocalReduceMotion)
        coroutineScope.launch { hover.settle(if (on) 1f else 0f, Motion.MEDIUM, reduce) }
    }

    // Presses come from the interaction source, so a long touch counts too. Until a pointer has
    // reached the tile a keyboard press doesn't sink it; the press wash still shows it.
    private fun watch() {
        watching = launchInPlace {
            var presses = 0
            interaction.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses = (presses - 1).coerceAtLeast(0)
                    else -> return@collect
                }
                launch { press.settle(if (presses > 0) 0.985f else 1f, Motion.SHORT, currentValueOf(LocalReduceMotion)) }
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                // Read here, in the layer, so hovering redraws the card without recomposing or relaying it out.
                val t = hover.value
                val s = press.value
                scaleX = s; scaleY = s
                translationY = -lift.toPx() * t
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val t = hover.value
        if (t <= 0f) return
        drawSelectionEdge(shape, edge, t)
    }
}

/** How thick a selected or hovered thing's outline is on desktop. */
val SelectionEdgeWidth = 2.dp

/**
 * The selection outline: one solid line on the inside of [shape]'s own edge, with no gap, so it follows
 * the corners exactly and never needs room around the tile.
 */
fun DrawScope.drawSelectionEdge(shape: Shape, color: Color, alpha: Float = 1f) {
    val width = SelectionEdgeWidth.toPx()
    val outline = shape.createOutline(size, layoutDirection, this)
    if (outline !is Outline.Rounded) {
        drawOutline(outline, color, alpha, Stroke(width))
        return
    }
    val outer = outline.roundRect
    fun CornerRadius.inner() = CornerRadius((x - width).coerceAtLeast(0f), (y - width).coerceAtLeast(0f))
    val inner = RoundRect(
        outer.left + width, outer.top + width, outer.right - width, outer.bottom - width,
        outer.topLeftCornerRadius.inner(), outer.topRightCornerRadius.inner(), outer.bottomRightCornerRadius.inner(), outer.bottomLeftCornerRadius.inner(),
    )
    drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRoundRect(outer); addRoundRect(inner) }, color, alpha)
}

/** The selection outline on a tile that is selected, not just hovered. It fades as it comes and goes, the same line throughout. */
fun Modifier.selectionEdge(shape: Shape, color: Color, on: Boolean = true): Modifier = drawSettled(if (on) 1f else 0f) { strength ->
    drawContent()
    if (strength > 0f) drawSelectionEdge(shape, color, strength)
}

/** Animates to [target] the way [motion] would: an emphasized tween, or at once when motion is reduced. */
private suspend fun Animatable<Float, *>.settle(target: Float, durationMillis: Int, reduce: Boolean) {
    if (reduce) snapTo(target) else animateTo(target, tween(durationMillis, easing = Motion.emphasized))
}

/**
 * A small nudge when [value] grows, so an added copy registers (UX rule V5: what changed). A modifier
 * node, like [flashOnChange]: every tile, strip and gauge carries one, and the old composed version
 * started a coroutine for each just to find its value hadn't grown.
 */
fun Modifier.bumpOnIncrease(value: Int): Modifier = this then BumpElement(value)

private data class BumpElement(val value: Int) : ModifierNodeElement<BumpNode>() {
    override fun create() = BumpNode(value)
    override fun update(node: BumpNode) = node.update(value)
}

private class BumpNode(private var value: Int) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private val scale = Animatable(1f)
    private var reused = false

    // A lazy grid reuses this node for another card: its count is new, not a change.
    override fun onReset() {
        reused = true
        if (isAttached && scale.value != 1f) coroutineScope.launch { scale.snapTo(1f) }
    }

    fun update(value: Int) {
        if (isAttached && !reused && value > this.value && !currentValueOf(LocalReduceMotion)) {
            coroutineScope.launch {
                scale.snapTo(1.08f)
                scale.animateTo(1f, tween(Motion.MEDIUM, easing = Motion.emphasizedDecelerate))
            }
        }
        reused = false
        this.value = value
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            // Read in the layer, so a bump redraws without recomposing or relaying out.
            placeable.placeWithLayer(0, 0) { scaleX = scale.value; scaleY = scale.value }
        }
    }
}

/**
 * A brief solid outline on a card when a copy is added (or a red one when removed), the same line as
 * selection, gone in about a third of a second. It names which card changed without washing over its
 * art, and never moves anything. A modifier node, like [hoverLift].
 */
fun Modifier.flashOnChange(value: Int, add: Color, remove: Color, shape: Shape): Modifier =
    this then FlashElement(value, add, remove, shape)

private data class FlashElement(val value: Int, val add: Color, val remove: Color, val shape: Shape) : ModifierNodeElement<FlashNode>() {
    override fun create() = FlashNode(value, add, remove, shape)
    override fun update(node: FlashNode) = node.update(value, add, remove, shape)
}

private class FlashNode(
    private var value: Int,
    private var add: Color,
    private var remove: Color,
    private var shape: Shape,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val flash = Animatable(0f)
    private var tint = add
    private var reused = false

    // A lazy grid reuses this node for another card: its count is new, not a change.
    override fun onReset() {
        reused = true
        if (isAttached && flash.value != 0f) coroutineScope.launch { flash.snapTo(0f) }
    }

    fun update(value: Int, add: Color, remove: Color, shape: Shape) {
        if (isAttached && !reused && value != this.value && !currentValueOf(LocalReduceMotion)) {
            tint = if (value > this.value) add else remove
            coroutineScope.launch {
                flash.snapTo(1f)
                delay(120)
                flash.animateTo(0f, tween(Motion.MEDIUM, easing = Motion.emphasized))
            }
        }
        reused = false
        this.value = value; this.add = add; this.remove = remove; this.shape = shape
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val a = flash.value
        if (a > 0f) {
            drawSelectionEdge(shape, tint, a)
        }
    }
}

/**
 * An icon with no plate: Material's icon button, but pressing it answers like everything else, with the
 * flat wash and a small sink rather than a ripple. [ink] is for one sitting on something other than a panel.
 */
@Composable
fun PlainIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val tint = LocalContentColor.current
    Box(
        modifier.size(if (app.lockon.platform.isMobile) 48.dp else 40.dp).pressScale(interaction).clip(CircleShape)
            .clickable(interaction, indication = pressWash(CircleShape, ink = ink), enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { CompositionLocalProvider(LocalContentColor provides if (enabled) tint else tint.copy(alpha = 0.38f), content = content) }
}

/** Provides [color] as the content colour, for icons inside custom plates. */
@Composable
fun WithContentColor(color: Color, content: @Composable () -> Unit) = CompositionLocalProvider(LocalContentColor provides color, content = content)

fun lighten(color: Color, amount: Float) = Color(
    red = color.red + (1f - color.red) * amount,
    green = color.green + (1f - color.green) * amount,
    blue = color.blue + (1f - color.blue) * amount,
    alpha = color.alpha,
)

fun darken(color: Color, amount: Float) = Color(
    red = color.red * (1f - amount), green = color.green * (1f - amount), blue = color.blue * (1f - amount), alpha = color.alpha,
)

/** A smaller glass card for grouped content such as a device or the update status. */
@Composable
fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().glass(LockOnShapes.tile), content = content)
}

/**
 * The band at the top of wide windows that the floating navigation shares with each screen's own
 * header (UX rule N5). [start] and [end] are taken by the player card and the icon tray; a screen
 * lays its header out between them, so no row is spent on navigation alone. Phones get an empty band.
 */
data class TopBand(
    val height: Dp = 0.dp, val start: Dp = 0.dp, val end: Dp = 0.dp,
    /** Desktop's tabs have a row of their own above the screens, so a header has its row to itself (UX rule N6). */
    val ownRow: Boolean = false,
)

val LocalTopBand = compositionLocalOf { TopBand() }

/** Pads a header row into the space the floating navigation leaves free. */
@Composable
fun Modifier.clearOfNav(): Modifier {
    val band = LocalTopBand.current
    return padding(start = band.start, end = band.end).heightIn(min = band.height)
}

/**
 * A screen's title row: a big friendly heading and actions at the right. On wide windows it sits in
 * the band between the player card and the icon tray. There is no subtitle: what a screen holds is
 * said by the screen itself (UX rule K5).
 */
@Composable
fun ScreenHeader(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val wide = LocalTopBand.current.height > 0.dp
    // Under the tabs a header with nothing in it would only be an empty row.
    if (LocalTopBand.current.ownRow) return
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clearOfNav()
            .padding(start = 16.dp, end = if (wide) 8.dp else 12.dp, top = if (wide) 0.dp else 10.dp, bottom = if (wide) 0.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // In the wide top band the lit nav item already names the screen, so the title steps aside.
        if (wide) Spacer(Modifier.weight(1f))
        else Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = scheme.onBackground, modifier = Modifier.weight(1f))
        actions()
    }
}

/** A compact search field on a glass pill: 44 dp tall, with a search icon, placeholder and clear button. */
@Composable
fun PillSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onClear: (() -> Unit)? = null,
    shortcut: String? = null,
) = PillField(value, onValueChange, placeholder, modifier, LineIcons.Search, onClear, shortcut)

/**
 * A text field on the same glass pill as [PillSearchField], without the search icon, for short
 * entries on a page (a dialog keeps Material's field). Its placeholder says what goes in it.
 */
@Composable
fun PillTextField(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) =
    PillField(value, onValueChange, placeholder, modifier, icon = null, onClear = null)

private enum class FieldTrailing { None, Clear, Shortcut }

@Composable
private fun PillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier,
    icon: ImageVector?,
    onClear: (() -> Unit)?,
    shortcut: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val g = glassColors()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // Focus draws the rim and icon in teal over a moment, so the field visibly wakes up.
    val rimColor by animateColorAsState(if (focused) scheme.primary else if (desktopControls) Color.Transparent else g.line, motion(Motion.SHORT), label = "field-rim")
    val rimWidth by animateFloatAsState(if (!focused) 1f else if (app.lockon.platform.isMobile) 1.6f else SelectionEdgeWidth.value, motion(Motion.SHORT), label = "field-rim-width")
    val iconTint by animateColorAsState(if (focused) scheme.primary else scheme.onSurfaceVariant, motion(Motion.SHORT), label = "field-icon")
    val shape = LockOnShapes.button
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        interactionSource = interaction,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
        cursorBrush = SolidColor(scheme.primary),
        modifier = modifier.height(ControlSize),
        decorationBox = { field ->
            Row(
                Modifier.fillMaxSize().clip(shape).background(if (desktopControls) neutralFill() else g.strong)
                    .border(BorderStroke(rimWidth.dp, rimColor), shape)
                    .padding(start = if (icon != null) 12.dp else 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1)
                    field()
                }
                // Clear or the shortcut hint, whichever applies, fading across as you type or focus.
                val hint = shortcut != null && !app.lockon.platform.isMobile && !focused && LocalTopBand.current.height > 0.dp
                val trailing = if (onClear != null) FieldTrailing.Clear else if (hint) FieldTrailing.Shortcut else FieldTrailing.None
                FadeSwap(trailing, contentAlignment = Alignment.CenterEnd) { kind ->
                    when (kind) {
                        FieldTrailing.Clear -> PlainIconButton(onClick = { onClear?.invoke() }, modifier = Modifier.size(40.dp)) {
                            Icon(LineIcons.X, contentDescription = "Clear search and filters", tint = scheme.onSurfaceVariant)
                        }
                        FieldTrailing.Shortcut -> Text(
                            shortcut.orEmpty(), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1,
                            modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, scheme.outlineVariant, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                        FieldTrailing.None -> Unit
                    }
                }
            }
        },
    )
}

/**
 * A colour filter as a flat [ColorDot] with the colour's initial (UX rule I4), matching the deck
 * export: bright with a teal ring when on, softened when off. Five of these take the room of two
 * text chips.
 */
@Composable
fun ColorOrbToggle(label: String, color: Color, onColor: Color, selected: Boolean, target: Dp = 38.dp, outlined: Boolean = false, dimmed: Boolean = true, onToggle: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val ring = Accent
    // The dot brightens and the ring draws in from a little wider, so turning a colour on reads as a
    // choice being made, not a swap.
    val lit by animateFloatAsState(if (selected || hovered || !dimmed) 1f else 0.5f, motion(Motion.SHORT), label = "orb-lit")
    val on by animateFloatAsState(if (selected) 1f else 0f, motion(Motion.MEDIUM), label = "orb-ring")
    Box(
        Modifier.size(target).hoverable(interaction)
            .toggleable(selected, interaction, indication = null, role = Role.Checkbox) { onToggle() }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.graphicsLayer { alpha = lit }) {
            // 24 dp on desktop and 28 on phones, fixed so a narrow toolbar wraps the row rather than shrinking them.
            ColorDot(color, onColor, label.take(1), size = if (desktopControls) 24.dp else 28.dp, outlined = outlined)
        }
        if (on > 0f) {
            Canvas(Modifier.fillMaxSize()) {
                // On desktop the ring sits right on the dot's edge; phones keep it a little clear.
                val mobile = app.lockon.platform.isMobile
                val stroke = if (mobile) 2.5.dp.toPx() else SelectionEdgeWidth.toPx()
                val rest = if (mobile) 18.dp.toPx() else 12.dp.toPx() + stroke / 2
                drawCircle(ring.copy(alpha = ring.alpha * on), radius = rest + 4.dp.toPx() * (1f - on), style = Stroke(stroke))
            }
        }
    }
}

/**
 * A dialog on a rounded card: Material's dialog behaviour with the panel's hairline, a friendly title
 * and [GameButton] actions.
 */
@Composable
fun GameDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: String? = null,
    text: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    // The card fades in and grows from just under its size, so a dialog arrives rather than appears.
    val shown = remember { MutableTransitionState(false) }.apply { targetState = true }
    val appear = rememberTransition(shown, label = "dialog").animateFloat(
        { if (LocalReduceMotion.current) snap() else spring(Springs.DAMPING, Springs.SLOW) }, label = "dialog-in",
    ) { if (it) 1f else 0f }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = {
            app.lockon.platform.DialogFitsAboveKeyboard()
            confirmButton()
        },
        dismissButton = dismissButton,
        properties = app.lockon.platform.plainDialogProperties(),
        modifier = modifier
            // Grows out of the button that opened it, when a press did.
            .arrive(appear)
            .onDialogStage()
            .glassFrame(MaterialTheme.shapes.extraLarge),
        containerColor = scheme.surfaceContainerHigh,
        title = title?.let {
            {
                Text(it, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        text = text,
    )
}

/**
 * A drop-down menu on a solid card: Material's placement and open animation, with a tile's
 * corners, the panel's hairline and a soft shadow. Its rows sit 4 dp in, so their corners run parallel to it. Fill it with [GameMenuItem]s.
 */
@Composable
fun GameMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 6.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val g = glassColors()
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.widthIn(min = 180.dp).padding(horizontal = 4.dp),
        offset = offset,
        shape = LockOnShapes.tile,
        // Opaque, or the shadow beneath shows through the glass as a grey box.
        containerColor = g.strong.compositeOver(MaterialTheme.colorScheme.background),
        tonalElevation = 0.dp,
        shadowElevation = 10.dp,
        border = BorderStroke(HairlineWidth, g.line),
        content = content,
    )
}

/**
 * One row of a [GameMenu]: a pill that lights teal on hover. [selected] marks the current choice
 * with a check; [danger] paints a destructive action in the error colour. [leading] stands in for
 * [icon] when the row needs more than a glyph, such as a colour dot.
 */
@Composable
fun GameMenuItem(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    selected: Boolean = false,
    danger: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val tone = when {
        danger -> scheme.error
        selected -> Accent
        else -> scheme.onSurface
    }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedHeld()
    val wash = when {
        pressed -> 0.20f
        hovered -> 0.12f
        selected -> 0.10f
        else -> 0f
    }
    val fill by animateColorAsState(tone.copy(alpha = wash), motion(Motion.SHORT), label = "menu-item")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(PillShape)
            .background(fill)
            .hoverable(interaction)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (leading != null) leading()
        else if (icon != null) Icon(icon, contentDescription = null, tint = tone, modifier = Modifier.size(18.dp))
        Text(
            text, color = tone, style = MaterialTheme.typography.labelLarge, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (selected) Icon(LineIcons.Check, contentDescription = "Selected", tint = Accent, modifier = Modifier.size(18.dp))
    }
}

/** A hairline between groups of [GameMenuItem]s, such as before a destructive action. */
@Composable
fun GameMenuDivider() {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).height(1.dp)
            .background(glassColors().line),
    )
}

/**
 * Where [GameToast]s show: Material's queue and timing, drawn as the app's own cards instead of
 * Material's dark bars.
 */
@Composable
fun GameToastHost(state: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(state, modifier) { GameToast(it) }
}

/**
 * A short notice on a solid rounded card: the message, and the action as a ghost
 * button. It wraps its text, so a short notice makes a short card.
 */
@Composable
fun GameToast(data: SnackbarData) {
    val scheme = MaterialTheme.colorScheme
    val g = glassColors()
    // A tile's corners. The action sits 4 dp inside, so its 12 dp corners run parallel to them.
    val shape = LockOnShapes.tile
    val action = data.visuals.actionLabel
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .widthIn(max = 560.dp)
            .heightIn(min = 48.dp)
            .graphicsLayer {
                this.shape = shape
                shadowElevation = 10.dp.toPx()
                ambientShadowColor = g.shade; spotShadowColor = g.shade
            }
            .clip(shape)
            // Opaque, so the screen under it doesn't muddy the text.
            .background(g.strong.compositeOver(scheme.background))
            .border(BorderStroke(HairlineWidth, g.line), shape)
            .padding(start = 20.dp, end = if (action != null) 4.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            data.visuals.message, color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium,
            maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).padding(vertical = 12.dp),
        )
        if (action != null) GameButton(action, onClick = { data.performAction() }, style = GameButtonStyle.GHOST, compact = true)
    }
}

/**
 * An on/off switch as a pill track with a round knob: teal when on. A 48 dp target.
 *
 * @param interactionSource when a whole row toggles the switch ([onCheckedChange] null), the row's
 * interactions, so the track lights while the pointer or keyboard focus is anywhere on the row.
 */
@Composable
fun PillSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    interactionSource: MutableInteractionSource? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = Accent
    // The knob glides across and stops there: no overshoot, like everything else (UX rule V5).
    val position by animateFloatAsState(if (checked) 1f else 0f, glide(), label = "switch")
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val responds = enabled && (onCheckedChange != null || interactionSource != null)
    // The track itself answers the pointer; a ripple over the whole 48 dp target or row reads as a stray square.
    val lit by animateFloatAsState(if ((hovered || focused) && responds) 1f else 0f, motion(Motion.SHORT), label = "switch-hover")
    Box(
        modifier.size(width = 44.dp, height = 48.dp)
            .then(
                if (onCheckedChange != null) {
                    Modifier.hoverable(interaction, enabled)
                        .toggleable(checked, interaction, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(width = 44.dp, height = 26.dp).clip(LockOnShapes.pill)
                .background(SolidColor(scheme.onSurface.copy(alpha = 0.12f + 0.08f * lit)))
                // The teal fills in as the knob travels, so the track and knob change together.
                .drawBehind {
                    val on = position.coerceIn(0f, 1f)
                    if (on > 0f) drawRect(lighten(accent, 0.12f * lit), alpha = on)
                },
        ) {
            Box(
                Modifier.padding(3.dp).size(20.dp)
                    .graphicsLayer { translationX = position * 18.dp.toPx(); shape = CircleShape; shadowElevation = 1.dp.toPx() }
                    .clip(CircleShape)
                    .background(if (enabled) Color.White else scheme.outline),
            )
        }
    }
}

/** The thumb of a single-choice control: white by day and a raised indigo at twilight, so solid teal is left for navigation and main actions. */
@Composable
@ReadOnlyComposable
fun softThumb(): Color = LocalTones.current.softThumb

/** The chosen option's text on a [softThumb]. */
@Composable
@ReadOnlyComposable
fun softThumbInk(): Color = LocalTones.current.softThumbInk ?: MaterialTheme.colorScheme.primary

/** One choice among a few on a soft track; the chosen one is a white thumb with teal text. */
@Composable
fun PillSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, icons: List<ImageVector>? = null) {
    val scheme = MaterialTheme.colorScheme
    val accent = softThumb()
    val onAccent = softThumbInk()
    // One teal pill slides to the chosen option, so the eye follows the change instead of seeing one
    // pill vanish and another appear.
    val slot by animateFloatAsState(selected.toFloat(), glide(), label = "segment-slide")
    Box(modifier.height(44.dp).clip(LockOnShapes.button).background(scheme.onSurface.copy(alpha = 0.09f)).padding(4.dp)) {
        if (selected in options.indices) {
            Canvas(Modifier.matchParentSize()) {
                val gap = 4.dp.toPx()
                val w = (size.width - gap * (options.size - 1)) / options.size
                drawRoundRect(accent, Offset(slot * (w + gap), 0f), Size(w, size.height), CornerRadius(LockOnShapes.insetRadius.toPx()))
            }
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEachIndexed { i, label ->
                val isSelected = i == selected
                val text by animateColorAsState(if (isSelected) onAccent else scheme.onSurfaceVariant, motion(Motion.MEDIUM), label = "segment-text")
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(LockOnShapes.button)
                        .selectable(isSelected, interactionSource = null, indication = null, role = Role.RadioButton) { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        icons?.getOrNull(i)?.let { Icon(it, contentDescription = null, Modifier.size(16.dp), tint = text) }
                        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, color = text)
                    }
                }
            }
        }
    }
}

/**
 * A filter or choice chip as a pill: white glass, teal when selected, like every other selected pill (UX rule V3).
 *
 * @param onLongClick runs when the chip is held, in place of [onClick]; [onLongClickLabel] names it for screen readers.
 */
@Composable
fun PillChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    tall: Boolean = false,
) {
    // FilterChip takes no long click, so a press held past the timeout runs it and swallows the click on release.
    val interactions = remember { MutableInteractionSource() }
    val held = remember { booleanArrayOf(false) }
    if (onLongClick != null) {
        val timeout = LocalViewConfiguration.current.longPressTimeoutMillis
        val haptics = LocalHapticFeedback.current
        val longClick by rememberUpdatedState(onLongClick)
        LaunchedEffect(interactions, timeout) {
            interactions.interactions.collectLatest { interaction ->
                if (interaction is PressInteraction.Press) {
                    held[0] = false
                    delay(timeout)
                    held[0] = true
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    longClick()
                }
            }
        }
    }
    val longClickSemantics = if (onLongClick == null) Modifier
    else Modifier.semantics { onLongClick(onLongClickLabel) { onLongClick(); true } }
    val scheme = MaterialTheme.colorScheme
    val g = glassColors()
    val hovered by interactions.collectIsHoveredAsState()
    val pressed by interactions.collectIsPressedHeld()
    // Material's chip switches colour at once; these fade, and stand in for both its states. Hover and
    // press tint the chip itself: Material's grey state layer and ripple turn the teal muddy as it fades in.
    val base = if (desktopControls) panelFill() else g.strong
    val fill by animateColorAsState(
        when {
            selected -> Accent.copy(alpha = if (pressed) 0.24f else if (hovered) 0.18f else 0.13f).compositeOver(base)
            desktopControls -> neutralFill(hovered, pressed)
            else -> scheme.onSurface.copy(alpha = if (pressed) 0.14f else if (hovered) 0.11f else if (isTwilight()) 0.07f else 0.11f).compositeOver(base)
        },
        motion(Motion.SHORT), label = "chip-fill",
    )
    val text by animateColorAsState(if (selected) Accent else scheme.onSurface, motion(Motion.SHORT), label = "chip-text")
    val rim by animateColorAsState(
        if (selected) Accent else if (desktopControls) Color.Transparent else if (hovered) Accent.copy(alpha = 0.5f) else g.line,
        motion(Motion.SHORT), label = "chip-rim",
    )
    CompositionLocalProvider(
        LocalRippleConfiguration provides null,
        // A pointer needs no 48 dp target, so rows of chips sit close and line up with buttons beside them.
        androidx.compose.material3.LocalMinimumInteractiveComponentSize provides if (app.lockon.platform.isMobile) 48.dp else 0.dp,
    ) { FilterChip(
        selected = selected, onClick = { if (held[0]) held[0] = false else onClick() }, label = label,
        modifier = modifier.then(if (tall && desktopControls) Modifier.height(ControlSize) else Modifier).then(longClickSemantics).pressScale(interactions), leadingIcon = leadingIcon,
        shape = if (desktopControls && !tall) SmallControlShape else LockOnShapes.button, interactionSource = interactions,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = fill,
            labelColor = text,
            iconColor = text,
            selectedContainerColor = fill,
            selectedLabelColor = text,
            selectedLeadingIconColor = text,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true, selected = selected,
            borderColor = rim, selectedBorderColor = rim,
            selectedBorderWidth = if (app.lockon.platform.isMobile) 1.dp else SelectionEdgeWidth,
        ),
    ) }
}

/** A [PillChip] that opens a menu under it. Toggles leave it open so several can be picked; a single choice calls close. */
@Composable
fun MenuChip(
    selected: Boolean,
    label: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
    chipModifier: Modifier = Modifier,
    tall: Boolean = false,
    items: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        PillChip(
            selected = selected, onClick = { open = true }, modifier = chipModifier, tall = tall,
            label = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    label()
                    Icon(LineIcons.Chevd, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            },
        )
        GameMenu(expanded = open, onDismissRequest = { open = false }) { items { open = false } }
    }
}

/**
 * One destination in a [PillNavBar]: its label and icon. [onLongClick] runs when it is held, and
 * [onLongClickLabel] names that for screen readers.
 */
class BottomItem(
    val label: String,
    val onLongClick: (() -> Unit)? = null,
    val onLongClickLabel: String? = null,
    val icon: @Composable () -> Unit,
)

/**
 * How far content must keep clear of the bottom on phones, because the nav bar sits over it there.
 * Scrolling lists add it to their bottom padding so their last item can scroll above the bar.
 */
val LocalNavClearance = compositionLocalOf { 0.dp }

/** Whether a toast is showing, so a floating button near the bottom can rise above it instead of under it. */
val LocalToastShowing = compositionLocalOf { false }

/** The nav bar's height, without its margin and the system's gesture area. */
val PillNavHeight = 60.dp

/**
 * How tall the window controls' capsule is: the nav pill's height beside the pill, and
 * [ControlSize] when it shares a screen header's row instead (UX rule K1).
 */
val LocalChromeHeight = compositionLocalOf { PillNavHeight }

/** The docked phone bar's height, above the system's gesture area: room for the plate and a label under it. */
val DockedNavHeight = 64.dp

/** The docked phone bar's height with its labels turned off: the plate alone, as Metrolist's slim bar. */
val SlimDockedNavHeight = 56.dp

/** Whether the docked phone bar shows labels under its icons (Settings > Navigation bar). Off makes it [SlimDockedNavHeight] tall. */
val LocalNavLabels = compositionLocalOf { true }

/** The docked phone bar's height for the current label setting. */
@Composable
fun dockedNavHeight(): Dp = if (LocalNavLabels.current) DockedNavHeight else SlimDockedNavHeight

/**
 * The room to leave under content for the nav bar: on phones the docked bar and the gesture area under
 * it; in narrow desktop windows the floating pill, its margin and a little air.
 */
@Composable
fun navClearance(docked: Boolean = app.lockon.platform.isMobile): Dp {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val gesture = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    return if (docked) dockedNavHeight() + gesture else PillNavHeight + 12.dp + gesture + 12.dp
}

/** The pill's settle: a fluid spring ([Springs]). */
private val PillSpring = spring<Float>(Springs.DAMPING, Springs.DEFAULT)

/**
 * Navigation as a floating pill (UX rules N5, V9), after AnymeX's "Dynamic Pill" bar: a
 * translucent capsule with a soft shadow, floating above the bottom edge on phones. With [stacked]
 * (phones) every item shows its label under its icon and the chosen one's icon sits on a teal pill (I5).
 *
 * With [labels] every item shows its label beside its icon, for wide windows where there is room.
 */
@Composable
fun PillNavBar(
    items: List<BottomItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    labels: Boolean = false,
    spread: Boolean = false,
    /** The bar's height, its lit item's and its icons': smaller in the desktop header than on phones. */
    height: Dp = PillNavHeight,
    itemHeight: Dp = 42.dp,
    iconSize: Dp = 22.dp,
    /** Labels under icons, every item an equal share: the phone's floating bar. */
    stacked: Boolean = false,
    /**
     * Phones: a bar docked flush to the bottom edge, labels under the icons and the travelling plate, on a
     * solid surface with no shadow or rounding (after Metrolist's bar). Implies [stacked]'s layout and motion.
     */
    docked: Boolean = false,
    /** Docked only: false leaves the labels out, for the slim bar. Each item still names itself to screen readers. */
    dockedLabels: Boolean = true,
) {
    @Suppress("NAME_SHADOWING") val stacked = stacked || docked
    val scheme = MaterialTheme.colorScheme
    val accent = Accent
    val onAccent = OnAccent
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(36.dp)
    val reduce = LocalReduceMotion.current
    // With every label showing (wide windows), one teal pill slides between the destinations, as the
    // tabs do. On phones one teal plate travels between the icons instead, its leading edge first and
    // its tail catching up (UX rule V5: anticipation, then release), so it stretches toward the tab you
    // picked and gathers there.
    val spots = remember(items.size) { Array(items.size) { mutableStateOf<Pair<Float, Float>?>(null) } }
    // Nothing is lit while a screen with no item of its own shows (Sync, when its button is hidden).
    val lit = selected in items.indices
    val target = if (labels) spots.getOrNull(selected)?.value else null
    val x = remember { Animatable(0f) }
    val w = remember { Animatable(0f) }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        if (!placed || reduce) { x.snapTo(target.first); w.snapTo(target.second); placed = true; return@LaunchedEffect }
        launch { x.animateTo(target.first, glideSpec(false)) }
        w.animateTo(target.second, glideSpec(false))
    }
    val sliding = labels && placed && lit
    // The phone's travelling plate: where each item's plate sits, and its two edges as item positions.
    val plates = remember(items.size) { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(items.size) }
    val bar = remember { arrayOfNulls<androidx.compose.ui.layout.LayoutCoordinates>(1) }
    val lead = remember { Animatable(selected.toFloat()) }
    val trail = remember { Animatable(selected.toFloat()) }
    LaunchedEffect(selected, stacked) {
        if (!stacked || !lit) return@LaunchedEffect
        val to = selected.toFloat()
        if (reduce) { lead.snapTo(to); trail.snapTo(to); return@LaunchedEffect }
        launch { lead.animateTo(to, spring(Springs.DAMPING, Springs.FAST)) }
        trail.animateTo(to, spring(Springs.DAMPING, Springs.SLOW))
    }
    val travelling = stacked && !reduce
    // Floating over the cards at night, a shadow is lost on the dark ground and the bar's panel step is the
    // one the card steppers wear, so it melted into them. There it takes a low surface step under one
    // hairline instead, and stands apart from the steppers in every scheme, pure black included.
    val night = stacked && !docked && isTwilight()
    Row(
        modifier
            .then(
                if (docked) Modifier.background(scheme.surfaceContainer)
                else if (night) Modifier
                else Modifier.graphicsLayer { this.shape = shape; shadowElevation = 16.dp.toPx(); ambientShadowColor = Color.Black.copy(alpha = 0.15f); spotShadowColor = Color.Black.copy(alpha = 0.15f) },
            )
            // Docked, it is part of the screen's edge: a solid surface, no shape and no shadow.
            .then(
                if (docked) Modifier
                // Up top on wide windows it sits over the sky alone, so it is barely there. Floating at the
                // bottom, cards scroll under it with no backdrop blur, so it keeps more body.
                // Elevation is said once (UX rule V1): a shadow by day, a hairline at night.
                else Modifier.clip(shape)
                    .background(if (night) scheme.surfaceContainerLow else glassColors().strong)
                    .then(if (night) Modifier.border(1.dp, scheme.outlineVariant, shape) else Modifier),
            )
            .height(height)
            .padding(horizontal = if (height < PillNavHeight || stacked) 4.dp else 8.dp, vertical = if (docked) 0.dp else 4.dp)
            .then(if (travelling) Modifier.onPlaced { bar[0] = it } else Modifier)
            .drawBehind {
                // As tall as an item's own pill.
                val h = minOf(size.height, itemHeight.toPx())
                if (sliding) drawRoundRect(accent, Offset(x.value, (size.height - h) / 2), Size(w.value, h), CornerRadius(h / 2))
                if (travelling && lit) drawTravellingPlate(bar[0], plates, lead.value, trail.value, accent)
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (stacked) items.forEachIndexed { i, item ->
            // On phones every item shows its label under its icon, as Material's navigation bar does,
            // so nobody has to guess what an icon means (UX rules N5, I5). The chosen one is a teal plate.
            val isSelected = i == selected
            // With motion, the bar draws one travelling plate behind the icons instead of a fill per item.
            val fill by animateColorAsState(if (isSelected && !travelling) accent else Color.Transparent, motion(Motion.SHORT), label = "pill-fill")
            // Docked on its solid surface, the icons not chosen take the surface's quieter ink, as Material's bar does.
            val idle = if (docked) scheme.onSurfaceVariant else scheme.onSurface.copy(alpha = 0.85f)
            val content by animateColorAsState(if (isSelected) onAccent else idle, motion(Motion.LONG), label = "pill-content")
            val labelInk = if (isSelected) scheme.onSurface else scheme.onSurfaceVariant
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .then(
                        if (item.onLongClick == null) Modifier.selectable(isSelected, role = Role.Tab, interactionSource = null, indication = null) { onSelect(i) }
                        else Modifier.combinedClickable(
                            interactionSource = null, indication = null, role = Role.Tab,
                            onLongClickLabel = item.onLongClickLabel, onLongClick = item.onLongClick,
                        ) { onSelect(i) }.semantics { this.selected = isSelected },
                    )
                    .semantics { contentDescription = item.label },
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.then(if (travelling) Modifier.onPlaced { plates[i] = it } else Modifier)
                        .clip(LockOnShapes.pill).background(fill).then(if (docked) Modifier.size(56.dp, 32.dp) else Modifier.size(48.dp, 28.dp)),
                        contentAlignment = Alignment.Center) {
                        CompositionLocalProvider(LocalContentColor provides content) {
                            Box(Modifier.size(iconSize), contentAlignment = Alignment.Center) { item.icon() }
                        }
                    }
                    if (!docked || dockedLabels) Text(item.label, style = MaterialTheme.typography.labelSmall, color = labelInk, maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Visible, modifier = Modifier.padding(top = if (docked) 4.dp else 2.dp).clearAndSetSemantics {})
                }
            }
        } else items.forEachIndexed { i, item ->
            val isSelected = i == selected
            // The selected item takes more of the bar, so its label has room (AnymeX's 2.4 : 1).
            val share by animateFloatAsState(if (labels || !isSelected) 1f else 2.4f, if (reduce) snap() else PillSpring, label = "pill-share")
            val pad by androidx.compose.animation.core.animateDpAsState(if (labels) (if (itemHeight < 42.dp) 12.dp else 16.dp) else if (isSelected) 20.dp else 12.dp, glide(), label = "pill-pad")
            val itemFill by animateColorAsState(if (isSelected) accent else Color.Transparent, motion(Motion.SHORT), label = "pill-fill")
            // Once the shared pill slides, items draw no fill of their own; before then the chosen one lights itself.
            val fill = if (!labels) itemFill else if (isSelected && !placed) accent else Color.Transparent
            val content by animateColorAsState(if (isSelected) onAccent else scheme.onSurface.copy(alpha = 0.85f), motion(Motion.LONG), label = "pill-content")
            Box(
                // With every label showing, items take their own width; otherwise they share the bar.
                (if (labels && !spread) Modifier else Modifier.weight(share)).fillMaxHeight()
                    .onPlaced { spots.getOrNull(i)?.value = it.positionInParent().x to it.size.width.toFloat() }
                    .then(
                        if (item.onLongClick == null) Modifier.selectable(isSelected, role = Role.Tab, interactionSource = null, indication = null) { onSelect(i) }
                        else Modifier.combinedClickable(
                            interactionSource = null, indication = null, role = Role.Tab,
                            onLongClickLabel = item.onLongClickLabel, onLongClick = item.onLongClick,
                        ) { onSelect(i) }.semantics { this.selected = isSelected },
                    )
                    .semantics { contentDescription = item.label },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    Modifier
                        .clip(LockOnShapes.pill).background(fill)
                        .height(itemHeight).padding(horizontal = pad),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompositionLocalProvider(LocalContentColor provides content) {
                        Box(Modifier.size(iconSize), contentAlignment = Alignment.Center) { item.icon() }
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = labels || isSelected,
                        enter = if (reduce) androidx.compose.animation.EnterTransition.None
                        else androidx.compose.animation.expandHorizontally(tween(Motion.MEDIUM, easing = Motion.emphasizedDecelerate)) +
                            androidx.compose.animation.fadeIn(tween(Motion.MEDIUM, delayMillis = Motion.SHORT / 2)),
                        exit = if (reduce) androidx.compose.animation.ExitTransition.None
                        else androidx.compose.animation.shrinkHorizontally(tween(Motion.MEDIUM)) + androidx.compose.animation.fadeOut(tween(Motion.SHORT)),
                    ) {
                        Text(item.label, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp).clearAndSetSemantics {})
                    }
                }
            }
        }
    }
}

/**
 * The phone bar's one plate, spread between its two edges: [lead] and [trail] are item positions that
 * may sit between items while it travels. The span runs from the plate under the nearer item to the
 * plate under the further one, so it stretches as the lead runs ahead and gathers as the tail arrives.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTravellingPlate(
    bar: androidx.compose.ui.layout.LayoutCoordinates?,
    plates: Array<androidx.compose.ui.layout.LayoutCoordinates?>,
    lead: Float,
    trail: Float,
    color: Color,
) {
    if (bar == null || !bar.isAttached || plates.isEmpty()) return
    // The left edge of each item's plate, in the bar's drawing space, found at draw time.
    fun leftOf(position: Float): Offset? {
        val last = plates.size - 1
        val at = position.coerceIn(0f, last.toFloat())
        val i = kotlin.math.floor(at).toInt().coerceAtMost(last)
        val j = (i + 1).coerceAtMost(last)
        val a = plates[i]?.takeIf { it.isAttached } ?: return null
        val b = plates[j]?.takeIf { it.isAttached } ?: return null
        val pa = bar.localPositionOf(a, Offset.Zero)
        val pb = bar.localPositionOf(b, Offset.Zero)
        val t = at - i
        return Offset(pa.x + (pb.x - pa.x) * t, pa.y)
    }
    val from = leftOf(minOf(lead, trail)) ?: return
    val to = leftOf(maxOf(lead, trail)) ?: return
    val plate = plates.firstOrNull { it != null && it.isAttached }?.size ?: return
    val h = plate.height.toFloat()
    drawRoundRect(color, Offset(from.x, from.y), Size(to.x - from.x + plate.width, h), CornerRadius(h / 2))
}

/**
 * The bottom navigation. On phones ([docked]) a slim bar spans the bottom edge, its surface running on
 * under the system's gesture area, after Metrolist's. Elsewhere (narrow desktop windows) a [PillNavBar]
 * floats at the bottom centre, clear of the gesture area, at most [widest] across (see [floatingPillWidth]).
 */
@Composable
fun BoxScope.FloatingPillNav(
    items: List<BottomItem>,
    selected: Int,
    widest: Dp = 440.dp,
    docked: Boolean = app.lockon.platform.isMobile,
    onSelect: (Int) -> Unit,
) {
    if (docked) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer)
            .windowInsetsPadding(WindowInsets.navigationBars)) {
            PillNavBar(items, selected, onSelect, Modifier.fillMaxWidth(), height = dockedNavHeight(), iconSize = 24.dp, docked = true, dockedLabels = LocalNavLabels.current)
        }
        return
    }
    BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = 12.dp)) {
        PillNavBar(items, selected, onSelect, Modifier.align(Alignment.BottomCenter).width(floatingPillWidth(maxWidth, widest)), stacked = true)
    }
}

/** How wide a [FloatingPillNav] is on a screen [screen] wide: most of it, up to [widest]. */
fun floatingPillWidth(screen: Dp, widest: Dp = 440.dp): Dp = minOf(screen - 24.dp, widest)

/**
 * Draws [text] centred in its box by the letters' ink, not the line box or the advance width, so a
 * capital or a digit sits in the middle of a circle. It is laid out large and scaled down because
 * a small layout rounds its baseline and width to whole pixels, which moved the letter by up to a
 * pixel depending on the font size.
 */
@Composable
fun CenteredGlyph(text: String, color: Color, fontSize: androidx.compose.ui.unit.TextUnit, modifier: Modifier = Modifier) {
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    // One Quicksand glyph, measured by Quicksand's own cap height below, so no tabular sans here.
    val style = MaterialTheme.typography.labelLarge
        .copy(fontSize = fontSize * GlyphLayoutScale, color = color, lineHeight = fontSize * GlyphLayoutScale, letterSpacing = 0.sp, baselineShift = androidx.compose.ui.text.style.BaselineShift.None)
    Canvas(modifier.fillMaxSize()) {
        val layout = measurer.measure(text, style)
        val em = fontSize.toPx()
        val down = 1f / GlyphLayoutScale
        // Quicksand's capitals and figures stand 0.70 em tall.
        val cap = em * 0.70f
        val bias = text.singleOrNull()?.let { GlyphInkBias[it] } ?: Offset.Zero
        withTransform({
            translate((size.width - layout.getLineRight(0) * down) / 2f - bias.x * em, size.height / 2f + cap / 2f - layout.firstBaseline * down - bias.y * em)
            scale(down, down, pivot = Offset.Zero)
        }) { drawText(layout) }
    }
}

private const val GlyphLayoutScale = 8

/**
 * How far Quicksand's glyphs sit from the middle of their advance and cap height, in em, for
 * those far enough off to show. Measured from renders at weight 700: a stem carries a wider margin
 * than an open side. At 600 the stems are a little thinner and CenteredGlyphTest still passes.
 */
private val GlyphInkBias = mapOf(
    'B' to Offset(0.018f, 0f), 'P' to Offset(0.018f, 0f), 'R' to Offset(0.019f, 0f),
    '1' to Offset(-0.033f, 0f), '3' to Offset(-0.004f, 0.010f), '4' to Offset(-0.008f, 0f),
    '5' to Offset(0f, 0.010f), '6' to Offset(0.008f, 0.006f), '7' to Offset(0.016f, 0.006f),
)

/**
 * A card colour as a small flat dot with its initial centred in it (UX rule I4): no gloss, rim or
 * shadow, so several sit quietly beside a deck name. White gets a hairline so it shows on white glass.
 */
@Composable
fun ColorDot(color: Color, onColor: Color, letter: String, modifier: Modifier = Modifier, size: Dp = 18.dp, outlined: Boolean = false) {
    val line = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
    Box(modifier.size(size).clip(CircleShape).background(color).then(if (outlined) Modifier.border(1.dp, line, CircleShape) else Modifier)) {
        CenteredGlyph(letter, onColor, (size.value * 0.56f).sp)
    }
}

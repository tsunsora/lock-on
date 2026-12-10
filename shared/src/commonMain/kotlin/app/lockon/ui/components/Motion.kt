package app.lockon.ui.components

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.core.spring
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.DurationBasedAnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lockon.ui.theme.SuitColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import androidx.compose.foundation.interaction.InteractionSource
import kotlin.time.TimeSource
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionOnScreen

/**
 * The motion system (UX rule V5). Durations and easings follow Material 3's emphasized curves, with
 * one more taken from Google's Gemini work: [release], anticipation then release, for things that
 * travel. Motion starts where the action that caused it did ([TouchOrigin]) and ends where it is
 * going. It stays quiet: short distances, small scales, no bounce or overshoot, so it confirms a
 * change without drawing the eye away from the cards. Everything here checks [LocalReduceMotion] and
 * becomes an instant change or a short fade.
 */
object Motion {
    const val SHORT = 120
    const val MEDIUM = 200
    const val LONG = 280
    /** Something opening out of the point that was pressed: a deck from its tile, a dialog from its button. */
    const val EXPAND = 360
    /** The Lock On moment is the one longer, signature animation. It plays once per state change. */
    const val SIGNATURE = 480
    const val STAGGER = 30

    val emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val emphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    val emphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /**
     * Anticipation, then release (after Gemini's motion): a short gather at the start, then a decisive
     * move that settles softly, with no overshoot. For things that travel or open from a point: pages,
     * dialogs, dealt cards and the sweep of anything that is working.
     */
    val release = CubicBezierEasing(0.45f, 0f, 0f, 1f)
}

/**
 * Fluid springs, after Material 3 Expressive's motion physics (the feel of Metrolist 14): things that
 * move are springs, not timed curves, so a second tap mid-way redirects them with the speed they
 * already have instead of starting over, and a gesture hands its speed straight to the motion. The
 * damping lets a spring finish its last fraction of a percent past the target and come back, which
 * reads as weight rather than bounce. Colours and fades keep the timed curves in [Motion].
 */
object Springs {
    const val DAMPING = 0.9f
    /** Small things that answer a finger: a press, a knob, the lead of a travelling plate. */
    const val FAST = 1400f
    /** Most moves: pills, pages, sheets. */
    const val DEFAULT = 700f
    /** Whole screens and things opening out of a point. */
    const val SLOW = 380f
}

/** A fluid spring at [stiffness], or an instant change with reduced motion. */
fun <T> fluidSpec(reduce: Boolean, stiffness: Float = Springs.DEFAULT): FiniteAnimationSpec<T> =
    if (reduce) snap() else spring(dampingRatio = Springs.DAMPING, stiffness = stiffness)

/** [fluidSpec] for the motion setting in force here. */
@Composable
fun <T> fluid(stiffness: Float = Springs.DEFAULT): FiniteAnimationSpec<T> = fluidSpec(LocalReduceMotion.current || themeTurning(), stiffness)

/**
 * Where on screen the last press landed, so what it opens can grow out of that point rather than out
 * of nowhere (Gemini: every animation has a start that mirrors the action). Pointer presses only:
 * something opened from the keyboard grows from its own centre. UI thread only.
 */
object TouchOrigin {
    private var position: Offset = Offset.Unspecified
    private var at = TimeSource.Monotonic.markNow()

    internal fun record(onScreen: Offset) {
        if (!onScreen.isSpecified) return
        position = onScreen
        at = TimeSource.Monotonic.markNow()
    }

    /** The last press, if it was recent enough to have caused what is opening now. */
    fun fresh(): Offset? = position.takeIf { it.isSpecified && at.elapsedNow().inWholeMilliseconds < 700 }
}

/**
 * Notes every press inside this, without taking it, for [TouchOrigin]. Put it once on the root of each
 * window's content.
 */
fun Modifier.recordTouchOrigin(): Modifier = composed {
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onPlaced { coordinates[0] = it }.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Press) continue
                val at = event.changes.firstOrNull()?.position ?: continue
                val placed = coordinates[0]?.takeIf { it.isAttached } ?: continue
                TouchOrigin.record(placed.localToScreen(at))
            }
        }
    }
}

/** True when the system asks for less motion (Android's "Remove animations"). */
val LocalReduceMotion = staticCompositionLocalOf { false }

/**
 * False while the screen around it is composed but out of sight (a kept tab or editor). Anything that
 * loops, like the Sync beacon, holds still then: a running loop asks for a frame every vsync whether
 * it is drawn or not, so the whole window kept redrawing on every other screen.
 */
val LocalScreenShown = compositionLocalOf { true }

/**
 * Collects [this] as `collectAsState` does, except that a screen kept out of sight ([LocalScreenShown])
 * holds the value it has and takes the newest when it shows again. A hidden screen that follows its
 * data builds itself again on every change, inside a frame of whatever is on screen: the deck library
 * and Sync did after every save in a deck editor. The first value always arrives, so a screen built
 * ahead of time, under the launch screen, has its content.
 */
@Composable
fun <T> Flow<T>.collectWhileShown(initial: T): State<T> {
    val shown = rememberUpdatedState(LocalScreenShown.current)
    val state = remember(this) { mutableStateOf(initial) }
    LaunchedEffect(this) {
        var arrived = false
        combine(snapshotFlow { shown.value }) { value, isShown -> value to isShown }.collect { (value, isShown) ->
            if (isShown || !arrived) { state.value = value; arrived = true }
        }
    }
    return state
}

/**
 * A number that runs from [from] to [to] over and over, for spinners and sweeps to read while they
 * draw. It runs only while its screen shows ([LocalScreenShown]); out of sight it holds where it
 * stopped. Null with reduced motion, when the caller draws its still form.
 */
@Composable
fun loopingFloat(from: Float, to: Float, animation: DurationBasedAnimationSpec<Float>, label: String): State<Float>? {
    if (LocalReduceMotion.current) return null
    val held = remember { mutableFloatStateOf(from) }
    if (!LocalScreenShown.current) return held
    val running = rememberInfiniteTransition(label).animateFloat(from, to, infiniteRepeatable(animation, RepeatMode.Restart), label)
    DisposableEffect(Unit) { onDispose { held.floatValue = running.value } }
    return running
}

@Composable
fun <T> motion(durationMillis: Int = Motion.MEDIUM, delayMillis: Int = 0): FiniteAnimationSpec<T> =
    if (LocalReduceMotion.current || themeTurning()) snap() else tween(durationMillis, delayMillis, Motion.emphasized)

/**
 * For things that move to where the pointer sent them (a sliding pill, a switch's knob): a [fluid]
 * spring. It has no fixed length, so a second click mid-way redirects it with the speed it already had
 * instead of starting over.
 */
@Composable
fun <T> glide(): FiniteAnimationSpec<T> = glideSpec(LocalReduceMotion.current || themeTurning())

/** A [glide] for use outside composition, given whether motion is reduced. */
fun <T> glideSpec(reduce: Boolean): FiniteAnimationSpec<T> =
    fluidSpec(reduce, Springs.DEFAULT)

/**
 * Pages that sit side by side, like an editor's tabs: the new page slides in from the side of the
 * tab that was picked and the old one gives way the other way, a short distance, so the content
 * moves the way the tab's pill did. With reduced motion it is a quick fade.
 */
@Composable
fun SlidingPages(page: Int, modifier: Modifier = Modifier, content: @Composable (Int) -> Unit) {
    val reduce = LocalReduceMotion.current
    AnimatedContent(
        targetState = page,
        modifier = modifier,
        transitionSpec = {
            if (reduce) fadeIn(tween(90)) togetherWith fadeOut(tween(90))
            else {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(spring(Springs.DAMPING, Springs.DEFAULT)) { dir * it / 12 } + fadeIn(tween(Motion.MEDIUM))) togetherWith
                    (slideOutHorizontally(spring(Springs.DAMPING, Springs.DEFAULT)) { -dir * it / 12 } + fadeOut(tween(Motion.SHORT)))
            }
        },
        label = "pages",
    ) { content(it) }
}

/**
 * A number that rolls up when it grows and down when it shrinks, so changes are noticed. It is plain
 * text until the number first changes: a screen opens with dozens of these, and most never move.
 */
@Composable
fun RollingNumber(value: Int, style: TextStyle, color: Color = Color.Unspecified, modifier: Modifier = Modifier) {
    val first = remember { value }
    // Not state: it only matters in the composition the new value already caused.
    val moved = remember { BooleanArray(1) }
    if (value != first) moved[0] = true
    if (!moved[0]) {
        Text("$value", modifier, style = style, color = color)
        return
    }
    val reduce = LocalReduceMotion.current
    // Starts from the first value, so the first change rolls too.
    val transition = rememberTransition(remember { MutableTransitionState(first) }.apply { targetState = value }, label = "rolling-number")
    transition.AnimatedContent(
        modifier = modifier,
        transitionSpec = {
            if (reduce) {
                ContentTransform(fadeIn(snap()), fadeOut(snap()))
            } else {
                val up = targetState > initialState
                (slideInVertically(tween(Motion.MEDIUM, easing = Motion.emphasizedDecelerate)) { if (up) it / 2 else -it / 2 } +
                    fadeIn(tween(Motion.SHORT))) togetherWith
                    (slideOutVertically(tween(Motion.SHORT, easing = Motion.emphasizedAccelerate)) { if (up) -it / 2 else it / 2 } +
                        fadeOut(tween(Motion.SHORT))) using SizeTransform(clip = true)
            }
        },
    ) { Text("$it", style = style, color = color) }
}

/** A deck gauge; drawn as a [ProgressGauge] in the HUD style. */
@Composable
fun DeckGauge(label: String, count: Int, limit: Int, modifier: Modifier = Modifier) = ProgressGauge(label, count, limit, modifier)

/**
 * The Lock On moment: when a deck becomes legal, four brackets close in on the reticle and it turns
 * from outline grey to V-fin yellow. Illegal decks show the open, dim reticle.
 */
@Composable
fun LockIndicator(locked: Boolean, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val progress = remember { Animatable(if (locked) 1f else 0f) }
    val reduce = LocalReduceMotion.current
    LaunchedEffect(locked) {
        val target = if (locked) 1f else 0f
        if (reduce) progress.snapTo(target)
        else progress.animateTo(target, tween(if (locked) Motion.SIGNATURE else Motion.MEDIUM, easing = if (locked) Motion.release else Motion.emphasized))
    }
    val idle = MaterialTheme.colorScheme.outline
    Canvas(modifier.size(size)) {
        val p = progress.value
        val color = lerp(idle, SuitColors.vFinYellow, p)
        val c = center
        val r = this.size.minDimension * 0.22f
        val stroke = this.size.minDimension * 0.07f
        // The reticle settles with a slight turn as it locks.
        rotate(degrees = (1f - p) * 15f, pivot = c) {
            drawCircle(color, radius = r, center = c, style = Stroke(stroke))
            listOf(Offset(0f, -1f), Offset(0f, 1f), Offset(-1f, 0f), Offset(1f, 0f)).forEach { d ->
                drawLine(color, c + d * (r * 0.55f), c + d * (r * 1.25f), stroke, StrokeCap.Round)
            }
        }
        // Brackets start wide and close on the target.
        val spread = this.size.minDimension * (0.44f - 0.06f * p)
        val arm = this.size.minDimension * 0.14f
        listOf(Offset(-1f, -1f), Offset(1f, -1f), Offset(-1f, 1f), Offset(1f, 1f)).forEach { d ->
            val corner = c + Offset(d.x * spread, d.y * spread)
            drawLine(color.copy(alpha = 0.35f + 0.65f * p), corner, corner - Offset(d.x * arm, 0f), stroke, StrokeCap.Round)
            drawLine(color.copy(alpha = 0.35f + 0.65f * p), corner, corner - Offset(0f, d.y * arm), stroke, StrokeCap.Round)
        }
        if (p > 0.6f) drawCircle(SuitColors.chestRed.copy(alpha = (p - 0.6f) / 0.4f), radius = stroke * 1.1f, center = c)
    }
}

/**
 * A reticle that sweeps while work is in progress; used instead of a plain spinner. Its arc is
 * Gemini's directional gradient, sharp and solid at the head and fading out along the tail, and it
 * turns with [Motion.release], gathering at the top of each turn and then letting go.
 */
@Composable
fun ReticleSpinner(modifier: Modifier = Modifier, size: Dp = 20.dp, color: Color = MaterialTheme.colorScheme.primary) {
    // Read only while drawing, so each frame redraws the reticle without recomposing it.
    val turn = loopingFloat(0f, 360f, tween(1200, easing = Motion.release), "spinner")
    Canvas(modifier.size(size)) {
        val angle = turn?.value ?: 0f
        val stroke = this.size.minDimension * 0.12f
        val inset = stroke / 2
        val sweep = 150f
        val head = sweep / 360f
        drawCircle(color.copy(alpha = 0.16f), radius = this.size.minDimension / 2 - inset, style = Stroke(stroke))
        rotate(angle, pivot = center) {
            // The brush turns with the arc: clear at the tail (0°), solid at the head, and clear again
            // just past the head's round cap so the tail's cap doesn't show.
            val comet = Brush.sweepGradient(
                0f to color.copy(alpha = 0f), head * 0.55f to color.copy(alpha = 0.45f), head to color,
                (head + 0.04f) to color, 1f to color.copy(alpha = 0f), center = center,
            )
            drawArc(comet, startAngle = 0f, sweepAngle = sweep, useCenter = false,
                topLeft = Offset(inset, inset), size = Size(this.size.width - stroke, this.size.height - stroke), style = Stroke(stroke, cap = StrokeCap.Round))
        }
        drawCircle(color, radius = stroke * 0.8f)
    }
}

/**
 * Starts work for a modifier node without posting anything to the window's event queue, when it
 * starts or when the node goes. On desktop a node's coroutines run through that queue, so a collector
 * that every tile carries cost each tile an event as it scrolled in, and another as it scrolled away
 * just to hear it was cancelled. For work that belongs on the UI thread and is only ever woken there,
 * as by interactions and frames: it carries on wherever it is woken.
 */
internal fun Modifier.Node.launchInPlace(block: suspend CoroutineScope.() -> Unit): Job =
    coroutineScope.launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED, block)

/**
 * Presses sink a hair, so taps on tiles and cards register. A modifier node rather than composed
 * state, since every card tile carries two of these and a screen opens with dozens of tiles.
 */
fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier = this then PressScaleElement(interaction)

private data class PressScaleElement(val interaction: MutableInteractionSource) : ModifierNodeElement<PressScaleNode>() {
    override fun create() = PressScaleNode(interaction)
    override fun update(node: PressScaleNode) = node.update(interaction)
}

private class PressScaleNode(private var interaction: MutableInteractionSource) :
    Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private val scale = Animatable(1f)
    private var watching: Job? = null

    override fun onAttach() = watch()

    // A lazy grid reuses this node for another card, which starts at rest.
    override fun onReset() {
        if (isAttached && scale.value != 1f) coroutineScope.launch { scale.snapTo(1f) }
    }

    fun update(interaction: MutableInteractionSource) {
        if (interaction == this.interaction) return
        this.interaction = interaction
        watching?.cancel()
        watch()
    }

    private fun watch() {
        watching = launchInPlace {
            var presses = 0
            interaction.interactions.collect { event ->
                when (event) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses = (presses - 1).coerceAtLeast(0)
                    else -> return@collect
                }
                // Pressing gathers it in (anticipation); letting go releases it.
                val target = if (presses > 0) 0.97f else 1f
                launch {
                    if (currentValueOf(LocalReduceMotion)) scale.snapTo(target)
                    // A quick gather on the press, and a softer release that keeps the press's speed.
                    else scale.animateTo(target, spring(Springs.DAMPING, if (target < 1f) Springs.FAST else Springs.DEFAULT))
                }
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            // Read in the layer, so a press redraws without recomposing or relaying out.
            placeable.placeWithLayer(0, 0) { scaleX = scale.value; scaleY = scale.value }
        }
    }
}

/**
 * Whether [this] is pressed, held for at least [Motion.SHORT] so a quick tap still plays its press.
 * `collectIsPressedAsState` lets go as soon as the finger does, and a tap is often over before the
 * press has drawn a frame, so the button looks as if it ignored the tap.
 */
@Composable
fun InteractionSource.collectIsPressedHeld(): State<Boolean> {
    val held = remember { mutableStateOf(false) }
    LaunchedEffect(this) {
        var presses = 0
        var since = TimeSource.Monotonic.markNow()
        // Only presses: buttons share this source with hover, and a hover ending (a menu opening over the
        // button, say) would otherwise cancel the wait below and leave the button stuck down.
        interactions.filter { it is PressInteraction }.collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> { presses++; since = TimeSource.Monotonic.markNow(); held.value = true }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    presses = (presses - 1).coerceAtLeast(0)
                    if (presses == 0) {
                        // A new press cancels the wait, so the button stays down.
                        delay((Motion.SHORT - since.elapsedNow().inWholeMilliseconds).coerceAtLeast(0))
                        held.value = false
                    }
                }
            }
        }
    }
    return held
}

/**
 * Plays once when [key] first appears: fades in and settles up a short way, [index] steps after the
 * first. Used to deal cards; a new key deals again.
 */
fun Modifier.dealIn(key: Any, index: Int): Modifier = composed {
    val reduce = LocalReduceMotion.current
    val progress = remember(key) { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(key) {
        // The stagger is the tween's own delay, timed by the frame clock. A separate delay() can
        // resume on another thread and deadlock against the renderer's frame lock.
        if (!reduce) progress.animateTo(1f, tween(Motion.LONG, index * Motion.STAGGER, Motion.release))
    }
    graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * 12.dp.toPx()
    }
}

/**
 * Runs 0 to 1 once, when it first composes: for dialogs and popups, which otherwise appear at once.
 * Read it in [arrive] (the draw phase), so the arrival never recomposes the dialog.
 */
@Composable
fun rememberArrival(durationMillis: Int = Motion.EXPAND): State<Float> {
    val reduce = LocalReduceMotion.current
    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    // Small, quick things like menus answer at once on a timed curve; anything bigger opens on a slow
    // fluid spring, which eases out as a sheet does.
    LaunchedEffect(Unit) {
        if (!reduce) progress.animateTo(1f, if (durationMillis < Motion.MEDIUM) tween(durationMillis, easing = Motion.emphasizedDecelerate) else spring(Springs.DAMPING, Springs.SLOW))
    }
    return progress.asState()
}

/** A banner, hint or row opening into place: it unfolds and fades in, pushing what is below aside. */
@Composable
fun revealIn(): EnterTransition =
    if (LocalReduceMotion.current) fadeIn(tween(90))
    else expandVertically(tween(Motion.MEDIUM, easing = Motion.emphasized)) + fadeIn(tween(Motion.MEDIUM, Motion.STAGGER))

/** The way back for [revealIn], quicker, as small exits are. */
@Composable
fun revealOut(): ExitTransition =
    if (LocalReduceMotion.current) fadeOut(tween(90))
    else shrinkVertically(tween(Motion.SHORT, easing = Motion.emphasizedAccelerate)) + fadeOut(tween(Motion.SHORT))

/** [revealIn] sideways, for something that opens in a row. */
@Composable
fun revealSideIn(): EnterTransition =
    if (LocalReduceMotion.current) fadeIn(tween(90))
    else expandHorizontally(tween(Motion.MEDIUM, easing = Motion.emphasized)) + fadeIn(tween(Motion.MEDIUM, Motion.STAGGER))

/** The way back for [revealSideIn]. */
@Composable
fun revealSideOut(): ExitTransition =
    if (LocalReduceMotion.current) fadeOut(tween(90))
    else shrinkHorizontally(tween(Motion.SHORT, easing = Motion.emphasizedAccelerate)) + fadeOut(tween(Motion.SHORT))

/** Opens and closes [content], making room for it as [revealIn] does. Holds still when a screen first shows it. */
@Composable
fun Reveal(visible: Boolean, modifier: Modifier = Modifier, sideways: Boolean = false, fadeOnly: Boolean = false, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible, modifier,
        // Inside something that already eases its own size, only the fade is left to do.
        enter = if (fadeOnly) fadeIn(tween(if (LocalReduceMotion.current) 90 else Motion.MEDIUM)) else if (sideways) revealSideIn() else revealIn(),
        exit = if (fadeOnly) fadeOut(tween(if (LocalReduceMotion.current) 90 else Motion.SHORT)) else if (sideways) revealSideOut() else revealOut(),
    ) { content() }
}

/** [Reveal] for something that has a value only while it is there: it keeps showing the last one as it closes. */
@Composable
fun <T : Any> RevealValue(value: T?, modifier: Modifier = Modifier, sideways: Boolean = false, fadeOnly: Boolean = false, content: @Composable (T) -> Unit) {
    // Not state: it only matters in the composition the new value already caused.
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    Reveal(value != null, modifier, sideways, fadeOnly) {
        @Suppress("UNCHECKED_CAST")
        (last[0] as T?)?.let { content(it) }
    }
}

/**
 * A short list of rows that open as they arrive and close as they leave, each keeping its place while
 * it does. For a handful of things like nearby devices, not for a grid.
 */
@Composable
fun <T> RevealItems(items: List<T>, key: (T) -> Any, content: @Composable (T) -> Unit) {
    // Not state: each composition rebuilds it, and a row finishing its exit recomposes through its transition.
    val kept = remember { mutableListOf<T>() }
    val first = remember { booleanArrayOf(true) }
    val live = items.mapTo(HashSet()) { key(it) }
    val merged = items.toMutableList()
    kept.forEachIndexed { i, item -> if (key(item) !in live) merged.add(i.coerceAtMost(merged.size), item) }
    kept.clear(); kept += merged
    val settled = first[0]
    merged.forEach { item ->
        val id = key(item)
        androidx.compose.runtime.key(id) {
            val shown = remember { MutableTransitionState(settled) }
            shown.targetState = id in live
            if (shown.isIdle && !shown.currentState && id !in live) kept.removeAll { key(it) == id }
            AnimatedVisibility(shown, enter = revealIn(), exit = revealOut()) { content(item) }
        }
    }
    first[0] = false
}

/**
 * Fades one thing into another when [value] changes, for a status line, a loading state or a set of
 * buttons. The old one goes quicker than the new one comes, and the space between them eases.
 */
@Composable
fun <T> FadeSwap(
    value: T,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    /** What counts as another thing: a transfer's state, say, so its rising progress fades nothing. */
    contentKey: (T) -> Any? = { it },
    content: @Composable (T) -> Unit,
) {
    val reduce = LocalReduceMotion.current
    AnimatedContent(
        targetState = value,
        modifier = modifier,
        contentAlignment = contentAlignment,
        contentKey = contentKey,
        transitionSpec = {
            if (reduce) fadeIn(tween(90)) togetherWith fadeOut(tween(90)) using SizeTransform(clip = false) { _, _ -> snap() }
            else fadeIn(tween(Motion.MEDIUM, Motion.STAGGER)) togetherWith fadeOut(tween(Motion.SHORT)) using
                SizeTransform(clip = false) { _, _ -> tween(Motion.MEDIUM, easing = Motion.emphasized) }
        },
        label = "fade-swap",
    ) { content(it) }
}

/**
 * Fades in and grows from just under its size as [progress] runs, so a panel arrives rather than
 * appears. When a press has just opened it, it grows out of the point that was pressed (clamped to its
 * own edges) and from a little further, so the motion starts where the hand did. Otherwise it grows
 * from its centre.
 */
fun Modifier.arrive(progress: State<Float>, from: Float = 0.94f): Modifier = composed {
    // Taken once, as it opens: a press inside it later must not move where it came from.
    val origin = remember { TouchOrigin.fresh() }
    val pivot = remember { mutableStateOf(TransformOrigin.Center) }
    val start = if (origin != null) minOf(from, 0.8f) else from
    (if (origin == null) this else onPlaced { placed ->
        val at = placed.positionOnScreen()
        val w = placed.size.width.toFloat()
        val h = placed.size.height.toFloat()
        if (at.isSpecified && w > 0f && h > 0f) {
            pivot.value = TransformOrigin(((origin.x - at.x) / w).coerceIn(0f, 1f), ((origin.y - at.y) / h).coerceIn(0f, 1f))
        }
    }).graphicsLayer {
        val p = progress.value
        alpha = p
        val s = start + (1f - start) * p
        scaleX = s; scaleY = s
        transformOrigin = pivot.value
    }
}

private fun lerp(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t,
    green = a.green + (b.green - a.green) * t,
    blue = a.blue + (b.blue - a.blue) * t,
    alpha = a.alpha + (b.alpha - a.alpha) * t,
)

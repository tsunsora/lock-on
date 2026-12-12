package app.lockon.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.lerp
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Tile states that ease rather than switch, for things a grid holds dozens of. Each is a modifier node
 * that keeps a plain number at rest and starts its one coroutine only when its value actually changes:
 * `animate*AsState` starts one per value per tile, and on desktop every coroutine a tile starts is
 * posted to the window's event queue, which costs frames while a grid scrolls. A lazy grid reusing a
 * node for another card starts at rest, since that card's state is new rather than changed.
 */
private class Settle(var rest: Float) {
    private var moving: Animatable<Float, AnimationVector1D>? = null
    private var job: Job? = null

    /** Read while drawing: the moving value is observed, so a running animation redraws by itself. */
    val value: Float get() = moving?.value ?: rest

    fun snap(to: Float) {
        job?.cancel()
        moving = null
        rest = to
    }

    fun go(scope: CoroutineScope, to: Float, durationMillis: Int) {
        val from = value
        job?.cancel()
        val motion = Animatable(from).also { moving = it }
        rest = to
        job = scope.launch {
            motion.animateTo(to, tween(durationMillis, easing = Motion.emphasized))
            if (moving === motion) moving = null
        }
    }
}

/** True when a change should land at once: with reduced motion, or while the theme changes under its own fade ([DialogStage.turning]). */
private fun CompositionLocalConsumerModifierNode.still(): Boolean =
    currentValueOf(LocalReduceMotion) || currentValueOf(LocalDialogStage)?.turning == true

/**
 * Draws with a number that eases to [target] whenever it changes, for things like an outline's strength
 * or how many pips are lit. [draw] must call `drawContent()` itself.
 */
fun Modifier.drawSettled(target: Float, draw: ContentDrawScope.(Float) -> Unit): Modifier =
    this then DrawSettledElement(target, draw)

private data class DrawSettledElement(val target: Float, val draw: ContentDrawScope.(Float) -> Unit) :
    ModifierNodeElement<DrawSettledNode>() {
    override fun create() = DrawSettledNode(target, draw)
    override fun update(node: DrawSettledNode) = node.update(target, draw)
}

private class DrawSettledNode(private var target: Float, private var drawBlock: ContentDrawScope.(Float) -> Unit) :
    Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private val settle = Settle(target)
    private var reused = false

    override fun onReset() { reused = true }
    override fun onDetach() = settle.snap(target)

    fun update(target: Float, draw: ContentDrawScope.(Float) -> Unit) {
        drawBlock = draw
        if (target != this.target) {
            this.target = target
            if (reused || !isAttached || still()) settle.snap(target)
            else settle.go(coroutineScope, target, Motion.MEDIUM)
        }
        reused = false
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() = drawBlock(settle.value)
}

/** Draws with two colours that ease to new values together, such as a button's fill and glyph. */
fun Modifier.drawTones(
    a: Color,
    b: Color,
    draw: ContentDrawScope.(Color, Color) -> Unit,
): Modifier = this then DrawTonesElement(a, b, draw)

private data class DrawTonesElement(
    val a: Color,
    val b: Color,
    val draw: ContentDrawScope.(Color, Color) -> Unit,
) : ModifierNodeElement<DrawTonesNode>() {
    override fun create() = DrawTonesNode(a, b, draw)
    override fun update(node: DrawTonesNode) = node.update(a, b, draw)
}

private class DrawTonesNode(
    private var toA: Color,
    private var toB: Color,
    private var drawBlock: ContentDrawScope.(Color, Color) -> Unit,
) : Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var fromA = toA
    private var fromB = toB
    private val settle = Settle(1f)
    private var reused = false

    override fun onReset() { reused = true }
    override fun onDetach() = settle.snap(1f)

    fun update(a: Color, b: Color, draw: ContentDrawScope.(Color, Color) -> Unit) {
        drawBlock = draw
        if (a != toA || b != toB) {
            val p = settle.value
            fromA = lerp(fromA, toA, p); fromB = lerp(fromB, toB, p)
            toA = a; toB = b
            if (reused || !isAttached || still()) settle.snap(1f)
            else {
                settle.snap(0f)
                settle.go(coroutineScope, 1f, Motion.SHORT)
            }
        }
        reused = false
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val p = settle.value
        if (p >= 1f) drawBlock(toA, toB)
        else drawBlock(lerp(fromA, toA, p), lerp(fromB, toB, p))
    }
}

/** Ease a tile's opacity without starting a coroutine until the target changes. */
fun Modifier.settleAlpha(target: Float): Modifier = this then SettleAlphaElement(target, null)

/** Fade a new label in when its key changes. Reused tiles start at full opacity. */
fun Modifier.fadeOnChange(key: Any?): Modifier = this then SettleAlphaElement(1f, key)

private data class SettleAlphaElement(val target: Float, val key: Any?) : ModifierNodeElement<SettleAlphaNode>() {
    override fun create() = SettleAlphaNode(target, key)
    override fun update(node: SettleAlphaNode) = node.update(target, key)
}

private class SettleAlphaNode(private var target: Float, private var key: Any?) :
    Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private val settle = Settle(target)
    private var reused = false

    override fun onReset() { reused = true }
    override fun onDetach() = settle.snap(target)

    fun update(target: Float, key: Any?) {
        val replaced = key != this.key
        if (replaced || target != this.target) {
            this.key = key
            this.target = target
            if (reused || !isAttached || still()) {
                settle.snap(target)
                invalidatePlacement()
            } else {
                if (replaced) settle.snap(0f)
                settle.go(coroutineScope, target, if (replaced) Motion.MEDIUM else Motion.SHORT)
            }
        }
        reused = false
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            // Reading alpha in the layer avoids recomposing or measuring on every frame.
            placeable.placeWithLayer(0, 0) { alpha = settle.value }
        }
    }
}

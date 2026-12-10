package app.lockon.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/*
 * Light for things that are working (UX rule V5, after Google's Gemini work). A gradient here always
 * has a direction: sharp and nearly solid at its leading edge, diffusing toward its tail, so it reads
 * as energy moving toward where the work is going. It appears only while something is loading,
 * syncing, filling or has just been earned, never as decoration behind content.
 */

/**
 * A fill that runs from [startX] to [endX], solid at the end it is heading for and fading toward the
 * other. [tail] is how much of the colour is left at the far end: 0 for a sweep that should melt
 * into its track, more for a bar that must still read as filled.
 */
fun cometBrush(color: Color, startX: Float, endX: Float, tail: Float = 0.5f): Brush = Brush.horizontalGradient(
    0f to color.copy(alpha = color.alpha * tail),
    0.7f to color.copy(alpha = color.alpha * (tail + (1f - tail) * 0.8f)),
    1f to color,
    startX = startX, endX = endX,
)

/**
 * Rings that ripple outward from the centre and fade, like Gemini's listening waves, for while the app
 * is listening for something, such as devices to sync with. Each ring is diffused inside and sharp at
 * its outer edge. It runs only while its screen shows, and draws nothing with reduced motion.
 */
@Composable
fun ListeningRipples(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, rings: Int = 3) {
    // Read only while drawing, so the rings move without recomposing anything.
    val phase = loopingFloat(0f, 1f, tween(2700, easing = LinearEasing), "listening")
    Canvas(modifier) {
        val p = phase?.value ?: return@Canvas
        val outer = size.minDimension / 2
        val inner = outer * 0.3f
        repeat(rings) { i ->
            val t = (p + i.toFloat() / rings) % 1f
            val r = inner + (outer - inner) * Motion.emphasizedDecelerate.transform(t)
            val strength = (1f - t) * 0.32f
            if (r > 0f && strength > 0.01f) {
                drawCircle(
                    Brush.radialGradient(
                        0f to color.copy(alpha = 0f), 0.55f to color.copy(alpha = strength * 0.25f),
                        0.94f to color.copy(alpha = strength), 1f to color.copy(alpha = 0f),
                        center = center, radius = r,
                    ),
                    radius = r, center = center,
                )
            }
        }
    }
}

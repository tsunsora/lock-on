package app.lockon.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.lockon.ui.components.LocalReduceMotion
import app.lockon.ui.components.LockOnMark
import app.lockon.ui.components.Motion
import app.lockon.ui.theme.LocalTones

/**
 * The launch screen, drawn the way Android's own splash screen draws Lock On: the app icon, its cobalt blue
 * mark on a white disc, centred on the app's own ground, and nothing else. It covers the app while
 * the screens underneath fill in. Nothing in it moves while it waits, so the frames the screens building
 * underneath hold up never show. On Android 12 and later the system's own splash usually stays up
 * instead (MainActivity), and this shows only where there is none.
 *
 * The app then opens from its mark ([LaunchOpening]): given [leaving], the opening's progress, the mark
 * locks on, tightening and turning a quarter as it fades, the ground clears, and the screens settle
 * in beneath. From that first frame on it takes no touches.
 *
 * The background is the app's ground in the current theme, Material You colours included (UX rule V3a),
 * so the opening is only the icon going. [trailing] holds the window's controls, where the
 * app draws them.
 */
@Composable
fun LaunchSplash(modifier: Modifier = Modifier, leaving: (() -> Float)? = null, trailing: (@Composable () -> Unit)? = null) {
    val still = LocalReduceMotion.current
    val ground = if (leaving == null) Modifier else Modifier.graphicsLayer { alpha = LaunchOpening.groundAlpha(leaving()) }
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier.matchParentSize().then(ground).background(launchSplashColor()).then(
                // Nothing underneath takes a press while it waits; once it is leaving the app is live.
                if (leaving != null) Modifier
                else Modifier.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
            ),
        )
        // Android's sizes for an icon with a background: a 160dp disc, and the icon's 108-unit grid
        // drawn 240dp across, which with the icon's own 0.65 scale puts the mark on a 156dp grid, a
        // little narrower than the disc it sits in.
        val lock = if (leaving == null) Modifier else Modifier.graphicsLayer {
            val p = leaving()
            alpha = LaunchOpening.markAlpha(p)
            if (!still) {
                val s = LaunchOpening.markScale(p); scaleX = s; scaleY = s
                rotationZ = LaunchOpening.markTurn(p)
            }
        }
        Box(Modifier.align(Alignment.Center).then(lock).size(160.dp).clip(CircleShape).background(AppIconTile), contentAlignment = Alignment.Center) {
            LockOnMark(Modifier.requiredSize(156.dp), size = 156.dp, reticleColor = AppIconMark)
        }
        trailing?.let { Box(Modifier.align(Alignment.TopEnd).then(ground).padding(12.dp)) { it() } }
    }
}

/**
 * The opening, after Vanguard Energy's: the app opens from its mark rather than fading in under it. One
 * clock runs from 0 to 1 over [MS] once the app has booted, and every part reads its own stretch of it,
 * so the launch screen's exit and the screens' arrival stay in step: the mark locks on and goes, the
 * ground clears, the screens rise into place, then the navigation. The system's splash on Android 12
 * and later follows the same curves (MainActivity). It plays once per launch and never blocks a touch.
 */
object LaunchOpening {
    const val MS = 760
    /** Reduced motion: only the fades, quickly. */
    const val REDUCED_MS = 150

    /** The share of the opening at [progress] that a part starting at [start] and lasting [length] has done. */
    fun part(progress: Float, start: Float, length: Float) = ((progress - start) / length).coerceIn(0f, 1f)

    private fun lock(p: Float) = Motion.release.transform(part(p, 0f, .42f))
    /** The mark tightens to 40% of its size... */
    fun markScale(p: Float) = 1f - .6f * lock(p)
    /** ...turning a quarter, so the reticle reads as locking on... */
    fun markTurn(p: Float) = 90f * lock(p)
    /** ...and fades as it goes. */
    fun markAlpha(p: Float) = part(p, 0f, .42f).let { 1f - it * it }
    /** The launch screen's ground clears just after the mark starts to go. */
    fun groundAlpha(p: Float) = 1f - Motion.emphasizedAccelerate.transform(part(p, .1f, .36f))
    /** How far the screens have risen into place, from a little below and a little smaller. */
    fun screens(p: Float) = Motion.emphasizedDecelerate.transform(part(p, .14f, .62f))
    /** How far the navigation has slid in, last. */
    fun navigation(p: Float) = Motion.emphasizedDecelerate.transform(part(p, .3f, .55f))
}

/** The launch screen's background in the current theme, for a window's title bar to match while it is up. */
@Composable
fun launchSplashColor(): Color = LocalTones.current.sky[1]

/** The app icon's tile: white, in either theme, as in the launcher (ic_launcher_background). */
internal val AppIconTile = Color.White
/** The mark on the app icon: cobalt blue (ic_launcher_foreground). */
internal val AppIconMark = Color(0xFF2F5FD0)

package app.lockon

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import app.lockon.ui.theme.Oklch
import app.lockon.ui.theme.contrast
import app.lockon.ui.theme.cardColor
import app.lockon.ui.theme.CardMarkInk
import app.lockon.ui.theme.cardMarkFill
import app.lockon.ui.theme.readableInk
import app.lockon.model.CardColor
import app.lockon.data.ColorStyle
import app.lockon.ui.theme.DarkColors
import app.lockon.ui.theme.LightColors
import app.lockon.ui.theme.materialTones
import app.lockon.ui.theme.materialYouScheme
import app.lockon.ui.theme.pureBlack
import app.lockon.ui.theme.usableSeed
import app.lockon.ui.theme.ThemeColorPresets
import app.lockon.ui.theme.themeColor
import app.lockon.data.hexRgb
import app.lockon.data.parseHexRgb
import kotlin.math.PI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Material You colours stay readable whatever the accent and style, and keep their fixed meanings (UX rules V3, V3a, V6). */
class SystemColorsTest {
    private val darkScheme = DarkColors
    private val lightScheme = LightColors
    private val seeds = (0 until 24).flatMap { step ->
        val h = (step * 15) * PI.toFloat() / 180f
        listOf(Oklch(0.6f, 0.15f, h).toColor(), Oklch(0.8f, 0.17f, h).toColor(), Oklch(0.4f, 0.08f, h).toColor())
    } + listOf(Color(0xFF0078D4), Color(0xFFFFC600), Color(0xFF62BA46), Color(0xFFF74F9E)) +
        // The ready-made theme colours, and a grey one typed in, which Settings takes though an accent that grey is passed over.
        ThemeColorPresets.map { themeColor(it.second) } + listOf(Color(0xFF808080), Color.Black, Color.White)

    /** A theme colour is kept as six hex digits, typed with or without a #. */
    @Test
    fun themeColorsReadAsHex() {
        assertEquals(0x6750A4, parseHexRgb("#6750a4"))
        assertEquals(0x6750A4, parseHexRgb("6750A4"))
        assertEquals("0061A4", hexRgb(0x0061A4))
        for (bad in listOf(null, "", "#6750A", "6750A4F", "#GG50A4")) assertEquals(null, parseHexRgb(bad), "$bad")
    }

    @Test
    fun tintedControlsKeepTextAndIconsReadable() {
        fun check(ink: Color, fill: Color, minimum: Float = 4.5f) {
            val actual = readableInk(ink, fill, minimum)
            assertTrue(contrast(actual, fill) >= minimum, "$actual on $fill")
            if (ink.alpha == 1f && contrast(ink, fill) >= minimum) assertEquals(ink, actual)
        }
        fun controls(c: androidx.compose.material3.ColorScheme) {
            val panel = c.surfaceContainerHigh
            check(c.onPrimary, c.primary)
            check(c.onError, c.error)
            check(c.onSecondaryContainer, c.secondaryContainer)
            check(c.outline, c.onSurface.copy(alpha = 0.06f).compositeOver(panel))
            for (alpha in listOf(0.10f, 0.13f, 0.14f, 0.18f, 0.20f, 0.24f)) {
                for (tone in listOf(c.primary, c.error)) {
                    check(tone, tone.copy(alpha = alpha).compositeOver(panel))
                    check(tone, c.onSurface.copy(alpha = alpha).compositeOver(panel))
                }
            }
            val plate = c.onSurface.copy(alpha = 0.085f).compositeOver(panel)
            check(c.onSurface.copy(alpha = 0.38f), plate, 3f)
            check(c.primary, c.primary.copy(alpha = 0.14f).compositeOver(plate), 3f)
        }
        controls(lightScheme)
        controls(darkScheme)
        for (style in ColorStyle.entries) for (seed in seeds) for (dark in listOf(false, true)) {
            val c = materialYouScheme(seed, dark, style)
            controls(c)
            if (dark) controls(c.pureBlack())
            controls(materialYouScheme(seed, dark, style, contrast = -1f))
        }
    }

    @Test
    fun cardLettersAreReadableOnEverySuit() {
        assertEquals(Color.Black, CardMarkInk)
        for (color in CardColor.entries + null) {
            assertEquals(cardColor(color), cardMarkFill(color, 1f))
            for (step in 0..20) {
                val face = cardMarkFill(color, step / 20f)
                assertTrue(contrast(CardMarkInk, face) >= 4.5f, "$color badge at step $step")
            }
        }
    }

    @Test
    fun textAndActionsStayReadable() {
        for (style in ColorStyle.entries) for (seed in seeds) for (dark in listOf(false, true)) for (black in listOf(false, true)) {
            if (black && !dark) continue
            val c = materialYouScheme(seed, dark, style).let { if (black) it.pureBlack() else it }
            val t = materialTones(c, dark)
            val where = "style=$style seed=${seed.value.toString(16)} dark=$dark black=$black"
            assertTrue(contrast(c.primary, c.onPrimary) >= 4.5f, "$where: action label ${contrast(c.primary, c.onPrimary)}")
            assertTrue(contrast(c.onSurface, c.background) >= 4.5f, "$where: text on the ground")
            assertTrue(contrast(c.onSurfaceVariant, c.surface) >= 4.5f, "$where: secondary text on the ground")
            assertTrue(contrast(c.onSurfaceVariant, t.panelFill.compositeOver(c.background)) >= 4.5f, "$where: secondary text on a panel")
            assertTrue(contrast(t.mutedInk, t.panelStrong) >= 4.5f, "$where: quiet text on the raised step ${contrast(t.mutedInk, t.panelStrong)}")
            assertTrue(contrast(c.primary, t.panelFill.compositeOver(c.background)) >= 3f, "$where: action colour on a panel")
            val ink = t.softThumbInk ?: c.primary
            assertTrue(contrast(ink, t.softThumb) >= 4.5f, "$where: chosen option on its thumb ${contrast(ink, t.softThumb)}")
            assertTrue(contrast(c.onPrimaryContainer, c.primaryContainer) >= 4.5f, "$where: container text")
            assertTrue(contrast(c.onSecondaryContainer, c.secondaryContainer) >= 4.5f, "$where: chip text")
        }
    }

    @Test
    fun lightDeckSurfacesStandOutAndKeepStatusReadable() {
        for (style in ColorStyle.entries) for (seed in seeds) {
            val c = materialYouScheme(seed, dark = false, style = style)
            val tones = materialTones(c, dark = false)
            val where = "style=$style seed=${seed.value.toString(16)}"
            assertTrue(tones.panelStrong.luminance() > tones.sky.first().luminance(), where)
            assertTrue(contrast(c.onSurface, tones.panelStrong) >= 4.5f, "$where deck titles")
            assertTrue(contrast(c.onSurfaceVariant, tones.panelStrong) >= 4.5f, "$where draft counts")
            assertTrue(contrast(c.primary, tones.panelStrong) >= 4.5f, "$where legal status")
        }
    }

    /** Tonal spot, the default, keeps the sky quiet under the cards (UX rules V3, V3a). */
    @Test
    fun theDefaultGroundStaysQuiet() {
        for (style in listOf(ColorStyle.TONAL_SPOT, ColorStyle.NEUTRAL)) for (seed in seeds) for (dark in listOf(false, true)) {
            val c = materialYouScheme(seed, dark, style)
            val t = materialTones(c, dark)
            for (tone in t.sky + listOf(c.background, c.surface)) {
                assertTrue(Oklch.of(tone).c <= 0.035f, "style=$style seed=${seed.value.toString(16)} dark=$dark: ${Oklch.of(tone).c}")
            }
        }
    }

    /** Celebration gold means the same with any accent. */
    @Test
    fun goldStaysGold() {
        for (seed in seeds) for (dark in listOf(false, true)) {
            val own = if (dark) darkScheme else lightScheme
            assertEquals(own.tertiary, materialYouScheme(seed, dark).tertiary)
        }
    }

    /** The system's own scheme is used as it is, unless it is unreadable or another style is chosen. */
    @Test
    fun systemSchemeWinsWhenReadable() {
        val seed = Color(0xFF0078D4)
        val system = materialYouScheme(Color(0xFF62BA46), dark = true)
        assertEquals(system.primary, materialYouScheme(seed, true, system = system).primary)
        assertNotEquals(system.primary, materialYouScheme(seed, true, ColorStyle.VIBRANT, system = system).primary)
        val stale = system.copy(onSurface = system.surface)
        assertEquals(materialYouScheme(seed, true).primary, materialYouScheme(seed, true, system = stale).primary)
        assertEquals(materialYouScheme(seed, true).primary, materialYouScheme(seed, true, system = lightColorScheme()).primary)
    }

    @Test
    fun greyAccentsArePassedOver() {
        assertFalse(usableSeed(Color(0xFF8C8C8C)))
        assertFalse(usableSeed(Color(0xFF6F7377)))
        assertTrue(usableSeed(Color(0xFF0078D4)))
    }

    @Test
    fun oklchRoundTrips() {
        for (seed in seeds) {
            val back = Oklch.of(seed).toColor()
            assertTrue(kotlin.math.abs(back.red - seed.red) < 0.01f && kotlin.math.abs(back.green - seed.green) < 0.01f && kotlin.math.abs(back.blue - seed.blue) < 0.01f)
        }
    }
}

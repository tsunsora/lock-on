package app.lockon.ui.theme

import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.lockon.data.ColorStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontVariation
import app.lockon.model.CardColor
import app.lockon.resources.Res
import app.lockon.resources.quicksand
import app.lockon.ui.components.PressWash
import org.jetbrains.compose.resources.Font

/**
 * Sky and Twilight (UX rule V3): a bright palette after Nintendo's recent menus. Light mode is a pale, quiet
 * sky under calm, solid white panels; dark mode is a deep twilight, never black. The neutrals lean toward the
 * dusk's hue but stay low in colour: at most 0.03 OKLCH chroma at twilight and 0.015 by day. Primary is teal, for actions and the selected
 * state. Secondary is sky blue, for information and charts. Tertiary is soft gold, for celebration:
 * a legal deck, a full gauge, the Lock On moment.
 */
internal val LightColors = lightColorScheme(
    primary = Color(0xFF087581),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC6F1F3),
    onPrimaryContainer = Color(0xFF00373D),
    secondary = Color(0xFF2F6FD6),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE8FF),
    onSecondaryContainer = Color(0xFF0B2A5C),
    tertiary = Color(0xFF9A6200),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE6B0),
    onTertiaryContainer = Color(0xFF3A2500),
    background = Color(0xFFE9F1F7),
    onBackground = Color(0xFF1C2742),
    surface = Color(0xFFF7FBFF),
    onSurface = Color(0xFF1C2742),
    surfaceVariant = Color(0xFFE4EBF2),
    onSurfaceVariant = Color(0xFF4F5B74),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F9FE),
    surfaceContainer = Color(0xFFEDF4FB),
    surfaceContainerHigh = Color(0xFFE8EEF5),
    surfaceContainerHighest = Color(0xFFE0E7EE),
    outline = Color(0xFF7D8BA5),
    outlineVariant = Color(0xFFCFD5DD),
    error = Color(0xFFC62E3D),
    errorContainer = Color(0xFFFFDDE0),
    onErrorContainer = Color(0xFF5A0011),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF5EE0E6),
    onPrimary = Color(0xFF00323A),
    primaryContainer = Color(0xFF0F4E57),
    onPrimaryContainer = Color(0xFFC0F6F8),
    secondary = Color(0xFF93B9FF),
    onSecondary = Color(0xFF0B2A5C),
    secondaryContainer = Color(0xFF29467F),
    onSecondaryContainer = Color(0xFFDCE8FF),
    tertiary = Color(0xFFFFC34D),
    onTertiary = Color(0xFF402A00),
    tertiaryContainer = Color(0xFF5C4100),
    onTertiaryContainer = Color(0xFFFFE6B0),
    background = Color(0xFF1A1F2D),
    onBackground = Color(0xFFEEF2FB),
    surface = Color(0xFF232836),
    onSurface = Color(0xFFEEF2FB),
    surfaceVariant = Color(0xFF393E4D),
    onSurfaceVariant = Color(0xFFB4BDD2),
    surfaceContainerLowest = Color(0xFF171B28),
    surfaceContainerLow = Color(0xFF1E2331),
    surfaceContainer = Color(0xFF232836),
    surfaceContainerHigh = Color(0xFF232836),
    surfaceContainerHighest = Color(0xFF2D3241),
    outline = Color(0xFF9EA9C3),
    outlineVariant = Color(0xFF393E4D),
    error = Color(0xFFFF8E97),
    errorContainer = Color(0xFF6E1222),
    onErrorContainer = Color(0xFFFFDDE0),
)

/** Fixed colours for decoration that reads the same in both themes. */
object SuitColors {
    val armorWhite = Color(0xFFF3F7FC)
    val chestRed = Color(0xFFE5484D)
    /** The one gold, for celebration: a full gauge, a finished sync, the Lock On moment. Text on a day panel uses the darker tertiary. */
    val vFinYellow = Color(0xFFFFC34D)
}

/**
 * Rounded rectangles everywhere (UX rule V1), as in Nintendo's recent menus: panels, tiles and
 * controls. Only the floating navigation keeps pill ends ([pill]).
 */
object LockOnShapes {
    val panel = RoundedCornerShape(22.dp)
    val tile = RoundedCornerShape(16.dp)
    /** Corner radius of [tile], for parts of one that round only some corners. */
    val tileRadius = 16.dp
    val thumb = RoundedCornerShape(8.dp)
    /** The corners of a thumb or button 4 dp inside a [button]-shaped track, so the two curves run parallel. */
    val insetRadius get() = buttonRadius - 4.dp
    val inset get() = RoundedCornerShape(insetRadius)
    /** Corner radius of [button], for controls that draw their own fill. Desktop's controls are shorter, so a little tighter. */
    val buttonRadius = if (app.lockon.platform.isMobile) 14.dp else 12.dp
    /** Buttons, chips, tabs, search fields, icon buttons and stamps. */
    val button = RoundedCornerShape(buttonRadius)
    /** The floating nav pill and its items, and switches. */
    val pill = RoundedCornerShape(percent = 50)
}

/** Charts are one slate ramp (UX rule V3), so a bar never reads as a card colour or an action. */
val ChartSlate = Color(0xFF3F5585)
val ChartSlateTwilight = Color(0xFF66739C)
/** The lighter slate for wins in a win/loss bar at twilight, so wins read against the red of losses. */
val WinSlateTwilight = Color(0xFF97A5CF)

/**
 * Quiet text: a count of 0, Max in a card's name strip, separators in a status line. At twilight it clears
 * 4.5:1 on the highest surface step (#393E4D); by day it clears 4.5:1 on white.
 */
val MutedInkTwilight = Color(0xFF9EA9C3)
val MutedInkDay = Color(0xFF5F6B84)

private val MaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = LockOnShapes.tile,
    large = LockOnShapes.panel,
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Numbers that change while you work (counts, gauges, steppers, analysis figures) use the platform sans with
 * tabular figures, so totals don't jitter while editing (UX rules I1, V2a). Quicksand has no `tnum`, so the
 * family changes too; merged into a Quicksand style it keeps that style's size and weight.
 */
val TabularNumbers = TextStyle(fontFamily = FontFamily.SansSerif, fontFeatureSettings = "tnum")

/**
 * Friendly rounded type in mixed case, like a game's menus (UX rule V2a). Quicksand (SIL OFL,
 * licenses/Quicksand-OFL.txt) sets headings, labels and numbers at one weight, 600; body text stays the
 * platform sans at 400 for long-form readability. Size and colour make the hierarchy, not weight.
 */
@OptIn(ExperimentalTextApi::class)
@Composable
private fun lockOnTypography(): Typography {
    val base = Typography()
    val rounded = FontFamily(
        Font(Res.font.quicksand, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    )
    fun TextStyle.game(grow: Float = 0f, tracking: Double = 0.0) =
        copy(fontFamily = rounded, fontWeight = FontWeight.SemiBold, fontSize = (fontSize.value + grow).sp, letterSpacing = tracking.sp)
    // Quicksand's capitals and numbers sit below the middle of its line, which shows in small labels
    // centred in a chip, bar or button. Each size is raised by what it needs to look centred.
    fun TextStyle.raised(by: Float) = copy(baselineShift = BaselineShift(by))
    return base.copy(
        displayLarge = base.displayLarge.game(),
        displayMedium = base.displayMedium.game(),
        displaySmall = base.displaySmall.game(),
        headlineLarge = base.headlineLarge.game(),
        headlineMedium = base.headlineMedium.game(-2f),
        headlineSmall = base.headlineSmall.game(-1f),
        titleLarge = base.titleLarge.game(-1f),
        titleMedium = base.titleMedium.game(),
        titleSmall = base.titleSmall.game(),
        labelLarge = base.labelLarge.game(tracking = 0.2).raised(0.02f),
        labelMedium = base.labelMedium.game(tracking = 0.2).raised(0.05f),
        labelSmall = base.labelSmall.game(tracking = 0.2).raised(0.05f),
        bodyLarge = base.bodyLarge.copy(fontFamily = FontFamily.SansSerif),
        bodyMedium = base.bodyMedium.copy(fontFamily = FontFamily.SansSerif),
        bodySmall = base.bodySmall.copy(fontFamily = FontFamily.SansSerif),
    )
}

/**
 * Lock On's theme: Sky by day and Twilight in the dark, or with a [seed] (the system's accent or a
 * theme colour from Settings, already checked by [themeLook]), Material colours built from it in Material's own way, in [style] (UX rule V3a, [materialYouScheme]).
 * [pureBlack] turns the dark theme's ground black. A [custom] seed, picked in Settings rather than the
 * system's, never takes the system's own scheme.
 */
@Composable
fun LockOnTheme(
    dark: Boolean = isSystemInDarkTheme(),
    seed: Color? = null,
    style: ColorStyle = ColorStyle.TONAL_SPOT,
    pureBlack: Boolean = false,
    custom: Boolean = false,
    content: @Composable () -> Unit,
) {
    val system by SystemAccent.schemes.collectAsState()
    val systemContrast by SystemAccent.contrast.collectAsState()
    val (colors, tones) = remember(dark, seed, style, pureBlack, custom, system, systemContrast) {
        val own = if (custom) null else system?.let { s -> if (dark) s.dark else s.light }
        val built = seed?.let { materialYouScheme(it, dark, style, systemContrast, own) }
        val scheme = (built ?: if (dark) DarkColors else LightColors).let { if (dark && pureBlack) it.pureBlack() else it }
        val tones = if (built != null) materialTones(scheme, dark) else if (dark) TwilightTones else DayTones
        // On black a see-through panel would lose its raised step, so frosted panels and the rail go solid.
        scheme to if (dark && pureBlack) tones.copy(sky = List(3) { Color.Black }, frost = tones.panelFill.copy(alpha = 1f), rail = tones.panelFill.copy(alpha = 1f)) else tones
    }
    MaterialTheme(colorScheme = colors, shapes = MaterialShapes, typography = lockOnTypography()) {
        // Every plain clickable answers with the flat wash (UX rule V5), and Material's own controls show no ripple.
        // The parts the platform would draw in its own colours take the palette's (UX rule K9): selected text
        // is a teal wash with teal handles, as the cursor is teal; scroll bars (ScrollBars.jvm.kt) use the ink and teal.
        CompositionLocalProvider(
            LocalTones provides tones,
            LocalThemeSeed provides seed,
            LocalIndication provides PressWash(colors.onSurface, colors.primary),
            LocalRippleConfiguration provides null,
            LocalTextSelectionColors provides TextSelectionColors(handleColor = colors.primary, backgroundColor = colors.primary.copy(alpha = if (dark) 0.34f else 0.24f)),
            content = content,
        )
    }
}

/** Lock On's theme in the colours a [look] asks for (UX rule V3a). */
@Composable
fun LockOnTheme(dark: Boolean, look: ThemeLook, content: @Composable () -> Unit) =
    LockOnTheme(dark, look.seed, look.style, look.pureBlack, look.custom, content)

/** Accent for a card color, readable on both themes as a badge background with [onCardColor] text. */
fun cardColor(color: CardColor?): Color = when (color) {
    CardColor.BLUE -> Color(0xFF3B7BE8)
    CardColor.GREEN -> Color(0xFF2E9E5B)
    CardColor.RED -> Color(0xFFD9443B)
    CardColor.WHITE -> Color(0xFFD9DDE6)
    CardColor.PURPLE -> Color(0xFF8E5BD6)
    null -> Color(0xFF7A8296)
}

fun onCardColor(color: CardColor?): Color = if (color == CardColor.WHITE) Color(0xFF1A1F2B) else Color.White

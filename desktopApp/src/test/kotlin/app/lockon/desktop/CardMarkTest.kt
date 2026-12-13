package app.lockon.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.lockon.model.CardColor
import app.lockon.ui.components.ColorOrbToggle
import app.lockon.ui.components.ColorPips
import app.lockon.ui.components.CostOrb
import app.lockon.ui.components.previewPhoneControls
import app.lockon.ui.theme.LockOnTheme
import app.lockon.ui.theme.cardColor
import app.lockon.ui.theme.contrast
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertTrue

class CardMarkTest {
    @Test fun everyInitialAndCostUsesBlackInkEvenWhenFiltered() {
        val previous = previewPhoneControls
        try {
            for (phone in listOf(false, true)) for (theme in listOf("day", "night", "black")) for (scale in listOf(1f, 2f)) {
                previewPhoneControls = phone
                val step = 96 // 48 dp at 2x
                val radii = listOf(17, 22, if (phone) 28 else 24, if (phone) 28 else 24, 24, 32)
                ImageComposeScene(step * CardColor.entries.size, step * radii.size, Density(2f, scale)) {
                    LockOnTheme(dark = theme != "day", pureBlack = theme == "black", seed = Color(0xFF0078D4)) {
                        Column {
                            radii.forEachIndexed { index, size ->
                                Row {
                                    for (suit in CardColor.entries) {
                                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                            when (index) {
                                                0, 1 -> ColorPips(listOf(suit), size = size.dp)
                                                2, 3 -> ColorOrbToggle(suit, selected = index == 2, target = 48.dp) {}
                                                else -> CostOrb(if (index == 4) 4 else 12, suit, size.dp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }.use { scene ->
                    scene.render().use { image ->
                        Bitmap.makeFromImage(image).use { pixels ->
                            radii.forEachIndexed { row, radius ->
                                for (suit in CardColor.entries) {
                                    val x = step * suit.ordinal + step / 2
                                    val y = step * row + step / 2
                                    val fill = Color(pixels.getColor(x, y - radius + 4))
                                    val where = "$theme phone=$phone scale=$scale $suit row=$row"
                                    if (row != 3) assertTrue(fill == cardColor(suit), "Wrong fill at $where")
                                    // Inspect the glyph itself. Contrast alone once let a white P pass.
                                    var darkest = fill
                                    for (dy in -radius..radius) for (dx in -radius..radius) {
                                        if (dx * dx + dy * dy > (radius - 3) * (radius - 3)) continue
                                        val pixel = Color(pixels.getColor(x + dx, y + dy))
                                        if (pixel.luminance() < darkest.luminance()) darkest = pixel
                                    }
                                    assertTrue(darkest.luminance() < 0.01f && contrast(darkest, fill) >= 4.5f,
                                        "Expected black ink at $where, got $darkest on $fill")
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            previewPhoneControls = previous
        }
    }
}

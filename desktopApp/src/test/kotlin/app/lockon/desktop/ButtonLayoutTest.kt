package app.lockon.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.width
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import app.lockon.ui.components.GameButton
import app.lockon.ui.components.LocalNavClearance
import app.lockon.ui.decks.SampleHandPanel
import app.lockon.model.DeckEntry
import app.lockon.model.DeckSnapshot
import app.lockon.ui.components.GameButtonStyle
import app.lockon.ui.components.LineIcons
import app.lockon.ui.components.previewPhoneControls
import app.lockon.ui.theme.LockOnTheme
import app.lockon.ui.theme.contrast
import org.jetbrains.skia.Bitmap
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class ButtonLayoutTest {
    @Test
    fun allThreeHandActionsStayClearOfNavigation() {
        val previous = previewPhoneControls
        val deck = DeckSnapshot(name = "Test", entries = (1..12).map { DeckEntry("card-$it", 4) })
        previewPhoneControls = true
        try {
            // Slim bar, labelled bar and labelled bar with a system gesture area.
            for ((width, height, nav) in listOf(Triple(320, 480, 56), Triple(400, 680, 64), Triple(360, 540, 88))) {
                ImageComposeScene(width, height, Density(1f, if (width == 320) 1.5f else 1.15f)) {
                    LockOnTheme(dark = width != 320) {
                        CompositionLocalProvider(LocalNavClearance provides nav.dp) {
                            SampleHandPanel(deck, emptyMap(), Modifier.fillMaxSize())
                        }
                    }
                }.use { scene ->
                    Bitmap.makeFromImage(scene.render()).use { image ->
                        val barTop = height - nav
                        // The scene has a transparent ground, so these are the actual painted edges.
                        for (x in listOf(width / 5, width / 2, width * 4 / 5)) {
                            val bottom = (barTop - 1 downTo 0).first { y -> image.getColor(x, y) ushr 24 != 0 }
                            val top = (bottom downTo 0).first { y -> image.getColor(x, y) ushr 24 == 0 } + 1
                            val gap = barTop - bottom - 1
                            assertTrue(gap == 24, "Expected 24 dp below action at x=$x, got $gap")
                            assertTrue(bottom - top + 1 == 48, "Action clipped or label wrapped at x=$x")
                            assertTrue((top - 12 until top).all { y -> image.getColor(x, y) ushr 24 == 0 },
                                "Cards crowd the action at x=$x")
                        }
                    }
                }
            }
        } finally {
            previewPhoneControls = previous
        }
    }

    @Test
    fun compactControlsKeepTheirHeightAndLabelContrast() {
        val previous = previewPhoneControls
        try {
            for (phone in listOf(true, false)) for (dark in listOf(true, false)) {
                previewPhoneControls = phone
                val heights = IntArray(4)
                fun button(index: Int) = Modifier.width(144.dp).onSizeChanged { heights[index] = it.height }
                ImageComposeScene(288, 512, Density(2f, 1.15f)) {
                    LockOnTheme(dark) {
                        Column {
                            GameButton("Confirm", {}, button(0), compact = true, tone = Color.Yellow, onTone = Color.White)
                            GameButton("Cancel", {}, button(1), compact = true, style = GameButtonStyle.SECONDARY)
                            GameButton("Clear", {}, button(2), compact = true, enabled = false)
                            GameButton("Keep as a version", {}, button(3), compact = true, trailingIcon = LineIcons.Chevd)
                        }
                    }
                }.use { scene ->
                    val image = scene.render()
                    val minimum = if (phone) 96 else 80
                    assertTrue(heights.all { it >= minimum }, "Control heights ${heights.toList()}")
                    assertTrue(heights.last() > minimum, "The wrapped label needs vertical padding")
                    Bitmap.makeFromImage(image).use { pixels ->
                        var top = 0
                        for (row in 0..2) {
                            // Sample the flat fill and the most opaque part of the label, away from rounded edges.
                            val fill = Color(pixels.getColor(144, top + 6))
                            val middle = top + heights[row] / 2
                            val ratio = (middle - 12..middle + 12).maxOf { y ->
                                (50..238).maxOf { x -> contrast(Color(pixels.getColor(x, y)), fill) }
                            }
                            assertTrue(ratio >= 4.5f, "Row $row, phone=$phone dark=$dark contrast=$ratio")
                            top += heights[row]
                        }
                    }
                }
            }
        } finally {
            previewPhoneControls = previous
        }
    }
}

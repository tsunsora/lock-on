package app.lockon.desktop

import androidx.compose.foundation.layout.Column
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

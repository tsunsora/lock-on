package app.lockon

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.lockon.ui.components.actionInsets
import kotlin.test.Test
import kotlin.test.assertEquals

class ActionInsetsTest {
    @Test fun keyboardReplacesTheNavigationClearanceAsItOpens() {
        for (density in listOf(Density(1f), Density(1.5f), Density(3f))) {
            for (nav in listOf(56, 64, 88)) {
                for (height in listOf(0, 48, 96, 240, 320)) {
                    val insets = actionInsets(nav.dp, WindowInsets(bottom = height.dp))
                    val expected = maxOf(nav + 24, height + 12)
                    assertEquals(with(density) { expected.dp.roundToPx() }, insets.getBottom(density))
                }
            }
        }
    }
}

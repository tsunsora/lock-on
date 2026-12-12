package app.lockon

import app.lockon.data.EditorBarOrder
import app.lockon.data.EditorMoreItem
import app.lockon.ui.decks.EditorNavigation
import kotlin.test.Test
import kotlin.test.assertEquals

class EditorNavigationTest {
    @Test fun everyLayoutExposesEachEnabledSectionOnceAndNeverShowsAnEmptyMenu() {
        val items = EditorMoreItem.entries
        for (order in EditorBarOrder.entries) for (extras in listOf(true, false)) {
            for (mask in 0 until (1 shl items.size)) {
                val hidden = items.filter { mask and (1 shl it.ordinal) != 0 }.toSet()
                val nav = EditorNavigation(order, hidden, extras)
                val visible = listOf(0, 1) + (items - hidden).map { it.tab }
                assertEquals(visible.sorted(), (nav.slots.filterNotNull() + nav.menu.map { it.tab }).sorted())
                assertEquals(if (nav.menu.isEmpty()) 0 else 1, nav.slots.count { it == null })
                assertEquals((0..7).toList(), nav.pages.sorted())
                for (tab in visible) assertEquals(tab.takeIf { it in nav.slots }, nav.slots[nav.button(tab)])
            }
        }
    }
}

package app.lockon

import app.lockon.model.Card
import app.lockon.model.CardColor
import app.lockon.model.CardQuery
import app.lockon.model.CardSort
import app.lockon.model.CardType
import app.lockon.ui.cards.CardLists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CardListsTest {
    private val blue = setOf(CardColor.BLUE)
    private val cards = listOf(
        Card("GD02-005", "Alpha", CardType.UNIT, blue.toList(), level = 4, setCode = "Reprint"),
        Card("GD01-003", "beta", CardType.PILOT, listOf(CardColor.BLUE, CardColor.RED), level = 1, setCode = "GD01"),
        Card("GD02-001", "alpha", CardType.COMMAND, setCode = "GD02"),
        Card("ZZ99-001", "New set", CardType.BASE, setCode = "ZZ99"),
        Card("T-003", "Token", CardType.UNIT_TOKEN, setCode = "T"),
        Card("R-001", "Resource", CardType.RESOURCE, setCode = "R"),
    ).associateBy { it.cardNumber }
    private val lists = CardLists(cards)

    @Test fun allOrdersAgreeWithTheOriginalComparatorsAndReuseResults() {
        for (sort in CardSort.entries) {
            val result = lists.browser.results(sort, CardQuery(), null)
            assertEquals(cards.values.sortedWith(sort.comparator), result)
            assertSame(result, lists.browser.results(sort, CardQuery("  "), null))
        }
    }

    @Test fun filtersAreLocalToTheEditorAndRespectColorlessCards() {
        val list = lists.addable
        val all = list.results(CardSort.NUMBER, CardQuery(), null)
        assertEquals(4, all.size)
        assertEquals(listOf("GD02-001", "GD02-005"),
            list.results(CardSort.NUMBER, CardQuery("a"), blue).map { it.cardNumber })
        assertSame(all, list.results(CardSort.NUMBER, CardQuery(), null))
        assertEquals(listOf(1, 2, 3, 4), list.levels)
        assertTrue(list.aps.isEmpty())
        assertTrue("Reprint" in list.sets)
        assertTrue(list.types.none { it.isResource || it.isToken })
    }

    @Test fun replacingTheCatalogReplacesCachedCardsAndFilterRanges() {
        val replacement = lists.first!!.copy(name = "Updated", level = 7)
        val updated = CardLists(mapOf(replacement.cardNumber to replacement))
        assertEquals(listOf(replacement), updated.addable.results(CardSort.NUMBER, CardQuery(), null))
        assertEquals(listOf(7), updated.addable.levels)
    }
}

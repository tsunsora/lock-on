package app.lockon

import app.lockon.model.Card
import app.lockon.model.CardType
import app.lockon.model.DeckEntry
import app.lockon.model.DeckSection
import app.lockon.model.DeckSnapshot
import app.lockon.ui.decks.deckCover
import app.lockon.ui.decks.deckPreview
import app.lockon.ui.decks.matchesSearch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeckPreviewTest {
    private val cards = listOf(
        Card("A-01", "Alpha", CardType.PILOT, setCode = "A"),
        Card("A-02", "Beta", CardType.UNIT, level = 2, setCode = "A"),
        Card("A-03", "Gamma", CardType.UNIT, level = 3, setCode = "A"),
        Card("A-04", "Delta", CardType.UNIT, level = 8, setCode = "A"),
        Card("A-05", "Epsilon", CardType.UNIT, level = 9, setCode = "A"),
    ).associateBy { it.cardNumber }
    private val deck = DeckSnapshot("Locals", entries = listOf(
        DeckEntry("A-01", 1, printingId = "special"),
        DeckEntry("A-02", 1),
        DeckEntry("A-03", 2), DeckEntry("A-03", 2),
        DeckEntry("A-04", 1, DeckSection.SIDE),
        DeckEntry("MISSING", 1),
    ))

    @Test fun coverLeadsAndOtherSlotsUseDistinctMainCards() {
        val chosen = deck.copy(coverCard = "A-01")
        val fan = deckPreview(chosen, cards)
        assertEquals(listOf("A-01", "A-03", "A-02"), fan.map { it.first.cardNumber })
        assertEquals("special", fan.first().second)
        assertEquals(deckCover(chosen, cards)?.card, fan.first().first)
        assertEquals(listOf("A-03", "A-02", "A-01"),
            deckPreview(deck.copy(coverCard = "MISSING"), cards).map { it.first.cardNumber })
        assertTrue(deckPreview(deck, emptyMap()).isEmpty())
    }

    @Test fun searchIncludesSideCardsAndWorksWithoutCatalog() {
        assertTrue(deck.matchesSearch("", cards))
        assertTrue(deck.matchesSearch("LOC", cards))
        assertTrue(deck.matchesSearch("gAMM", cards))
        assertTrue(deck.matchesSearch("delta", cards))
        assertTrue(deck.matchesSearch("a-04", emptyMap()))
        assertTrue(deck.matchesSearch("missing", cards))
        assertFalse(deck.matchesSearch("Epsilon", cards))
    }
}

package app.lockon

import app.lockon.model.DeckSnapshot
import app.lockon.model.DeckSummary
import app.lockon.model.MatchRecord
import app.lockon.model.MatchResult
import app.lockon.ui.decks.DeckSort
import kotlin.test.Test
import kotlin.test.assertEquals

class DeckSortTest {
    @Test fun winRateReadsEachGameOnceAndKeepsTiesStable() {
        var reads = 0
        fun deck(name: String, vararg results: MatchResult): DeckSummary {
            val games = object : AbstractList<MatchRecord>() {
                override val size = results.size
                override fun get(index: Int): MatchRecord {
                    reads++
                    return MatchRecord(index.toString(), 0, results[index])
                }
            }
            return DeckSummary(name, DeckSnapshot(name, matches = games), "head", false, 0L)
        }
        val decks = listOf(
            deck("Unplayed"), deck("Zulu", MatchResult.WIN, MatchResult.DRAW), deck("Zero", MatchResult.LOSS),
            deck("Perfect", MatchResult.WIN), deck("alpha", MatchResult.LOSS, MatchResult.WIN),
        )
        assertEquals(listOf("Perfect", "Zulu", "alpha", "Zero", "Unplayed"), DeckSort.WIN_RATE.sorted(decks).map { it.deckId })
        assertEquals(6, reads)
        assertEquals(listOf("alpha", "Perfect", "Unplayed", "Zero", "Zulu"), DeckSort.NAME.sorted(decks).map { it.deckId })
    }
}

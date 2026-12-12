package app.lockon.ui.cards

import app.lockon.model.Card
import app.lockon.model.CardColor
import app.lockon.model.CardQuery
import app.lockon.model.CardSort
import app.lockon.model.CardType
import app.lockon.model.ReleaseOrder

/** One per installed catalog. All open editors share the same addable cards and sort orders. */
internal class CardLists(val cards: Map<String, Card>) {
    val browser by lazy { CardList(cards.values) }
    val addable by lazy { CardList(cards.values.filter { !it.type.isResource && !it.type.isToken }) }
    val first by lazy { cards.values.minByOrNull { it.cardNumber } }
}

internal class CardList(private val cards: Collection<Card>) {
    // Bound the cache to the available sorts. Queries and deck-specific colors stay in the panel.
    private val orders = CardSort.entries.map { sort -> lazy { sorted(sort) } }

    private fun sorted(sort: CardSort): List<Card> = when (sort) {
        CardSort.NUMBER, CardSort.NEWEST -> {
            // Compare release dates once per set and keep the numbers ascending within each set.
            val order = if (sort == CardSort.NUMBER) ReleaseOrder.comparator else ReleaseOrder.newestFirst
            cards.groupBy { ReleaseOrder.setCode(it.cardNumber) }.entries.sortedWith(compareBy(order) { it.key })
                .flatMap { it.value.sortedBy(Card::cardNumber) }
        }
        CardSort.NAME -> cards.map { it.name.lowercase() to it }.sortedBy { it.first }.map { it.second }
        else -> cards.sortedWith(sort.comparator)
    }

    fun results(sort: CardSort, query: CardQuery, colors: Set<CardColor>?): List<Card> {
        val ordered = orders[sort.ordinal].value
        if (query.isEmpty && colors == null) return ordered
        return ordered.filter { card ->
            (colors == null || card.colors.all { it in colors }) && query.matches(card)
        }
    }

    val types by lazy { CardType.entries.filter { type -> cards.any { it.type == type } } }
    val sets by lazy { cards.mapTo(mutableSetOf()) { it.setCode }.sortedWith(ReleaseOrder.newestFirst) }
    val levels by lazy { span(Card::level) }
    val costs by lazy { span(Card::cost) }
    val aps by lazy { span(Card::ap) }
    val hps by lazy { span(Card::hp) }

    // Include every intermediate value so a drag across the filter strip never skips a number.
    private inline fun span(value: (Card) -> Int?): List<Int> {
        var min = Int.MAX_VALUE
        var max = Int.MIN_VALUE
        for (card in cards) {
            val n = value(card) ?: continue
            min = minOf(min, n)
            max = maxOf(max, n)
        }
        return (min..max).toList()
    }
}

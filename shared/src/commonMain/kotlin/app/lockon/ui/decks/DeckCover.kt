package app.lockon.ui.decks

import app.lockon.model.Card
import app.lockon.model.CardType
import app.lockon.model.DeckEntry
import app.lockon.model.DeckSection
import app.lockon.model.DeckSnapshot

/** A deck's cover: a card plus the printing to show it in. */
data class DeckCover(val card: Card, val printingId: String?)

/** The deck's main cards the catalog knows, most notable first: Units by highest level. */
private fun notableEntries(deck: DeckSnapshot, cards: Map<String, Card>): List<DeckEntry> =
    deck.entries.filter { it.section == DeckSection.MAIN && it.cardNumber in cards }
        .sortedWith(
            compareByDescending<DeckEntry> { cards.getValue(it.cardNumber).type == CardType.UNIT }
                .thenByDescending { cards.getValue(it.cardNumber).level ?: 0 }
                .thenBy { it.cardNumber },
        )

/**
 * The card a deck is recognised by: the cover someone picked, or else its highest-level Unit.
 * A picked cover that has left the catalog falls back the same way.
 */
fun deckCover(deck: DeckSnapshot, cards: Map<String, Card>): DeckCover? {
    deck.coverCard?.let { number ->
        val card = cards[number] ?: return@let
        return DeckCover(card, deck.entries.firstOrNull { it.cardNumber == number && it.printingId != null }?.printingId)
    }
    val entry = notableEntries(deck, cards).firstOrNull() ?: return null
    return DeckCover(cards.getValue(entry.cardNumber), entry.printingId)
}

/** Keep a chosen printing in front, with two different main-deck cards behind it. */
internal fun deckPreview(deck: DeckSnapshot, cards: Map<String, Card>): List<Pair<Card, String?>> {
    val ranked = notableEntries(deck, cards)
    val lead = deck.coverCard?.let(cards::get)
    return buildList {
        if (lead != null) add(lead to deck.entries.firstOrNull { it.cardNumber == lead.cardNumber && it.printingId != null }?.printingId)
        for (entry in ranked) {
            if (none { it.first.cardNumber == entry.cardNumber }) add(cards.getValue(entry.cardNumber) to entry.printingId)
            if (size == 3) break
        }
    }
}

internal fun DeckSnapshot.matchesSearch(query: String, cards: Map<String, Card>): Boolean =
    query.isEmpty() || name.contains(query, ignoreCase = true) || entries.any { entry ->
        entry.cardNumber.contains(query, ignoreCase = true) ||
            cards[entry.cardNumber]?.name?.contains(query, ignoreCase = true) == true
    }

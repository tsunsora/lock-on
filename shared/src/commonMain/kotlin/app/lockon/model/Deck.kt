package app.lockon.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class DeckSection(val label: String) {
    MAIN("Main deck"),
    RESOURCE("Resource deck"),
    /**
     * Cards kept beside the deck. Never counted toward deck size, colors or legality. Stored and
     * synced under its old name, so decks from before the side deck keep those cards.
     */
    @SerialName("CONSIDERING")
    SIDE("Side deck");

    /** The name kept in the database, unchanged from before the rename. */
    val storedName: String get() = if (this == SIDE) "CONSIDERING" else name

    companion object {
        /** Reads a stored section name, including the side deck's old name. */
        fun fromStored(name: String) = if (name == "CONSIDERING") SIDE else valueOf(name)

        /** Where a card is played: resources in the resource deck, everything else in the main deck. */
        fun playedIn(card: Card) = if (card.type.isResource) RESOURCE else MAIN
    }
}

@Serializable
data class DeckEntry(
    val cardNumber: String,
    val quantity: Int,
    val section: DeckSection = DeckSection.MAIN,
    /** Preferred artwork. Copy limits ignore this and count by [cardNumber]. */
    val printingId: String? = null,
)

/**
 * The full content of one deck at one revision. Revisions store snapshots rather than diffs so a
 * device can always rebuild a deck from a single record, whatever it missed in between.
 */
@Serializable
data class DeckSnapshot(
    val name: String,
    val notes: String = "",
    val format: String = DEFAULT_FORMAT,
    val tags: List<String> = emptyList(),
    val entries: List<DeckEntry> = emptyList(),
    /** The library folder the deck sits in, or null for none. Folders exist only as these names. */
    val folder: String? = null,
    /** Card number shown as the deck's cover. Null picks the highest-level Unit. */
    val coverCard: String? = null,
    /** Games played with this deck, oldest first. */
    val matches: List<MatchRecord> = emptyList(),
    /** True for the synced deletion record that keeps an older device from restoring the deck. */
    val deleted: Boolean = false,
) {
    fun count(section: DeckSection): Int = entries.sumOf { if (it.section == section) it.quantity else 0 }

    fun quantityOf(cardNumber: String, section: DeckSection): Int =
        entries.sumOf { if (it.cardNumber == cardNumber && it.section == section) it.quantity else 0 }

    /** Sets the total for a card in a section, keeping its preferred printing. Zero removes it. */
    fun withQuantity(cardNumber: String, section: DeckSection, quantity: Int, printingId: String? = null): DeckSnapshot {
        val existing = entries.firstOrNull { it.cardNumber == cardNumber && it.section == section }
        val others = entries.filterNot { it.cardNumber == cardNumber && it.section == section }
        val updated = if (quantity <= 0) others else {
            others + DeckEntry(cardNumber, quantity, section, printingId ?: existing?.printingId)
        }
        return copy(entries = updated.sortedWith(compareBy({ it.section }, { it.cardNumber })))
    }

    /**
     * Adds [delta] copies of a card to a section, or takes them away when negative. Adding stops at
     * [limit], the card's copy limit in that section (null for none). A section already past its limit
     * is left as it is: it can lose copies but gains none, and nothing is taken away to fit.
     */
    fun adjusted(cardNumber: String, section: DeckSection, delta: Int, limit: Int? = null): DeckSnapshot {
        val now = quantityOf(cardNumber, section)
        val wanted = if (delta > 0 && limit != null) minOf(now + delta, maxOf(now, limit)) else now + delta
        val next = wanted.coerceAtLeast(0)
        return if (next == now) this else withQuantity(cardNumber, section, next)
    }

    /**
     * Moves up to [copies] of a card between sections, keeping its preferred printing. With a [limit],
     * no more move than [to] has room for under it.
     */
    fun move(cardNumber: String, from: DeckSection, to: DeckSection, copies: Int = 1, limit: Int? = null): DeckSnapshot {
        val available = quantityOf(cardNumber, from)
        val room = limit?.let { (it - quantityOf(cardNumber, to)).coerceAtLeast(0) } ?: Int.MAX_VALUE
        val moving = copies.coerceAtMost(available).coerceAtMost(room)
        if (moving <= 0 || from == to) return this
        val printing = entries.firstOrNull { it.cardNumber == cardNumber && it.section == from }?.printingId
        return withQuantity(cardNumber, from, available - moving)
            .withQuantity(cardNumber, to, quantityOf(cardNumber, to) + moving, printing)
    }

    companion object {
        const val DEFAULT_FORMAT = "standard"
    }
}

@Serializable
enum class MatchResult(val label: String) { WIN("Win"), LOSS("Loss"), DRAW("Draw") }

/** One logged game. [id] lets versions from two devices be merged without duplicates. */
@Serializable
data class MatchRecord(
    val id: String,
    val playedAt: Long,
    val result: MatchResult,
    /** Free text such as "Blue-White Wing"; suggestions come from earlier entries. */
    val opponent: String = "",
    /** True when this deck went first, false second, null when not recorded. */
    val wentFirst: Boolean? = null,
    val notes: String = "",
)

/** A deck as the library shows it: the current snapshot plus its sync state. */
data class DeckSummary(
    val deckId: String,
    val snapshot: DeckSnapshot,
    val headRevisionId: String,
    val hasConflict: Boolean,
    val updatedAt: Long,
)

/** One side of a conflict: a head revision that no other revision has superseded. */
data class DeckVersion(
    val revisionId: String,
    val originDeviceId: String,
    val createdAt: Long,
    val snapshot: DeckSnapshot,
)

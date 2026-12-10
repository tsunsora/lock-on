package app.lockon

import androidx.room.Room
import app.lockon.data.SettingsRepository
import app.lockon.data.db.LockOnDatabase
import app.lockon.ui.AppState
import app.lockon.ui.MAX_DECK_TABS
import app.lockon.ui.Screen
import app.lockon.ui.Tab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Desktop's deck tabs (UX rule N6). */
class DeckTabsTest {
    private fun state(vararg open: String, tabs: Boolean = true) = AppState(CoroutineScope(Dispatchers.Default), keepsTabs = tabs).apply {
        open.forEach { open(Screen.DeckEditor(it)); goBack() }
    }
    private val AppState.shown get() = (current as? Screen.DeckEditor)?.deckId

    @Test
    fun decksOpenedFromHomeLineUpInOrder() {
        val state = state("a", "b", "c")
        assertEquals(listOf("a", "b", "c"), state.deckTabs.toList())
        assertNull(state.current)
    }

    @Test
    fun aDeckOpenedFromAnotherLandsBesideIt() {
        val state = state("a", "b", "c")
        state.showTab("a")
        state.open(Screen.DeckEditor("d"))
        assertEquals(listOf("a", "d", "b", "c"), state.deckTabs.toList())
        assertEquals("d", state.shown)
        // One deck shows at a time, so back goes Home rather than to the deck it was opened from.
        state.goBack()
        assertNull(state.current)
    }

    @Test
    fun openingAnOpenDeckShowsItsTabAfresh() {
        val state = state("a", "b")
        state.open(Screen.DeckEditor("a"))
        assertEquals(listOf("a", "b"), state.deckTabs.toList())
        assertEquals<Screen?>(Screen.DeckEditor("a"), state.current)
    }

    @Test
    fun pastTheLimitTheOldestOtherTabCloses() {
        val state = state(*Array(MAX_DECK_TABS) { "d$it" })
        state.showTab("d0")
        state.open(Screen.DeckEditor("new"))
        assertEquals(MAX_DECK_TABS, state.deckTabs.size)
        assertEquals(listOf("d0", "new", "d2"), state.deckTabs.take(3))
    }

    @Test
    fun switchingKeepsItsPlaceAndLeavesForHome() {
        val state = state("a", "b")
        state.select(Tab.CARDS)
        state.showTab("b")
        assertEquals<Screen?>(Screen.DeckEditor("b", keepPlace = true), state.current)
        state.goBack()
        assertNull(state.current)
        assertEquals(Tab.DECKS, state.tab)
        assertEquals(listOf("a", "b"), state.deckTabs.toList())
    }

    @Test
    fun closingShowsTheRightNeighbourThenTheLeftThenHome() {
        val state = state("a", "b", "c")
        state.showTab("b")
        state.closeTab("b")
        assertEquals("c", state.shown)
        state.closeTab("c")
        assertEquals("a", state.shown)
        state.closeTab("a")
        assertNull(state.current)
        assertTrue(state.deckTabs.isEmpty())
    }

    @Test
    fun closingAnotherTabChangesNothingElse() {
        val state = state("a", "b")
        state.showTab("a")
        state.closeTab("b")
        assertEquals("a", state.shown)
        state.select(Tab.SETTINGS)
        state.closeTab("a")
        assertEquals(Tab.SETTINGS, state.tab)
    }

    @Test
    fun cyclingGoesRoundHomeAndTheTabs() {
        val state = state("a", "b")
        val seen = List(4) { state.cycleTabs(1); state.shown }
        assertEquals(listOf("a", "b", null, "a"), seen)
        state.cycleTabs(-1)
        state.cycleTabs(-1)
        assertEquals("b", state.shown)
        // Cards counts as Home.
        state.select(Tab.CARDS)
        state.cycleTabs(1)
        assertEquals("a", state.shown)
    }

    @Test
    fun aDeletedDecksTabCloses() {
        val state = state("a", "b", "c")
        state.showTab("b")
        state.dropTabs(setOf("a", "b"), show = true)
        assertEquals(listOf("c"), state.deckTabs.toList())
        assertEquals("c", state.shown)
    }

    @Test
    fun whereTabsDontShowADeletedDeckStaysOnScreen() {
        val state = state("a", "b")
        state.showTab("a")
        state.dropTabs(setOf("a"), show = false)
        assertEquals(listOf("b"), state.deckTabs.toList())
        assertEquals("a", state.shown)
    }

    @Test
    fun aComparisonBelongsToTheDeckUnderIt() {
        val state = state("a", "b")
        state.showTab("a")
        state.open(Screen.Conflict("a"))
        assertEquals("a", state.openDeckId)
        state.closeTab("a")
        assertEquals("b", state.shown)
    }

    @Test
    fun phonesKeepNoTabs() {
        val state = state("a", tabs = false)
        state.restoreTabs(listOf("b"))
        assertTrue(state.deckTabs.isEmpty())
        state.open(Screen.DeckEditor("a"))
        state.open(Screen.DeckEditor("a"))
        assertEquals(2, state.stack.size)
    }

    @Test
    fun openTabsComeBackAtTheNextLaunch() = runTest {
        val db = LockOnDatabase.build(Room.inMemoryDatabaseBuilder<LockOnDatabase>())
        SettingsRepository(db.metaDao()).setDeckTabs(listOf("a", "b"))
        val settings = SettingsRepository(db.metaDao()).apply { load() }
        val state = state()
        state.restoreTabs(settings.deckTabs.value)
        assertEquals(listOf("a", "b"), state.deckTabs.toList())
        assertNull(state.current)
        settings.setDeckTabs(emptyList())
        assertEquals(emptyList(), SettingsRepository(db.metaDao()).apply { load() }.deckTabs.value)
    }
}

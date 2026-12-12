package app.lockon.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import androidx.room.Room
import app.lockon.AppContainer
import app.lockon.data.EditorBarOrder
import app.lockon.data.db.LockOnDatabase
import app.lockon.model.DeckSnapshot
import app.lockon.platform.FileBridge
import app.lockon.sync.ClientSyncController
import app.lockon.ui.AppState
import app.lockon.ui.LockOnApp
import app.lockon.ui.Screen
import app.lockon.ui.Tab
import app.lockon.ui.components.previewPhoneControls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Bitmap
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Drags a deck box onto a folder in the desktop rail with the mouse, and checks the deck moved. */
@OptIn(ExperimentalComposeUiApi::class)
class DeckDragTest {
    private val out = File("build/screenshots").apply { mkdirs() }
    private val container = runBlocking {
        AppContainer.create(LockOnDatabase.build(Room.inMemoryDatabaseBuilder<LockOnDatabase>()), "Test Desktop").apply { settings.setWelcomed() }
    }
    private val beta = runBlocking {
        container.decks.create(DeckSnapshot(name = "Alpha", folder = "Testing"))
        // Beta is edited last, so "Last edited" puts it first, where the drag starts.
        Thread.sleep(20)
        container.decks.create(DeckSnapshot(name = "Beta"))
    }
    private val noSync = object : ClientSyncController {
        override val pairedDevices = flowOf(emptyList<app.lockon.sync.PairedDevice>())
        override val status = MutableStateFlow(app.lockon.sync.SyncStatus(message = ""))
        override val canScanQr = false
        override val merging = MutableStateFlow(emptySet<String>())
        override val autoStates = MutableStateFlow(emptyMap<String, app.lockon.sync.AutoSyncState>())
        override val nearby = MutableStateFlow(emptyList<app.lockon.sync.NearbyDevice>())
        override val pendingVerification = MutableStateFlow<String?>(null)
        override fun setMerging(deviceId: String, on: Boolean) = Unit
        override val incomingRequest = MutableStateFlow<app.lockon.sync.SyncRequest?>(null)
        override fun answerRequest(accept: Boolean) = Unit
        override val incomingInvite = MutableStateFlow<app.lockon.sync.IncomingInvite?>(null)
        override fun answerInvite(accept: Boolean) = Unit
        override fun scanQr() = Unit
        override fun pair(invite: app.lockon.sync.PairingInvite) = Unit
        override fun forget(deviceId: String) = Unit
        override val transfers = MutableStateFlow(emptyMap<String, app.lockon.sync.SyncTransfer>())
        override fun sync(deviceId: String, mode: app.lockon.sync.SyncMode) = Unit
        override fun clearTransfer(deviceId: String) = Unit
        override val sharing = ScreenshotTest.FakeSharing(emptyList(), emptyMap())
    }
    private val files = object : FileBridge {
        override suspend fun saveText(suggestedName: String, mimeType: String, content: String) = false
        override suspend fun saveBytes(suggestedName: String, mimeType: String, content: ByteArray) = false
        override suspend fun openText(mimeTypes: List<String>): String? = null
    }

    /** A theme change takes a picture of the real app's layers. Drawn from inside them, that picture would never finish, and the crash is native. */
    @Test fun themeChangeFadesAcrossTheWholeApp() {
        val state = AppState(CoroutineScope(Dispatchers.Default)).apply { select(Tab.DECKS) }
        val dark = androidx.compose.runtime.mutableStateOf(false)
        ImageComposeScene(1980, 1290, Density(1.5f)) {
            LockOnApp(container, state, noSync, files, artworkDir = File("build/artwork-cache").absolutePath, dark = dark.value)
        }.use { scene ->
            var time = 0L
            fun settle(frames: Int) = repeat(frames) { Thread.sleep(16); time += 16_666_667L; scene.render(time) }
            settle(200)
            File(out, "theme-before.png").writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            dark.value = true
            settle(6)
            File(out, "theme-mid.png").writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            settle(40)
            File(out, "theme-after.png").writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }

    @Test fun moreLeavesTheEditorBarLive() {
        runBlocking { container.settings.setEditorBar(EditorBarOrder.MORE_ADD_DECK) }
        val state = AppState(CoroutineScope(Dispatchers.Default), keepsTabs = false).apply {
            booted = true
            open(Screen.DeckEditor(beta))
        }
        val previous = previewPhoneControls
        previewPhoneControls = true
        try {
            ImageComposeScene(600, 1260, Density(1.5f)) {
                LockOnApp(container, state, noSync, files, artworkDir = File("build/artwork-cache").absolutePath,
                    dark = true, reduceMotion = true)
            }.use { scene ->
                var time = 0L
                fun settle(frames: Int = 9) = repeat(frames) {
                    Thread.sleep(25)
                    time += 100_000_000L
                    scene.render(time)
                }
                fun tap(x: Int, y: Int = 1210) {
                    val at = Offset(x.toFloat(), y.toFloat())
                    scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
                    scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
                    settle()
                }
                // Compare the page to the same screen reached directly, without depending on theme colors.
                fun page(name: String? = null): IntArray {
                    val image = scene.render(time)
                    if (name != null) File(out, "menu-$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
                    return Bitmap.makeFromImage(image).use { pixels ->
                        IntArray(150 * 240) { pixels.getColor(it % 150 * 4, 180 + it / 150 * 4) }
                    }
                }
                fun difference(a: IntArray, b: IntArray) = a.indices.count { a[it] != b[it] } * 100 / a.size
                settle(20)
                val deck = page()
                tap(300)
                val add = page()
                assertTrue(difference(deck, add) > 10, "Direct Add must show the card browser")
                tap(500)
                tap(100)
                assertTrue(difference(deck, page("open")) > 10, "More opens over Deck")
                tap(300)
                assertTrue(difference(add, page("add")) < 5, "One Add tap from More must reach Add")
                tap(100)
                tap(500)
                assertTrue(difference(deck, page()) < 5, "One Deck tap from More must reach Deck")
                tap(100)
                tap(100)
                assertTrue(difference(deck, page()) < 5, "More closes itself")
                tap(100)
                tap(45, 48)
                assertEquals(beta, state.openDeckId, "Dismissing on the header must not press Back underneath")
                assertTrue(difference(deck, page()) < 5)
                tap(100)
                state.goBack()
                settle()
                assertEquals(beta, state.openDeckId, "Back dismisses the menu first")
                assertTrue(difference(deck, page()) < 5)
                tap(100)
                tap(120, 970)
                val analysis = page()
                assertTrue(difference(deck, analysis) > 5, "The Analysis tile must open its page")
                tap(100)
                tap(300)
                assertTrue(difference(add, page()) < 5, "Add works from a More section too")
                runBlocking {
                    container.settings.setBarExtras(true)
                    container.settings.setNavLabels(false)
                }
                settle()
                // With the two pinned sections, the bar is Analysis, Test, More, Add, Deck.
                tap(300)
                tap(63)
                assertTrue(difference(analysis, page()) < 5, "Pinned Analysis must close More and show Analysis")
            }
        } finally {
            previewPhoneControls = previous
        }
    }

    @Test fun dragDeckOntoFolder() {
        // Frames here step 50-100 ms, faster than the boot clock follows, so it starts past its first lock.
        val state = AppState(CoroutineScope(Dispatchers.Default)).apply { select(Tab.DECKS) }
        ImageComposeScene(1980, 1290, Density(1.5f)) {
            LockOnApp(container, state, noSync, files, artworkDir = File("build/artwork-cache").absolutePath, dark = false)
        }.use { scene ->
            var time = 0L
            fun settle(frames: Int = 10) = repeat(frames) { Thread.sleep(40); time += 50_000_000L; scene.render(time) }
            fun shot(name: String) = File(out, "$name.png").writeBytes(scene.render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            // Past the boot screen, which shows for at least 2.5 s of real time.
            settle(70)
            shot("deck-drag-before")
            // From the Beta box to the Testing folder in the rail, at this size and density.
            val from = Offset(500f, 260f)
            val to = Offset(150f, 468f)
            val held = PointerButtons(isPrimaryPressed = true)
            scene.sendPointerEvent(PointerEventType.Move, from, type = PointerType.Mouse)
            scene.sendPointerEvent(PointerEventType.Press, from, type = PointerType.Mouse, buttons = held, button = PointerButton.Primary)
            for (i in 1..12) {
                scene.sendPointerEvent(PointerEventType.Move, from + (to - from) * (i / 12f), type = PointerType.Mouse, buttons = held)
                settle(1)
            }
            settle(5)
            shot("deck-drag-held")
            scene.sendPointerEvent(PointerEventType.Release, to, type = PointerType.Mouse, button = PointerButton.Primary)
            settle(15)
            shot("deck-drag-after")
            assertEquals("Testing", runBlocking { container.decks.currentSnapshot(beta)!!.folder })
        }
    }
}

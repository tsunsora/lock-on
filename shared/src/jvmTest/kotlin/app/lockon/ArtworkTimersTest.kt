package app.lockon

import app.lockon.ui.components.ArtworkTimers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlin.test.Test
import kotlin.test.assertEquals

class ArtworkTimersTest {
    @Test fun concurrentCardLoadsFireOnceAndRespectCancellation() = runBlocking {
        val calls = AtomicIntegerArray(800)
        withTimeout(5_000) {
            withContext(Dispatchers.Default) {
                val timers = ArtworkTimers(this)
                timers.after(100) { error("Cancelled placeholder ran") }.cancel()
                repeat(4) { row ->
                    launch {
                        repeat(200) { column ->
                            val index = row * 200 + column
                            timers.after((column % 4).toLong()) { calls.incrementAndGet(index) }
                        }
                    }
                }
            }
        }
        for (i in 0 until calls.length()) assertEquals(1, calls.get(i))
    }
}

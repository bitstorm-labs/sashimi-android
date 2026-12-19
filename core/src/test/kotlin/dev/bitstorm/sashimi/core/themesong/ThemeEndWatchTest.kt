package dev.bitstorm.sashimi.core.themesong

import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeEndWatchTest {
    private fun watch() = ThemeEndWatch(fadeEndMs = 1_500, prepareTimeoutMs = 10_000)

    @Test
    fun `a stream that never becomes ready is given up on after the timeout`() {
        val w = watch()
        repeat(49) {
            assertEquals(ThemeEndStep.CONTINUE, w.poll(200, isReady = false, isEnded = false, durationMs = null, positionMs = 0))
        }
        assertEquals(ThemeEndStep.GIVE_UP, w.poll(200, isReady = false, isEnded = false, durationMs = null, positionMs = 0))
    }

    @Test
    fun `once ready, a later stall is waited out`() {
        val w = watch()
        assertEquals(ThemeEndStep.CONTINUE, w.poll(200, isReady = true, isEnded = false, durationMs = 60_000, positionMs = 0))
        repeat(200) {
            assertEquals(ThemeEndStep.CONTINUE, w.poll(200, isReady = false, isEnded = false, durationMs = 60_000, positionMs = 1_000))
        }
    }

    @Test
    fun `the end fade starts before the end, and a natural end is reported`() {
        assertEquals(ThemeEndStep.FADE_OUT, watch().poll(200, isReady = true, isEnded = false, durationMs = 60_000, positionMs = 58_600))
        assertEquals(ThemeEndStep.ENDED, watch().poll(200, isReady = false, isEnded = true, durationMs = null, positionMs = 0))
    }
}

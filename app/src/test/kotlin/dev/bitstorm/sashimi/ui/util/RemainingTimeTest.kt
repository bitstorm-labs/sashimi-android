package dev.bitstorm.sashimi.ui.util

import org.junit.Assert.assertEquals
import org.junit.Test

class RemainingTimeTest {
    private val minute = 60 * 10_000_000L

    @Test
    fun `remaining counts down from the runtime`() {
        assertEquals("1h 5m left", Formatting.remaining(totalTicks = 90 * minute, playedTicks = 25 * minute))
        assertEquals("23m left", Formatting.remaining(totalTicks = 30 * minute, playedTicks = 7 * minute))
    }

    @Test
    fun `played past the runtime is nothing left, not a negative time`() {
        assertEquals("0m left", Formatting.remaining(totalTicks = 30 * minute, playedTicks = 33 * minute))
    }

    @Test
    fun `a screen reader gets words, not letters it takes for metres`() {
        assertEquals("1 hour 5 minutes left", Formatting.remainingSpoken(totalTicks = 90 * minute, playedTicks = 25 * minute))
        assertEquals("2 hours left", Formatting.remainingSpoken(totalTicks = 120 * minute, playedTicks = 0))
        assertEquals("1 minute left", Formatting.remainingSpoken(totalTicks = 30 * minute, playedTicks = 29 * minute))
        assertEquals("Less than a minute left", Formatting.remainingSpoken(totalTicks = 30 * minute, playedTicks = 33 * minute))
        assertEquals("1 hour 1 second", Formatting.spoken(3_601))
        assertEquals("0 seconds", Formatting.spoken(-4))
    }
}

package dev.bitstorm.sashimi.ui.util

import android.app.Application
import dev.bitstorm.sashimi.english
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class RemainingTimeTest {
    private val minute = 60 * 10_000_000L

    @Test
    fun `remaining counts down from the runtime`() {
        assertEquals("1h 5m left", Formatting.remaining(totalTicks = 90 * minute, playedTicks = 25 * minute).english())
        assertEquals("23m left", Formatting.remaining(totalTicks = 30 * minute, playedTicks = 7 * minute).english())
    }

    @Test
    fun `played past the runtime is nothing left, not a negative time`() {
        assertEquals("0m left", Formatting.remaining(totalTicks = 30 * minute, playedTicks = 33 * minute).english())
    }

    @Test
    fun `a screen reader gets words, not letters it takes for metres`() {
        assertEquals("1 hour 5 minutes left", Formatting.remainingSpoken(totalTicks = 90 * minute, playedTicks = 25 * minute).english())
        assertEquals("2 hours left", Formatting.remainingSpoken(totalTicks = 120 * minute, playedTicks = 0).english())
        assertEquals("1 minute left", Formatting.remainingSpoken(totalTicks = 30 * minute, playedTicks = 29 * minute).english())
        assertEquals("Less than a minute left", Formatting.remainingSpoken(totalTicks = 30 * minute, playedTicks = 33 * minute).english())
        assertEquals("1 hour 1 second", Formatting.spoken(3_601).english())
        assertEquals("0 seconds", Formatting.spoken(-4).english())
    }
}

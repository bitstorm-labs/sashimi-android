package dev.bitstorm.sashimi.core.channels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ServerClockTest {
    private var device = Noon
    private val saved = mutableMapOf<String, Duration>()

    private val store =
        object : ServerClockStore {
            override fun load(account: String) = saved[account]

            override fun save(
                account: String,
                isAhead: Duration,
            ) {
                saved[account] = isAhead
            }
        }

    private val clock = ServerClock(store) { device }

    /** What a server says at [time], with something on. */
    private fun guideAt(time: Instant) =
        listOf(
            ChannelGuide("one", "One", programmes = listOf(Programme("a", time, time.plusMinutes(9), startPositionSeconds = 60.0))),
            ChannelGuide("two", "Two", programmes = listOf(Programme("b", time.plusMinutes(3), time.plusMinutes(9)))),
        )

    @Test
    fun `an answer that doesn't say what time it is leaves it as it was`() {
        clock.setBy(guideAt(Noon.plusMinutes(3)))
        clock.setBy(listOf(ChannelGuide("two", "Two", programmes = listOf(Programme("b", Noon, Noon.plusMinutes(9))))))
        clock.setBy(emptyList())
        clock.setBy(ChannelNowPlaying("b", start = Noon.plusMinutes(8), end = Noon.plusMinutes(9), isBreak = true))
        assertEquals(Noon.plusMinutes(3), clock.now())
        assertEquals("and back again", Noon, clock.toDevice(clock.now()))
    }

    @Test
    fun `what plays says it as well`() {
        clock.setBy(ChannelNowPlaying("a", startPositionSeconds = 90.0, start = Noon, end = Noon.plusMinutes(9)))
        assertEquals(Noon.plusSeconds(90), clock.now())
    }

    @Test
    fun `a programme that begins halfway later on isn't the time`() {
        clock.setBy(guideAt(Noon.plusMinutes(11)))
        assertNull(clock.isAhead.value)
        assertEquals(Noon, clock.now())
    }

    @Test
    fun `an answer that was long on its way doesn't put the clock back`() {
        clock.setBy(guideAt(Noon))
        device = Noon.plusSeconds(1)
        clock.setBy(guideAt(Noon))
        assertEquals(Noon.plusSeconds(1), clock.now())
        device = Noon.plusSeconds(60)
        clock.setBy(guideAt(Noon))
        assertEquals("the device's clock has been set", Noon, clock.now())
    }

    @Test
    fun `it is kept for its own account, also when the app starts again`() {
        clock.useAccount("alice")
        clock.setBy(guideAt(Noon.plusMinutes(3)))
        clock.useAccount("bob")
        assertEquals("another server, another clock", Noon, clock.now())
        val restarted = ServerClock(store) { device }
        restarted.useAccount("alice")
        assertEquals(Noon.plusMinutes(3), restarted.now())
        restarted.useAccount(null)
        assertEquals(Noon, restarted.now())
    }
}

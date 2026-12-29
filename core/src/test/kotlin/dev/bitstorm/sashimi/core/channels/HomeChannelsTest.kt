package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.lists.inlineClient
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val GUIDE = "GET /VirtualChannels/Guide"

@OptIn(ExperimentalCoroutinesApi::class)
class HomeChannelsTest {
    private val server = StubServer()

    private fun TestScope.channels() = HomeChannels(inlineClient(server), ServerClock { Noon.plusMillis(currentTime) })

    private fun guide(vararg channels: String) {
        server.routes[GUIDE] = 200 to channels.joinToString(prefix = "[", postfix = "]")
    }

    @Test
    fun `every channel has a card with what is on, how far in, and what follows`() =
        runTest {
            guide(
                channel(
                    "one",
                    programme("a", Noon, 15, "The Tape", offsetSeconds = 900.0),
                    programme("b", Noon.plusMinutes(15), 60, "Low Tide"),
                ),
                channel("two"),
            )
            server.routes["GET /Users/me/Items"] = 200 to """{"Items":[{"Id":"a","Name":"The Tape","Type":"Movie"}],"TotalRecordCount":1}"""
            val home = channels()
            home.load()
            val (one, two) = home.cards.value
            assertEquals("The Tape", one.current?.title)
            assertEquals("a", one.item?.id)
            assertEquals("Low Tide", one.next?.title)
            assertEquals("half of it was over when it was asked", 0.5f, one.progress(Noon), 0.001f)
            assertTrue(two.isOffAir)
            assertEquals("one request for all the pictures", 1, server.calls("GET /Users/me/Items").size)
        }

    @Test
    fun `a channel between two programmes is off the air until the next`() =
        runTest {
            guide(channel("one", programme("a", Noon.plusMinutes(20), 30, "Low Tide")))
            val home = channels()
            home.load()
            val card = home.cards.value.single()
            assertTrue(card.isOffAir)
            assertEquals("Low Tide", card.next?.title)
            assertNull(card.item)
        }

    @Test
    fun `a device whose clock is off still shows what the server has on`() =
        runTest {
            // The guide is asked for at noon by the server, and has cut the first to that moment.
            guide(
                channel(
                    "one",
                    programme("a", Noon, 1, "The Tape", offsetSeconds = 900.0),
                    programme("b", Noon.plusMinutes(1), 60, "Low Tide"),
                ),
                channel("two", programme("c", Noon.plusMinutes(3), 60, "Night Desk")),
            )
            for (minutes in listOf(-4L, 4L)) {
                val home = HomeChannels(inlineClient(server), ServerClock { Noon.plusMinutes(minutes).plusMillis(currentTime) })
                home.load()
                val (one, two) = home.cards.value
                assertEquals("The Tape", one.current?.title)
                assertEquals("Low Tide", one.next?.title)
                assertTrue("not before its time", two.isOffAir)
            }
        }

    @Test
    fun `a server that fails leaves what was there, and one without the plugin has none`() =
        runTest {
            guide(channel("one", programme("a", Noon, 30)))
            val home = channels()
            home.load()
            server.routes[GUIDE] = 500 to ""
            home.load()
            assertEquals(1, home.cards.value.size)
            server.routes[GUIDE] = 404 to ""
            home.load()
            assertEquals(emptyList<ChannelCard>(), home.cards.value)
        }

    @Test
    fun `it asks again just after a programme ends, and not without a pause when that is over already`() =
        runTest {
            guide(channel("one", programme("a", Noon, 2)))
            val home = channels()
            backgroundScope.launch { home.keepCurrent() }
            runCurrent()
            assertEquals(1, server.calls(GUIDE).size)
            advanceTimeBy(121_000)
            assertEquals(1, server.calls(GUIDE).size)
            // The server's clock is behind: it still names the one that ended.
            runCurrent()
            assertEquals(2, server.calls(GUIDE).size)
            advanceTimeBy(14_000)
            runCurrent()
            assertEquals("no sooner than every 15 seconds", 2, server.calls(GUIDE).size)
        }
}

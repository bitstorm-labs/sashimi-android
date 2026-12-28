package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.lists.inlineClient
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelTunerTest {
    private val server = StubServer().apply { has("a", "b") }

    private fun TestScope.tuner() = ChannelTuner(inlineClient(server), { Noon.plusMillis(currentTime) }, { currentTime })

    @Test
    fun `a channel is joined where the broadcast is, and that goes on by itself`() =
        runTest {
            server.lists("one")
            server.airs("one", playing("a", Noon, 60, offsetSeconds = 600.5))
            val tuned = tuner().tune("one")!!
            assertEquals("Channel one", tuned.channel.name)
            assertEquals("Film a", tuned.item.name)
            assertEquals(600_500L, tuned.livePositionMs(currentTime))
            assertEquals(660_500L, tuned.livePositionMs(currentTime + 60_000))
        }

    @Test
    fun `off the air is an answer, and a server that fails is not`() =
        runTest {
            server.airs("one", OffAir)
            assertNull(tuner().tune("one"))
            server.routes["GET /VirtualChannels/one/NowPlaying"] = 500 to ""
            assertTrue(runCatchingCancellable { tuner().tune("one") }.isFailure)
        }

    @Test
    fun `a picture that ends before the schedule does waits, and what just ended isn't played again`() =
        runTest {
            server.lists("one")
            // Two seconds left by the server's clock when the picture has already ended.
            server.airs("one", playing("a", Noon, 1), playing("a", Noon, 1, offsetSeconds = 58.0), playing("b", Noon.plusMinutes(1), 30))
            val tuner = tuner()
            val next = tuner.next(tuner.tune("one")!!)!!
            assertEquals("b", next.item.id)
            assertEquals("the rest of it, and a second", 3_000L, currentTime)
        }

    @Test
    fun `the same film twice in a row is two programmes`() =
        runTest {
            server.airs("one", playing("a", Noon, 1), playing("a", Noon.plusMinutes(1), 1))
            val tuner = tuner()
            assertEquals(Noon.plusMinutes(1), tuner.next(tuner.tune("one")!!)!!.now.start)
            assertEquals(0L, currentTime)
        }

    @Test
    fun `a schedule that never moves on isn't asked for ever`() =
        runTest {
            server.routes["GET /VirtualChannels/one/NowPlaying"] = playing("a", Noon, 1, offsetSeconds = 60.0)
            val tuner = tuner()
            assertEquals("a", tuner.next(tuner.tune("one")!!)!!.item.id)
            assertEquals(4_000L, currentTime)
        }

    @Test
    fun `a break is asked about now and then, until the programme is on`() =
        runTest {
            val pause = playing("b", Noon.plusMinutes(1), 30, isBreak = true)
            server.airs("one", pause, pause, playing("b", Noon.plusMinutes(1), 30))
            val tuner = tuner()
            val first = tuner.next(tuner.tune("one")!!)!!
            assertTrue("still on", first.now.isBreak)
            assertEquals("a minute is asked about in parts", 15_000L, currentTime)
            assertEquals(false, tuner.next(first)!!.now.isBreak)
        }

    @Test
    fun `a break that should be over by now is still not asked about without a pause`() =
        runTest {
            val late = playing("b", Noon.minusSeconds(5), 30, isBreak = true)
            server.airs("one", late, late)
            val tuner = tuner()
            tuner.next(tuner.tune("one")!!)
            assertEquals(2_000L, currentTime)
        }

    @Test
    fun `up and down go round the guide, nearest first, and more presses go further`() =
        runTest {
            server.lists("one", "two", "three")
            val tuner = tuner()

            suspend fun from(
                id: String,
                steps: Int,
            ) = tuner.channelsFrom(id, steps).map { it.id }
            assertEquals(listOf("two", "three"), from("one", 1))
            assertEquals(listOf("three", "two"), from("one", -1))
            assertEquals(listOf("three", "two"), from("one", 2))
            assertEquals("after the last comes the first", listOf("one", "two"), from("three", 1))
            assertEquals("round to where it began", listOf("one", "two", "three"), from("one", 3))
            assertEquals(emptyList<String>(), from("gone", 1))
        }

    @Test
    fun `an id is the same with and without dashes`() =
        runTest {
            server.lists("ab-cd", "two")
            assertEquals(listOf("two"), tuner().channelsFrom("ABCD", 1).map { it.id })
        }

    @Test
    fun `the bar goes by what plays, not by the clock`() =
        runTest {
            server.lists("one")
            server.airs("one", playing("a", Noon, 30, offsetSeconds = 60.0))
            val tuner = tuner()
            val tuned = tuner.tune("one")!!
            server.routes["GET /VirtualChannels/Guide"] =
                200 to
                "[${channel(
                    "one",
                    programme("a", Noon.plusMinutes(1), 29, "The Tape", offsetSeconds = 60.0),
                    programme("b", Noon.plusMinutes(30), 60, "Low Tide"),
                )}]"
            val onAir = tuner.onAir(tuned)
            assertEquals("The Tape", onAir.title)
            assertEquals("since it began, not since it was asked", Noon, onAir.start)
            assertEquals(Noon.plusMinutes(30), onAir.end)
            assertEquals("Low Tide", onAir.nextTitle)
            assertEquals(Noon.plusMinutes(30), onAir.nextStart)
        }

    @Test
    fun `without the guide the bar still says what plays`() =
        runTest {
            server.airs("one", playing("a", Noon, 30))
            val tuner = tuner()
            val onAir = tuner.onAir(tuner.tune("one")!!)
            assertEquals("Film a", onAir.title)
            assertEquals("1999", onAir.detail?.words(EpisodeLetters.ENGLISH))
            assertEquals(Noon.plusMinutes(30), onAir.end)
            assertNull(onAir.nextTitle)
        }
}

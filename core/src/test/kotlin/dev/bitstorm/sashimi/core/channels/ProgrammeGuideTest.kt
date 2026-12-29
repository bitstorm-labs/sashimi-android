package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.lists.inlineClient
import dev.bitstorm.sashimi.core.network.ServerFailure
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

private const val GUIDE = "GET /VirtualChannels/Guide"

@OptIn(ExperimentalCoroutinesApi::class)
class ProgrammeGuideTest {
    private val server = StubServer()
    private val denver = ZoneId.of("America/Denver")

    private fun answers(vararg channels: String) {
        server.routes[GUIDE] = 200 to channels.joinToString(prefix = "[", postfix = "]")
    }

    @Test
    fun `it goes by the server's clock`() =
        runTest {
            answers(channel("one", programme("a", Noon, 30, offsetSeconds = 60.0)))
            val guide = ProgrammeGuide(inlineClient(server), ServerClock { Noon.plusMinutes(-3) })
            guide.load()
            assertEquals(Noon, guide.time())
        }

    @Test
    fun `a lost answer leaves the guide there was, and says why when there was none`() =
        runTest {
            val guide = ProgrammeGuide(inlineClient(server), ServerClock { Noon })
            server.routes[GUIDE] = 500 to ""
            guide.load()
            assertEquals(GuideState(isLoading = false, failure = ServerFailure.ERROR), guide.state.value)
            answers(channel("one", programme("a", Noon, 30)))
            guide.load()
            assertNull(guide.state.value.failure)
            server.routes[GUIDE] = 500 to ""
            guide.load()
            assertEquals(
                listOf("one"),
                guide.state.value.rows
                    .map { it.id },
            )
            assertNull(guide.state.value.failure)
        }

    @Test
    fun `in sight, it asks again every quarter of an hour`() =
        runTest {
            answers(channel("one"))
            val guide = ProgrammeGuide(inlineClient(server), ServerClock { Noon.plusMillis(currentTime) })
            backgroundScope.launch { guide.keepCurrent() }
            advanceTimeBy(899_000)
            assertEquals(1, server.calls(GUIDE).size)
            advanceTimeBy(2_000)
            runCurrent()
            assertEquals(2, server.calls(GUIDE).size)
        }

    @Test
    fun `the places to go are now, tonight and the evenings after`() {
        val thursday = Instant.parse("2026-12-24T20:26:00Z")
        val places = GuideJump.all(thursday, denver)
        assertEquals(listOf(GuideJump.Kind.NOW, GuideJump.Kind.TONIGHT) + List(6) { GuideJump.Kind.DAY }, places.map { it.kind })
        assertEquals("six in the evening, there", Instant.parse("2026-12-26T01:00:00Z"), places[2].target)
        val late = GuideJump.all(Instant.parse("2026-12-25T03:00:00Z"), denver)
        assertEquals("after six it is tonight already", listOf(GuideJump.Kind.NOW, GuideJump.Kind.DAY), late.take(2).map { it.kind })
    }

    private val programmes =
        (0L..6L).map { Programme("p$it", Noon.plusMinutes(it * 30), Noon.plusMinutes(it * 30 + 30)) }

    private fun page(
        from: Instant?,
        minutes: Long = 5,
    ) = GuidePage(programmes, from, Noon.plusMinutes(minutes), size = 3)

    private fun GuidePage.ids() = shown.joinToString("") { it.itemId }

    @Test
    fun `pages turn by three and stop at the ends`() {
        val first = page(null)
        assertEquals("p0p1p2", first.ids())
        assertNull(first.earlier)
        val second = page(first.later)
        assertEquals("p3p4p5", second.ids())
        assertEquals("p0p1p2", page(second.earlier).ids())
        val last = page(second.later)
        assertEquals("p6", last.ids())
        assertNull(last.later)
    }

    @Test
    fun `a jump starts with what is on then, wherever that is`() {
        val page = page(Noon.plusMinutes(75))
        assertEquals("p2p3p4", page.ids())
        assertEquals("back to the start, and no further", "p0p1p2", page(page.earlier).ids())
        assertEquals("beyond the guide is its last", "p6", page(Noon.plusMinutes(9_999)).ids())
    }

    @Test
    fun `time passing takes away what is over, and leaves a turned page alone`() {
        assertEquals("p2p3p4", page(null, minutes = 60).ids())
        assertEquals("p3p4p5", page(Noon.plusMinutes(90), minutes = 60).ids())
        assertEquals("until that is over too", "p5p6", page(Noon.plusMinutes(90), minutes = 150).ids())
        assertEquals("", GuidePage(emptyList(), Noon, Noon, 3).ids())
    }
}

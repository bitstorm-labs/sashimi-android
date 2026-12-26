package dev.bitstorm.sashimi.core.plex

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class PlexProgressTest {
    @get:Rule val plex = FakePlex()

    private val client by lazy { plex.client() }
    private val timeline = "/:/timeline"

    /** A title of 1000 seconds. */
    private fun title(
        viewCount: Int = 0,
        offset: Int? = null,
        duration: Int? = 1_000_000,
    ): MockResponse =
        MockResponse().setBody(
            """{"MediaContainer":{"Metadata":[{"ratingKey":"7","type":"movie","viewCount":$viewCount
            ${offset?.let { ""","viewOffset":$it""" }.orEmpty()}${duration?.let { ""","duration":$it""" }.orEmpty()}}]}}""",
        )

    private fun looksUp(vararg answers: MockResponse) = plex.answer("/library/metadata/7", *answers)

    @Before
    fun answers() {
        looksUp(title())
        listOf(timeline, "/:/scrobble", "/:/unscrobble", "/:/progress").forEach { plex.json(it, "") }
    }

    private fun seconds(value: Long) = value * 10_000_000

    /** The writes, as "scrobble" or "progress 200000". */
    private fun writes() =
        plex.sent.filter { it.path.startsWith("/:/") && it.path != timeline }.map {
            listOfNotNull(it.path.removePrefix("/:/"), it.query("time")).joinToString(" ")
        }

    // Reports

    @Test
    fun `a report in Plex's words`() =
        runBlocking {
            client.reportPlaybackStart("7", seconds(65), "session")
            val sent = plex.sent(timeline).single()
            assertEquals("ratingKey=7&key=%2Flibrary%2Fmetadata%2F7&state=playing&time=65000&duration=1000000", sent.rawQuery)
            assertEquals("session", sent.headers["X-Plex-Session-Identifier"])
        }

    @Test
    fun `one in ten seconds, and every change at once`() =
        runBlocking {
            client.reportPlaybackStart("7", 0, "s")
            plex.now = 9_999
            client.reportPlaybackProgress("7", seconds(9), false, "s")
            assertEquals(1, plex.sent(timeline).size)
            client.reportPlaybackProgress("7", seconds(9), true, "s")
            client.reportPlaybackProgress("7", seconds(9), true, "s")
            assertEquals(2, plex.sent(timeline).size)
            plex.now = 20_000
            client.reportPlaybackProgress("7", seconds(20), true, "s")
            client.reportPlaybackProgress("7", seconds(20), true, "another")
            client.reportPlaybackStopped("7", seconds(20), "another")
            assertEquals(listOf("playing", "paused", "paused", "paused", "stopped"), plex.sent(timeline).map { it.query("state") })
        }

    @Test
    fun `one that failed doesn't hold back the next`() {
        plex.answer(timeline, MockResponse(), MockResponse().setResponseCode(500), MockResponse())
        runBlocking { client.reportPlaybackStart("7", 0, "s") }
        plex.now = 10_000
        thrownBy<PlexError.HttpStatus> { client.reportPlaybackProgress("7", seconds(10), false, "s") }
        runBlocking { client.reportPlaybackProgress("7", seconds(10), false, "s") }
        assertEquals(3, plex.sent(timeline).size)
    }

    @Test
    fun `never past the end, and without a length when there is none`() =
        runBlocking {
            client.reportPlaybackProgress("7", seconds(1_002), false)
            assertEquals("1000000", plex.sent(timeline).single().query("time"))
            looksUp(title(duration = 0))
            val other = plex.client()
            other.reportPlaybackProgress("7", seconds(1_002), false)
            assertEquals("1002000", plex.sent(timeline).last().query("time"))
            assertNull(plex.sent(timeline).last().query("duration"))
        }

    // After a stop

    private fun watch(
        until: Long,
        vararg after: MockResponse,
    ) = runBlocking {
        client.getItem("7")
        client.reportPlaybackStart("7", 0, "s")
        if (after.isNotEmpty()) looksUp(*after)
        plex.forget()
        client.reportPlaybackStopped("7", seconds(until), "s")
    }

    @Test
    fun `a position Plex didn't keep is written`() {
        watch(200, title())
        assertEquals(listOf("progress 200000"), writes())
        assertEquals("stopped", plex.sent("/:/progress").single().query("state"))
        assertEquals("com.plexapp.plugins.library", plex.sent("/:/progress").single().query("identifier"))
    }

    @Test
    fun `one it did keep isn't, nor one under a minute`() {
        watch(200, title(offset = 195_000))
        assertTrue(writes().isEmpty())
        watch(59, title())
        assertTrue(writes().isEmpty())
    }

    @Test
    fun `a stop in the credits counts as a play when Plex didn't count it`() {
        watch(950, title(viewCount = 0))
        assertEquals(listOf("scrobble"), writes())
        plex.now = 1_000
        plex.forget()
        runBlocking { client.markPlayed("7") }
        assertTrue("the player's own mark at the end is the same play", writes().isEmpty())
    }

    @Test
    fun `a play Plex counted isn't counted again`() {
        watch(950, title(viewCount = 1))
        assertTrue(writes().isEmpty())
        runBlocking { client.markPlayed("7") }
        assertTrue(writes().isEmpty())
    }

    @Test
    fun `a mark made later is a mark`() {
        watch(950, title(viewCount = 1))
        plex.now = 61_000
        runBlocking { client.markPlayed("7") }
        assertEquals(listOf("scrobble"), writes())
    }

    @Test
    fun `not knowing whether it was counted, it is`() {
        plex.status("/library/metadata/7", 500)
        runBlocking {
            looksUp(title())
            client.reportPlaybackStart("7", 0, "s")
            looksUp(MockResponse().setResponseCode(500))
            client.reportPlaybackStopped("7", seconds(950), "s")
        }
        assertEquals(listOf("scrobble"), writes())
    }

    @Test
    fun `a late stop of an earlier stream writes no position over the new one`() =
        runBlocking {
            client.reportPlaybackStart("7", 0, "first")
            client.reportPlaybackStart("7", 0, "second")
            client.reportPlaybackStopped("7", seconds(200), "first")
            assertTrue(writes().isEmpty())
            client.reportPlaybackStopped("7", seconds(300), "second")
            assertEquals(listOf("progress 300000"), writes())
        }

    @Test
    fun `an earlier play counted late doesn't stand for the one under way`() =
        runBlocking {
            client.reportPlaybackStart("7", 0, "first")
            client.reportPlaybackStart("7", 0, "second")
            client.reportPlaybackStopped("7", seconds(950), "first")
            assertEquals(listOf("scrobble"), writes())
            looksUp(title(viewCount = 1))
            client.reportPlaybackStopped("7", seconds(950), "second")
            assertEquals(listOf("scrobble", "scrobble"), writes())
        }

    @Test
    fun `a check that fails is an error, so the stop can be sent again`() {
        plex.status("/:/progress", 500)
        thrownBy<PlexError.HttpStatus> { client.reportPlaybackStopped("7", seconds(200), "s") }
    }

    // Marks and positions

    @Test
    fun `watched, unwatched, and a position`() =
        runBlocking {
            client.markPlayed("7")
            client.markUnplayed("7")
            client.setPlaybackPosition("7", seconds(120))
            assertEquals(listOf("scrobble", "unscrobble", "progress 120000"), writes())
            assertEquals("key=7&identifier=com.plexapp.plugins.library", plex.sent("/:/scrobble").single().rawQuery)
        }

    @Test
    fun `clearing a position leaves watched as it was`() =
        runBlocking {
            looksUp(title(viewCount = 0, offset = 90_000))
            client.setPlaybackPosition("7", 0)
            assertEquals(listOf("scrobble", "unscrobble"), writes())
            plex.forget()
            looksUp(title(viewCount = 2, offset = 90_000))
            client.setPlaybackPosition("7", 0)
            assertEquals(listOf("unscrobble", "scrobble"), writes())
        }

    /** A server that does what it is told, but for what [trouble] says of each mark in turn. */
    private inner class Marks(
        var count: Int,
        var offset: Long,
        vararg trouble: Trouble,
    ) : Dispatcher() {
        private val trouble = ArrayDeque(trouble.toList())
        val marks = CopyOnWriteArrayList<String>()

        init {
            plex.web.dispatcher = this
        }

        @Synchronized
        override fun dispatch(request: RecordedRequest): MockResponse {
            val url = request.requestUrl!!
            when (val path = url.encodedPath) {
                "/identity" -> return whoItIs()
                "/library/metadata/7" -> return title(viewCount = count, offset = offset.toInt())
                "/:/progress" -> offset = url.queryParameter("time")!!.toLong()
                else -> {
                    marks += path.removePrefix("/:/")
                    val what = trouble.removeFirstOrNull()
                    if (what == Trouble.REFUSED) return MockResponse().setResponseCode(403)
                    if (what == Trouble.FAILED) return MockResponse().setResponseCode(500)
                    val lost = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                    if (what == Trouble.NEVER_ARRIVED) return lost
                    count = if (path == "/:/scrobble") count + 1 else 0
                    offset = 0
                    if (what == Trouble.ANSWER_LOST) return lost
                    if (what == Trouble.SLOW) return MockResponse().setHeadersDelay(500, TimeUnit.MILLISECONDS)
                }
            }
            return MockResponse()
        }
    }

    private enum class Trouble { NONE, REFUSED, FAILED, NEVER_ARRIVED, ANSWER_LOST, SLOW }

    @Test
    fun `half a clearing is tried again, then undone`() {
        val tried = Marks(count = 2, offset = 90_000, Trouble.NONE, Trouble.FAILED)
        runBlocking { client.setPlaybackPosition("7", 0) }
        assertEquals(listOf("unscrobble", "scrobble", "scrobble"), tried.marks)
        assertEquals(1 to 0L, tried.count to tried.offset)
        val undone = Marks(count = 2, offset = 90_000, Trouble.NONE, Trouble.FAILED, Trouble.FAILED)
        thrownBy<PlexError.HttpStatus> { client.setPlaybackPosition("7", 0) }
        assertEquals(2 to 90_000L, undone.count to undone.offset)
    }

    @Test
    fun `leaving in the middle of a clearing doesn't leave it half done`() {
        for (count in listOf(0, 1)) {
            val server = Marks(count, offset = 90_000, Trouble.SLOW)
            runBlocking {
                val clearing = launch(Dispatchers.IO) { client.setPlaybackPosition("7", 0) }
                while (server.marks.isEmpty()) delay(5)
                clearing.cancelAndJoin()
            }
            assertEquals(count to 0L, server.count to server.offset)
        }
    }

    @Test
    fun `a clearing whose answer is lost is looked up, and marks nothing twice`() {
        for (count in listOf(0, 1)) {
            for (trouble in listOf(arrayOf(Trouble.ANSWER_LOST), arrayOf(Trouble.NONE, Trouble.ANSWER_LOST))) {
                val server = Marks(count, offset = 90_000, *trouble)
                runBlocking { client.setPlaybackPosition("7", 0) }
                assertEquals(count to 0L, server.count to server.offset)
                assertEquals(2, server.marks.size)
            }
        }
    }

    @Test
    fun `a clearing that never began changes nothing`() {
        for (trouble in listOf(Trouble.NEVER_ARRIVED, Trouble.REFUSED)) {
            val server = Marks(count = 1, offset = 90_000, trouble)
            thrownBy<PlexError> { client.setPlaybackPosition("7", 0) }
            assertEquals(1 to 90_000L, server.count to server.offset)
            assertEquals(1, server.marks.size)
        }
    }

    @Test
    fun `the row is only hidden on this device`() =
        runBlocking {
            assertEquals(false, client.hideFromContinueWatching("7"))
            client.unhideFromContinueWatching("7")
            assertTrue(plex.sent.isEmpty())
        }
}

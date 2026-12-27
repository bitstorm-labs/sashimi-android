package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The order and the sessions the player's /Sessions reports reach the server with. */
class PlaybackReportsTest {
    /** "Kind session paused@ticks", in the order the server received them. */
    private val received = mutableListOf<String>()

    /** Milliseconds the server takes to answer a paused progress report. */
    private var slowPausedMs = 0L

    private val client =
        JellyfinClient(
            "dev",
            httpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        val request = chain.request()
                        // Only the /Sessions reports; mark-played is not one.
                        if (request.url.encodedPath.startsWith("/Sessions/")) {
                            val body = request.body?.let { b -> Buffer().also(b::writeTo).readUtf8() }.orEmpty()
                            val json = Json.parseToJsonElement(body).jsonObject
                            val paused = json["IsPaused"]?.jsonPrimitive?.content == "true"
                            if (paused) Thread.sleep(slowPausedMs)
                            val kind = request.url.encodedPath.substringAfterLast("/")
                            val line = "$kind ${json["PlaySessionId"]?.jsonPrimitive?.content} ${if (paused) "paused" else "playing"}"
                            synchronized(received) { received += "$line@${json["PositionTicks"]?.jsonPrimitive?.content}" }
                        }
                        Response
                            .Builder()
                            .request(request)
                            .protocol(Protocol.HTTP_1_1)
                            .code(204)
                            .message("ok")
                            .body("".toResponseBody("application/json".toMediaType()))
                            .build()
                    }.build(),
        ).apply { configure("https://server.example", "t", "u") }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun tearDown() = scope.cancel()

    private fun reporter(session: String) =
        ProgressReporter(
            client = client,
            itemId = "item-1",
            playSessionId = session,
            reportedPlayMethod = "Transcode",
            resumePositionTicks = 0,
        )

    private fun awaitReceived(count: Int): List<String> {
        val deadline = System.currentTimeMillis() + 5_000
        while (synchronized(received) { received.size } < count && System.currentTimeMillis() < deadline) Thread.sleep(10)
        Thread.sleep(100) // anything extra that should not have been sent
        return synchronized(received) { received.toList() }
    }

    @Test
    fun `a re-negotiation reports the replaced session stopped before the new one starts`() {
        val reports = PlaybackReports(scope)
        reports.start(reporter("A"), startTicks = 10)
        reports.progress(20, isPaused = false)
        reports.start(reporter("B"), startTicks = 30)
        assertEquals(
            listOf("Playing A playing@10", "Progress A playing@20", "Stopped A playing@30", "Playing B playing@30"),
            awaitReceived(4),
        )
    }

    @Test
    fun `nothing goes out under the old session once it is retired`() {
        val reports = PlaybackReports(scope)
        reports.start(reporter("A"), startTicks = 10)
        reports.retire(20)
        // A play/pause while the next stream is being negotiated.
        reports.progress(25, isPaused = true)
        assertEquals(listOf("Playing A playing@10", "Stopped A playing@20"), awaitReceived(3))
    }

    @Test
    fun `a slow pause report is not overtaken by the next periodic report`() {
        slowPausedMs = 300
        val reports = PlaybackReports(scope)
        reports.start(reporter("A"), startTicks = 0)
        reports.progress(50, isPaused = true)
        reports.progress(50, isPaused = false)
        assertEquals(
            listOf("Playing A playing@0", "Progress A paused@50", "Progress A playing@50"),
            awaitReceived(3),
        )
    }

    @Test
    fun `the end report replaces the stopped one, and a close still sends what was queued`() {
        val reports = PlaybackReports(scope)
        reports.start(reporter("A"), startTicks = 0)
        reports.ended(durationTicks = 900)
        reports.retire(950) // closing after the end: nothing current, nothing more to report
        reports.close()
        assertEquals(listOf("Playing A playing@0", "Stopped A playing@900"), awaitReceived(3))
    }

    @Test
    fun `it is settled once the server has answered every report, and at once when closed`() {
        slowPausedMs = 300
        val reports = PlaybackReports(scope)
        reports.start(reporter("a"), 0)
        reports.progress(10, isPaused = true)
        reports.retire(20)
        runBlocking { withTimeout(5_000) { reports.settle() } }
        assertEquals("Stopped a playing@20", synchronized(received) { received.last() })
        reports.close()
        runBlocking { withTimeout(1_000) { reports.settle() } }
    }
}

package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressReporterTest {
    // An unconfigured client is fine: the timing methods under test never hit it.
    private val client = JellyfinClient(deviceId = "test-device")
    private var now = 1_000L

    private fun reporter(resumeTicks: Long) =
        ProgressReporter(
            client = client,
            itemId = "item1",
            playSessionId = "ps1",
            reportedPlayMethod = "DirectStream",
            resumePositionTicks = resumeTicks,
            clock = { now },
        )

    @Test
    fun `quick exit within 10s preserves original resume position`() {
        val resume = 300_000_000L // 30s in ticks
        val r = reporter(resume)
        r.begin() // startClockMs = 1000
        now = 1_000 + 9_999 // 9.999s elapsed
        assertEquals(resume, r.stopPositionTicks(currentPositionTicks = 123L))
    }

    @Test
    fun `at 10s the current position is reported`() {
        val resume = 300_000_000L
        val r = reporter(resume)
        r.begin()
        now = 1_000 + 10_000 // exactly 10s → no longer quick-exit
        assertEquals(123L, r.stopPositionTicks(currentPositionTicks = 123L))
    }

    @Test
    fun `no resume position means current is always reported`() {
        val r = reporter(resumeTicks = 0L)
        r.begin()
        now = 1_000 + 1 // even a near-instant exit
        assertEquals(456L, r.stopPositionTicks(currentPositionTicks = 456L))
    }

    @Test
    fun `end of playback reports the full duration as stopped, then marks played`() =
        runTest {
            val seen = mutableListOf<String>()
            val stub =
                Interceptor { chain ->
                    seen += chain.request().method + " " + chain.request().url.encodedPath
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(204)
                        .message("stub")
                        .body("".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            val live =
                JellyfinClient(deviceId = "test", httpClient = OkHttpClient.Builder().addInterceptor(stub).build())
                    .also { it.configure(serverUrl = "http://stub.local", accessToken = "t", userId = "u1") }
            ProgressReporter(live, "item1", "ps1", "DirectStream", 0L, { now }).reportEndOfPlayback(9_000L)
            assertEquals(listOf("POST /Sessions/Playing/Stopped", "POST /Users/u1/PlayedItems/item1"), seen)
        }
}

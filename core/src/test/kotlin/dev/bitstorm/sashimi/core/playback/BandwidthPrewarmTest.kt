package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** The probe runs before the first Play, so a remote title doesn't start below the link. */
class BandwidthPrewarmTest {
    private val probes = AtomicInteger()
    private var kind = LinkKind.WIRELESS
    private var auto = true

    private val client =
        JellyfinClient(
            "dev",
            httpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        if (chain
                                .request()
                                .url.encodedPath
                                .endsWith("/Playback/BitrateTest")
                        ) {
                            probes.incrementAndGet()
                        }
                        Response
                            .Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("ok")
                            .body("x".repeat(1024).toResponseBody("application/octet-stream".toMediaType()))
                            .build()
                    }.build(),
        ).apply { configure("https://remote.example", "t", "u") }

    private fun kotlinx.coroutines.test.TestScope.run(
        server: MutableStateFlow<String?>,
        online: MutableStateFlow<Boolean>,
    ) {
        val engine =
            PlaybackEngine(
                client,
                DeviceProfileBuilder(FixedCodecCapabilities(emptySet())),
                bandwidth = BandwidthMonitor(scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO)),
                linkKind = { kind },
            )
        backgroundScope.launch { engine.prewarmOn(server, online) { auto } }
        runCurrent()
    }

    /** The probe's request runs on OkHttp's threads, outside virtual time: wait for it in real time. */
    private fun probesAfterWait(expected: Int): Int {
        val deadline = System.currentTimeMillis() + 3_000
        while (probes.get() < expected && System.currentTimeMillis() < deadline) Thread.sleep(10)
        return probes.get()
    }

    @Test
    fun `signing in to a server starts the probe before any play`() =
        runTest {
            run(MutableStateFlow("https://remote.example"), MutableStateFlow(true))
            assertEquals(1, probesAfterWait(1))
        }

    @Test
    fun `nothing is probed offline, signed out, on a metered link, or with a fixed quality`() =
        runTest {
            run(MutableStateFlow("https://remote.example"), MutableStateFlow(false))
            run(MutableStateFlow(null), MutableStateFlow(true))
            kind = LinkKind.METERED
            run(MutableStateFlow("https://remote.example"), MutableStateFlow(true))
            kind = LinkKind.WIRELESS
            auto = false
            run(MutableStateFlow("https://remote.example"), MutableStateFlow(true))
            Thread.sleep(200)
            assertEquals(0, probes.get())
        }

    @Test
    fun `coming back online probes`() =
        runTest {
            val online = MutableStateFlow(false)
            run(MutableStateFlow("https://remote.example"), online)
            online.value = true
            runCurrent()
            assertEquals(1, probesAfterWait(1))
        }
}

package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.Player
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.core.downloads.DownloadDatabase
import dev.bitstorm.sashimi.core.downloads.DownloadFileManager
import dev.bitstorm.sashimi.core.downloads.DownloadManager
import dev.bitstorm.sashimi.core.downloads.DownloadRepository
import dev.bitstorm.sashimi.core.downloads.InMemoryKeepNextEpisodesPersistence
import dev.bitstorm.sashimi.core.downloads.InMemoryTierEncodeLedger
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesStore
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesSync
import dev.bitstorm.sashimi.core.downloads.NetworkMonitor
import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.home.InMemoryHiddenSeriesStore
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.playback.CodecCapabilities
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.remote.RemoteControlPresence
import dev.bitstorm.sashimi.core.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The player's decisions, through the real ViewModel, ExoPlayer and
 * negotiation against a local server. No media is served: every stream
 * request fails, which is what most of the decisions are about.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerViewModelTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()
    private lateinit var db: DownloadDatabase

    private val negotiations = Collections.synchronizedList(mutableListOf<String>())
    private val streamRequests = Collections.synchronizedList(mutableListOf<String>())

    /** Segment lookups wait here; open unless a test closes it. */
    @Volatile private var segments = CountDownLatch(0)

    /** Stream requests wait here, so a test decides when a stream fails. */
    @Volatile private var stream = CountDownLatch(1)

    @Before
    fun setUp() {
        runCatching {
            WorkManager.initialize(app, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        }
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    return when {
                        path == "/Items/e1/PlaybackInfo" -> {
                            negotiations += request.body.readUtf8()
                            json(
                                """{"PlaySessionId":"ps${negotiations.size}","MediaSources":[{"Id":"e1","Container":"mp4",""" +
                                    """"SupportsDirectPlay":true,"SupportsDirectStream":true,"SupportsTranscoding":true,"MediaStreams":[]}]}""",
                            )
                        }
                        path.startsWith("/Videos/e1/") -> {
                            streamRequests += path
                            stream.await(20, TimeUnit.SECONDS)
                            MockResponse().setResponseCode(404)
                        }
                        path == "/MediaSegments/e1" -> {
                            segments.await(20, TimeUnit.SECONDS)
                            json("""{"Items":[]}""")
                        }
                        path == "/Users/u1/Items/e1" ->
                            json("""{"Id":"e1","Name":"Pilot","Type":"Episode","SeriesName":"Show","RunTimeTicks":18000000000}""")
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
        server.start()
        db =
            Room
                .inMemoryDatabaseBuilder(app, DownloadDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() {
        segments.countDown()
        stream.countDown()
        store.clear()
        scope.cancel()
        server.shutdown()
        db.close()
    }

    private fun json(body: String) = MockResponse().setBody(body).addHeader("Content-Type", "application/json")

    private fun viewModel(): PlayerViewModel {
        val client = JellyfinClient("test").apply { configure(server.url("/").toString().trimEnd('/'), "token", "u1") }
        val noDecoders =
            object : CodecCapabilities {
                override fun canDecode(mimeType: String) = false
            }
        return PlayerViewModel(
            app = app,
            client = client,
            engine = PlaybackEngine(client, DeviceProfileBuilder(noDecoders)),
            settings = AppSettings(app),
            downloads =
                DownloadManager(
                    context = app,
                    repository = DownloadRepository(db.downloadDao()),
                    fileManager = DownloadFileManager(app),
                    clientFor = { client },
                    networkMonitor = NetworkMonitor(app),
                    authenticated = MutableStateFlow(false),
                    scope = scope,
                    tierEncodes = InMemoryTierEncodeLedger(),
                ),
            itemId = "e1",
            startFromBeginning = false,
            trailerItemId = null,
            downloadServerId = null,
            activeServerId = { "a" },
            remotePresence = RemoteControlPresence(),
            keepNextSync =
                KeepNextEpisodesSync(
                    store = KeepNextEpisodesStore(InMemoryKeepNextEpisodesPersistence()),
                    clientFor = { null },
                    downloads = { emptyList() },
                    enqueue = { _, _, _ -> },
                    delete = { },
                    isOnline = { false },
                    scope = scope,
                ),
            continueWatchingHides = ContinueWatchingHides(InMemoryHiddenSeriesStore()),
        ).also { store.put("player", it) }
    }

    /** Runs the main thread (and its clock) until [condition] holds. */
    private fun until(
        what: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "never: $what" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(2)
        }
    }

    @Test
    fun `a server slow to list intros does not keep the spinner up`() {
        segments = CountDownLatch(1)
        val vm = viewModel()

        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }

        assertEquals("Show", vm.state.value.title)
        assertNull(vm.state.value.error)
        assertEquals(1, negotiations.size)
    }

    @Test
    fun `a stream that fails while the intros are still looked up is recovered`() {
        val vm = viewModel()
        until("the first stream is up") { streamRequests.isNotEmpty() && !vm.state.value.isLoading }
        segments = CountDownLatch(1)
        vm.selectQuality(QualityOption.P720)
        until("the picked quality is loading") { negotiations.size == 2 && streamRequests.size >= 2 }

        stream.countDown()

        until("the failed stream is negotiated again") { negotiations.size >= 3 }
    }

    @Test
    fun `a stream that keeps failing ends in an error with Retry, and Retry starts over`() {
        stream.countDown()
        val vm = viewModel()

        until("the recovery is spent") { vm.state.value.errorRetryable }

        val state = vm.state.value
        assertFalse(state.isLoading)
        assertTrue(state.error.orEmpty().isNotEmpty())
        assertEquals(Player.STATE_IDLE, vm.player.playbackState)
        val spent = negotiations.size
        assertTrue("recovered at least once first: $spent", spent > 1)
        assertTrue("the last resort is a conversion", negotiations.last().contains(""""EnableDirectPlay":false"""))

        vm.retryPlayback()
        until("it is negotiated again") { negotiations.size > spent }
    }
}

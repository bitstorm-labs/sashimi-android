package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.core.downloads.DownloadDatabase
import dev.bitstorm.sashimi.core.downloads.DownloadFileManager
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadManager
import dev.bitstorm.sashimi.core.downloads.DownloadRepository
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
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
import dev.bitstorm.sashimi.core.playback.InMemoryTrackMemoryStore
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.TrackMemory
import dev.bitstorm.sashimi.core.remote.RemoteControlPresence
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.untilOnMain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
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
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Previous and next episode, over a server that remembers where each one was left. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class EpisodeButtonsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()
    private lateinit var db: DownloadDatabase
    private lateinit var manager: DownloadManager
    private val film = checkNotNull(javaClass.getResource("/two-english.mkv")).readBytes()

    /** Season by season: "s1e2" is the second of the first. */
    private val series = mapOf("s1" to listOf("s1e1", "s1e2", "s1e3"), "s2" to listOf("s2e1"))
    private val positions = ConcurrentHashMap<String, Long>()
    private val watched = ConcurrentHashMap.newKeySet<String>()

    /** "Stopped s1e1 at 1000", in the order the server was told. */
    private val told = CopyOnWriteArrayList<String>()
    private val negotiated = CopyOnWriteArrayList<String>()

    /** "Off" answers nothing, as for a phone away from home. */
    @Volatile private var isUp = true

    /** Every answer waits here; open unless a test closes it. */
    @Volatile private var hold = CountDownLatch(0)

    /** The paths that have been answered. */
    private val answered = CopyOnWriteArrayList<String>()

    /** How long it takes to note where something was stopped. */
    @Volatile private var stopTakesMs = 0L

    /** The negotiation of a title waits at its latch. */
    private val holds = ConcurrentHashMap<String, CountDownLatch>()

    private fun titleJson(id: String): String {
        val userData = """"UserData":{"PlaybackPositionTicks":${positions[id] ?: 0},"Played":${id in watched}}"""
        if (id == "film") return """{"Id":"film","Name":"Film","Type":"Movie","RunTimeTicks":$RUNTIME,$userData}"""
        val (season, number) = Regex("s(\\d)e(\\d)").matchEntire(id)!!.destructured
        return """{"Id":"$id","Name":"$id","Type":"Episode","SeriesName":"Show","SeriesId":"show","SeasonId":"s$season",""" +
            """"IndexNumber":$number,"ParentIndexNumber":$season,"RunTimeTicks":$RUNTIME,$userData}"""
    }

    private fun list(items: List<String>) = json("""{"Items":[${items.joinToString()}],"TotalRecordCount":${items.size}}""")

    private fun json(body: String) = MockResponse().setBody(body).addHeader("Content-Type", "application/json")

    private fun note(
        kind: String,
        body: String,
    ) {
        val report = Json.parseToJsonElement(body).jsonObject
        val id = report.getValue("ItemId").jsonPrimitive.content
        val ticks = report["PositionTicks"]?.jsonPrimitive?.long ?: 0
        if (kind == "Stopped") {
            Thread.sleep(stopTakesMs)
            // As a server does: near the end is watched, and starts over.
            if (ticks > RUNTIME * 9 / 10) watched += id
            positions[id] = if (ticks > RUNTIME * 9 / 10) 0 else ticks
        }
        if (kind != "Progress") told += "$kind $id at ${ticks / 10_000}"
    }

    @Before
    fun setUp() {
        runCatching {
            WorkManager.initialize(app, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        }
        AppSettings(app).setResumeThresholdSeconds(0)
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    val path = url.encodedPath
                    hold.await(20, TimeUnit.SECONDS)
                    answered += path
                    if (!isUp) return MockResponse().setResponseCode(503)
                    return when {
                        path.endsWith("/PlaybackInfo") -> {
                            val id = path.split("/")[2]
                            negotiated += id
                            holds[id]?.await(20, TimeUnit.SECONDS)
                            json(
                                """{"PlaySessionId":"ps-$id","MediaSources":[{"Id":"$id","Container":"mkv",""" +
                                    """"SupportsDirectPlay":true,"SupportsDirectStream":true,"MediaStreams":[]}]}""",
                            )
                        }
                        path.startsWith("/Videos/") -> MockResponse().setBody(Buffer().write(film))
                        path == "/Shows/show/Seasons" ->
                            list(series.keys.map { """{"Id":"$it","Name":"$it","Type":"Season","IndexNumber":${it.drop(1)}}""" })
                        path == "/Shows/show/Episodes" -> list(series.getValue(url.queryParameter("SeasonId")!!).map(::titleJson))
                        path.startsWith("/Users/u1/Items/") -> json(titleJson(path.substringAfterLast("/")))
                        path.startsWith("/Users/u1/PlayedItems/") -> json("{}").also { told += "Watched ${path.substringAfterLast("/")}" }
                        path.startsWith("/Sessions/Playing") -> {
                            note(path.substringAfterLast("/").replace("Playing", "Started"), request.body.readUtf8())
                            MockResponse().setResponseCode(204)
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
        server.start()
        db = Room.inMemoryDatabaseBuilder(app, DownloadDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        hold.countDown()
        holds.values.forEach { it.countDown() }
        store.clear()
        server.shutdown()
        runBlocking { withTimeout(10_000) { scope.coroutineContext.job.cancelAndJoin() } }
        db.close()
    }

    private fun open(
        id: String,
        fromBeginning: Boolean = false,
        deletesWatched: Boolean = false,
    ): PlayerViewModel {
        val client = JellyfinClient("test").apply { configure(server.url("/").toString().trimEnd('/'), "token", "u1") }
        val noDecoders =
            object : CodecCapabilities {
                override fun canDecode(mimeType: String) = false
            }
        manager =
            DownloadManager(
                context = app,
                repository = DownloadRepository(db.downloadDao()),
                fileManager = DownloadFileManager(app),
                clientFor = { client },
                networkMonitor = NetworkMonitor(app),
                authenticated = MutableStateFlow(deletesWatched),
                scope = scope,
                tierEncodes = InMemoryTierEncodeLedger(),
                deletesWatched = MutableStateFlow(deletesWatched),
            )
        return PlayerViewModel(
            app = app,
            openedOn = client,
            sharedEngine = PlaybackEngine(client, DeviceProfileBuilder(noDecoders)),
            settings = AppSettings(app),
            downloads = manager,
            itemId = id,
            startFromBeginning = fromBeginning,
            trailerItemId = null,
            downloadServerId = null,
            activeServerId = { "a" },
            isFor = { _, serverId -> serverId == "a" },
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
            trackMemory = TrackMemory(InMemoryTrackMemoryStore()),
        ).also { store.put("player", it) }
    }

    /** Where the last one that came on started. */
    private var startedAtMs = -1L

    /** Waits for [id], and holds it before it ends by itself. */
    private fun PlayerViewModel.isOn(id: String): PlayerViewModel {
        untilOnMain("$id is on") {
            val isOn = item.value?.id == id && player.mediaItemCount > 0 && !state.value.isLoading
            if (isOn) {
                player.pause()
                // The pause is taken on the playback thread. A test that moves the clock next would otherwise,
                // on a busy machine, have the title play through all of that time.
                shadowOf(player.playbackLooper).idle()
                startedAtMs = player.currentPosition
            }
            isOn
        }
        return this
    }

    /** As [untilOnMain], with the clock standing still. */
    private fun untilStill(
        what: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "never: $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(2)
        }
    }

    private fun PlayerViewModel.knows(
        previous: Boolean,
        next: Boolean,
    ) = untilOnMain("previous $previous, next $next, not ${episodeButtons.value}") {
        episodeButtons.value == EpisodeButtons(previous, next)
    }

    private fun PlayerViewModel.leaveAt(
        ms: Long,
        go: PlayerViewModel.() -> Unit,
    ) {
        player.seekTo(ms)
        go()
    }

    private fun downloaded(
        id: String,
        atMs: Long = 0,
        serverId: String = "a",
    ) {
        DownloadFileManager(app).videoFile(DownloadKey(serverId, id), "video.mkv").writeBytes(film)
        val row =
            DownloadedItemEntity(
                itemId = id,
                name = id,
                itemType = "Episode",
                seriesId = "show",
                seasonId = "s${id[1]}",
                seriesName = "Show",
                seasonNumber = id[1].digitToInt(),
                episodeNumber = id[3].digitToInt(),
                runTimeTicks = RUNTIME,
                status = DownloadStatus.COMPLETED.wireName,
                videoFileName = "video.mkv",
                localPositionTicks = atMs * 10_000,
                dateAdded = 1,
                serverId = serverId,
            )
        runBlocking { db.downloadDao().upsert(row) }
    }

    private fun row(id: String) = runBlocking { db.downloadDao().get("a", id) }

    private fun savedMs(id: String) = row(id)!!.localPositionTicks / 10_000

    @Test
    fun `next stops the episode where it is, without finishing it, and plays the one after`() {
        val vm = open("s1e1").isOn("s1e1")
        vm.knows(previous = false, next = true)
        vm.leaveAt(1_000) { playNextEpisode() }
        assertEquals("while it opens neither does anything", EpisodeButtons(), vm.episodeButtons.value)
        assertTrue(vm.state.value.isLoading)
        vm.isOn("s1e2").knows(previous = true, next = true)
        untilOnMain("it is told") { "Started s1e2 at 0" in told }
        assertEquals(listOf("Started s1e1 at 0", "Stopped s1e1 at 1000", "Started s1e2 at 0"), told)
    }

    @Test
    fun `going back soon after, it goes on from where it was left`() {
        stopTakesMs = 200
        val vm = open("s1e1").isOn("s1e1")
        vm.knows(previous = false, next = true)
        vm.leaveAt(1_000) { playNextEpisode() }
        vm.isOn("s1e2").knows(previous = true, next = true)
        vm.leaveAt(500) { playPreviousEpisode() }
        // The player waits only so long for the server to note the stop. On the test's clock, which runs ahead
        // of a slow machine, that would be over before the server had its real time to.
        untilStill("it is asked for again") { negotiated.count { it == "s1e1" } == 2 }
        vm.isOn("s1e1")
        assertTrue("$startedAtMs", startedAtMs in 1_000..1_300)
        vm.knows(previous = false, next = true)
        // And nothing it hears late sends it elsewhere.
        vm.playNextEpisode()
        vm.isOn("s1e2")
        assertTrue("$startedAtMs", startedAtMs in 500..800)
    }

    @Test
    fun `one left near its end is watched, and starts over`() {
        positions["s1e2"] = 5_000_000
        val vm = open("s1e1", fromBeginning = true).isOn("s1e1")
        vm.knows(previous = false, next = true)
        vm.leaveAt(1_900) { playNextEpisode() }
        vm.isOn("s1e2").knows(previous = true, next = true)
        assertTrue("only the first was asked for from its beginning: $startedAtMs", startedAtMs in 500..800)
        untilOnMain("it is watched") { "s1e1" in watched }
        vm.playPreviousEpisode()
        vm.isOn("s1e1")
        assertTrue("$startedAtMs", startedAtMs in 0..300)
    }

    @Test
    fun `from one season to the next and back, and no further than the last`() {
        val vm = open("s1e3").isOn("s1e3")
        vm.knows(previous = true, next = true)
        vm.playNextEpisode()
        vm.isOn("s2e1").knows(previous = true, next = false)
        vm.playNextEpisode()
        assertFalse(vm.state.value.isLoading)
        vm.playPreviousEpisode()
        vm.isOn("s1e3")
    }

    @Test
    fun `quick presses go one episode, and open one stream`() {
        val vm = open("s1e2").isOn("s1e2")
        vm.knows(previous = true, next = true)
        repeat(3) { vm.playNextEpisode() }
        vm.playPreviousEpisode()
        vm.isOn("s1e3").knows(previous = true, next = true)
        assertEquals(listOf("s1e2", "s1e3"), negotiated)
    }

    @Test
    fun `one that is still opening can be left, and only the other plays`() {
        holds["s1e1"] = CountDownLatch(1)
        val vm = open("s1e1")
        vm.knows(previous = false, next = true)
        vm.playNextEpisode()
        vm.isOn("s1e2")
        holds.getValue("s1e1").countDown()
        untilOnMain("it is told") { told.isNotEmpty() }
        var turns = 0
        untilOnMain("anything else had its time") { ++turns > 200 }
        assertEquals(listOf("Started s1e2 at 0"), told)
        assertEquals("s1e2", vm.item.value?.id)
    }

    @Test
    fun `a quality picked on the way is for the episode that comes`() {
        stopTakesMs = 200
        val vm = open("s1e1").isOn("s1e1")
        vm.knows(previous = false, next = true)
        // At once, while the server is still told of the last one.
        vm.leaveAt(1_000) {
            playNextEpisode()
            selectQuality(QualityOption.entries.last())
        }
        vm.isOn("s1e2")
        assertEquals(QualityOption.entries.last(), vm.state.value.selectedQuality)
        assertTrue("$startedAtMs", startedAtMs < 300)
        assertEquals("the last one isn't opened again", listOf("s1e1", "s1e2"), negotiated)
    }

    @Test
    fun `a film has no such buttons`() {
        val vm = open("film").isOn("film")
        vm.playNextEpisode()
        vm.playPreviousEpisode()
        assertNull(vm.episodeButtons.value)
        assertFalse(vm.state.value.isLoading)
        assertFalse(vm.mediaSession.player.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
    }

    @Test
    fun `on Up Next, next is the episode it shows, and there is no previous`() {
        // With it on it would go there by itself.
        AppSettings(app).setAutoPlayNextEpisode(false)
        val vm = open("s1e2").isOn("s1e2")
        vm.knows(previous = true, next = true)
        vm.onPlaybackEnded()
        untilOnMain("the next is offered") { vm.state.value.upNext != null }
        assertEquals(EpisodeButtons(canPlayPrevious = false, canPlayNext = true), vm.episodeButtons.value)
        vm.playPreviousEpisode()
        assertFalse(vm.state.value.isLoading)
        vm.playNextEpisode()
        vm.isOn("s1e3")
        assertNull(vm.state.value.upNext)
        untilOnMain("the next is told too") { "Started s1e3" in told.toString() }
        assertEquals("it ended, so it is watched", 1, told.count { it == "Watched s1e2" })
        assertEquals("and stopped once, at its end", listOf("Stopped s1e2 at ${RUNTIME / 10_000}"), told.filter { "Stopped" in it })
    }

    @Test
    fun `a headset and the system's own controls have them too`() {
        val vm = open("s1e1").isOn("s1e1")
        val connecting = MediaController.Builder(app, vm.mediaSession.token).buildAsync()
        untilOnMain("it is connected") { connecting.isDone }
        val outside = connecting.get()

        fun offers(
            previous: Boolean,
            next: Boolean,
        ) = untilOnMain("previous $previous, next $next") {
            outside.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS) == previous &&
                outside.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT) == next
        }
        offers(previous = true, next = true)
        outside.seekToNext()
        untilOnMain("it goes on") { vm.item.value?.id == "s1e2" }
        vm.isOn("s1e2")
        offers(previous = true, next = true)
        outside.seekToPrevious()
        untilOnMain("it goes back") { vm.item.value?.id == "s1e1" }
        vm.isOn("s1e1")
        outside.release()
    }

    @Test
    fun `with no episode before it, a headset's previous starts it over`() {
        for (id in listOf("film", "s1e1")) {
            val vm = open(id).isOn(id)
            if (id != "film") vm.knows(previous = false, next = true)
            vm.player.seekTo(1_000)
            assertTrue(vm.mediaSession.player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS))
            vm.mediaSession.player.seekToPrevious()
            assertEquals(id, 0L, vm.player.currentPosition)
            assertEquals(id, vm.item.value?.id)
            store.clear()
        }
    }

    @Test
    fun `pressed again on the way, or at the end, it starts nothing over`() {
        val vm = open("s1e2").isOn("s1e2")
        vm.knows(previous = true, next = true)
        vm.player.seekTo(1_000)
        repeat(2) { vm.mediaSession.player.seekToPrevious() }
        vm.isOn("s1e1").knows(previous = false, next = true)
        untilOnMain("the one left is told") { "Stopped s1e2 at 1000" in told }
        vm.player.seekTo(1_000)
        vm.onPlaybackEnded()
        vm.mediaSession.player.seekToPrevious()
        assertEquals(1_000L, vm.player.currentPosition)
    }

    /** Neither the network's own time nor the retries' are waited for: the server never answers. */
    @Test
    fun `a download opens at once, and has its neighbours at once, whatever the server does`() {
        for (id in listOf("s1e1", "s1e2", "s1e3")) downloaded(id, atMs = 500)
        hold = CountDownLatch(1)

        fun quickly(
            what: String,
            then: () -> Unit,
        ) {
            // On the test's clock, which runs ahead of a slow machine. With the server waited for it was 130 s.
            val start = SystemClock.elapsedRealtime()
            then()
            val took = SystemClock.elapsedRealtime() - start
            assertTrue("$what took $took ms", took < 60_000)
        }
        val vm = open("s1e2")
        quickly("opening") { vm.isOn("s1e2") }
        assertTrue("$startedAtMs", startedAtMs in 500..800)
        quickly("finding the others") { vm.knows(previous = true, next = true) }
        vm.playNextEpisode()
        quickly("going on") { vm.isOn("s1e3").knows(previous = true, next = false) }
        vm.playPreviousEpisode()
        vm.isOn("s1e2").knows(previous = true, next = true)
        // Its picture would be looked for in the app itself, which isn't there.
        runBlocking { db.downloadDao().delete("a", "s1e3") }
        vm.onPlaybackEnded()
        quickly("Up Next") { untilOnMain("it is offered") { vm.state.value.upNext != null } }
    }

    @Test
    fun `an answer that comes later has the last word on what is beside a download`() {
        downloaded("s1e1")
        downloaded("s1e3")
        hold = CountDownLatch(1)
        val vm = open("s1e3").isOn("s1e3")
        vm.knows(previous = true, next = false)
        hold.countDown()
        // The next season's isn't here, so this is the server's word, and the one before comes with it.
        vm.knows(previous = true, next = true)
        vm.playPreviousEpisode()
        vm.isOn("s1e2")
    }

    @Test
    fun `a download goes on from where another device left it, unless the viewer has gone elsewhere`() {
        positions["s1e1"] = 12_000_000
        downloaded("s1e1", atMs = 300)
        open("s1e1").let { vm ->
            // The answer is in time on the test's clock, however long this machine takes over it.
            untilStill("it goes there") { vm.player.currentPosition in 1_200..1_500 }
            vm.isOn("s1e1")
        }
        untilOnMain("it is told so") { told.any { it.startsWith("Started s1e1 at 12") } }
        store.clear()
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(10)
        }

        positions["s1e1"] = 12_000_000
        downloaded("s1e1", atMs = 300)
        told.clear()
        hold = CountDownLatch(1)
        val vm = open("s1e1").isOn("s1e1")
        vm.seekToAbsolute(700)
        hold.countDown()
        untilOnMain("it is told where that is") { "Started s1e1 at 700" in told }
        assertEquals(700L, vm.player.currentPosition)
    }

    @Test
    fun `an answer that comes too late moves nobody, and the server keeps its place`() {
        positions["s1e1"] = 12_000_000
        downloaded("s1e1", atMs = 300)
        hold = CountDownLatch(1)
        val vm = open("s1e1").isOn("s1e1")
        val at = vm.player.currentPosition
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4))
        hold.countDown()
        untilOnMain("it has answered") { "/Users/u1/Items/s1e1" in answered }
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(2)
        }
        // Pausing takes a moment to arrive; the server's place is much further on.
        assertTrue("${vm.player.currentPosition}", vm.player.currentPosition in at..at + 200)
        assertEquals(emptyList<String>(), told)
        assertEquals(12_000_000L, positions["s1e1"])
    }

    @Test
    fun `what the player says it can do itself doesn't take them away`() {
        val vm = open("s1e2").isOn("s1e2")
        vm.knows(previous = true, next = true)
        val told = CopyOnWriteArrayList<Player.Commands>()
        vm.mediaSession.player.addListener(
            object : Player.Listener {
                override fun onAvailableCommandsChanged(commands: Player.Commands) {
                    told += commands
                }
            },
        )
        vm.player.clearMediaItems()
        untilOnMain("it says so") { told.isNotEmpty() }
        assertTrue(told.last().contains(Player.COMMAND_SEEK_TO_NEXT))
        assertEquals(vm.mediaSession.player.availableCommands, told.last())
    }

    @Test
    fun `left from outside the app it waits for the viewer`() {
        val vm = open("s1e1").isOn("s1e1")
        vm.knows(previous = false, next = true)
        vm.onBackgrounded()
        vm.playNextEpisode()
        untilOnMain("it is loaded") { vm.item.value?.id == "s1e2" && vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        assertFalse(vm.player.playWhenReady)
    }

    @Test
    fun `without the server it goes from download to download, each from its own place`() {
        isUp = false
        downloaded("s1e1")
        downloaded("s1e3", atMs = 500)
        downloaded("s2e1")
        val vm = open("s1e1").isOn("s1e1")
        vm.knows(previous = false, next = true)
        vm.leaveAt(1_000) { playNextEpisode() }
        vm.isOn("s1e3").knows(previous = true, next = true)
        assertTrue("$startedAtMs", startedAtMs in 500..800)
        assertEquals(1_000L, savedMs("s1e1"))
        vm.leaveAt(1_500) { playPreviousEpisode() }
        vm.isOn("s1e1")
        assertTrue("$startedAtMs", startedAtMs in 1_000..1_300)
        assertEquals(1_500L, savedMs("s1e3"))
        assertTrue("told to the server once it is back", row("s1e3")!!.pendingProgressSync)
    }

    @Test
    fun `closing on the way to another download keeps both places`() {
        downloaded("s1e1")
        downloaded("s1e2", atMs = 500)
        val vm = open("s1e1").isOn("s1e1")
        vm.knows(previous = false, next = true)
        // Until then a place is only kept here, and told later.
        untilOnMain("the server is told of it") { "Started s1e1 at" in told.toString() }
        stopTakesMs = 1_000
        vm.leaveAt(1_000) { playNextEpisode() }
        vm.playerListener.onIsPlayingChanged(false)
        vm.onPlaybackEnded()
        store.clear()
        // Not where: whoever leaves again at once is told to be where they came in, and the rest goes with the next sync.
        untilOnMain("it is told") { "Stopped s1e1" in told.toString() }
        assertEquals(1_000L, savedMs("s1e1"))
        assertTrue(row("s1e1")!!.pendingProgressSync)
        assertEquals(500L, savedMs("s1e2"))
        assertEquals(emptyList<String>(), told.filter { "s1e2" in it })
    }

    @Test
    fun `from a download to a stream the place is the download's`() {
        downloaded("s1e1")
        val vm = open("s1e1").isOn("s1e1")
        vm.knows(previous = false, next = true)
        // Until then a place is only kept here, and told later.
        untilOnMain("the server is told of it") { "Started s1e1 at" in told.toString() }
        vm.leaveAt(1_000) { playNextEpisode() }
        vm.isOn("s1e2")
        vm.player.seekTo(300)
        store.clear()
        untilOnMain("it is told") { "Stopped s1e2 at 300" in told }
        assertEquals(1_000L, savedMs("s1e1"))
        assertTrue("told with the next sync, whatever was said on leaving", row("s1e1")!!.pendingProgressSync)
        assertTrue("$told", told.indexOfFirst { "Stopped s1e1" in it } in 0 until told.indexOfFirst { "Started s1e2" in it })
    }

    @Test
    fun `from another server's download it goes on to that server's`() {
        downloaded("s1e1", serverId = "b")
        downloaded("s1e2", atMs = 500, serverId = "b")
        val vm = open("s1e1").isOn("s1e1")
        vm.knows(previous = false, next = true)
        // The active server's own, meanwhile: another title for all we know.
        downloaded("s1e2", atMs = 1_200)
        vm.playNextEpisode()
        vm.isOn("s1e2")
        assertTrue("$startedAtMs", startedAtMs in 500..800)
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `a download left at its end is deleted when watched ones are, and one left halfway stays`() {
        val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wifi = ShadowNetworkCapabilities.newInstance()
        shadowOf(wifi).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, wifi)
        for ((atMs, stays) in listOf(1_000L to true, 1_950L to false)) {
            downloaded("s1e1")
            downloaded("s1e2")
            val vm = open("s1e1", fromBeginning = true, deletesWatched = true).isOn("s1e1")
            vm.knows(previous = false, next = true)
            vm.leaveAt(atMs) { playNextEpisode() }
            vm.isOn("s1e2").knows(previous = true, next = true)
            if (!stays) untilOnMain("it goes") { row("s1e1") == null }
            assertEquals(stays, row("s1e1") != null)
            assertTrue("the one playing stays", row("s1e2") != null)
            store.clear()
        }
    }

    private companion object {
        const val RUNTIME = 20_000_000L
    }
}

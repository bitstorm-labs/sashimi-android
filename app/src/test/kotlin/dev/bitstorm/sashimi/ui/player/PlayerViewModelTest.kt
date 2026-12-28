package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.cast.CastSessionPlayer
import dev.bitstorm.sashimi.core.cast.CastConnection
import dev.bitstorm.sashimi.core.cast.CastPlayback
import dev.bitstorm.sashimi.core.cast.CastRelay
import dev.bitstorm.sashimi.core.cast.FakeCastDevices
import dev.bitstorm.sashimi.core.cast.FakeTv
import dev.bitstorm.sashimi.core.cast.InMemoryCastLedger
import dev.bitstorm.sashimi.core.cast.TvEnd
import dev.bitstorm.sashimi.core.cast.TvState
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.downloads.DownloadDao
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
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.playback.AudioOutput
import dev.bitstorm.sashimi.core.playback.CodecCapabilities
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.playback.FixedCodecCapabilities
import dev.bitstorm.sashimi.core.playback.InMemoryTrackMemoryStore
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.TrackMemory
import dev.bitstorm.sashimi.core.remote.RemoteControlPresence
import dev.bitstorm.sashimi.core.server.LocalNetwork
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.english
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** A channel the server can't say anything about. */
private const val FAILS = "fails"

/** Nobody there: a proxy answers for the server. */
private const val AWAY = "away"

private const val RUNTIME = 18_000_000_000L

private const val CONVERTED_SEGMENT_SECONDS = 3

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

    // Read by the test while the server still adds to them.
    private val negotiations = CopyOnWriteArrayList<String>()
    private val streamRequests = CopyOnWriteArrayList<String>()

    /** Segment lookups wait here; open unless a test closes it. */
    @Volatile private var segments = CountDownLatch(0)

    private val itemRequests = CopyOnWriteArrayList<String>()

    /** The item's own lookup waits here; open unless a test closes it. */
    @Volatile private var item = CountDownLatch(0)

    /** Where the server has the first episode. */
    private var firstLeftAtTicks = 0L

    private fun episode(number: Int) =
        """{"Id":"e$number","Name":"Episode $number","Type":"Episode","SeriesName":"Show","SeriesId":"s1","SeasonId":"se1",""" +
            """"IndexNumber":$number,"ParentIndexNumber":1,"RunTimeTicks":18000000000,""" +
            """"UserData":{"PlaybackPositionTicks":${if (number == 1) firstLeftAtTicks else 0},"Played":false}}"""

    /** As Jellyfin: with the item, and not in a list of episodes. */
    private fun chaptersOf(number: Int): String {
        val names = listOf("Opening", "Storm", "Credits")
        val all = chapterStartsMs.mapIndexed { index, ms -> """{"StartPositionTicks":${ms * 10_000},"Name":"${names[index]} $number"}""" }
        return ""","Chapters":$all"""
    }

    /** The first episode's, when it has any. */
    private var credits = ""

    private var chapterStartsMs = listOf(0L, 600_000L)

    private var episodes = 2

    /** What the server says of the second episode waits here; open unless a test closes it. */
    @Volatile private var second = CountDownLatch(0)

    /** The saved servers the player's client is signed in to. */
    private var signedInTo = setOf("a")

    /** Stream requests wait here, so a test decides when a stream fails. */
    @Volatile private var stream = CountDownLatch(1)

    private var itemStatus = 200

    /** The film's audio, as the server lists it. */
    private var sound = """"MediaStreams":[]"""

    /** The second episode's tracks, when they aren't the first one's. */
    private var nextSound: String? = null
    private var clock = 0L
    private val memory = TrackMemory(InMemoryTrackMemoryStore()) { clock }

    /** The film itself; without one its stream fails. */
    private var film: ByteArray? = null

    /** Whether the server converts it. */
    private var converts = false

    /** Whether it does when the app insists. */
    private var convertsOnDemand = false

    @Before
    fun setUp() {
        runCatching {
            WorkManager.initialize(app, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        }
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    paths += path
                    return when {
                        path.startsWith("/VirtualChannels") -> broadcast(path)
                        path == "/Users/Me" ->
                            json("""{"Id":"u1","Policy":{"EnableVideoPlaybackTranscoding":true,"EnableAudioPlaybackTranscoding":true}}""")
                        path.startsWith("/Items/e") && path.endsWith("/PlaybackInfo") -> {
                            val id = path.split("/")[2]
                            val tracks = nextSound.takeIf { id == "e2" } ?: sound
                            val body = request.body.readUtf8()
                            val isForced = """"EnableDirectPlay":false""" in body
                            negotiations += body
                            json(
                                """{"PlaySessionId":"ps${negotiations.size}","MediaSources":[{"Id":"$id","Container":"mp4",""" +
                                    """"SupportsDirectPlay":true,"SupportsDirectStream":true,"SupportsTranscoding":true,$tracks""" +
                                    (
                                        if (converts ||
                                            (convertsOnDemand && isForced)
                                        ) {
                                            ""","TranscodingUrl":"/videos/$id/master.m3u8?PlaySessionId=ps${negotiations.size}""""
                                        } else {
                                            ""
                                        }
                                    ) +
                                    "}]}",
                            )
                        }
                        "/Subtitles/" in path -> MockResponse().setBody("WEBVTT\n\n00:00.000 --> 00:02.000\n$path\n")
                        path.startsWith("/videos/e") -> conversion(path)
                        path.startsWith("/Sessions/Playing") -> {
                            told += request.body.readUtf8()
                            MockResponse().setResponseCode(204)
                        }
                        path.startsWith("/Videos/e") && film != null -> MockResponse().setBody(Buffer().write(film!!))
                        path.startsWith("/Videos/e") -> {
                            streamRequests += path
                            stream.await(20, TimeUnit.SECONDS)
                            MockResponse().setResponseCode(404)
                        }
                        path == "/MediaSegments/e1" -> {
                            segments.await(20, TimeUnit.SECONDS)
                            json("""{"Items":[${listOf(intro, credits).filter { it.isNotEmpty() }.joinToString()}]}""")
                        }
                        Regex("/Users/u1/Items/e[123]").matches(path) -> {
                            itemRequests += path
                            item.await(20, TimeUnit.SECONDS)
                            if (path.endsWith("e2")) second.await(20, TimeUnit.SECONDS)
                            val number = path.last().digitToInt()
                            if (itemStatus ==
                                200
                            ) {
                                json(episode(number).dropLast(1) + chaptersOf(number) + "}")
                            } else {
                                MockResponse().setResponseCode(itemStatus)
                            }
                        }
                        path == "/Shows/s1/Episodes" -> json("""{"Items":${(1..episodes).map(::episode)},"TotalRecordCount":$episodes}""")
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
        item.countDown()
        second.countDown()
        stream.countDown()
        tuning.countDown()
        store.clear()
        castScope.cancel()
        server.shutdown()
        // Joined: a job still reading the closed database fails whichever test runs next.
        runBlocking { withTimeout(10_000) { scope.coroutineContext.job.cancelAndJoin() } }
        db.close()
    }

    private val paths = CopyOnWriteArrayList<String>()

    /**
     * What the player asked a conversion for, by number. They are [CONVERTED_SEGMENT_SECONDS] long. Nothing here
     * can decode them, so it only takes the one it starts with.
     */
    private val convertedSegments = CopyOnWriteArrayList<Int>()

    /** Whether the server has them. */
    @Volatile private var conversionWorks = true

    /** What the server was told about where playback is. */
    private val told = CopyOnWriteArrayList<String>()

    /** The first episode's intro, as the server lists it. */
    private var intro = ""

    /**
     * As Jellyfin converts: the playlist covers the whole title wherever playback was asked to start,
     * and nothing in the address says where that is.
     */
    private fun conversion(path: String): MockResponse {
        val playlist = MockResponse().addHeader("Content-Type", "application/vnd.apple.mpegurl")
        return when {
            path.endsWith("/master.m3u8") -> playlist.setBody("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=4000000\nmain.m3u8\n")
            path.endsWith("/main.m3u8") -> {
                val all =
                    List(
                        (RUNTIME / 10_000_000 / CONVERTED_SEGMENT_SECONDS).toInt(),
                    ) { "#EXTINF:$CONVERTED_SEGMENT_SECONDS.0,\nhls1/main/$it.ts\n" }
                val head = "#EXTM3U\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:$CONVERTED_SEGMENT_SECONDS\n"
                playlist.setBody(head + "#EXT-X-MEDIA-SEQUENCE:0\n" + all.joinToString("") + "#EXT-X-ENDLIST\n")
            }
            else -> {
                convertedSegments += path.substringAfterLast('/').removeSuffix(".ts").toInt()
                if (!conversionWorks) return MockResponse().setResponseCode(404)
                MockResponse().setBody(Buffer().write(checkNotNull(javaClass.getResource("/converted-segment.ts")).readBytes()))
            }
        }
    }

    /** What each channel airs, by its id. Null is off the air. */
    private val airs = Collections.synchronizedMap(mutableMapOf<String, String?>())

    /** A channel's answer waits here; open unless a test closes it. */
    @Volatile private var tuning = CountDownLatch(0)

    /** The list of channels waits here too, and can be missing. */
    @Volatile private var listing = CountDownLatch(0)

    @Volatile private var hasList = true

    private fun broadcast(path: String): MockResponse {
        if (path == "/VirtualChannels") {
            listing.await(20, TimeUnit.SECONDS)
            if (!hasList) return MockResponse().setResponseCode(404)
            return json(airs.keys.mapIndexed { index, id -> """{"Id":"$id","Name":"Channel $id","Number":${index + 1}}""" }.toString())
        }
        if (!path.endsWith("/NowPlaying")) return MockResponse().setResponseCode(404)
        tuning.await(20, TimeUnit.SECONDS)
        val answer = airs[path.split("/")[2]] ?: return MockResponse().setResponseCode(204)
        return when (answer) {
            FAILS -> MockResponse().setResponseCode(500)
            AWAY -> MockResponse().setResponseCode(503)
            else -> json(answer)
        }
    }

    private fun airing(
        itemId: String,
        offsetSeconds: Int = 600,
        isBreak: Boolean = false,
    ): String {
        val start = Instant.now().minusSeconds(offsetSeconds.toLong())
        return """{"ItemId":"$itemId","StartPositionSeconds":$offsetSeconds,"StartUtc":"$start","EndUtc":"${start.plusSeconds(1_800)}",""" +
            """"IsBreak":$isBreak}"""
    }

    private fun watching(channel: String): PlayerViewModel {
        val vm = viewModel(itemId = "", channelId = channel)
        until("it is on") { !vm.state.value.isLoading }
        return vm
    }

    private fun startedAtTicks(negotiation: String) =
        Regex(""""StartTimeTicks":(\d+)""").find(negotiation)?.run { groupValues[1].toLong() } ?: 0

    private fun startedAtSeconds(negotiation: String) = startedAtTicks(negotiation) / 10_000_000

    private val PlayerViewModel.channelName get() = channel.value?.channel?.name

    @Test
    fun `a channel is joined where it is, and nothing of it reaches the server's history`() {
        airs["a"] = airing("e1")
        val vm = watching("a")
        assertTrue("with everyone else: ${startedAtSeconds(negotiations.single())}", startedAtSeconds(negotiations.single()) in 600..640)
        assertEquals(
            "Show" to "S1 E1 · Episode 1",
            vm.state.value.title to
                vm.state.value.subtitle
                    ?.english(),
        )
        assertEquals("Channel a", vm.channelName)
        assertTrue(
            vm.channel.value!!
                .showsBar,
        )
        until("it has played a while") { vm.state.value.skipSegment == null && streamRequests.isNotEmpty() }
        repeat(1_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
        store.clear()
        val told = paths.filter { it.startsWith("/Sessions") || "PlayedItems" in it || "UserData" in it || "HideFromResume" in it }
        assertEquals("twenty seconds of it, and leaving", emptyList<String>(), told)
        assertFalse("nor are its intros looked up", paths.any { "MediaSegments" in it })
    }

    @Test
    fun `a channel can't be wound, from the player or from outside it`() {
        airs["a"] = airing("e1")
        val vm = watching("a")
        val before = vm.player.currentPosition
        vm.skipBy(60_000)
        vm.seekToAbsolute(0)
        vm.setSpeed(2f)
        assertEquals(before, vm.player.currentPosition)
        assertEquals(1f, vm.state.value.speed)
        val outside = UnseekablePlayer(vm.player)
        assertFalse(outside.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertFalse(outside.availableCommands.contains(Player.COMMAND_SEEK_FORWARD))
        assertTrue(outside.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
        outside.seekTo(0)
        outside.seekForward()
        assertEquals(before, vm.player.currentPosition)
    }

    @Test
    fun `what a channel ends goes on with what is on next, and not with the next episode`() {
        airs["a"] = airing("e1", offsetSeconds = 1_799)
        val vm = watching("a")
        airs["a"] = airing("e2", offsetSeconds = 0)
        vm.onPlaybackEnded()
        until("the next programme is on") {
            vm.state.value.subtitle
                ?.english() == "S1 E2 · Episode 2" &&
                !vm.state.value.isLoading
        }
        assertNull(vm.state.value.upNext)
        assertFalse(vm.state.value.playbackEnded)
        assertTrue(startedAtSeconds(negotiations.last()) < 30)
        assertFalse(paths.any { "PlayedItems" in it })
    }

    @Test
    fun `an answer lost between two programmes isn't the end of the channel`() {
        airs["a"] = airing("e1", offsetSeconds = 1_799)
        val vm = watching("a")
        airs["a"] = FAILS
        vm.onPlaybackEnded()
        val asked = paths.count { it.endsWith("/NowPlaying") }
        // One question is already sent up to four times.
        until("it gave up, and asked again") { paths.count { it.endsWith("/NowPlaying") } >= asked + 5 }
        assertNull(vm.state.value.error)
        airs["a"] = airing("e2", offsetSeconds = 0)
        until("the next programme is on") {
            vm.state.value.subtitle
                ?.english() == "S1 E2 · Episode 2" &&
                !vm.state.value.isLoading
        }
    }

    @Test
    fun `changing the channel as a programme ends, with nothing else on, still goes on with the next`() {
        airs["a"] = airing("e1", offsetSeconds = 1_799)
        airs["b"] = null
        val vm = watching("a")
        airs["a"] = airing("e2", offsetSeconds = 0)
        vm.onPlaybackEnded()
        vm.changeChannel(up = true)
        until("the next programme is on") {
            vm.state.value.subtitle
                ?.english() == "S1 E2 · Episode 2" &&
                !vm.state.value.isLoading
        }
        assertEquals("Channel a", vm.channelName)
    }

    @Test
    fun `a break says what comes, and it starts by itself`() {
        airs["a"] = airing("e2", offsetSeconds = -20, isBreak = true).replace("-20,", "0,")
        val vm = watching("a")
        assertEquals(
            "e2",
            vm.channel.value
                ?.upNext
                ?.item
                ?.id,
        )
        assertTrue("nothing is opened yet", negotiations.isEmpty())
        vm.selectQuality(QualityOption.P720)
        assertTrue("a pick waits for it too", negotiations.isEmpty())
        airs["a"] = airing("e2", offsetSeconds = 0)
        until("it is on") { negotiations.isNotEmpty() && !vm.state.value.isLoading }
        assertNull(vm.channel.value?.upNext)
        assertEquals(QualityOption.P720, vm.state.value.selectedQuality)
    }

    @Test
    fun `nobody there, the next programme waits for them`() {
        airs["a"] = airing("e2", offsetSeconds = 0, isBreak = true)
        // Gone before it looks for the next one: it asks only then whether anybody is there.
        val vm = viewModel(itemId = "", channelId = "a").also { it.onBackgrounded() }
        until("the break is on") { !vm.state.value.isLoading }
        airs["a"] = airing("e2")
        repeat(2_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
        assertTrue("not a stream for an empty room", negotiations.isEmpty())
        vm.onForegrounded()
        until("back, it is on") { negotiations.isNotEmpty() }
    }

    @Test
    fun `up and down change the channel, past one that is off the air`() {
        airs["a"] = airing("e1")
        airs["b"] = null
        airs["c"] = airing("e2")
        val vm = watching("a")
        vm.changeChannel(up = true)
        until(
            "the next one with something on",
        ) {
            vm.channelName == "Channel c" &&
                vm.state.value.subtitle
                    ?.english() == "S1 E2 · Episode 2"
        }
        vm.changeChannel(up = true)
        until("and round") { vm.channelName == "Channel a" && negotiations.size == 3 }
    }

    private fun timesAsked(channel: String) = paths.count { it == "/VirtualChannels/$channel/NowPlaying" }

    private fun askedFor(channel: String) = timesAsked(channel) > 0

    @Test
    fun `a channel the server has trouble with is passed, a server that is away isn't asked for every one`() {
        airs["a"] = airing("e1")
        airs["b"] = FAILS
        airs["c"] = airing("e2")
        airs["d"] = AWAY
        airs["e"] = airing("e1")
        val vm = watching("a")
        vm.changeChannel(up = true)
        until("past the bad one") {
            vm.channelName == "Channel c" &&
                vm.state.value.subtitle
                    ?.english() == "S1 E2 · Episode 2"
        }
        vm.changeChannel(up = true)
        until("it says so") {
            vm.state.value.notice
                ?.english() == "Couldn't change the channel. Try again."
        }
        assertFalse(askedFor("e"))
        assertEquals("Channel c", vm.channelName)
        assertEquals("what was on goes on", 2, negotiations.size)
    }

    @Test
    fun `what was on fails during the search, and nothing else is on, it is tuned in to again`() {
        airs["a"] = airing("e1")
        airs["b"] = null
        val vm = watching("a")
        tuning = CountDownLatch(1)
        vm.changeChannel(up = true)
        until("on the way") { vm.channelName == "Channel b" }
        stream.countDown()
        until("the picture has failed") { vm.player.playerError != null }
        assertEquals(1, negotiations.size)
        tuning.countDown()
        until("opened again") { negotiations.size > 1 }
        assertEquals("Channel a", vm.channelName)
    }

    @Test
    fun `a pick made on the way to another channel is for that one`() {
        airs["a"] = airing("e1")
        airs["b"] = airing("e2")
        val vm = watching("a")

        fun media() =
            vm.player.currentMediaItem
                ?.localConfiguration
                ?.uri
        val first = media()
        tuning = CountDownLatch(1)
        vm.changeChannel(up = true)
        until("on the way") { vm.channelName == "Channel b" }
        vm.selectQuality(QualityOption.P720)
        tuning.countDown()
        // In the player: one still on its way would be opened again whatever was picked.
        until("there") { media() != null && media() != first && !vm.state.value.isLoading }
        assertEquals("Channel b", vm.channelName)
        assertEquals("only the new one was opened", 2, negotiations.size)
        assertEquals(QualityOption.P720, vm.state.value.selectedQuality)

        airs["a"] = null
        tuning = CountDownLatch(1)
        vm.changeChannel(up = true)
        until("on the way again") { vm.channelName == "Channel a" }
        vm.selectQuality(QualityOption.AUTO)
        tuning.countDown()
        // Tuned in to again. A failing stream is opened again as well, but without asking what is on.
        until("nothing else on, it is for this one") { timesAsked("b") == 2 && negotiations.size > 2 }
        assertEquals("Channel b", vm.channelName)
    }

    @Test
    fun `a programme that ends on the way to another channel doesn't keep the viewer`() {
        airs["a"] = airing("e1", offsetSeconds = 1_799)
        airs["b"] = airing("e2")
        val vm = watching("a")
        tuning = CountDownLatch(1)
        vm.changeChannel(up = true)
        until("on the way") { vm.channelName == "Channel b" }
        vm.onPlaybackEnded()
        tuning.countDown()
        until("there") {
            vm.state.value.subtitle
                ?.english() == "S1 E2 · Episode 2" &&
                !vm.state.value.isLoading
        }
        assertEquals("Channel b", vm.channelName)
    }

    @Test
    fun `a channel picked in the guide is on, and one off the air leaves what plays`() {
        airs["a"] = airing("e1")
        airs["b"] = null
        airs["c"] = airing("e2")
        val vm = watching("a")
        vm.tuneTo(VirtualChannel("a", "Channel a"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertEquals("already there", 1, negotiations.size)
        vm.selectQuality(QualityOption.P720)
        assertNotNull("no change of channel to wait for", vm.state.value.switchingTo)
        until("the pick is there") { negotiations.size == 2 && !vm.state.value.isLoading }
        vm.tuneTo(VirtualChannel("b", "Channel b"))
        until("it says so") {
            vm.state.value.notice
                ?.english() == "Channel b is off the air right now."
        }
        assertEquals("Channel a", vm.channelName)
        assertEquals(2, negotiations.size)
        vm.tuneTo(VirtualChannel("c", "Channel c"))
        until("it is on") {
            vm.channelName == "Channel c" &&
                vm.state.value.subtitle
                    ?.english() == "S1 E2 · Episode 2"
        }
    }

    @Test
    fun `presses made while the list of channels still loads all count`() {
        listOf("a", "b", "c", "d").forEach { airs[it] = airing(if (it == "d") "e2" else "e1") }
        hasList = false
        val vm = watching("a")
        hasList = true
        listing = CountDownLatch(1)
        repeat(3) {
            vm.changeChannel(up = true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        }
        listing.countDown()
        until("three up") {
            vm.channelName == "Channel d" &&
                vm.state.value.subtitle
                    ?.english() == "S1 E2 · Episode 2"
        }
    }

    @Test
    fun `quick presses count from the last one, and only that is opened`() {
        listOf("a", "b", "c", "d").forEach { airs[it] = airing(if (it == "d") "e2" else "e1") }
        val vm = watching("a")
        tuning = CountDownLatch(1)
        repeat(3) {
            vm.changeChannel(up = true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        }
        tuning.countDown()
        until("three up") {
            vm.channelName == "Channel d" &&
                vm.state.value.subtitle
                    ?.english() == "S1 E2 · Episode 2"
        }
        assertEquals("the first and the last", 2, negotiations.size)
    }

    @Test
    fun `with nothing else on, the channel stays and says why`() {
        airs["a"] = airing("e1")
        airs["b"] = null
        val vm = watching("a")
        vm.changeChannel(up = false)
        until("it says so") {
            vm.state.value.notice
                ?.english() == "No other channel is on right now."
        }
        assertEquals("Channel a", vm.channelName)
        assertEquals(1, negotiations.size)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `a channel off the air says so, and Retry asks again`() {
        airs["a"] = null
        val vm = viewModel(itemId = "", channelId = "a")
        until("it says so") { vm.state.value.error != null }
        assertEquals(PlayerViewModel.OFF_AIR_MESSAGE, vm.state.value.error)
        assertTrue(vm.state.value.errorRetryable)
        airs["a"] = airing("e1")
        vm.retryPlayback()
        until("it is on") { vm.state.value.error == null && !vm.state.value.isLoading }
        assertEquals("Channel a", vm.channelName)
    }

    @Test
    fun `who paused falls behind, and the bar stays until they go on`() {
        airs["a"] = airing("e1")
        val vm = watching("a")
        vm.player.pause()
        until("the bar is there") { vm.channel.value?.showsBar == true && vm.state.value.showPlayButton }
        repeat(6_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
        assertTrue("two minutes: ${vm.behindLiveMs}", vm.behindLiveMs in 115_000..130_000)
        assertTrue(
            vm.channel.value!!
                .showsBar,
        )
        vm.player.play()
        until("it goes") { vm.channel.value?.showsBar == false }
    }

    private fun json(body: String) = MockResponse().setBody(body).addHeader("Content-Type", "application/json")

    private fun jellyfin(http: OkHttpClient = OkHttpClient()) =
        JellyfinClient("test", httpClient = http).apply { configure(server.url("/").toString().trimEnd('/'), "token", "u1") }

    private fun viewModel(
        offersDownloads: Boolean = true,
        http: OkHttpClient = OkHttpClient(),
        itemId: String = "e1",
        channelId: String? = null,
        client: MediaServerClient = jellyfin(http),
        cast: CastPlayback? = null,
    ): PlayerViewModel {
        val noDecoders =
            object : CodecCapabilities {
                override fun canDecode(mimeType: String) = false
            }
        return PlayerViewModel(
            app = app,
            openedOn = client,
            sharedEngine = PlaybackEngine(client, DeviceProfileBuilder(noDecoders)),
            settings = AppSettings(app),
            downloads =
                DownloadManager(
                    context = app,
                    repository = DownloadRepository(heldDao(db.downloadDao())),
                    fileManager = DownloadFileManager(app),
                    clientFor = { client },
                    networkMonitor = NetworkMonitor(app),
                    authenticated = MutableStateFlow(false),
                    scope = scope,
                    tierEncodes = InMemoryTierEncodeLedger(),
                ),
            itemId = itemId,
            startFromBeginning = false,
            trailerItemId = null,
            downloadServerId = null,
            activeServerId = { "a" },
            isFor = { _, serverId -> serverId in signedInTo },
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
            trackMemory = memory,
            offersDownloads = offersDownloads,
            channelId = channelId,
            serverId = "a",
            cast = cast,
        ).also { store.put("player", it) }
    }

    // MARK: - On a TV

    private val tvs = FakeCastDevices()

    /** On the main thread, which waits for the other one at the end. */
    private val castScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun casting(): CastPlayback {
        val here = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)) as Inet4Address
        return CastPlayback(
            devices = tvs,
            startRelay = { CastRelay.start(it, listOf(LocalNetwork(here, 8, open = { error("Not for this") }))) { OkHttpClient() } },
            isStillAt = { _, _ -> true },
            engineFor = {
                PlaybackEngine(it, DeviceProfileBuilder(FixedCodecCapabilities(emptySet(), emptyMap(), AudioOutput(emptySet(), 2))))
            },
            settings = AppSettings(app),
            trackMemory = memory,
            ledger = InMemoryCastLedger(),
            presence = RemoteControlPresence(),
            keepNext = null,
            hides = null,
            scope = castScope,
            now = SystemClock::elapsedRealtime,
        )
    }

    private fun PlayerViewModel.isOnAt(ms: Long) {
        until("it is on") { player.mediaItemCount > 0 && !state.value.isLoading }
        player.seekTo(ms)
    }

    @Test
    fun `a TV goes on where the phone is, and the phone falls silent`() {
        convertsOnDemand = true
        val cast = casting()
        val vm = viewModel(cast = cast)
        vm.isOnAt(620_000)
        assertTrue(vm.canCast)
        vm.castTo("tv")
        until("on the TV") { tvs.tv.loaded.isNotEmpty() }
        assertEquals(620_000L, tvs.tv.video.startMs)
        assertEquals("Show", tvs.tv.video.title)
        assertFalse(vm.player.isPlaying)
        until("the phone's own stream is over") { paths.any { it == "/Sessions/Playing/Stopped" } }
        val stops = paths.count { it == "/Sessions/Playing/Stopped" }
        closedAndSettled()
        assertEquals("said once, and nothing from the phone after it", stops, paths.count { it == "/Sessions/Playing/Stopped" })
        cast.stop(bringsBack = false)
    }

    @Test
    fun `a download that goes on on the TV has its place saved first`() {
        downloaded("e1", 0)
        convertsOnDemand = true
        val cast = casting()
        val vm = viewModel(cast = cast)
        until("it is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.player.pause()
        vm.player.seekTo(1_000)
        vm.castTo("tv")
        until("on the TV") { tvs.tv.loaded.isNotEmpty() }
        assertEquals(1_000L, tvs.tv.video.startMs)
        assertFalse("paused here, paused there", tvs.tv.video.plays)
        until("saved") { saved("e1").first == 10_000_000L }
        cast.stop(bringsBack = false)
    }

    @Test
    fun `back from the TV it goes on here, and stands still when somebody else stopped it`() {
        convertsOnDemand = true
        val cast = casting()
        viewModel(cast = cast).run {
            isOnAt(620_000)
            castTo("tv")
        }
        until("on the TV") { cast.state.value?.isPlaying == true }
        store.clear()
        tvs.tv.positionMs = 700_000
        cast.seekTo(700_000)
        cast.stop(bringsBack = true)
        val back = viewModel(cast = cast)
        until("it is on") { back.player.mediaItemCount > 0 && !back.state.value.isLoading }
        assertEquals("not from where the server has it", 700L, startedAtSeconds(negotiations.last()))
        assertTrue(back.player.playWhenReady)
        assertNull(back.state.value.notice)

        back.castTo("tv")
        until("on the TV again") { cast.state.value?.isPlaying == true }
        store.clear()
        tvs.tv.says(TvState.IDLE, TvEnd.STOPPED)
        until("over") { cast.state.value == null }
        val still = viewModel(cast = cast)
        until("it is on") { still.player.mediaItemCount > 0 && !still.state.value.isLoading }
        assertFalse(still.player.playWhenReady)
        assertEquals(
            "Stopped on Living Room TV.",
            still.state.value.notice
                ?.english(),
        )
    }

    @Test
    fun `a player closed before the TV answers takes it back`() {
        tvs.answers = false
        val cast = casting()
        val vm = viewModel(cast = cast)
        vm.isOnAt(0)
        vm.castTo("tv")
        until("asked for") { tvs.connection.value is CastConnection.Connecting }
        store.clear()
        tvs.connection.value = CastConnection.Connected(FakeTv())
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
        assertNull(cast.state.value)
    }

    /** As when the phone is locked right after the TV was picked. */
    private fun leftWhileConnecting(
        cast: CastPlayback,
        vm: PlayerViewModel,
    ) {
        tvs.answers = false
        vm.isOnAt(620_000)
        vm.castTo("tv")
        until("asked for") { tvs.connection.value is CastConnection.Connecting }
        vm.onBackgrounded()
        tvs.connection.value = CastConnection.Connected(tvs.tv)
        until("on the TV") { cast.state.value?.item != null && cast.state.value?.isLoading == false }
    }

    private fun PlayerViewModel.comesBack() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5))
        onForegrounded()
        castScope.launch { returnFromTv() }
    }

    @Test
    fun `left before the TV answers, it still plays there`() {
        convertsOnDemand = true
        val cast = casting()
        val vm = viewModel(cast = cast)
        leftWhileConnecting(cast, vm)
        assertTrue(tvs.tv.video.plays)
        assertEquals(620_000L, tvs.tv.video.startMs)
        cast.stop(bringsBack = false)
    }

    @Test
    fun `paused and left before the TV answers, it is paused there`() {
        convertsOnDemand = true
        val cast = casting()
        val vm = viewModel(cast = cast)
        vm.isOnAt(620_000)
        vm.player.pause()
        leftWhileConnecting(cast, vm)
        assertFalse(tvs.tv.video.plays)
        cast.stop(bringsBack = false)
    }

    @Test
    fun `a player that finds the TV done when the app comes back goes on from there`() {
        convertsOnDemand = true
        val cast = casting()
        val vm = viewModel(cast = cast)
        leftWhileConnecting(cast, vm)
        cast.seekTo(700_000)
        tvs.tv.says(TvState.IDLE, TvEnd.STOPPED)
        until("over") { !cast.isInUse.value }
        assertTrue(vm.state.value.isLoading)
        vm.comesBack()
        until("it is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        assertEquals(700L, startedAtSeconds(negotiations.last()))
        assertFalse("nobody pressed play", vm.player.playWhenReady)
        vm.player.play()
        assertTrue(vm.player.playWhenReady)
    }

    @Test
    fun `it goes on with the episode the TV got to, and closes after the last`() {
        convertsOnDemand = true
        val cast = casting()
        val vm = viewModel(cast = cast)
        leftWhileConnecting(cast, vm)
        until("its neighbours are known") {
            cast.state.value
                ?.neighbours
                ?.next != null
        }
        cast.playNext()
        until("the next is on") { tvs.tv.loaded.size == 2 && cast.state.value?.isLoading == false }
        cast.stop(bringsBack = false)
        vm.comesBack()
        until("it is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        assertTrue(vm.state.value.title, "Episode 2" in "${vm.state.value.title} ${vm.state.value.subtitle}")

        episodes = 2
        tvs.answers = true
        vm.player.play()
        vm.castTo("tv")
        until("on the TV again") { tvs.tv.loaded.size == 3 && cast.state.value?.isPlaying == true }
        cast.seekTo(cast.state.value!!.durationMs - 1_000)
        until("near its end") { cast.positionMs > 0 }
        tvs.tv.says(TvState.IDLE, TvEnd.FINISHED)
        until("over") { !cast.isInUse.value }
        vm.comesBack()
        until("closed") { vm.state.value.playbackEnded }
    }

    /** Other apps can read what the session says, and the system shows it on the lock screen. */
    @Test
    fun `the system's controls steer the TV, and are told no address`() {
        convertsOnDemand = true
        val cast = casting()
        viewModel(cast = cast).run {
            isOnAt(620_000)
            castTo("tv")
        }
        until("on the TV") { cast.state.value?.isPlaying == true && cast.state.value?.item != null }
        val outside = CastSessionPlayer(cast, Looper.getMainLooper(), { it }) { EpisodeLetters.ENGLISH }
        outside.show("e1", byteArrayOf(1))
        val item = checkNotNull(outside.currentMediaItem)
        assertNull(item.localConfiguration)
        assertNull(item.requestMetadata.mediaUri)
        assertNull(item.mediaMetadata.artworkUri)
        val said = "${item.toBundle()} ${item.mediaMetadata.toBundle()}"
        assertFalse(said, "127.0.0.1" in said || "token" in said || "http" in said || server.port.toString() in said)
        assertEquals("Episode 1", item.mediaMetadata.title.toString())
        assertEquals("Show · S1:E1 · Living Room TV", item.mediaMetadata.subtitle.toString())
        assertEquals(620_000L, outside.currentPosition)
        assertTrue(outside.isPlaying)

        outside.seekForward()
        assertEquals("seek 630000", tvs.tv.told.last())
        outside.seekBack()
        assertEquals("seek 620000", tvs.tv.told.last())
        outside.pause()
        until("paused") { cast.state.value?.isPlaying == false }
        assertEquals("pause", tvs.tv.told.last())
        outside.setDeviceVolume(20, 0)
        assertEquals(1f, tvs.tv.volume)
        until("its neighbours are known") {
            cast.state.value
                ?.neighbours
                ?.next != null
        }
        outside.refresh()
        outside.seekToNext()
        until("the next is on") { cast.state.value?.itemId == "e2" && tvs.tv.loaded.size == 2 }
        outside.refresh()
        assertNull("the last one's picture", outside.mediaMetadata.artworkData)
        outside.stop()
        until("over") { cast.state.value == null }
        assertEquals(true, tvs.stoppedTv)
        outside.release()
    }

    @Test
    fun `a channel, and a download of a server this isn't signed in to, stay here`() {
        airs["a"] = airing("e1")
        assertFalse(viewModel(itemId = "", channelId = "a", cast = casting()).canCast)
        signedInTo = emptySet()
        assertFalse(viewModel(cast = casting()).canCast)
        signedInTo = setOf("a")
        assertFalse("nothing to cast with", viewModel().canCast)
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

    // A position is a title's own only once its media is in the player.

    private fun downloaded(
        id: String,
        atTicks: Long,
    ) {
        val key = DownloadKey("a", id)
        val video = checkNotNull(javaClass.getResource("/two-english.mkv")).readBytes()
        DownloadFileManager(app).videoFile(key, "video.mkv").writeBytes(video)
        val row =
            DownloadedItemEntity(
                itemId = id,
                name = id,
                itemType = "Episode",
                seriesId = "s1",
                seriesName = "Show",
                seasonId = "se1",
                seasonNumber = 1,
                episodeNumber = id.drop(1).toInt(),
                runTimeTicks = RUNTIME,
                status = DownloadStatus.COMPLETED.wireName,
                videoFileName = "video.mkv",
                localPositionTicks = atTicks,
                dateAdded = 1,
                serverId = "a",
            )
        runBlocking { db.downloadDao().upsert(row) }
    }

    /** The download that is held as the player opens it. */
    @Volatile private var held: String? = null

    /** At which look at its row: the second is for its file, and the third once that is there. */
    private var heldAt = 3
    private val isHeld = CompletableDeferred<Unit>()
    private val goOn = CompletableDeferred<Unit>()
    private val looks = AtomicInteger()

    private fun heldDao(dao: DownloadDao) =
        object : DownloadDao by dao {
            override suspend fun get(
                serverId: String,
                itemId: String,
            ): DownloadedItemEntity? {
                if (itemId == held && looks.incrementAndGet() >= heldAt) {
                    isHeld.complete(Unit)
                    goOn.await()
                }
                return dao.get(serverId, itemId)
            }
        }

    private fun saved(id: String) = runBlocking { db.downloadDao().get("a", id)!!.let { it.localPositionTicks to it.pendingProgressSync } }

    /** Ends the first episode, and holds back the second while it is opened. */
    private fun PlayerViewModel.endsAndOpensTheNext() {
        player.pause()
        player.seekTo(1_000)
        onPlaybackEnded()
        until("the next is offered") { state.value.upNext != null }
        // Not before: its picture would be looked for in the app itself, which isn't there.
        downloaded("e2", RUNTIME / 4)
        until("its end is saved") { saved("e1").first == RUNTIME }
        held = "e2"
        playUpNext()
        until("it is looked up") { isHeld.isCompleted }
    }

    /** What the player still says belongs to the first one. */
    private fun PlayerViewModel.saysWhereItIs() {
        playerListener.onIsPlayingChanged(false)
        onPlaybackEnded()
    }

    private fun closedAndSettled() {
        store.clear()
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
        Thread.sleep(200)
    }

    @Test
    fun `closing while the next download is opened leaves its position alone`() {
        downloaded("e1", 0)
        val vm = viewModel()
        until("the first is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.endsAndOpensTheNext()
        vm.saysWhereItIs()
        closedAndSettled()
        assertEquals(RUNTIME / 4 to false, saved("e2"))
        assertEquals("the first one stays finished", RUNTIME to true, saved("e1"))
    }

    @Test
    fun `a quality picked while the next download is opened isn't for the end of the last one`() {
        downloaded("e1", 0)
        val vm = viewModel()
        until("the first is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.endsAndOpensTheNext()
        assertTrue("there is nothing to pick for until then", vm.state.value.isLoading)
        vm.selectQuality(QualityOption.P720)
        goOn.complete(Unit)
        until("it is on") { negotiations.isNotEmpty() && !vm.state.value.isLoading }
        assertEquals(0L, startedAtSeconds(negotiations.single()))
        closedAndSettled()
        assertEquals("the first one stays finished", RUNTIME to true, saved("e1"))
        assertTrue("${saved("e2")}", saved("e2").first < RUNTIME / 4)
    }

    /** What plays then is the next one, streamed. */
    @Test
    fun `one picked before that download's file is found isn't saved as the last one's place`() {
        heldAt = 2
        downloaded("e1", 0)
        val vm = viewModel()
        until("the first is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.endsAndOpensTheNext()
        vm.selectQuality(QualityOption.P720)
        goOn.complete(Unit)
        until("it is on") { negotiations.isNotEmpty() && !vm.state.value.isLoading }
        closedAndSettled()
        assertEquals(RUNTIME to true, saved("e1"))
    }

    @Test
    fun `one picked on the way to the next stream isn't either`() {
        firstLeftAtTicks = 1_000_000_000
        val vm = viewModel()
        until("the first is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.player.pause()
        assertEquals(1_000_000_000L, startedAtTicks(negotiations.single()))
        vm.onPlaybackEnded()
        until("the next is offered") { vm.state.value.upNext != null }
        vm.playUpNext()
        until("it is on its way") { vm.state.value.isLoading }
        vm.selectQuality(QualityOption.P720)
        until("it is on") { vm.item.value?.id == "e2" && !vm.state.value.isLoading }
        assertTrue("$negotiations", negotiations.drop(1).all { startedAtTicks(it) == 0L })
    }

    @Test
    fun `nor is one picked as the same one starts again`() {
        downloaded("e1", 0)
        val vm = viewModel()
        until("it is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.player.pause()
        vm.player.seekTo(1_500)
        vm.selectQuality(QualityOption.P720)
        until("it is streamed") { negotiations.size == 1 && !vm.state.value.isLoading && vm.player.mediaItemCount > 0 }
        assertEquals(15_000_000L, startedAtTicks(negotiations.single()))
        vm.onPlaybackEnded()
        until("the next is offered") { vm.state.value.upNext != null }
        // The download is looked up again meanwhile.
        vm.replayEnded()
        vm.selectQuality(QualityOption.P480)
        until("it is on again") { negotiations.size > 1 && !vm.state.value.isLoading && vm.player.mediaItemCount > 0 }
        assertEquals(0L, startedAtTicks(negotiations.last()))
    }

    @Test
    fun `closing while a download is opened keeps where it was left`() {
        downloaded("e1", RUNTIME / 4)
        held = "e1"
        viewModel()
        until("it is looked up") { isHeld.isCompleted }
        closedAndSettled()
        assertEquals(RUNTIME / 4 to false, saved("e1"))
    }

    @Test
    fun `nor does a stream say anything about the next one before it is there`() {
        film = checkNotNull(javaClass.getResource("/two-english.mkv")).readBytes()
        val told = CopyOnWriteArrayList<String>()
        val http =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    if ("/Sessions" in request.url.encodedPath || "PlayedItems" in request.url.encodedPath) {
                        told += request.url.encodedPath + " " + Buffer().also { request.body?.writeTo(it) }.readUtf8()
                    }
                    // The next one is never negotiated to the end.
                    if (request.url.encodedPath == "/Items/e2/PlaybackInfo") Thread.sleep(1_000)
                    chain.proceed(request)
                }.build()
        val vm = viewModel(http = http)
        until("the first is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.player.pause()
        vm.onPlaybackEnded()
        until("the next is offered") { vm.state.value.upNext != null }
        vm.playUpNext()
        until("it is looked up") { vm.state.value.isLoading }
        vm.saysWhereItIs()
        closedAndSettled()
        assertTrue("$told", told.any { "e1" in it })
        assertEquals(emptyList<String>(), told.filter { "e2" in it })
    }

    @Test
    fun `a watched download starts at the beginning, one left halfway where it was`() {
        for ((at, seconds) in listOf(RUNTIME to 0L, RUNTIME * 95 / 100 to 0L, 5_000_000L to 500L)) {
            downloaded("e1", at)
            val vm = viewModel()
            var from = -1L
            until("it is on") {
                if (vm.player.mediaItemCount > 0 && from < 0) {
                    from = vm.player.currentPosition
                    vm.player.pause()
                }
                from >= 0 && !vm.state.value.isLoading
            }
            assertTrue("$at: $from", from in seconds..seconds + 200)
            assertNull(vm.state.value.upNext)
            closedAndSettled()
        }
    }

    /** In its small window, say. The ids mean nothing there, or another title. */
    @Test
    fun `a player stays on its server when the viewer switches to another one`() {
        val asked = CopyOnWriteArrayList<String>()
        val http =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val url = chain.request().url
                    asked += "${url.host} ${url.encodedPath}"
                    // The other server has nothing to say.
                    if (url.host == "away.test") throw IOException("away") else chain.proceed(chain.request())
                }.build()
        val shared = jellyfin(http)
        val vm = viewModel(client = shared)
        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        shared.configure("http://away.test", "other-token", "u2")
        store.clear()
        until("it says it has stopped") { asked.any { it.endsWith("/Sessions/Playing/Stopped") } }
        assertEquals(emptyList<String>(), asked.filter { it.startsWith("away.test") })
    }

    @Test
    fun `artwork and channels stay on the player's server when the viewer switches to another one`() {
        val asked = CopyOnWriteArrayList<String>()
        val http = OkHttpClient.Builder().addInterceptor { it.also { asked += it.request().url.host }.proceed(it.request()) }.build()
        airs["a"] = airing("e1")
        airs["b"] = airing("e2")
        val shared = jellyfin(http)
        val vm = viewModel(itemId = "", channelId = "a", client = shared)
        until("it is on") { !vm.state.value.isLoading }
        val before = asked.size
        shared.configure("http://away.test", "other-token", "u2")
        vm.changeChannel(up = true)
        until("the other channel is on") {
            vm.state.value.subtitle
                ?.english() == "S1 E2 · Episode 2" &&
                !vm.state.value.isLoading
        }
        assertEquals(setOf(server.hostName), asked.drop(before).toSet())
        assertEquals(
            server.hostName,
            vm.player.mediaMetadata.artworkUri
                ?.host,
        )
    }

    @Test
    fun `a player goes on with the newer token when the same person signs in again`() {
        val tokens = CopyOnWriteArrayList<String>()
        val http =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    if (request.url.encodedPath == "/Sessions/Playing/Stopped") {
                        tokens += "${request.url.host} ${request.header("Authorization")?.substringAfter("Token=")}"
                    }
                    chain.proceed(request)
                }.build()
        val shared = jellyfin(http)
        val vm = viewModel(client = shared)
        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        shared.clearCredentials()
        shared.configure(server.url("/").toString().trimEnd('/'), "newer", "u1")
        // Nor is it forgotten by a switch.
        shared.configure("http://away.test", "other-token", "u2")
        store.clear()
        until("it says it has stopped") { tokens.isNotEmpty() }
        assertEquals("${server.hostName} \"newer\"", tokens.first())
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
    fun `a title that can't be opened says why`() {
        val said =
            listOf(403, 404).associateWith { status ->
                itemStatus = status
                store.clear()
                val vm = viewModel()
                until("it says so") { vm.state.value.error != null }
                vm.state.value.error
                    ?.english()
            }
        assertEquals(
            mapOf(
                403 to "Couldn't load this title. Your account isn't allowed to see it.",
                404 to "Couldn't load this title. It's no longer on your server.",
            ),
            said,
        )
    }

    @Test
    fun `playback keeps trying a server that can't be reached, unlike a page`() {
        val asked = AtomicInteger()
        val unreachable =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    if (chain.request().url.encodedPath == "/Users/u1/Items/e1") asked.incrementAndGet()
                    throw SocketTimeoutException("no connection")
                }.build()
        viewModel(http = unreachable)
        until("all four tries for the title") { asked.get() == 4 }
    }

    @Test
    fun `leaving while it loads never starts playing in the background`() {
        val vm = viewModel()
        vm.onBackgrounded()
        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        assertFalse(vm.player.playWhenReady)
        // Starting and then pausing is not enough: that already stops another app's music.
        val audio = shadowOf(app.getSystemService(AudioManager::class.java))
        assertNull("sound was never asked for", audio.lastAudioFocusRequest)

        // The media session stays reachable: Play on the launcher or a headset.
        vm.player.play()
        until("the main thread has caught up") { true }
        assertFalse(vm.player.playWhenReady)

        vm.onForegrounded()
        vm.player.play()
        assertTrue(vm.player.playWhenReady)
    }

    // MARK: - A conversion covers the whole title

    /** Opens a converted first episode left at [seconds], and pauses it there. */
    private fun convertedFrom(seconds: Long): PlayerViewModel {
        converts = true
        firstLeftAtTicks = seconds * 10_000_000
        val vm = viewModel()
        until("the picture is there") { vm.player.playbackState == Player.STATE_READY && !vm.state.value.isLoading }
        vm.player.pause()
        return vm
    }

    private fun assertPictureAt(
        seconds: Long,
        vm: PlayerViewModel,
    ) {
        assertEquals("the picture", seconds / CONVERTED_SEGMENT_SECONDS, convertedSegments.first().toLong())
        assertTrue("the player: ${vm.player.currentPosition}", vm.player.currentPosition / 1_000 in seconds..seconds + 2)
        assertEquals("what the app takes it for", vm.player.currentPosition, vm.absolutePositionMs)
    }

    private fun toldSeconds() =
        told.mapNotNull {
            Regex(""""PositionTicks":(\d+)""")
                .find(it)
                ?.groupValues
                ?.get(1)
                ?.toLong()
                ?.div(10_000_000)
        }

    @Test
    fun `a converted title goes on where it was left, and that is what the server is told`() {
        val vm = convertedFrom(seconds = 600)
        assertPictureAt(600, vm)
        assertEquals(RUNTIME / 10_000, vm.player.duration)
        vm.player.play()
        until("it has played on") { vm.player.currentPosition > 612_000 }
        vm.player.pause()
        val at = vm.player.currentPosition / 1_000
        until("it says how far it is") { toldSeconds().any { it >= 605 } }
        store.clear()
        until("it says it has stopped") { "/Sessions/Playing/Stopped" in paths }
        assertTrue("$at: ${toldSeconds()}", toldSeconds().all { it in 600..at + 1 })
    }

    @Test
    fun `going back past where a conversion was resumed is a jump in the same stream`() {
        val vm = convertedFrom(seconds = 600)
        vm.skipBy(-10_000)
        assertEquals(590, vm.player.currentPosition / 1_000)
        vm.seekToAbsolute(60_000)
        assertEquals(60, vm.player.currentPosition / 1_000)
        assertEquals(vm.player.currentPosition, vm.absolutePositionMs)
        assertEquals("nothing was asked for again", 1, negotiations.size)
    }

    @Test
    fun `an intro in a resumed conversion is skipped to its end`() {
        intro = """{"Id":"i","Type":"Intro","StartTicks":5900000000,"EndTicks":6600000000}"""
        val vm = convertedFrom(seconds = 600)
        vm.player.play()
        until("it is offered") { vm.state.value.skipSegment != null }
        vm.skipCurrentSegment()
        assertEquals(660, vm.player.currentPosition / 1_000)
    }

    @Test
    fun `another quality or soundtrack goes on where the picture was`() {
        sound = """"MediaStreams":[{"Type":"Audio","Index":1,"Language":"eng"},{"Type":"Audio","Index":2,"Language":"jpn"}]"""
        val vm = convertedFrom(seconds = 0)
        vm.seekToAbsolute(900_000)
        val changes =
            listOf<() -> Unit>(
                { vm.selectQuality(QualityOption.P720) },
                {
                    vm.selectAudioTrack(
                        vm.state.value.audioTracks
                            .last(),
                    )
                },
            )
        for ((index, change) in changes.withIndex()) {
            convertedSegments.clear()
            change()
            until("the new stream is there") {
                negotiations.size == index + 2 && convertedSegments.isNotEmpty() && vm.player.playbackState == Player.STATE_READY
            }
            vm.player.pause()
            assertPictureAt(900, vm)
        }
    }

    @Test
    fun `a conversion that fails is tried again from the same place, and the next episode starts at its beginning`() {
        converts = true
        firstLeftAtTicks = 6_000_000_000
        conversionWorks = false
        val vm = viewModel()
        until("it is negotiated again") { negotiations.size > 1 }
        conversionWorks = true
        until("it is back") { vm.player.playbackState == Player.STATE_READY && !vm.state.value.isLoading }
        vm.player.pause()
        assertPictureAt(600, vm)
        assertEquals("every time", setOf(200), convertedSegments.toSet())

        convertedSegments.clear()
        vm.onPlaybackEnded()
        until("the next is offered") { vm.state.value.upNext != null }
        vm.playUpNext()
        until("it is on") { convertedSegments.isNotEmpty() && vm.player.playbackState == Player.STATE_READY }
        vm.player.pause()
        assertPictureAt(0, vm)
    }

    // MARK: - The track that plays, not only the one that is ticked

    /** Two English soundtracks and three English subtitles (3 plain, 4 SDH, 5 forced); with [files], 6 plain and 7 SDH beside it. */
    private fun twoEnglish(files: Boolean = false) {
        film = javaClass.getResourceAsStream("/two-english.mkv")!!.readBytes()

        fun stream(
            type: String,
            codec: String,
            index: Int,
            isExternal: Boolean = false,
        ) = """{"Type":"$type","Index":$index,"Language":"eng","Codec":"$codec","IsExternal":$isExternal}"""
        val inFile = (1..2).map { stream("Audio", "aac", it) } + (3..5).map { stream("Subtitle", "subrip", it) }
        val beside = if (files) (6..7).map { stream("Subtitle", "subrip", it, isExternal = true) } else emptyList()
        sound = """"MediaStreams":[${(beside + inFile).joinToString()}]"""
    }

    /** The player's own id of the subtitle it shows, without what it puts before those of merged files. */
    private fun PlayerViewModel.shownSubtitle(): String? =
        player.currentTracks.groups
            .firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            ?.getTrackFormat(0)
            ?.id
            ?.substringAfter(':')

    private fun picking(vararg subtitles: Pair<Int, String>) {
        val vm = viewModel()
        until("the tracks are known") {
            vm.player.currentTracks.groups
                .isNotEmpty() &&
                !vm.state.value.isLoading
        }
        // It lasts two seconds, and would be over.
        vm.player.pause()
        for ((index, id) in subtitles) {
            vm.selectSubtitle(index)
            until("subtitle $index plays") { vm.shownSubtitle() == id }
        }
        vm.selectSubtitle(PlayerUiState.OFF_SUBTITLE)
        until("none plays") { vm.shownSubtitle() == null }
        repeat(50) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
        assertNull("and none after that", vm.shownSubtitle())
        assertEquals("nothing had to be asked for again: ${vm.state.value.notice}", 1, negotiations.size)
    }

    // Inside the file the player numbers from 1, the server from 0.

    @Test
    fun `of subtitles in one language inside the file, the picked one plays`() {
        twoEnglish()
        picking(4 to "5", 3 to "4", 5 to "6")
    }

    @Test
    fun `and with files beside it, those and the ones inside it`() {
        twoEnglish(files = true)
        picking(7 to "sub-7", 4 to "5", 6 to "sub-6", 5 to "6", 3 to "4")
    }

    @Test
    fun `a converted film plays the picked one too, inside the file or beside it`() {
        twoEnglish(files = true)
        converts = true
        picking(7 to "sub-7", 4 to "sub-4", 6 to "sub-6", 3 to "sub-3", 5 to "sub-5")
    }

    @Test
    fun `of soundtracks in one language, the picked one plays`() {
        twoEnglish(files = true)
        val vm = viewModel()
        until("the tracks are known") {
            vm.player.currentTracks.groups
                .isNotEmpty() &&
                !vm.state.value.isLoading
        }
        for (track in vm.state.value.audioTracks
            .reversed()) {
            vm.selectAudioTrack(track)
            // Nothing here can decode sound, so what the player is told to play.
            val picked =
                vm.player.trackSelectionParameters.overrides.keys
                    .single { it.type == C.TRACK_TYPE_AUDIO }
            assertEquals("0:${track.index + 1}", picked.getFormat(0).id)
        }
    }

    @Test
    fun `building the activity again doesn't interrupt playback`() {
        val vm = viewModel()
        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        assertTrue(vm.player.playWhenReady)
        vm.onRebuilding()
        assertTrue(vm.player.playWhenReady)
        vm.onForegrounded()
        repeat(500) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
        assertTrue(vm.player.playWhenReady)
    }

    @Test
    fun `an activity that isn't back soon after a rebuild has been left`() {
        val vm = viewModel()
        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.onRebuilding()
        // Built again behind another app, or with the screen off: it never starts.
        until("it stops by itself") { !vm.player.playWhenReady }
        vm.onForegrounded()
        assertFalse("and doesn't start by itself either", vm.player.playWhenReady)
    }

    @Test
    fun `a rebuild while the app is in the background starts nothing`() {
        val vm = viewModel()
        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.onBackgrounded()
        vm.onRebuilding()
        vm.onForegrounded()
        assertFalse(vm.player.playWhenReady)
    }

    @Test
    fun `the next episode has its own chapters, though its list doesn't say them`() {
        val vm = viewModel()
        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        assertEquals(listOf("Opening 1" to 0L, "Storm 1" to 600_000L), vm.chapters.value.map { it.title to it.startMs })
        vm.onPlaybackEnded()
        until("Up Next is there") { vm.state.value.upNext != null }
        vm.playUpNext()
        until("the second one's") {
            vm.chapters.value
                .firstOrNull()
                ?.title == "Opening 2"
        }
    }

    @Test
    fun `chapters that come late are not the next episode's`() {
        episodes = 3
        second = CountDownLatch(1)
        val vm = viewModel()
        for (number in 2..3) {
            until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
            vm.onPlaybackEnded()
            until("Up Next is there") {
                vm.state.value.upNext
                    ?.state
                    ?.episode
                    ?.id == "e$number"
            }
            vm.playUpNext()
        }

        fun first() =
            vm.chapters.value
                .firstOrNull()
                ?.title
        until("the third one's") { first() == "Opening 3" }
        second.countDown()
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(10)
        }
        assertEquals("Opening 3", first())
    }

    /** Going to one would end the title, and count it as watched. */
    @Test
    fun `a chapter at or past the end of the video is none, once its length is known`() {
        film = checkNotNull(javaClass.getResource("/two-english.mkv")).readBytes()
        chapterStartsMs = listOf(0L, 1_000L, 600_000L)
        val vm = viewModel()
        until("the last one is gone") { vm.chapters.value.map { it.startMs } == listOf(0L, 1_000L) }
        store.clear()
        chapterStartsMs = listOf(0L, 600_000L)
        val other = viewModel()
        until("it plays") { other.player.duration in 1..10_000 }
        until("one alone is none") { other.chapters.value.isEmpty() }
    }

    @Test
    fun `a jump past the end goes nowhere, and watches nothing`() {
        downloaded("e1", 0)
        val vm = viewModel()
        until("it is on") { vm.player.duration in 1..10_000 && !vm.state.value.isLoading }
        vm.player.pause()
        vm.player.seekTo(500)
        // Within what the title is said to last, and past that too.
        for (ms in listOf(600_000L, RUNTIME / 10_000 + 1)) {
            vm.seekToAbsolute(ms)
            repeat(50) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
            assertEquals("$ms", 500L, vm.player.currentPosition)
            assertNull(vm.state.value.upNext)
        }
        assertTrue("${saved("e1")}", saved("e1").first < RUNTIME / 2)
        vm.player.play()
        vm.seekToAbsolute(RUNTIME / 10_000)
        until("the end of the bar is the end") { vm.state.value.upNext != null }
        until("and is watched") { saved("e1").first == RUNTIME }
    }

    /** Says to be half an hour long, and is two seconds. */
    private fun longerThanItsVideo(): PlayerViewModel {
        downloaded("e1", 0)
        val vm = viewModel()
        until("it is on") { vm.player.duration in 1..10_000 && !vm.state.value.isLoading }
        vm.player.pause()
        vm.player.seekTo(500)
        return vm
    }

    private fun PlayerViewModel.endsWatched() {
        until("what is next is offered") { state.value.upNext != null }
        until("it is watched") { saved("e1").first == RUNTIME }
    }

    @Test
    fun `Forward ends a title that is shorter than the server says`() {
        val vm = longerThanItsVideo()
        vm.skipBy(10_000)
        assertTrue("at once: ${vm.player.currentPosition}", vm.player.duration - vm.player.currentPosition < 10)
        vm.player.play()
        vm.endsWatched()
    }

    @Test
    fun `Skip Credits does too`() {
        credits = """{"Id":"c","ItemId":"e1","Type":"Outro","StartTicks":0,"EndTicks":6000000000}"""
        val vm = longerThanItsVideo()
        vm.player.play()
        until("they are offered") { vm.state.value.skipSegment != null }
        vm.player.pause()
        vm.skipCurrentSegment()
        vm.endsWatched()
    }

    @Test
    fun `how long the last episode was says nothing of the next one`() {
        film = checkNotNull(javaClass.getResource("/two-english.mkv")).readBytes()
        val vm = viewModel()
        until("the first one's length is known") { vm.player.duration in 1..10_000 && vm.chapters.value.isEmpty() }
        vm.onPlaybackEnded()
        until("Up Next is there") { vm.state.value.upNext != null }
        // Its stream waits.
        film = null
        vm.playUpNext()
        until("its chapters are there") { vm.chapters.value.map { it.title } == listOf("Opening 2", "Storm 2") }
    }

    @Test
    fun `a download of a server that is gone says where to sign in for another quality`() {
        signedInTo = emptySet()
        downloaded("e1", 0)
        val vm = viewModel(client = JellyfinClient("test"))
        until("it is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.selectQuality(QualityOption.P720)
        assertEquals(
            "To change the quality, sign in to the server this download is from.",
            vm.state.value.notice
                ?.english(),
        )
        assertFalse(vm.state.value.isLoading)
    }

    /** Opened while the phone thinks it is offline, say. */
    @Test
    fun `another server's download only plays, and nothing goes from one server to the other`() {
        signedInTo = setOf("b")
        downloaded("e1", 0)
        val vm = viewModel()
        until("it is on") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.player.pause()
        vm.player.seekTo(700)
        vm.playerListener.onIsPlayingChanged(false)
        until("its position is kept for its own server") { saved("e1") == 7_000_000L to true }
        vm.selectQuality(QualityOption.P720)
        assertEquals(
            "This download is from another server.",
            vm.state.value.notice
                ?.english(),
        )
        assertFalse(vm.state.value.isLoading)
        vm.onPlaybackEnded()
        until("it is over") { vm.state.value.playbackEnded }
        closedAndSettled()
        assertNull(runBlocking { db.downloadDao().get("a", "e1")!!.chapters })
        assertEquals("this one is asked and told nothing", emptyList<String>(), paths.toList())
    }

    @Test
    fun `Up Next that appears after leaving waits for the viewer`() {
        val vm = viewModel()
        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.onPlaybackEnded()
        vm.onBackgrounded()
        until("Up Next is there") { vm.state.value.upNext != null }
        assertEquals(
            true,
            vm.state.value.upNext
                ?.state
                ?.paused,
        )
        vm.onForegrounded()
        assertEquals(
            false,
            vm.state.value.upNext
                ?.state
                ?.paused,
        )
    }

    @Test
    fun `a server too slow to answer offers Retry, and Retry replaces the first try`() {
        item = CountDownLatch(1)
        val vm = viewModel()
        until("it gives up waiting") { vm.state.value.error != null }
        assertTrue(vm.state.value.errorRetryable)

        vm.retryPlayback()
        until("it asks again") { itemRequests.size == 2 }
        item.countDown()
        until("the stream is loaded") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        repeat(50) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }
        assertEquals("one stream, not one for each try", 1, negotiations.size)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `a TV isn't told to download what it can't reach`() {
        item = CountDownLatch(1)
        val vm = viewModel(offersDownloads = false)
        until("it gives up waiting") { vm.state.value.error != null }
        assertEquals(PlayerViewModel.CONNECT_FAILED_MESSAGE, vm.state.value.error)
        assertTrue(vm.state.value.errorRetryable)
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
        assertTrue(
            state.error
                ?.english()
                .orEmpty()
                .isNotEmpty(),
        )
        assertEquals(Player.STATE_IDLE, vm.player.playbackState)
        val spent = negotiations.size
        assertTrue("recovered at least once first: $spent", spent > 1)
        assertTrue("the last resort is a conversion", negotiations.last().contains(""""EnableDirectPlay":false"""))

        vm.retryPlayback()
        until("it is negotiated again") { negotiations.size > spent }
    }

    @Test
    fun `the audio that plays is ticked before anyone has picked one`() {
        sound =
            """"DefaultAudioStreamIndex":2,"MediaStreams":[{"Type":"Audio","Index":1,"DisplayTitle":"Commentary"},""" +
            """{"Type":"Audio","Index":2,"DisplayTitle":"English"}]"""
        val vm = viewModel()
        until("it is negotiated") { !vm.state.value.isLoading }
        assertEquals(2, vm.state.value.selectedAudioIndex)
    }

    /** What the player reports of a film with two audio tracks, playing the one at [playing]. */
    private fun twoAudioTracks(playing: Int) =
        Tracks(
            List(2) {
                val format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build()
                Tracks.Group(TrackGroup("$it", format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(it == playing))
            },
        )

    @Test
    fun `what the player picked is ticked, where that isn't the server's default, until the viewer picks`() {
        sound =
            """"DefaultAudioStreamIndex":2,"MediaStreams":[{"Type":"Audio","Index":1,"DisplayTitle":"Commentary"},""" +
            """{"Type":"Audio","Index":2,"DisplayTitle":"English"}]"""
        val vm = viewModel()
        until("it is negotiated") { !vm.state.value.isLoading }

        vm.playerListener.onTracksChanged(twoAudioTracks(playing = 0))
        assertEquals(1, vm.state.value.selectedAudioIndex)

        vm.selectAudioTrack(vm.state.value.audioTracks[1])
        vm.playerListener.onTracksChanged(twoAudioTracks(playing = 0))
        assertEquals("the switch is still to come", 2, vm.state.value.selectedAudioIndex)
    }

    private fun tracks(vararg streams: String) = """"MediaStreams":[${streams.joinToString()}]"""

    private fun stream(
        type: String,
        index: Int,
        title: String,
        language: String,
    ) =
        """{"Type":"$type","Index":$index,"DisplayTitle":"$title","Language":"$language","Codec":"${if (type == "Audio") "aac" else "srt"}"}"""

    @Test
    fun `the line has the file's tracks while the file itself plays, and follows a picked one`() {
        sound =
            tracks(
                """{"Type":"Audio","Index":1,"Codec":"eac3","Profile":"Dolby Digital Plus + Dolby Atmos","Channels":6}""",
                """{"Type":"Video","Index":0,"Codec":"hevc","Width":3840,"Height":2160,"VideoRangeType":"HDR10"}""",
            )
        val playing = loaded().state.value.playing
        assertTrue(playing.isUntouched)
        assertEquals(3840, playing.sourceVideo?.width)
        assertEquals("Dolby Digital Plus + Dolby Atmos", playing.sourceAudio?.profile)
    }

    @Test
    fun `a converted stream is not the file's`() {
        converts = true
        assertFalse(
            loaded()
                .state.value.playing.isUntouched,
        )
    }

    private fun loaded(itemId: String = "e1"): PlayerViewModel {
        val vm = viewModel(itemId = itemId)
        until("it is negotiated") { !vm.state.value.isLoading }
        return vm
    }

    private fun PlayerViewModel.pick(
        audio: String? = null,
        subtitle: String? = null,
    ) {
        audio?.let { name -> selectAudioTrack(state.value.audioTracks.first { it.displayName == name }) }
        subtitle?.let { name ->
            selectSubtitle(
                state.value.subtitleTracks
                    .first { it.displayName == name }
                    .index,
            )
        }
    }

    private val firstEpisode =
        tracks(
            stream("Audio", 1, "English", "eng"),
            stream("Audio", 2, "Japanese", "jpn"),
            stream("Subtitle", 3, "English", "eng"),
            stream("Subtitle", 4, "English SDH", "eng"),
        )

    /** The same tracks elsewhere in the file. */
    private val secondEpisode =
        tracks(
            stream("Audio", 1, "Japanese", "jpn"),
            stream("Audio", 2, "English", "eng"),
            stream("Subtitle", 3, "English SDH", "eng"),
            stream("Subtitle", 4, "English", "eng"),
        )

    @Test
    fun `a title opened again, or another episode, starts with the audio and subtitles picked last time`() {
        sound = firstEpisode
        nextSound = secondEpisode
        loaded().pick(audio = "Japanese", subtitle = "English SDH")
        store.clear()

        val again = loaded()
        assertEquals(2, again.state.value.selectedAudioIndex)
        assertEquals(4, again.state.value.selectedSubtitleIndex)
        store.clear()

        val other = loaded(itemId = "e2")
        assertEquals(1, other.state.value.selectedAudioIndex)
        assertEquals(3, other.state.value.selectedSubtitleIndex)
    }

    @Test
    fun `a remembered image subtitle in a file of its own is burned into the next title too`() {
        val image = """{"Type":"Subtitle","Index":3,"DisplayTitle":"English PGS","Language":"eng","Codec":"pgssub","IsExternal":true}"""
        sound = tracks(stream("Audio", 1, "English", "eng"), image)
        convertsOnDemand = true
        AppSettings(app).setForceDirectPlay(true)
        try {
            loaded().pick(subtitle = "English PGS")
            store.clear()
            negotiations.clear()

            val vm = loaded(itemId = "e2")
            assertEquals(3, vm.state.value.selectedSubtitleIndex)
            assertTrue(""""SubtitleStreamIndex":3""" in negotiations.last())
            assertTrue(""""EnableDirectPlay":false""" in negotiations.last())

            // Still burned in when the stream is asked for again.
            val before = negotiations.size
            vm.selectQuality(QualityOption.P720)
            until("the picked quality is loaded") { negotiations.size > before && !vm.state.value.isLoading }
            assertTrue(""""SubtitleStreamIndex":3""" in negotiations.last())
        } finally {
            AppSettings(app).setForceDirectPlay(false)
        }
    }

    @Test
    fun `picks last from when the title was last watched`() {
        sound = firstEpisode
        loaded().pick(subtitle = "English SDH")
        repeat(2) {
            store.clear()
            clock += TrackMemory.LIFETIME_MS - 1
            assertEquals(4, loaded().state.value.selectedSubtitleIndex)
        }
    }

    @Test
    fun `the next episode goes on with the picks, wherever its tracks are`() {
        sound = firstEpisode
        nextSound = secondEpisode
        val vm = loaded()
        vm.pick(audio = "Japanese", subtitle = "English SDH")
        vm.onPlaybackEnded()
        until("Up Next is there") { vm.state.value.upNext != null }
        vm.playUpNext()
        until("the next one is loaded") { negotiations.size == 2 && !vm.state.value.isLoading }
        assertEquals(1, vm.state.value.selectedAudioIndex)
        assertEquals(3, vm.state.value.selectedSubtitleIndex)
    }

    @Test
    fun `the next episode goes on with the picks after a night's pause too`() {
        sound = firstEpisode
        nextSound = secondEpisode
        val vm = loaded()
        vm.pick(audio = "Japanese", subtitle = "English SDH")
        clock += TrackMemory.LIFETIME_MS
        vm.onPlaybackEnded()
        until("Up Next is there") { vm.state.value.upNext != null }
        vm.playUpNext()
        until("the next one is loaded") { negotiations.size == 2 && !vm.state.value.isLoading }
        assertEquals(1, vm.state.value.selectedAudioIndex)
        assertEquals(3, vm.state.value.selectedSubtitleIndex)
    }

    @Test
    fun `subtitles turned off stay off, though the settings ask for them`() {
        AppSettings(app).setSubtitlesEnabled(true)
        try {
            sound = firstEpisode
            val vm = loaded()
            assertEquals("the settings' own choice", 3, vm.state.value.selectedSubtitleIndex)
            vm.selectSubtitle(PlayerUiState.OFF_SUBTITLE)
            store.clear()
            assertEquals(PlayerUiState.OFF_SUBTITLE, loaded().state.value.selectedSubtitleIndex)
        } finally {
            AppSettings(app).setSubtitlesEnabled(false)
        }
    }

    @Test
    fun `a pick stays through a change of quality`() {
        sound = firstEpisode
        val vm = loaded()
        vm.pick(audio = "Japanese", subtitle = "English SDH")
        vm.selectQuality(QualityOption.P720)
        until("the picked quality is loaded") { negotiations.size == 2 && !vm.state.value.isLoading }
        assertEquals(2, vm.state.value.selectedAudioIndex)
        assertEquals(4, vm.state.value.selectedSubtitleIndex)
        assertTrue(negotiations.last().contains(""""AudioStreamIndex":2"""))
    }

    @Test
    fun `a film loaded with the app out of sight is decoded onto a surface`() = viewModel().player.assertKeepsASurface()
}

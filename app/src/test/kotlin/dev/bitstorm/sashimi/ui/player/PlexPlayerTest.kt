package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.C
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.PlexHouse
import dev.bitstorm.sashimi.core.downloads.DownloadDao
import dev.bitstorm.sashimi.core.downloads.DownloadDatabase
import dev.bitstorm.sashimi.core.downloads.DownloadFileManager
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadManager
import dev.bitstorm.sashimi.core.downloads.DownloadRepository
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.DownloadedSubtitle
import dev.bitstorm.sashimi.core.downloads.InMemoryKeepNextEpisodesPersistence
import dev.bitstorm.sashimi.core.downloads.InMemoryTierEncodeLedger
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesStore
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesSync
import dev.bitstorm.sashimi.core.downloads.NetworkMonitor
import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.home.InMemoryHiddenSeriesStore
import dev.bitstorm.sashimi.core.playback.AudioOutput
import dev.bitstorm.sashimi.core.playback.CodecCapabilities
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.playback.FixedCodecCapabilities
import dev.bitstorm.sashimi.core.playback.InMemoryTrackMemoryStore
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.TrackMemory
import dev.bitstorm.sashimi.core.playback.VideoDecodeSupport
import dev.bitstorm.sashimi.core.playback.VideoRanges
import dev.bitstorm.sashimi.core.remote.RemoteControlPresence
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.untilOnMain
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val PICTURES = 1442534
private const val TEXT = 442532
private const val OWN_FILE = 1442535

/** The player on a Plex server, phone's and TV's: the real view model, ExoPlayer, negotiation and client. No media is served. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlexPlayerTest {
    @get:Rule val plex = PlexHouse()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = ViewModelStore()
    private val memory = TrackMemory(InMemoryTrackMemoryStore())
    private lateinit var db: DownloadDatabase

    @Before
    fun setUp() {
        runCatching {
            WorkManager.initialize(app, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        }
        db = Room.inMemoryDatabaseBuilder(app, DownloadDatabase::class.java).allowMainThreadQueries().build()
        film()
        plex.fixture(PlexHouse.DECISION, "decision-transcode")
        plex.json("/library/parts/${PlexHouse.PART}", "")
        plex.json("/:/timeline", "{}")
        plex.json("/video/:/transcode/universal/stop", "")
        // The playlist never comes: the stream neither plays nor fails.
        plex.answer("/video/:/transcode/universal/start.m3u8") { MockResponse().setHeadersDelay(20, TimeUnit.SECONDS) }
    }

    @After
    fun tearDown() {
        store.clear()
        runBlocking { withTimeout(10_000) { scope.coroutineContext.job.cancelAndJoin() } }
        db.close()
    }

    private lateinit var manager: DownloadManager

    /** Ten minutes into it. */
    private fun film() =
        plex.fixture("/library/metadata/${PlexHouse.FILM}", "metadata-movie") {
            it.replace("\"viewCount\": 1,", "\"viewCount\": 1, \"viewOffset\": 600000,")
        }

    private fun manager(
        deletesWatched: Boolean,
        dao: DownloadDao = db.downloadDao(),
    ) = DownloadManager(
        context = app,
        repository = DownloadRepository(dao),
        fileManager = DownloadFileManager(app),
        clientFor = { plex.client },
        networkMonitor = NetworkMonitor(app),
        authenticated = MutableStateFlow(deletesWatched),
        scope = scope,
        tierEncodes = InMemoryTierEncodeLedger(),
        deletesWatched = MutableStateFlow(deletesWatched),
    )

    private fun playing(
        itemId: String = PlexHouse.FILM,
        plays: Boolean = false,
        deletesWatched: Boolean = false,
        isInSight: Boolean = true,
        manager: DownloadManager = manager(deletesWatched),
        waits: Boolean = true,
    ): PlayerViewModel {
        val client = plex.client
        val nothing =
            object : CodecCapabilities {
                override fun canDecode(mimeType: String) = false
            }
        val fourK = VideoDecodeSupport(4096, 2304, tenBit = true, rangeTypes = VideoRanges.playable(true, true, true, false))
        val everything =
            FixedCodecCapabilities(
                emptySet(),
                mapOf(CodecCapabilities.MimeTypes.HEVC to fourK),
                AudioOutput(passthrough = setOf("ac3", "truehd"), maxChannels = 8),
            )
        return PlayerViewModel(
            app = app,
            openedOn = client,
            sharedEngine = PlaybackEngine(client, DeviceProfileBuilder(if (plays) everything else nothing)),
            settings = AppSettings(app),
            downloads = manager.also { this.manager = it },
            itemId = itemId,
            startFromBeginning = false,
            trailerItemId = null,
            downloadServerId = null,
            activeServerId = { "club" },
            isFor = { _, serverId -> serverId == "club" },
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
        ).also {
            store.put("player", it)
            if (!isInSight) it.onBackgrounded()
            if (waits) untilOnMain("it was asked for") { !it.state.value.isLoading }
        }
    }

    private fun decisions() = plex.asked(PlexHouse.DECISION)

    private fun reports() = plex.asked("/:/timeline")

    private fun asks(
        count: Int,
        what: String,
    ) = untilOnMain(what) { decisions().size >= count }

    @Test
    fun `a conversion is resumed by winding to where it was left, and winding needs no new one`() {
        val vm = playing()
        assertNull(vm.state.value.error)
        assertEquals("the whole film is on the player's clock", 600_000, vm.player.currentPosition)
        assertEquals(600_000, vm.absolutePositionMs)
        vm.seekToAbsolute(1_200_000)
        assertEquals(1_200_000, vm.player.currentPosition)
        assertEquals(1, decisions().size)
    }

    @Test
    fun `the server is told where the film is, and when it stops`() {
        playing()
        untilOnMain("it began") { reports().isNotEmpty() }
        assertEquals("600000", reports().first().query("time"))
        store.clear()
        untilOnMain("it ended") { reports().any { it.query("state") == "stopped" } }
        assertEquals("600000", reports().last { it.query("state") == "stopped" }.query("time"))
        untilOnMain("the conversion too") { plex.asked("/video/:/transcode/universal/stop").isNotEmpty() }
    }

    @Test
    fun `when Plex won't play it, its own words say why, and it isn't asked again`() {
        plex.fixture(PlexHouse.DECISION, "decision-remote-refused")
        val vm = playing()
        assertEquals(
            "Remote playback requires a Plex Pass or Remote Watch Pass.",
            vm.state.value.error
                ?.english(),
        )
        assertFalse("and there is no Retry", vm.state.value.errorRetryable)
        repeat(50) { untilOnMain("time passes") { true } }
        assertEquals(1, decisions().size)
    }

    @Test
    fun `a film the server is away for can be asked for again`() {
        plex.status(PlexHouse.DECISION, 503)
        val vm = playing()
        assertTrue(
            vm.state.value.error
                ?.english()
                .orEmpty()
                .isNotBlank(),
        )
        assertTrue(vm.state.value.errorRetryable)
        plex.fixture(PlexHouse.DECISION, "decision-transcode")
        vm.retryPlayback()
        untilOnMain("it is on") { vm.state.value.error == null && !vm.state.value.isLoading }
        assertEquals(600_000, vm.absolutePositionMs)
    }

    @Test
    fun `a subtitle made of pictures comes with a new stream, at the same place`() {
        val vm = playing()
        vm.selectSubtitle(PICTURES)
        asks(2, "it was asked for with it")
        untilOnMain("it is on") { !vm.state.value.isLoading }
        assertEquals("burn", decisions().last().query("subtitles"))
        assertEquals(PICTURES, vm.state.value.selectedSubtitleIndex)
        assertEquals(600_000, vm.absolutePositionMs)
    }

    @Test
    fun `one the server wouldn't add isn't shown as on`() {
        plex.status("/library/parts/${PlexHouse.PART}", 403)
        val vm = playing()
        vm.selectSubtitle(PICTURES)
        asks(2, "it was asked for with it")
        untilOnMain("it says so") { !vm.state.value.isLoading && vm.state.value.selectedSubtitleIndex < 0 }
    }

    @Test
    fun `text inside the file comes with the stream as well, and off is off again`() {
        val vm = playing()
        vm.selectSubtitle(TEXT)
        asks(2, "it was asked for with it")
        untilOnMain("it is on") { !vm.state.value.isLoading }
        assertEquals("segmented", decisions().last().query("subtitles"))
        assertEquals(TEXT, vm.state.value.selectedSubtitleIndex)
        assertEquals(600_000, vm.absolutePositionMs)
    }

    /** The film with its first subtitle styled, whose picture needn't be converted. */
    private fun styled(change: (String) -> String = { it }) {
        plex.fixture("/library/metadata/${PlexHouse.FILM}", "metadata-movie") {
            change(it.replaceFirst("\"codec\": \"srt\"", "\"codec\": \"ass\""))
        }
        plex.fixture(PlexHouse.DECISION, "decision-transcode") {
            it.replace("(\"width\": 1280,\\s+\"decision\": )\"transcode\"".toRegex(), "$1\"copy\"")
        }
        AppSettings(app).run {
            setSubtitlesEnabled(true)
            setPreferredSubtitleLanguage("en")
        }
    }

    private fun subtitles() = decisions().map { it.query("subtitles") }

    @Test
    fun `a styled subtitle nobody picked leaves the picture alone, and another text is on`() {
        styled()
        val vm = playing()
        assertEquals(listOf("none", "segmented"), subtitles())
        assertEquals(TEXT + 1, vm.state.value.selectedSubtitleIndex)
    }

    @Test
    fun `with nothing but styled ones none is on until one is picked`() {
        styled { it.replace("\"codec\": \"srt\"", "\"codec\": \"ass\"").replace("\"key\": \"/library/streams/", "\"was\": \"") }
        val vm = playing()
        assertEquals(listOf("none"), subtitles())
        assertEquals(-1, vm.state.value.selectedSubtitleIndex)
        vm.selectSubtitle(TEXT)
        asks(2, "it was asked for with it")
        untilOnMain("it is on") { !vm.state.value.isLoading }
        assertEquals("burn", subtitles().last())
        assertEquals(TEXT, vm.state.value.selectedSubtitleIndex)
    }

    @Test
    fun `a picture that is converted anyway has the styled one in it`() {
        styled()
        plex.fixture(PlexHouse.DECISION, "decision-transcode")
        assertEquals(TEXT, playing().state.value.selectedSubtitleIndex)
        assertEquals("burn", subtitles().last())
    }

    @Test
    fun `a file that plays as it is has it too, and loses it when it has to be converted`() {
        styled()
        plex.fixture(PlexHouse.DECISION, "decision-directplay")
        val vm = playing(plays = true)
        assertEquals(TEXT, vm.state.value.selectedSubtitleIndex)
        assertEquals(1, decisions().size)
        styled()
        vm.selectQuality(QualityOption.entries.first { it.maxWidth == 1920 })
        untilOnMain("it is converted") { vm.state.value.selectedSubtitleIndex == TEXT + 1 && !vm.state.value.isLoading }
        assertFalse("burn" in subtitles())
        assertNull(
            "nothing went wrong",
            vm.state.value.notice
                ?.english()
                ?.takeIf { "subtitles" in it },
        )
    }

    @Test
    fun `text in a file of its own is fetched, and the stream stays`() {
        plex.json("/library/streams/$OWN_FILE", "1\n00:00:01,000 --> 00:00:02,000\nBonjour\n")
        val vm = playing()
        vm.selectSubtitle(OWN_FILE)
        untilOnMain("it is fetched") { plex.asked("/library/streams/$OWN_FILE").isNotEmpty() }
        untilOnMain("it is on") { vm.state.value.selectedSubtitleIndex == OWN_FILE && !vm.state.value.isLoading }
        assertEquals(1, decisions().size)
    }

    @Test
    fun `another sound is another stream`() {
        val vm = playing()
        vm.selectAudioTrack(
            vm.state.value.audioTracks
                .first { it.index == 442531 },
        )
        asks(2, "it was asked for with it")
        assertEquals("442531", decisions().last().query("audioStreamID"))
    }

    @Test
    fun `a picked quality goes to the server as its size and bitrate`() {
        val vm = playing()
        val picked = QualityOption.entries.first { it.maxWidth == 1280 }
        vm.selectQuality(picked)
        asks(2, "it was asked for in it")
        assertEquals("${checkNotNull(picked.maxBitrate) / 1000}", decisions().last().query("maxVideoBitrate"))
        assertTrue(
            decisions()
                .last()
                .query("videoResolution")
                .orEmpty()
                .startsWith("1280x"),
        )
    }

    @Test
    fun `a film's intro can be skipped, as an episode's`() {
        val film = checkNotNull(javaClass.getResourceAsStream("/two-english.mkv")).readBytes()
        plex.answer("/library/parts/${PlexHouse.PART}/1700000000/file.mkv") { MockResponse().setBody(Buffer().write(film)) }
        plex.fixture(PlexHouse.DECISION, "decision-directplay")
        // The file is a few seconds long, and the marker as long as the film.
        plex.fixture("/library/metadata/${PlexHouse.FILM}", "metadata-movie") {
            it
                .replace(
                    "\"startTimeOffset\": 60000",
                    "\"startTimeOffset\": 0",
                ).replace("\"endTimeOffset\": 180000", "\"endTimeOffset\": 7000000")
        }
        AppSettings(app).setForceDirectPlay(true)
        val vm = playing()
        untilOnMain("in the intro") { vm.state.value.skipSegment != null }
    }

    @Test
    fun `the next episode's button stops this one where it is, and doesn't mark it watched`() {
        plex.fixture("/library/metadata/47783", "metadata-episode-dv")
        plex.fixture("/library/metadata/47785", "metadata-episode-dv") { it.replace("47783", "47785") }
        plex.fixture("/library/metadata/47782/children", "children-episodes")
        plex.fixture("/library/metadata/47781/allLeaves", "children-episodes")
        plex.json("/:/scrobble", "")
        val vm = playing("47783")
        untilOnMain("what follows is known") { vm.episodeButtons.value?.canPlayNext == true }
        vm.player.pause()
        vm.playNextEpisode()
        untilOnMain("it is on") { vm.item.value?.id == "47785" && !vm.state.value.isLoading }
        untilOnMain("the first is stopped") {
            reports().any { it.query("ratingKey") == "47783" && it.query("state") == "stopped" }
        }
        assertEquals(emptyList<Any>(), plex.asked("/:/scrobble"))
    }

    @Test
    fun `an episode ends with the one after it`() {
        plex.fixture("/library/metadata/47783", "metadata-episode-dv")
        plex.fixture("/library/metadata/47782/children", "children-episodes")
        plex.fixture("/library/metadata/47781/allLeaves", "children-episodes")
        plex.json("/:/scrobble", "")
        val vm = playing("47783")
        vm.onPlaybackEnded()
        untilOnMain("the next is offered") { vm.state.value.upNext != null }
        untilOnMain("the first is watched") { plex.asked("/:/scrobble").isNotEmpty() }
        assertEquals("47783", plex.asked("/:/scrobble").first().query("key"))
    }

    // A downloaded film, away from the server

    private fun downloaded(
        video: String,
        subtitles: List<DownloadedSubtitle>,
        server: String = "club",
    ) {
        plex.status("/library/metadata/${PlexHouse.FILM}", 503)
        val key = DownloadKey(server, PlexHouse.FILM)
        val bytes = checkNotNull(javaClass.getResource("/video/$video")).readBytes()
        DownloadFileManager(app).videoFile(key, video).writeBytes(bytes)
        runBlocking {
            db.downloadDao().upsert(
                DownloadedItemEntity(
                    itemId = key.itemId,
                    name = "Film",
                    itemType = "Movie",
                    runTimeTicks = 20_000_000,
                    status = DownloadStatus.COMPLETED.wireName,
                    videoFileName = video,
                    subtitlesJson = DownloadedItemEntity.encodeSubtitles(subtitles),
                    localPositionTicks = 5_000_000,
                    dateAdded = 1,
                    serverId = server,
                ),
            )
        }
    }

    /** Whether it is still there once the player is closed at [seconds] of its two. */
    private fun staysWhenClosedAt(seconds: Double): Boolean {
        downloaded("two-subtitles.mkv", emptyList())
        film()
        val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wifi = ShadowNetworkCapabilities.newInstance()
        shadowOf(wifi).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, wifi)

        fun row() = runBlocking { db.downloadDao().get("club", PlexHouse.FILM) }

        // The player asks the server too, and goes on from there on this thread.
        fun sync() = scope.launch { manager.syncPendingProgress() }.let { job -> untilOnMain("it is told") { job.isCompleted } }
        val vm = playing(deletesWatched = true)
        vm.player.pause()
        vm.player.seekTo((seconds * 1000).toLong())
        // Its position is saved while it plays, too, and may reach the server then.
        manager.savePlaybackPosition(DownloadKey("club", PlexHouse.FILM), (seconds * 10_000_000).toLong())
        sync()
        assertNotNull("not under the player", row())

        store.clear()
        untilOnMain("the server knows") { row()?.pendingProgressSync != true }
        sync()
        return row() != null
    }

    @Test
    fun `with that setting on a watched download goes when its player is closed`() = assertFalse(staysWhenClosedAt(1.9))

    @Test
    fun `the downloads know where the player started, before it says where it is`() {
        downloaded("two-subtitles.mkv", emptyList())
        film()
        // Out of sight it doesn't play by itself, and says nothing yet.
        val vm = playing(deletesWatched = true, isInSight = false)
        assertEquals(500L, vm.player.currentPosition)
        vm.player.seekTo(1_900)
        store.clear()
        val key = DownloadKey("club", PlexHouse.FILM)
        untilOnMain("it counts as watched") {
            runBlocking { db.downloadDao().get("club", PlexHouse.FILM) } == null || DownloadFileManager(app).isWatched(key)
        }
    }

    @Test
    fun `one that is being deleted when it is opened is streamed`() {
        downloaded("two-subtitles.mkv", emptyList())
        film()
        val isDeleting = CountDownLatch(1)
        val goOn = CountDownLatch(1)
        val dao = db.downloadDao()
        val slow =
            object : DownloadDao by dao {
                override suspend fun delete(
                    serverId: String,
                    itemId: String,
                ) {
                    isDeleting.countDown()
                    goOn.await(20, TimeUnit.SECONDS)
                    dao.delete(serverId, itemId)
                }
            }
        val key = DownloadKey("club", PlexHouse.FILM)
        val downloads = manager(deletesWatched = true, dao = slow)
        // Watched, and its server knows.
        runBlocking {
            db.downloadDao().savePlaybackPosition("club", PlexHouse.FILM, 20_000_000)
            db.downloadDao().clearSyncFlag("club", PlexHouse.FILM, 20_000_000)
        }
        DownloadFileManager(app).run { markWatched(videoFile(key, "two-subtitles.mkv")) }
        scope.launch { downloads.syncPendingProgress() }
        untilOnMain("it is being deleted") { isDeleting.count == 0L }
        val vm = playing(manager = downloads, waits = false)
        repeat(50) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(10)
        }
        goOn.countDown()
        untilOnMain("it is on") { !vm.state.value.isLoading }
        assertNotEquals(
            true,
            vm.state.value.streamInfo
                ?.isDownloaded,
        )
        assertTrue(decisions().isNotEmpty())
    }

    @Test
    fun `and one left halfway stays`() = assertTrue(staysWhenClosedAt(1.0))

    private fun inVideo(
        index: Int,
        language: String,
    ) = DownloadedSubtitle(index, language, language, fileName = "", isInVideo = true)

    private fun PlayerViewModel.shownText(): String? {
        val text = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        return text.firstOrNull { it.isSelected }?.getTrackFormat(0)?.language
    }

    @Test
    fun `a download is resumed without the server, with the subtitles inside its file`() {
        downloaded("two-subtitles.mkv", listOf(inVideo(TEXT, "eng"), inVideo(TEXT + 1, "ger")))
        val vm = playing()
        assertNull(vm.state.value.error)
        assertEquals("the resume point is this device's", 500, vm.player.currentPosition)
        assertEquals(
            listOf(-1, TEXT, TEXT + 1),
            vm.state.value.subtitleTracks
                .map { it.index },
        )
        vm.selectSubtitle(TEXT + 1)
        untilOnMain("the second one is on") { vm.shownText() == "de" }
        vm.selectSubtitle(TEXT)
        untilOnMain("and the first") { vm.shownText() == "en" }
        vm.selectSubtitle(-1)
        untilOnMain("and none") { vm.shownText() == null }
        assertTrue("nothing is asked of a server for it", decisions().isEmpty())
    }

    @Test
    fun `one the server prepared has its subtitle too`() {
        downloaded("one-subtitle.mp4", listOf(inVideo(TEXT, "ger")))
        val vm = playing()
        vm.selectSubtitle(TEXT)
        untilOnMain("it is on") { vm.shownText() == "de" }
    }

    @Test
    fun `a download has its chapters without the server, and one from before they were saved gets them from it`() {
        downloaded("one-subtitle.mp4", emptyList())
        assertEquals("nobody ever told", emptyList<PlayerChapter>(), playing().chapters.value)

        plex.fixture("/library/metadata/${PlexHouse.FILM}", "metadata-movie") {
            val chapters = """"Chapter": [{"tag": "Harbour", "startTimeOffset": 0}, {"startTimeOffset": 1000}],"""
            it.replace("\"viewCount\": 1,", chapters)
        }
        val chapters = listOf(PlayerChapter("Harbour", 0), PlayerChapter(null, 1_000))
        val vm = playing()
        untilOnMain("the server says") { vm.chapters.value == chapters }
        plex.status("/library/metadata/${PlexHouse.FILM}", 503)
        assertEquals(chapters, playing().chapters.value)
    }
}

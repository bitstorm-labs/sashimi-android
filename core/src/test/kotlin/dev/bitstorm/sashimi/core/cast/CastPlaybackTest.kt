package dev.bitstorm.sashimi.core.cast

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.playback.AudioOutput
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.playback.FixedCodecCapabilities
import dev.bitstorm.sashimi.core.playback.InMemoryTrackMemoryStore
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.TrackMemory
import dev.bitstorm.sashimi.core.remote.RemoteControlPresence
import dev.bitstorm.sashimi.core.server.LocalNetwork
import dev.bitstorm.sashimi.core.settings.AppSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Casting with a made-up TV, a made-up server and the relay between them as it is. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CastPlaybackTest {
    private val here = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

    // Read by walking it while the server's threads add to it, which a synchronized list does not allow.
    private val asked: MutableList<String> = CopyOnWriteArrayList()

    /** Bodies of what the server was told, by the end of the path. */
    private val told: MutableList<Pair<String, String>> = Collections.synchronizedList(mutableListOf())
    private var isConverting = true
    private var segments = ""
    private var savedMs = 0L
    private val server =
        MockWebServer().apply {
            dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest) = answer(request)
                }
            start(here, 0)
        }

    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val settings by lazy { AppSettings(context) }
    private val tv = FakeTv()
    private val devices = FakeCastDevices(tv)
    private val ledger = InMemoryCastLedger()
    private val upstream = OkHttpClient()
    private val relays = mutableListOf<CastRelay>()
    private var isOnNetwork = true

    /** Holds up the relay's start, and the server's answer to where it was stopped. */
    @Volatile private var starting = CountDownLatch(0)

    @Volatile private var stopping = CountDownLatch(0)

    @Volatile private var hasBegunRelay = false
    private var hasSameAddress = true
    private val refusals = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val client by lazy {
        JellyfinClient("dev").apply { configure(server.url("/").toString().trimEnd('/'), TOKEN, "u") }
    }
    private val playback by lazy {
        CastPlayback(
            devices = devices,
            startRelay = { address ->
                hasBegunRelay = true
                starting.await(20, TimeUnit.SECONDS)
                val networks =
                    if (isOnNetwork) {
                        listOf(
                            LocalNetwork(here as Inet4Address, 8, open = { error("Not for this") }),
                        )
                    } else {
                        emptyList()
                    }
                CastRelay.start(address, networks) { upstream }?.also(relays::add)
            },
            isStillAt = { _, _ -> hasSameAddress },
            engineFor = {
                PlaybackEngine(
                    it,
                    DeviceProfileBuilder(FixedCodecCapabilities(emptySet(), emptyMap(), AudioOutput(emptySet(), 2))),
                )
            },
            settings = settings,
            trackMemory = TrackMemory(InMemoryTrackMemoryStore()) { scheduler.currentTime },
            ledger = ledger,
            presence = RemoteControlPresence(),
            keepNext = null,
            hides = null,
            scope = scope,
            now = { scheduler.currentTime },
            refusals = refusals,
        )
    }
    private val ends = mutableListOf<CastEnd>()

    @Before
    fun setUp() {
        playback.ends.onEach(ends::add).launchIn(scope)
        scheduler.runCurrent()
    }

    @After
    fun tearDown() {
        scope.cancel()
        starting.countDown()
        stopping.countDown()
        relays.forEach { it.close() }
        server.shutdown()
    }

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.encodedPath
        asked += "${request.method} $path"
        if (request.bodySize > 0) told += path to request.body.readUtf8()
        if (path == "/Sessions/Playing/Stopped") stopping.await(20, TimeUnit.SECONDS)
        val json =
            when {
                path == "/Users/Me" ->
                    """{"Id":"u","Policy":{"EnableVideoPlaybackTranscoding":true,"EnableAudioPlaybackTranscoding":true}}"""
                path.endsWith("/PlaybackInfo") -> info(path.split('/')[2])
                path.startsWith("/Users/u/Items/") -> item(path.substringAfterLast('/'))
                path.endsWith("/Episodes") -> """{"Items":[${listOf("e1", "e2", "e3").joinToString(transform = ::item)}]}"""
                path.endsWith("/Seasons") -> """{"Items":[{"Id":"s","Name":"Season 1","Type":"Season","IndexNumber":1}]}"""
                path.startsWith("/MediaSegments/") -> """{"Items":[$segments]}"""
                path.endsWith(".m3u8") ->
                    return MockResponse()
                        .setHeader("Content-Type", "application/x-mpegURL")
                        .setBody("#EXTM3U\n#EXTINF:6,\nseg0.ts?ApiKey=$TOKEN\n#EXT-X-ENDLIST\n")
                path.endsWith(".ts") -> return MockResponse().setHeader("Content-Type", "video/mp2t").setBody("G".repeat(188))
                else -> return MockResponse().setResponseCode(204)
            }
        return MockResponse().setHeader("Content-Type", "application/json").setBody(json)
    }

    private fun item(id: String): String {
        val common = """"Id":"$id","RunTimeTicks":${DURATION_MS * 10_000},"UserData":{"PlaybackPositionTicks":${savedMs * 10_000}}"""
        return if (id.startsWith("e")) {
            """{$common,"Name":"Part ${id.drop(1)}","Type":"Episode","SeriesId":"show","SeriesName":"The Show","SeasonId":"s",
            "ParentIndexNumber":1,"IndexNumber":${id.drop(1)}}"""
        } else {
            """{$common,"Name":"A Film","Type":"Movie","ProductionYear":1999}"""
        }
    }

    private fun info(id: String): String {
        val url = if (isConverting) """"TranscodingUrl":"/videos/$id/master.m3u8?ApiKey=$TOKEN","TranscodingSubProtocol":"hls",""" else ""
        return """{"MediaSources":[{"Id":"$id","Container":"mkv","Bitrate":8000000,$url"MediaStreams":[
            {"Type":"Video","Index":0,"Codec":"h264","Width":1920,"Height":1080},
            {"Type":"Audio","Index":1,"Codec":"aac","Language":"eng","IsDefault":true},
            {"Type":"Audio","Index":2,"Codec":"aac","Language":"jpn"},
            {"Type":"Subtitle","Index":3,"Codec":"subrip","Language":"eng"}]}],"PlaySessionId":"play-$id"}"""
    }

    /** Lets everything run that has nothing to wait for but the server, until [condition]. */
    private fun until(
        what: String,
        condition: () -> Boolean,
    ) {
        val end = System.nanoTime() + 20_000_000_000
        while (true) {
            scheduler.runCurrent()
            if (condition()) return
            check(System.nanoTime() < end) { "Never: $what. State ${playback.state.value}, ends $ends, asked $asked" }
            Thread.sleep(2)
        }
    }

    /** Lets [ms] pass, on the TV too while it plays. */
    private fun pass(ms: Long) {
        repeat((ms / 100).toInt()) {
            if (tv.status.value.state == TvState.PLAYING) tv.positionMs += 100
            scheduler.advanceTimeBy(100)
            scheduler.runCurrent()
        }
    }

    private fun request(
        id: String = "e1",
        startMs: Long? = 60_000,
        quality: QualityOption = QualityOption.AUTO,
        plays: Boolean = true,
    ) = CastRequest(client, "server", id, startMs, quality, plays)

    private fun cast(request: CastRequest = request()) {
        playback.castTo("tv", this) { request }
        isOnTv(1)
    }

    private fun isOnTv(count: Int) =
        until(
            "on the TV",
        ) { tv.loaded.size == count && playback.state.value?.isLoading == false && playback.state.value?.isPlaying == true }

    private fun toldLast(path: String) = told.last { it.first == path }.second

    private fun isReachable(url: String): Boolean =
        try {
            OkHttpClient()
                .newCall(Request.Builder().url(url).build())
                .execute()
                .use { it.isSuccessful }
        } catch (_: IOException) {
            false
        }

    @Test
    fun `the TV gets the relay's address, the name and the place, and nothing of the server`() {
        cast()
        val video = tv.video
        assertEquals("The Show", video.title)
        assertEquals("S1:E1 · Part 1", video.subtitle)
        assertEquals(60_000, video.startMs)
        assertEquals(DURATION_MS, video.durationMs)
        val seen = OkHttpClient().newCall(Request.Builder().url(video.url).build()).execute().use { it.body.string() }
        assertTrue(seen, seen.startsWith("#EXTM3U"))
        listOf(video.toString(), seen, ledger.written.toString(), playback.state.value.toString()).forEach {
            assertFalse(it, TOKEN in it)
            assertFalse(it, ":${server.port}" in it)
        }
        assertTrue("reported from the place it starts at", "600000000" in toldLast("/Sessions/Playing"))
    }

    @Test
    fun `nothing listens before a TV is connected, and nothing after`() {
        assertTrue(relays.isEmpty())
        cast()
        val url = tv.video.url
        assertTrue(isReachable(url))
        playback.stop(bringsBack = true)
        until("closed") { !isReachable(url) }
        assertNull(playback.state.value)
        assertEquals(true, devices.stoppedTv)
        until("for good") { relays.single().serve(CastSource(server.url("/x.m3u8").toString())) == null }
    }

    @Test
    fun `stopped while the server takes its time over the last place, it still ends what it converts`() {
        cast()
        stopping = CountDownLatch(1)
        playback.selectQuality(QualityOption.P720)
        until("told where the first one was") { told.any { it.first == "/Sessions/Playing/Stopped" } }
        playback.stop(bringsBack = false)
        stopping.countDown()
        until("ended on the server") { "DELETE /Videos/ActiveEncodings" in asked }
        until("nothing left to end at the next start") { ledger.load() == null }
    }

    @Test
    fun `stopped while the relay starts, it doesn't go on listening`() {
        starting = CountDownLatch(1)
        playback.castTo("tv", this) { request() }
        until("starting") { hasBegunRelay }
        playback.stop(bringsBack = false)
        starting.countDown()
        until("closed") { relays.isNotEmpty() && relays.single().serve(CastSource(server.url("/x.m3u8").toString())) == null }
    }

    @Test
    fun `what the TV says late of the stream before is not somebody else's`() {
        cast()
        val before = tv.video.url
        playback.selectQuality(QualityOption.P720)
        isOnTv(2)
        tv.says(TvState.PLAYING, url = before)
        scheduler.runCurrent()
        tv.says(TvState.IDLE, TvEnd.STOPPED, url = before)
        scheduler.runCurrent()
        assertNotNull(playback.state.value)
        tv.says(TvState.PLAYING, url = "http://10.0.0.9/theirs")
        until("somebody else's") { playback.state.value == null }
    }

    @Test
    fun `it ends and says why when only mobile data is left, before it plays and after`() {
        tv.answer = CompletableDeferred()
        playback.castTo("tv", this) { request() }
        until("loading") { tv.loaded.size == 1 }
        val url = tv.video.url
        refusals.tryEmit(Unit)
        until("over") { !playback.isInUse.value }
        until("closed") { !isReachable(url) }
        until("ended on the server") { "DELETE /Videos/ActiveEncodings" in asked }

        tv.answer = CompletableDeferred(true)
        playback.castTo("tv", this) { request() }
        isOnTv(2)
        pass(20_000)
        refusals.tryEmit(Unit)
        until("over") { !playback.isInUse.value }
        assertEquals(List(2) { CastEnd(tv.name, CastTrouble.MOBILE_DATA) }, ends)
        assertEquals(80_000L, playback.takeBack(this)?.positionMs)
    }

    @Test
    fun `the app is needed from when a TV is picked until it is over`() {
        devices.answers = false
        val used = mutableListOf<Boolean>()
        playback.isInUse.onEach(used::add).launchIn(CoroutineScope(scope.coroutineContext + UnconfinedTestDispatcher(scheduler)))
        playback.castTo("tv", this) { request() }
        assertEquals("Living Room TV", playback.connectingTo.value)
        assertNull(playback.state.value)
        devices.connection.value = CastConnection.Connected(tv)
        isOnTv(1)
        assertNull(playback.connectingTo.value)
        playback.stop(bringsBack = false)
        until("over") { !playback.isInUse.value }
        assertEquals("without a gap", listOf(false, true, false), used)
    }

    @Test
    fun `a TV that can't be reached isn't waited for, and is told of each time`() {
        devices.answers = false
        repeat(2) {
            playback.castTo("tv", this) { request() }
            devices.connection.value = CastConnection.Failed(tv.name)
            until("given up") { !playback.isInUse.value }
        }
        assertEquals(List(2) { CastEnd(tv.name, CastTrouble.CONNECTION) }, ends)

        playback.castTo("tv", this) { request() }
        scheduler.advanceTimeBy(61_000)
        scheduler.runCurrent()
        assertFalse("nor one that says nothing", playback.isInUse.value)
        assertEquals(3, ends.size)
        assertEquals(CastConnection.None, devices.connection.value)

        playback.castTo("tv", this) { request() }
        scheduler.runCurrent()
        playback.stop(bringsBack = false)
        assertFalse("called off", playback.isInUse.value)
        assertEquals(CastConnection.None, devices.connection.value)
    }

    @Test
    fun `the player it came from gets it back whenever it asks, and no other does`() {
        cast()
        pass(20_000)
        assertNull("still on the TV", playback.takeBack(this))
        playback.stop(bringsBack = true)
        scheduler.advanceTimeBy(3_600_000)
        assertNull(playback.takeBack("another"))
        val back = playback.takeBack(this)!!
        assertEquals("e1" to 80_000L, back.itemId to back.positionMs)
        assertFalse("not by itself, an hour later", back.plays)
        assertNull("once", playback.takeBack(this))

        playback.castTo("tv", this) { request() }
        isOnTv(2)
        playback.stop(bringsBack = true)
        assertTrue("at once it goes on", playback.takeBack(this)!!.plays)
        scheduler.runCurrent()

        playback.castTo("tv", this) { request() }
        isOnTv(3)
        playback.forget(this)
        playback.stop(bringsBack = true)
        assertNull("it was closed", playback.takeBack(this))
    }

    @Test
    fun `where the TV is gets reported, and stopping it brings the place back to the phone`() {
        cast()
        pass(20_000)
        until("reported") { told.any { it.first == "/Sessions/Playing/Progress" } }
        playback.stop(bringsBack = true)
        until("ended on the server") { "DELETE /Videos/ActiveEncodings" in asked }
        assertTrue(toldLast("/Sessions/Playing/Stopped"), "\"PositionTicks\":800000000" in toldLast("/Sessions/Playing/Stopped"))
        val back = playback.takeHandBack("e1", "server")!!
        assertEquals(80_000, back.positionMs)
        assertTrue(back.plays)
        assertNull(back.trouble)
        assertNull("once", playback.takeHandBack("e1", "server"))
        // Only once the server has answered.
        until("nothing is left to end at the next start") { ledger.load() == null }
    }

    @Test
    fun `it goes back to the phone only for the title it was, and only right away`() {
        cast()
        playback.stop(bringsBack = true)
        assertNull(playback.takeHandBack("e2", "server"))
        scheduler.runCurrent()
        playback.castTo("tv", this) { request() }
        isOnTv(2)
        playback.stop(bringsBack = true)
        pass(11_000)
        assertNull(playback.takeHandBack("e1", "server"))
    }

    @Test
    fun `a TV that can't play it gives it back with the reason`() {
        tv.answer = CompletableDeferred(false)
        playback.castTo("tv", this) { request() }
        until("given up") { ends.isNotEmpty() }
        assertEquals(CastTrouble.TV, ends.single().trouble)
        val back = playback.takeHandBack("e1", "server")!!
        assertEquals(60_000, back.positionMs)
        assertTrue(back.plays)
        until("closed") { !isReachable(tv.video.url) }
    }

    @Test
    fun `a TV that never answers is given up on`() {
        tv.answer = CompletableDeferred()
        playback.castTo("tv", this) { request() }
        until("asked") { tv.loaded.isNotEmpty() }
        pass(61_000)
        assertEquals(CastTrouble.TV, ends.single().trouble)
    }

    @Test
    fun `what the server doesn't convert isn't sent, and says so`() {
        isConverting = false
        playback.castTo("tv", this) { request() }
        until("given up") { ends.isNotEmpty() }
        assertEquals(CastTrouble.NOT_CONVERTED, ends.single().trouble)
        assertTrue(tv.loaded.isEmpty())
        assertTrue(relays.isEmpty())
        assertNotNull(playback.takeHandBack("e1", "server"))
    }

    @Test
    fun `a TV on another network isn't sent anything`() {
        isOnNetwork = false
        playback.castTo("tv", this) { request() }
        until("given up") { ends.isNotEmpty() }
        assertEquals(CastTrouble.OTHER_NETWORK, ends.single().trouble)
        assertTrue(tv.loaded.isEmpty())
    }

    @Test
    fun `somebody else's video on the TV is left alone`() {
        cast()
        pass(20_000)
        tv.positionMs = 5_000
        tv.says(TvState.PLAYING, url = "http://elsewhere/video")
        until("over") { ends.isNotEmpty() }
        assertEquals("their video isn't stopped", false, devices.stoppedTv)
        val back = playback.takeHandBack("e1", "server")!!
        assertEquals("and their place isn't ours", 80_000, back.positionMs)
        assertFalse("the phone doesn't begin by itself", back.plays)
    }

    @Test
    fun `stopped with the TV's remote it stands still on the phone`() {
        cast()
        pass(12_000)
        tv.says(TvState.IDLE, TvEnd.STOPPED)
        until("over") { ends.isNotEmpty() }
        assertEquals(CastTrouble.STOPPED, ends.single().trouble)
        assertFalse(playback.takeHandBack("e1", "server")!!.plays)
    }

    @Test
    fun `a stream that breaks is asked for once more, and not when it never played`() {
        cast()
        pass(15_000)
        tv.says(TvState.IDLE, TvEnd.FAILED)
        isOnTv(2)
        assertEquals(75_000, tv.video.startMs)
        assertFalse("the first address is over", isReachable(tv.loaded.first().url))
        pass(2_000)
        tv.says(TvState.IDLE, TvEnd.FAILED)
        until("given up") { ends.isNotEmpty() }
        assertEquals(CastTrouble.TV, ends.single().trouble)
    }

    @Test
    fun `a stream that ends far too early isn't the end of the title`() {
        cast()
        pass(15_000)
        tv.says(TvState.IDLE, TvEnd.FINISHED)
        isOnTv(2)
        assertFalse(asked.any { "PlayedItems" in it })
    }

    @Test
    fun `out of reach it holds the place, and goes on when the TV did`() {
        cast()
        pass(20_000)
        devices.connection.value = CastConnection.Lost(tv)
        scheduler.runCurrent()
        assertTrue(playback.state.value!!.isLost)
        tv.positionMs += 30_000
        assertEquals(80_000, playback.positionMs)
        devices.connection.value = CastConnection.Connected(tv)
        scheduler.runCurrent()
        assertEquals(110_000, playback.positionMs)
        assertEquals(1, tv.loaded.size)
    }

    @Test
    fun `on another Wi-Fi the TV gets a new address, and the old one is closed`() {
        cast()
        pass(20_000)
        val old = tv.video.url
        devices.connection.value = CastConnection.Lost(tv)
        scheduler.runCurrent()
        hasSameAddress = false
        devices.connection.value = CastConnection.Connected(tv)
        isOnTv(2)
        assertEquals(80_000, tv.video.startMs)
        assertEquals(2, relays.size)
        assertFalse(isReachable(old))
        assertTrue(isReachable(tv.video.url))
    }

    @Test
    fun `another sound track, subtitle or quality is a new stream from the same place`() {
        cast()
        pass(15_000)
        playback.selectAudio(
            playback.state.value!!
                .audioTracks
                .first { it.index == 2 },
        )
        isOnTv(2)
        assertEquals(75_000, tv.video.startMs)
        assertTrue("\"AudioStreamIndex\":2" in toldLast("/Items/e1/PlaybackInfo"))
        playback.selectSubtitle(
            playback.state.value!!
                .subtitleTracks
                .first { it.index == 3 },
        )
        isOnTv(3)
        assertTrue("\"SubtitleStreamIndex\":3" in toldLast("/Items/e1/PlaybackInfo"))
        assertTrue("and the sound picked before stays", "\"AudioStreamIndex\":2" in toldLast("/Items/e1/PlaybackInfo"))
        val low = QualityOption.entries.last()
        playback.selectQuality(low)
        isOnTv(4)
        assertTrue(toldLast("/Items/e1/PlaybackInfo"), "${low.maxBitrate}" in toldLast("/Items/e1/PlaybackInfo"))
        assertEquals(2, playback.state.value!!.selectedAudioIndex)
        assertEquals(3, playback.state.value!!.selectedSubtitleIndex)
        until("each one before is ended") { asked.count { it == "DELETE /Videos/ActiveEncodings" } == 3 }
    }

    @Test
    fun `two picks in a row leave one stream, with both`() {
        cast()
        pass(15_000)
        playback.selectAudio(
            playback.state.value!!
                .audioTracks
                .first { it.index == 2 },
        )
        playback.selectSubtitle(
            playback.state.value!!
                .subtitleTracks
                .first { it.index == 3 },
        )
        until("on the TV") { playback.state.value?.isLoading == false && tv.loaded.size > 1 }
        val last = toldLast("/Items/e1/PlaybackInfo")
        assertTrue(last, "\"AudioStreamIndex\":2" in last && "\"SubtitleStreamIndex\":3" in last)
        assertTrue(isReachable(tv.video.url))
    }

    @Test
    fun `an intro can be skipped, and is by itself when asked for`() {
        segments = """{"Id":"i","ItemId":"e1","Type":"Intro","StartTicks":700000000,"EndTicks":900000000}"""
        cast()
        until("segments") { "GET /MediaSegments/e1" in asked }
        pass(11_000)
        until("offered") { pass(500).let { playback.state.value?.skipSegment != null } }
        playback.skipSegment()
        assertEquals("seek 90000", tv.told.last())
        assertNull(playback.state.value!!.skipSegment)
    }

    @Test
    fun `at the end the next one is offered, counts down and plays from its start`() {
        savedMs = 300_000
        cast(request(startMs = DURATION_MS - 20_000))
        playback.setShown(true)
        until("neighbours") {
            playback.state.value
                ?.neighbours
                ?.next != null
        }
        pass(20_000)
        tv.says(TvState.IDLE, TvEnd.FINISHED)
        until("offered") { playback.state.value?.upNext != null }
        assertEquals(
            "e2",
            playback.state.value!!
                .upNext!!
                .episode.id,
        )
        until("watched") { asked.any { "PlayedItems/e1" in it } }
        pass(30_000)
        isOnTv(2)
        assertEquals("S1:E2 · Part 2", tv.video.subtitle)
        assertEquals("not where it was left another time", 0, tv.video.startMs)
        assertNull(playback.state.value!!.upNext)
    }

    @Test
    fun `with nobody at the controls the next one just begins`() {
        cast(request(startMs = DURATION_MS - 20_000))
        pass(20_000)
        tv.says(TvState.IDLE, TvEnd.FINISHED)
        isOnTv(2)
        assertEquals("e2", playback.state.value!!.itemId)
    }

    @Test
    fun `after a film it is over, and nothing comes back to the phone`() {
        cast(request("film", startMs = DURATION_MS - 20_000))
        assertEquals("1999", tv.video.subtitle)
        pass(20_000)
        tv.says(TvState.IDLE, TvEnd.FINISHED)
        until("over") { ends.isNotEmpty() }
        assertNull(ends.single().trouble)
        assertNull(playback.takeHandBack("film", "server"))
        until("closed") { !isReachable(tv.video.url) }
    }

    @Test
    fun `another title replaces the one on the TV, which keeps its place`() {
        cast()
        pass(20_000)
        savedMs = 300_000
        playback.play(request("film", startMs = null))
        isOnTv(2)
        assertEquals("A Film", tv.video.title)
        assertEquals("from where it was left", 300_000, tv.video.startMs)
        assertTrue("\"PositionTicks\":800000000" in toldLast("/Sessions/Playing/Stopped"))
        assertEquals("on the same relay", 1, relays.size)
        playback.play(request("film", startMs = null))
        scheduler.runCurrent()
        assertEquals("the one that is on goes on", 2, tv.loaded.size)
    }

    @Test
    fun `the player that asked can take it back before the TV is there`() {
        val asker = Any()
        playback.castTo("tv", asker) { request() }
        playback.forget(asker)
        scheduler.runCurrent()
        assertNull(playback.state.value)
        assertTrue(tv.loaded.isEmpty())
    }

    @Test
    fun `cast paused it waits on the TV`() {
        playback.castTo("tv", this) { request(plays = false) }
        until("there") { playback.state.value?.isLoading == false }
        assertFalse(tv.video.plays)
        assertFalse(playback.state.value!!.isPlaying)
        playback.playPause()
        scheduler.runCurrent()
        assertTrue(playback.state.value!!.isPlaying)
    }

    @Test
    fun `an app that was ended while it cast ends the server's stream at its next start`() {
        savedMs = 90_000
        val left = InMemoryCastLedger(CastRecord("server", "e1", "play-e1", 93_000))
        runBlocking {
            endLastCast(left, {
                client.takeIf { _ ->
                    it == "server"
                }
            }, { PlaybackEngine(it, DeviceProfileBuilder(FixedCodecCapabilities(emptySet(), emptyMap(), AudioOutput(emptySet(), 2)))) })
        }
        assertTrue("DELETE /Videos/ActiveEncodings" in asked)
        assertTrue("\"PositionTicks\":930000000" in toldLast("/Sessions/Playing/Stopped"))
        assertNull(left.load())
    }

    @Test
    fun `and doesn't take back what was watched elsewhere since`() {
        savedMs = 900_000
        val left = InMemoryCastLedger(CastRecord("server", "e1", "play-e1", 93_000))
        runBlocking {
            endLastCast(left, {
                client
            }, { PlaybackEngine(it, DeviceProfileBuilder(FixedCodecCapabilities(emptySet(), emptyMap(), AudioOutput(emptySet(), 2)))) })
        }
        assertTrue(told.none { it.first == "/Sessions/Playing/Stopped" })
    }

    private companion object {
        const val TOKEN = "s3cr3t-sign-in"
        const val DURATION_MS = 1_200_000L
    }
}

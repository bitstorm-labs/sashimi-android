package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.playback.AutoBitrate
import dev.bitstorm.sashimi.core.playback.CodecCapabilities.MimeTypes
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.SourceChoice
import dev.bitstorm.sashimi.core.playback.SourceSelector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

class PlexPlaybackTest {
    @get:Rule val plex = FakePlex()

    private val client by lazy { plex.client() }
    private val film = "47673"
    private val decision = "/video/:/transcode/universal/decision"
    private val part = "/library/parts/83566"

    @Before
    fun film() {
        plex.film()
        plex.fixture(decision, "decision-transcode")
    }

    private fun asked(): Sent = plex.sent(decision).last()

    private fun play(
        profile: DeviceProfile = Devices.television(),
        cap: Int = 100_000_000,
        audio: Int? = null,
        subtitle: Int? = -1,
        direct: Boolean = false,
        transcode: Boolean = false,
        copy: Boolean = true,
        source: String = film,
    ): MediaSourceInfo =
        runBlocking {
            client.postPlaybackInfo(
                itemId = film,
                deviceProfile = profile,
                maxStreamingBitrate = cap,
                startTimeTicks = 600_000_000,
                audioStreamIndex = audio,
                subtitleStreamIndex = subtitle,
                forceDirectPlay = direct,
                forceTranscode = transcode,
                mediaSourceId = source,
                allowVideoStreamCopy = copy,
            )
        }.mediaSources!!.single()

    // As it is

    @Test
    fun `a device that plays everything in it gets the file`() {
        plex.fixture(decision, "decision-directplay")
        val source = play()
        assertEquals("1", asked().query("directPlay"))
        assertEquals("1", asked().query("directStream"))
        assertEquals(true, source.supportsDirectPlay)
        assertNull(source.transcodingUrl)
        assertNull(source.transcodeReasons)
        assertEquals(442529, source.defaultAudioStreamIndex)
        assertTrue(SourceSelector.choose(source) is SourceChoice.DirectPlay)
        assertEquals(
            "${plex.url}library/parts/83566/1700000000/file.mkv?X-Plex-Token=$TEST_TOKEN",
            client.getPlaybackURL(film, source.id, source.container),
        )
    }

    @Test
    fun `only when Plex agrees`() {
        val source = play()
        assertEquals("1", asked().query("directPlay"))
        assertEquals(false, source.supportsDirectPlay)
        assertTrue(source.transcodingUrl!!.startsWith("/video/:/transcode/universal/start.m3u8?"))
    }

    @Test
    fun `the sound alone may need converting`() {
        play(Devices.televisionWithoutReceiver())
        assertEquals("TrueHD has nowhere to go", "0", asked().query("directPlay"))
        assertEquals("the picture stays as it is", "1", asked().query("directStream"))
        assertTrue("videoCodec=hevc&audioCodec=ac3,eac3" in extra())
        play(Devices.televisionWithoutReceiver(), audio = 442530)
        assertEquals("the AC-3 track plays", "1", asked().query("directPlay"))
        assertEquals("442530", asked().query("audioStreamID"))
    }

    @Test
    fun `a phone doesn't get HDR in 4K, copied neither`() {
        play(Devices.phone())
        assertEquals("0", asked().query("directPlay"))
        assertEquals("0", asked().query("directStream"))
        assertFalse("hevc" in extra().substringAfter("append-transcode-target-codec", ""))
    }

    @Test
    fun `a cap below the file's bitrate`() {
        val source = play(cap = 20_000_000)
        assertEquals("0", asked().query("directPlay"))
        assertEquals("20000", asked().query("maxVideoBitrate"))
        assertNull("Auto names no size at first", asked().query("videoResolution"))
        assertEquals(listOf("ContainerBitrateExceedsLimit", "AudioCodecNotSupported"), source.transcodeReasons)
        assertTrue(AutoBitrate.reencodesVideo(source.transcodeReasons))
    }

    @Test
    fun `a picked quality has a size and is always converted`() {
        play(Devices.television(cap = 4_000_000, maxWidth = 1280), cap = 4_000_000, transcode = true, direct = true, copy = false)
        val request = asked()
        assertEquals("0", request.query("directPlay"))
        assertEquals("0", request.query("directStream"))
        assertEquals("1280x720", request.query("videoResolution"))
        assertEquals("4000", request.query("maxVideoBitrate"))
        assertEquals("1920x1080", PlexClientProfile.videoResolution(1920))
        assertEquals("640x360", PlexClientProfile.videoResolution(640))
    }

    @Test
    fun `forced direct play asks for nothing less, but for a subtitle in the picture`() {
        play(Devices.phone(), cap = 1_000_000, direct = true)
        assertEquals("1", asked().query("directPlay"))
        assertNull(asked().query("maxVideoBitrate"))
        play(Devices.phone(), cap = 1_000_000, direct = true, subtitle = 1442534)
        assertEquals("0", asked().query("directPlay"))
        assertEquals("1000", asked().query("maxVideoBitrate"))
    }

    private fun fourK(
        rate: Int,
        bitrate: String = """"bitrate":20000,""",
    ) {
        plex.json("/library/parts/1", "")
        plex.json(
            "/library/metadata/$film",
            """{"MediaContainer":{"Metadata":[{"ratingKey":"$film","type":"movie","Media":[{$bitrate"container":"mkv","Part":[{"id":1,"key":"/one",
        "Stream":[{"id":2,"streamType":1,"codec":"hevc","width":3840,"height":2160,"bitDepth":10,"frameRate":$rate},
        {"id":3,"streamType":2,"codec":"aac","channels":2},{"id":4,"streamType":3,"codec":"pgs"}]}]}]}]}}""",
        )
    }

    @Test
    fun `a film too fast in 4K is asked for in 1080p`() {
        val both = setOf(MimeTypes.HEVC, MimeTypes.H264)
        fourK(rate = 60)
        play(Devices.slowTelevision(both))
        assertEquals("0", asked().query("directStream"))
        assertEquals("1920x1080", asked().query("videoResolution"))
        play(Devices.slowTelevision(both, maxWidth = 1280))
        assertEquals("a smaller pick stays", "1280x720", asked().query("videoResolution"))

        val h264 = Devices.slowTelevision(setOf(MimeTypes.H264))
        play(h264)
        assertEquals("1", asked().query("directPlay"))
        assertNull("nothing is encoded", asked().query("videoResolution"))
        play(h264, subtitle = 4)
        assertEquals("burning in makes H.264 of it", "1920x1080", asked().query("videoResolution"))
        play(h264, cap = 10_000_000)
        assertEquals("1920x1080", asked().query("videoResolution"))

        fourK(rate = 30)
        play(Devices.slowTelevision(both))
        assertEquals("1", asked().query("directPlay"))
        assertNull(asked().query("videoResolution"))
        play(Devices.slowTelevision(both), cap = 10_000_000)
        assertNull(asked().query("videoResolution"))
    }

    @Test
    fun `a file that doesn't say its bitrate fits Auto and no picked quality`() {
        fourK(rate = 24, bitrate = "")
        play()
        assertEquals("1", asked().query("directPlay"))
        play(Devices.television(cap = 40_000_000, maxWidth = 3840), cap = 40_000_000)
        assertEquals("0", asked().query("directPlay"))
        assertEquals("40000", asked().query("maxVideoBitrate"))
    }

    // The request

    @Test
    fun `the question and the stream are the same, and only the player's address has the token`() {
        val info =
            runBlocking { client.postPlaybackInfo(film, Devices.phone(), 8_000_000) }
        val request = asked()
        val session = info.playSessionId!!
        assertEquals("/library/metadata/47673", request.query("path"))
        assertEquals("0", request.query("mediaIndex"))
        assertEquals("hls", request.query("protocol"))
        assertEquals("lan", request.query("location"))
        assertEquals("none", request.query("subtitles"))
        assertEquals("200", request.query("audioBoost"))
        assertEquals("this-device", request.query("X-Plex-Client-Identifier"))
        assertEquals(session, request.query("session"))
        assertEquals(session, request.headers["X-Plex-Session-Identifier"])
        assertNull("the playlist covers the whole title: the player seeks", request.query("offset"))
        val path = info.mediaSources!!.single().transcodingUrl!!
        assertEquals(request.rawQuery, path.substringAfter('?'))
        assertFalse(TEST_TOKEN in path)
        val stream = client.buildURL(path)!!.toHttpUrl()
        assertEquals("/video/:/transcode/universal/start.m3u8", stream.encodedPath)
        assertEquals(TEST_TOKEN, stream.queryParameter("X-Plex-Token"))
        assertEquals(request.query("X-Plex-Client-Profile-Extra"), stream.queryParameter("X-Plex-Client-Profile-Extra"))
        assertNotEquals(session, runBlocking { client.postPlaybackInfo(film, Devices.phone(), 8_000_000) }.playSessionId)
    }

    @Test
    fun `the version asked for`() {
        plex.json(
            "/library/metadata/$film",
            """{"MediaContainer":{"Metadata":[{"ratingKey":"$film","type":"movie","Media":[
            {"bitrate":9000,"Part":[{"id":1,"key":"/one"}]},{"bitrate":2000,"Part":[{"key":"/no-id"},{"id":2,"key":"/two"}]}]}]}}""",
        )
        assertEquals("2", play(source = "2").id)
        assertEquals("1", asked().query("mediaIndex"))
        assertEquals("1", asked().query("partIndex"))
        assertEquals("the title's own id is the first one", "1", play().id)
        assertEquals("0", asked().query("mediaIndex"))
    }

    // Refusals

    @Test
    fun `Plex's own words when it won't play`() {
        plex.fixture(decision, "decision-remote-refused")
        val words = "Remote playback requires a Plex Pass or Remote Watch Pass."
        assertEquals(words, thrownBy<PlexError.PlaybackRefused> { play() }.userMessage)
        plex.answer(decision, MockResponse().setResponseCode(400).setBody(PlexFixture.text("decision-remote-refused")))
        assertEquals(words, thrownBy<PlexError.PlaybackRefused> { play() }.userMessage)
        assertEquals("asked once each time", 2, plex.sent(decision).size)
        plex.json(decision, """{"MediaContainer":{"generalDecisionCode":2006}}""")
        assertEquals("Plex won't play this title (decision 2006).", thrownBy<PlexError.PlaybackRefused> { play() }.userMessage)
    }

    @Test
    fun `other trouble is not a refusal`() {
        plex.status(decision, 500)
        assertEquals(500, thrownBy<PlexError.HttpStatus> { play() }.code)
        assertEquals(1, plex.sent(decision).size)
        plex.status(decision, 401)
        thrownBy<PlexError.Unauthorized> { play() }
        plex.json(decision, "<html>")
        thrownBy<PlexError.Decoding> { play() }
    }

    @Test
    fun `a show has nothing to play`() {
        plex.fixture("/library/metadata/47781", "metadata-show")
        thrownBy<PlexError.Unsupported> { client.postPlaybackInfo("47781", Devices.phone(), 1) }
        assertTrue(plex.sent(decision).isEmpty())
    }

    // Subtitles

    private fun puts() = plex.sent(part).map { it.method + " " + it.rawQuery }

    @Test
    fun `a subtitle made of pictures is burned in, and what was stored comes back after`() {
        val source = play(subtitle = 1442534)
        assertEquals("burn", asked().query("subtitles"))
        assertEquals("0", asked().query("directPlay"))
        assertEquals("1442534", asked().query("subtitleStreamID"))
        assertEquals(listOf("PUT subtitleStreamID=1442534"), puts())
        assertTrue("SubtitleCodecNotSupported" in source.transcodeReasons!!)
        play(subtitle = 1442534)
        play()
        assertEquals("none", asked().query("subtitles"))
        play()
        assertEquals("put back once", "PUT subtitleStreamID=0", puts().last())
        assertEquals(3, puts().size)
    }

    private fun session(subtitle: Int = 1442534): String =
        runBlocking { client.postPlaybackInfo(film, Devices.television(), 100_000_000, subtitleStreamIndex = subtitle) }.playSessionId!!

    private val stored = "PUT subtitleStreamID=1442534"
    private val putBack = "PUT subtitleStreamID=0"

    @Test
    fun `what was stored comes back when the film stops`() =
        runBlocking {
            plex.json("/:/timeline", "")
            plex.json("/video/:/transcode/universal/stop", "")
            client.reportPlaybackStopped(film, 0, session())
            assertEquals(listOf(stored, putBack), puts())
            client.stopActiveEncoding(session())
            assertEquals(listOf(stored, putBack, stored, putBack), puts())
            plex.status("/:/timeline", 500)
            val last = session()
            thrownBy<PlexError.HttpStatus> { client.reportPlaybackStopped(film, 0, last) }
            assertEquals("also when the report fails", 6, puts().size)
        }

    @Test
    fun `not while a newer stream has it`() =
        runBlocking {
            plex.json("/video/:/transcode/universal/stop", "")
            val first = session()
            val second = session()
            client.stopActiveEncoding(first)
            assertEquals(listOf(stored, stored), puts())
            client.stopActiveEncoding(second)
            assertEquals(putBack, puts().last())
            assertEquals(3, puts().size)
        }

    @Test
    fun `a subtitle somebody picked as theirs stays`() =
        runBlocking {
            plex.json("/video/:/transcode/universal/stop", "")
            val picked = session()
            client.storeTrackPicks("83566", subtitleStreamIndex = 1442534)
            client.stopActiveEncoding(picked)
            assertEquals(listOf(stored, stored), puts())
            plex.subtitle = 0
            val soundPicked = session()
            client.storeTrackPicks("83566", audioStreamIndex = 442531)
            client.stopActiveEncoding(soundPicked)
            assertEquals("a sound says nothing of subtitles", putBack, puts().last())
        }

    @Test
    fun `one picked in another Plex app while the film runs stays`() =
        runBlocking {
            plex.json("/video/:/transcode/universal/stop", "")
            val playing = session()
            plex.subtitle = 442533
            client.stopActiveEncoding(playing)
            assertEquals(listOf(stored), puts())
            val again = session()
            plex.subtitle = 0
            client.stopActiveEncoding(again)
            assertEquals("off is a pick too", listOf(stored, stored), puts())
            val replaced = session()
            plex.subtitle = 442533
            val last = session()
            client.stopActiveEncoding(replaced)
            client.stopActiveEncoding(last)
            assertEquals("and is what comes back after a stream that replaced this one", "PUT subtitleStreamID=442533", puts().last())
        }

    @Test
    fun `an app that is killed puts it back the next time`() =
        runBlocking {
            val device = MemoryPutBacks()

            fun started() = plex.client(storedSubtitles = PlexStoredSubtitles("somebody", device))
            started().postPlaybackInfo(film, Devices.television(), 100_000_000, subtitleStreamIndex = 1442534)
            assertEquals(mapOf("somebody" to listOf(PlexPutBack(film, "83566", 0, setOf(1442534)))), device.kept)
            plex.status("/library/metadata/$film", 503)
            started().putBackSubtitles()
            assertEquals("the server is away", listOf(stored), puts())
            assertEquals(1, device.kept.size)
            plex.film()
            val next = started()
            next.putBackSubtitles()
            assertEquals(listOf(stored, putBack), puts())
            assertTrue("$device", device.kept.isEmpty())
            next.putBackSubtitles()
            assertEquals("once", listOf(stored, putBack), puts())
        }

    @Test
    fun `also with another stream, and not over what somebody picked since`() =
        runBlocking {
            val device = MemoryPutBacks()

            fun started() = plex.client(storedSubtitles = PlexStoredSubtitles("somebody", device))
            started().postPlaybackInfo(film, Devices.television(), 100_000_000, subtitleStreamIndex = 1442534)
            started().postPlaybackInfo(film, Devices.television(), 100_000_000, subtitleStreamIndex = -1)
            assertEquals(listOf(stored, putBack), puts())
            started().postPlaybackInfo(film, Devices.television(), 100_000_000, subtitleStreamIndex = 1442534)
            plex.subtitle = 442533
            started().putBackSubtitles()
            assertEquals(listOf(stored, putBack, stored), puts())
            assertTrue(device.kept.isEmpty())
        }

    @Test
    fun `a second client of the account leaves the first one's stream its subtitle`() =
        runBlocking {
            plex.json("/video/:/transcode/universal/stop", "")
            val shared = PlexStoredSubtitles("somebody", MemoryPutBacks())
            val playing = plex.client(storedSubtitles = shared)
            val session =
                playing.postPlaybackInfo(film, Devices.television(), 100_000_000, subtitleStreamIndex = 1442534).playSessionId!!
            plex.client(storedSubtitles = shared).putBackSubtitles()
            assertEquals(listOf(stored), puts())
            playing.stopActiveEncoding(session)
            assertEquals(listOf(stored, putBack), puts())
        }

    /** A lookup whose answer is what the account has now, and takes its time to arrive. */
    private fun slowLookup(selected: Int? = null) {
        val answer = PlexFixture.text("metadata-movie")
        val body = if (selected == null) answer else answer.replace(""""id": $selected,""", """"id": $selected, "selected": true,""")
        plex.answer("/library/metadata/$film", MockResponse().setBody(body).setHeadersDelay(1, TimeUnit.SECONDS))
    }

    private suspend fun lookups(count: Int) = withTimeout(5_000) { while (plex.sent("/library/metadata/$film").size < count) delay(5) }

    @Test
    fun `one picked by hand while the film is still looked up stays as well`() =
        runBlocking {
            plex.json("/video/:/transcode/universal/stop", "")
            slowLookup()
            val playing = async(Dispatchers.IO) { session() }
            lookups(1)
            client.storeTrackPicks("83566", subtitleStreamIndex = 1442534)
            client.stopActiveEncoding(playing.await())
            assertEquals(listOf(stored, stored), puts())
        }

    @Test
    fun `a film left and played again at once has its own subtitle back in the end`() =
        runBlocking {
            plex.json("/video/:/transcode/universal/stop", "")
            val first = session()
            slowLookup(selected = 1442534)
            val again = async(Dispatchers.IO) { session() }
            lookups(2)
            client.stopActiveEncoding(first)
            client.stopActiveEncoding(again.await())
            assertEquals(listOf(stored, putBack, stored, putBack), puts())
        }

    @Test
    fun `what another Plex app picked since counts`() =
        runBlocking {
            plex.json("/video/:/transcode/universal/stop", "")
            client.stopActiveEncoding(session())
            plex.subtitle = 442533
            client.stopActiveEncoding(session())
            assertEquals("PUT subtitleStreamID=442533", puts().last())
        }

    @Test
    fun `an answer nobody uses holds no subtitle`() =
        runBlocking {
            plex.json("/video/:/transcode/universal/stop", "")
            val dropped = session()
            val used = session()
            client.dropPlayback(dropped)
            assertNull(client.playDetails(dropped))
            assertEquals("the other one needs it", listOf(stored, stored), puts())
            client.stopActiveEncoding(used)
            assertEquals(listOf(stored, stored, putBack), puts())
        }

    @Test
    fun `a film that doesn't come to play leaves nothing stored`() {
        plex.status(decision, 500)
        thrownBy<PlexError.HttpStatus> { play(subtitle = 1442534) }
        assertEquals(listOf(stored, putBack), puts())
        plex.answer(decision, plex.stalled())
        runBlocking { withTimeoutOrNull(500) { client.postPlaybackInfo(film, Devices.phone(), 1, subtitleStreamIndex = 1442534) } }
        assertEquals("given up", listOf(stored, putBack, stored, putBack), puts())
    }

    @Test
    fun `a stream nobody began is forgotten in time`() =
        runBlocking {
            plex.json("/:/timeline", "")
            val dropped = session()
            val watched = session()
            client.reportPlaybackStart(film, 0, watched)
            plex.now = 10 * 60_000
            client.getPlaybackInfo(film)
            val next = session(subtitle = -1)
            assertNull(client.playDetails(dropped))
            assertTrue(client.playDetails(watched) != null && client.playDetails(next) != null)
        }

    @Test
    fun `it says which subtitle comes with the stream`() {
        fun applied(subtitle: Int) = client.playDetails(session(subtitle))!!.appliedSubtitleStreamIndex
        assertEquals(1442534, applied(1442534))
        assertEquals(442532, applied(442532))
        assertEquals("that one is fetched apart", -1, applied(1442535))
        assertEquals(-1, applied(-1))
        plex.status(part, 403)
        assertEquals("the server wouldn't", -1, applied(1442534))
    }

    @Test
    fun `text inside the file comes along as text`() {
        play(subtitle = 442532)
        assertEquals("segmented", asked().query("subtitles"))
        assertEquals("the picture needn't change", "1", asked().query("directStream"))
        assertTrue("add-transcode-target(type=subtitleProfile" in extra())
        play()
        assertFalse("type=subtitleProfile" in extra())
    }

    @Test
    fun `text in a file of its own changes nothing about the stream`() {
        plex.fixture(decision, "decision-directplay")
        assertEquals(true, play(subtitle = 1442535).supportsDirectPlay)
        assertEquals("none", asked().query("subtitles"))
        assertTrue(puts().isEmpty())
    }

    @Test
    fun `a server that won't store the pick plays without it`() {
        plex.status(part, 403)
        play(subtitle = 1442534)
        assertEquals("none", asked().query("subtitles"))
        assertNull(asked().query("subtitleStreamID"))
        plex.status(part, 401)
        thrownBy<PlexError.Unauthorized> { play(subtitle = 1442534) }
        assertEquals(1, plex.sent(decision).size)
    }

    @Test
    fun `a sound is asked for with the stream and never stored`() {
        play(audio = 442531)
        assertEquals("442531", asked().query("audioStreamID"))
        assertTrue(puts().isEmpty())
        play(audio = 5)
        assertNull("not a track of this file", asked().query("audioStreamID"))
    }

    @Test
    fun `tracks picked by hand can be stored`() =
        runBlocking {
            assertTrue(client.storeTrackPicks("83566", audioStreamIndex = 442531, subtitleStreamIndex = -1))
            assertEquals(listOf("PUT audioStreamID=442531&subtitleStreamID=0"), puts())
            assertFalse(client.storeTrackPicks("83566"))
            plex.status(part, 403)
            assertFalse(client.storeTrackPicks("83566", audioStreamIndex = 1))
        }

    @Test
    fun `a subtitle's file is fetched and becomes WebVTT`() =
        runBlocking {
            plex.json("/library/streams/1442535", "1\r\n00:00:01,500 --> 00:00:03,000\r\nBonjour\r\n")
            val vtt = client.fetchSubtitleVtt(film, 1442535, "83566")!!.decodeToString()
            assertEquals("WEBVTT\n\n00:00:01.500 --> 00:00:03.000\nBonjour\n", vtt)
            assertEquals(TEST_TOKEN, plex.sent("/library/streams/1442535").single().headers["X-Plex-Token"])
            assertEquals(
                "${plex.url}library/streams/1442535?X-Plex-Token=$TEST_TOKEN",
                client.subtitleStreamUrl(film, 1442535, "83566"),
            )
            assertNull("Plex doesn't hand out one inside the file", client.fetchSubtitleVtt(film, 442532, "83566"))
            assertNull(client.subtitleStreamUrl(film, 442532, "83566"))
            plex.status("/library/streams/1442535", 404)
            assertNull(client.fetchSubtitleVtt(film, 1442535, null))
        }

    // What it became

    @Test
    fun `what the stream is made of`() =
        runBlocking {
            val session = client.postPlaybackInfo(film, Devices.phone(), 8_000_000).playSessionId!!
            val details = client.playDetails(session)!!
            assertEquals(false, details.isDirectPlay)
            assertTrue(details.reencodesVideo)
            assertTrue(details.reencodesAudio)
            assertTrue(details.losesHdr)
            assertEquals("h264", details.videoCodec)
            assertEquals("eac3", details.audioCodec)
            assertEquals("mpegts", details.container)
            assertEquals(listOf(1280, 536, 3_762_000), listOf(details.width, details.height, details.bitrate))
            plex.status("/video/:/transcode/universal/stop", 404)
            client.stopActiveEncoding(session)
            assertNull(client.playDetails(session))
            assertEquals("session=$session", plex.sent("/video/:/transcode/universal/stop").single().rawQuery)
            plex.status("/video/:/transcode/universal/stop", 500)
            assertEquals(500, thrownBy<PlexError.HttpStatus> { client.stopActiveEncoding(session) }.code)
        }

    @Test
    fun `a picture that is copied keeps its HDR and gives no reason to shrink it`() {
        plex.json(
            decision,
            """{"MediaContainer":{"generalDecisionCode":1001,"Metadata":[{"Media":[{"container":"mpegts","Part":[{"decision":"transcode",
            "Stream":[{"id":1,"streamType":1,"codec":"hevc","decision":"copy","colorTrc":"smpte2084"},
            {"id":2,"streamType":2,"codec":"eac3","decision":"transcode"}]}]}]}]}}""",
        )
        val info = runBlocking { client.postPlaybackInfo(film, Devices.televisionWithoutReceiver(), 100_000_000) }
        val details = client.playDetails(info.playSessionId!!)!!
        assertFalse(details.reencodesVideo)
        assertFalse(details.losesHdr)
        val reasons = info.mediaSources!!.single().transcodeReasons
        assertEquals(listOf("AudioCodecNotSupported"), reasons)
        assertFalse(AutoBitrate.reencodesVideo(reasons))
    }

    @Test
    fun `without a lookup the file goes by its id`() {
        assertEquals("${plex.url}library/parts/5/0/file.mp4?X-Plex-Token=$TEST_TOKEN", client.getPlaybackURL("1", "5", "mp4"))
        assertNull(client.getPlaybackURL("1", "../5"))
    }

    // The device

    private fun extra(): String = asked().query("X-Plex-Client-Profile-Extra")!!

    @Test
    fun `the device in Plex's words`() {
        play()
        val additions = extra().split("+")
        assertEquals(
            "add-direct-play-profile(type=videoProfile&container=mp4,mov&videoCodec=h264,hevc&audioCodec=aac,ac3,eac3,dca,truehd)",
            additions.first(),
        )
        assertTrue("container=mkv,webm" in additions[1])
        assertTrue("add-limitation(scope=videoCodec&scopeName=hevc&type=upperBound&name=video.bitDepth&value=10)" in additions)
        assertTrue("add-limitation(scope=videoCodec&scopeName=h264&type=upperBound&name=video.width&value=4096)" in additions)
        play(Devices.phone())
        assertFalse("two speakers take no surround", "append-transcode-target-codec" in extra())
    }

    @Test
    fun `what the device plays, stream by stream`() {
        val phone = PlexClientProfile(Devices.phone())
        val television = PlexClientProfile(Devices.television())
        val video =
            PlexTranslator.stream(
                PlexFixture
                    .first("metadata-movie")
                    .media[0]
                    .parts[0]
                    .streams[0],
            )
        val sdr = video.copy(codec = "h264", width = 1920, height = 1080, bitDepth = 8, videoRangeType = "SDR")
        assertTrue(phone.playsVideo(sdr))
        assertFalse(phone.playsVideo(sdr.copy(bitDepth = 10)))
        assertFalse(phone.playsVideo(sdr.copy(width = 3840)))
        assertFalse(phone.playsVideo(sdr.copy(videoRangeType = "HDR10")))
        assertFalse(phone.playsVideo(sdr.copy(codec = "vc1")))
        assertTrue(television.playsVideo(video))
        assertFalse(television.playsVideo(video.copy(videoRangeType = "DOVI")))
        assertTrue("what isn't known doesn't count", phone.playsVideo(sdr.copy(width = null, bitDepth = null, videoRangeType = null)))
        val sound =
            PlexTranslator.stream(
                PlexFixture
                    .first("metadata-movie")
                    .media[0]
                    .parts[0]
                    .streams[1],
            )
        assertTrue(television.playsFile("mkv", video, sound))
        assertFalse(television.playsFile("avi", video, sound))
        assertTrue(television.playsFile(null, null, null))
        assertFalse(phone.playsFile("mkv", sdr, sound))
        assertFalse(PlexClientProfile(Devices.television(maxWidth = 1280)).playsVideo(sdr))
    }
}

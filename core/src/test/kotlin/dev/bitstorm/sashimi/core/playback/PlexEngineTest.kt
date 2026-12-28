package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.plex.FakePlex
import dev.bitstorm.sashimi.core.plex.PlexError
import dev.bitstorm.sashimi.core.plex.PlexFixture
import dev.bitstorm.sashimi.core.plex.thrownBy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val FILM = "47673"
private const val DECISION = "/video/:/transcode/universal/decision"
private const val PART = "/library/parts/83566"
private const val TEXT = 442532
private const val PICTURES = 1442534
private const val OWN_FILE = 1442535

/** The engine over the real Plex client. */
class PlexEngineTest {
    @get:Rule val plex = FakePlex()

    private val fourK = VideoDecodeSupport(4096, 2304, tenBit = true, rangeTypes = VideoRanges.playable(true, true, true, false))
    private val engine by lazy { engine() }

    private fun engine(bandwidth: BandwidthMonitor = BandwidthMonitor()) =
        PlaybackEngine(
            plex.client(),
            DeviceProfileBuilder(
                FixedCodecCapabilities(
                    setOf(CodecCapabilities.MimeTypes.AC3),
                    mapOf(CodecCapabilities.MimeTypes.H264 to fourK, CodecCapabilities.MimeTypes.HEVC to fourK),
                    AudioOutput(passthrough = setOf("ac3", "truehd"), maxChannels = 8),
                ),
            ),
            bandwidth = bandwidth,
        )

    @Before
    fun film() {
        plex.film()
        plex.fixture(DECISION, "decision-transcode")
    }

    private fun converted(
        subtitle: Int = -1,
        shown: Int? = null,
    ) = runBlocking {
        engine.negotiate(
            FILM,
            resumeTicks = 600_000_000,
            maxBitrate = 8_000_000,
            maxWidth = 1920,
            forceTranscode = true,
            subtitleStreamIndex = subtitle,
            defaultSubtitle = { tracks, _ -> tracks.firstOrNull { it.index == shown } },
        )
    }

    @Test
    fun `a conversion covers the whole film, so the player goes to the resume point`() {
        val source = converted()
        assertTrue(source.isTranscoding)
        assertEquals("nothing is added to the player's clock", 0, source.timelineOffsetMs)
        assertEquals(60_000, source.playerStartPositionMs)
    }

    @Test
    fun `the file itself starts there too`() {
        plex.fixture(DECISION, "decision-directplay")
        val source = runBlocking { engine.negotiate(FILM, resumeTicks = 600_000_000, maxBitrate = 100_000_000) }
        assertEquals(PlayMethod.DIRECT_PLAY, source.playMethod)
        assertEquals(0L to 60_000L, source.timelineOffsetMs to source.playerStartPositionMs)
        assertNull("the player has them all", source.appliedSubtitleIndex)
    }

    @Test
    fun `text inside the file is asked for with the stream`() {
        assertEquals(SubtitleDelivery.WITH_STREAM, converted().subtitleTracks.first { it.index == TEXT }.delivery)
        plex.forget()
        assertEquals(TEXT, converted(shown = TEXT).appliedSubtitleIndex)
        assertEquals(listOf("none", "segmented"), plex.sent(DECISION).map { it.query("subtitles") })
        plex.forget()
        assertEquals(TEXT, converted(subtitle = TEXT, shown = TEXT).appliedSubtitleIndex)
        assertEquals("asked for once when it is known", listOf("segmented"), plex.sent(DECISION).map { it.query("subtitles") })
    }

    @Test
    fun `one in a file of its own changes nothing about the stream, and isn't VTT where it is`() {
        val source = converted(shown = OWN_FILE)
        assertEquals(SubtitleDelivery.EXTERNAL_FILE, source.subtitleTracks.first { it.index == OWN_FILE }.delivery)
        assertEquals(1, plex.sent(DECISION).size)
        assertEquals(-1, source.appliedSubtitleIndex)
        assertEquals(false, engine.servesSubtitleFilesAsVtt)
    }

    @Test
    fun `a subtitle the server wouldn't add isn't on`() {
        plex.status(PART, 403)
        assertEquals(-1, converted(subtitle = PICTURES).appliedSubtitleIndex)
    }

    private fun forTv(
        subtitle: Int = -1,
        shown: Int? = null,
        maxBitrate: Int? = null,
        receiver: ReceiverStream = ReceiverStream(),
    ) = runBlocking {
        engine.negotiate(
            FILM,
            maxBitrate = maxBitrate,
            forceDirectPlay = true,
            subtitleStreamIndex = subtitle,
            defaultSubtitle = { tracks, _ -> tracks.firstOrNull { it.index == shown } },
            receiver = receiver,
        )
    }

    @Test
    fun `a TV is sent H_264 with stereo, made anew`() {
        val source = forTv()
        val request = plex.sent(DECISION).last()
        assertEquals(listOf("0", "0"), listOf("directPlay", "directStream").map(request::query))
        assertEquals("12000", request.query("maxVideoBitrate"))
        assertEquals("1920x1080", request.query("videoResolution"))
        val extra = request.query("X-Plex-Client-Profile-Extra").orEmpty()
        for (added in listOf("hevc", "ac3", "direct-play", "webvtt")) assertTrue(extra, added !in extra)
        for (limit in listOf(
            "scope=videoCodec&scopeName=h264&type=upperBound&name=video.width&value=1920",
            "name=video.height&value=1080",
            "name=video.bitDepth&value=8",
            "name=video.level&value=41",
            "name=video.frameRate&value=30",
            "scope=videoAudioCodec&scopeName=aac&type=upperBound&name=audio.channels&value=2",
        )) {
            assertTrue("$limit in $extra", limit in extra)
        }
        assertTrue("Jellyfin's word", "enableTrickplay" !in source.streamUrl)
        assertTrue("/start.m3u8?" in source.streamUrl)

        plex.forget()
        forTv(maxBitrate = 100_000_000, receiver = ReceiverStream.of("Google Nest Hub"))
        assertEquals("6000", plex.sent(DECISION).last().query("maxVideoBitrate"))
        assertEquals("1280x720", plex.sent(DECISION).last().query("videoResolution"))
        val small =
            plex
                .sent(DECISION)
                .last()
                .query("X-Plex-Client-Profile-Extra")
                .orEmpty()
        assertTrue(small, "video.frameRate&value=30" in small && "video.level&value=41" in small)
    }

    @Test
    fun `a TV gets every kind of subtitle in the picture`() {
        for (index in listOf(TEXT, PICTURES, OWN_FILE)) {
            plex.forget()
            assertEquals(index, forTv(subtitle = index).appliedSubtitleIndex)
            assertEquals("burn", plex.sent(DECISION).last().query("subtitles"))
            plex.forget()
            assertEquals(index, forTv(shown = index).appliedSubtitleIndex)
            assertEquals("burn", plex.sent(DECISION).last().query("subtitles"))
        }
    }

    @Test
    fun `a TV isn't sent the file when Plex would`() {
        plex.fixture(DECISION, "decision-directplay")
        thrownBy<PlaybackError.NotConverted> { forTv() }
    }

    @Test
    fun `a TV is sent nothing when Plex would copy the picture, or make it into something else`() {
        val made = PlexFixture.text("decision-transcode")
        val stream = made.lastIndexOf("\"Stream\"")
        val changes =
            listOf("\"decision\": \"transcode\"" to "\"decision\": \"copy\"", "\"codec\": \"h264\"" to "\"codec\": \"hevc\"")
        for ((from, to) in changes) {
            // The first stream is the picture.
            plex.json(DECISION, made.take(stream) + made.drop(stream).replaceFirst(from, to))
            thrownBy<PlaybackError.NotConverted> { forTv() }
        }
        plex.json(DECISION, made)
        assertTrue(forTv().isTranscoding)
    }

    @Test
    fun `MP3, which Plex may choose, is as good as AAC`() {
        val made = PlexFixture.text("decision-transcode")
        plex.json(
            DECISION,
            made.replace("\"codec\": \"eac3\"", "\"codec\": \"mp3\"").replace("\"audioCodec\": \"eac3\"", "\"audioCodec\": \"mp3\""),
        )
        assertTrue(forTv().isTranscoding)
    }

    @Test
    fun `what is shown about the stream is what Plex makes of it`() {
        val info = converted().streamInfo
        assertEquals(StreamMethod.TRANSCODE, info?.method)
        assertTrue(info?.detail.orEmpty(), info?.detail.orEmpty().contains("Mbps"))
    }

    @Test
    fun `the chip leaves the size of the picture to the line that says what is playing`() {
        val detail = converted().streamInfo.detail.orEmpty()
        assertFalse(detail, Regex("""4K|\b\d{3,4}p\b""").containsMatchIn(detail))
    }

    @Test
    fun `Plex's refusal is asked for once and keeps its words`() {
        plex.fixture(DECISION, "decision-remote-refused")
        val refusal = thrownBy<PlexError.PlaybackRefused> { converted() }
        assertTrue(refusal.userMessage.isNotBlank())
        assertEquals(1, plex.sent(DECISION).size)
    }

    @Test
    fun `an answer that was asked for and not used leaves nothing behind`() {
        plex.json("/video/:/transcode/universal/stop", "")
        val slow = BandwidthMonitor().apply { record("${plex.url.trimEnd('/')}#${LinkKind.WIRED.key}", 8_000_000) }
        val auto = engine(slow)
        val source = runBlocking { auto.negotiate(FILM, subtitleStreamIndex = PICTURES, forceTranscode = true) }
        assertEquals("a second time with the width", 2, plex.sent(DECISION).size)
        runBlocking { auto.stopTranscode(source.playSessionId!!) }
        assertEquals("subtitleStreamID=0", plex.sent(PART).last().rawQuery)
    }
}

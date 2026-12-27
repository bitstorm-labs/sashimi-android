package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a Jellyfin server is asked for when the stream is for a Cast device. */
class ReceiverStreamTest {
    private val asked = mutableListOf<JsonObject>()
    private var transcodingUrl: String? = "/videos/film/master.m3u8?VideoBitrate=11000000&AudioBitrate=256000&TranscodeReasons=X"

    /** What the server lets this person have converted. */
    private var policy = """"EnableVideoPlaybackTranscoding":true,"EnableAudioPlaybackTranscoding":true"""
    private var firstSound = """"Codec":"truehd","Channels":8"""

    private val engine by lazy {
        val http =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    request.body?.let { asked += Json.parseToJsonElement(Buffer().also(it::writeTo).readUtf8()).jsonObject }
                    val url = transcodingUrl?.let { """"TranscodingUrl":"$it",""" }.orEmpty()
                    val answer =
                        if (request.url.encodedPath == "/Users/Me") {
                            """{"Id":"u","Policy":{$policy}}"""
                        } else {
                            """{"MediaSources":[{"Id":"film","Container":"mkv","Bitrate":60000000,$url"MediaStreams":[
                        {"Type":"Video","Index":0,"Codec":"hevc","Width":3840,"Height":2160,"VideoRangeType":"HDR10","VideoRange":"HDR"},
                        {"Type":"Audio","Index":1,$firstSound,"Language":"eng","IsDefault":true},
                        {"Type":"Audio","Index":2,"Codec":"ac3","Language":"jpn"},
                        {"Type":"Subtitle","Index":3,"Codec":"subrip","Language":"eng"},
                        {"Type":"Subtitle","Index":4,"Codec":"subrip","Language":"eng","IsExternal":true},
                        {"Type":"Subtitle","Index":5,"Codec":"pgssub","Language":"eng"}]}],"PlaySessionId":"ps"}"""
                        }
                    Response
                        .Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("ok")
                        .body(answer.toResponseBody("application/json".toMediaType()))
                        .build()
                }.build()
        val client = JellyfinClient("dev", httpClient = http).apply { configure("http://192.168.5.20:8096", "t", "u") }
        // A phone that plays it all by itself, which must make no difference.
        val everything = VideoDecodeSupport(4096, 2304, tenBit = true, rangeTypes = VideoRanges.playable(true, true, true, true))
        PlaybackEngine(
            client,
            DeviceProfileBuilder(
                FixedCodecCapabilities(
                    setOf(CodecCapabilities.MimeTypes.AC3),
                    mapOf(CodecCapabilities.MimeTypes.H264 to everything, CodecCapabilities.MimeTypes.HEVC to everything),
                    AudioOutput(passthrough = setOf("ac3", "truehd"), maxChannels = 8),
                ),
            ),
        )
    }

    private fun negotiate(
        receiver: ReceiverStream = ReceiverStream(),
        maxBitrate: Int? = 100_000_000,
        maxWidth: Int? = null,
        subtitle: Int = -1,
        shown: Int? = null,
        audio: Int? = null,
    ) = runBlocking {
        engine.negotiate(
            "film",
            resumeTicks = 600_000_000,
            maxBitrate = maxBitrate,
            maxWidth = maxWidth,
            forceDirectPlay = true,
            audioStreamIndex = audio,
            subtitleStreamIndex = subtitle,
            defaultSubtitle = { tracks, _ -> tracks.firstOrNull { it.index == shown } },
            receiver = receiver,
        )
    }

    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content

    private fun JsonObject.list(name: String) = getValue(name).jsonArray.map { it.jsonObject }

    private val JsonObject.profile get() = getValue("DeviceProfile").jsonObject

    private fun JsonObject.limits(property: String): List<String> =
        profile
            .list("CodecProfiles")
            .flatMap { it.list("Conditions") }
            .filter { it.text("Property") == property }
            .map { it.text("Value") }

    /** The strictest of each kind. */
    private fun JsonObject.limit(property: String): String? = limits(property).minByOrNull { it.toIntOrNull() ?: 0 }

    @Test
    fun `the film is made into the safe stream, whatever the phone and the settings say`() {
        val source = negotiate()
        val request = asked.single()
        assertEquals("false", request.text("EnableDirectPlay"))
        assertEquals("false", request.text("EnableDirectStream"))
        assertEquals("true", request.text("EnableTranscoding"))
        assertEquals("false", request.text("AllowVideoStreamCopy"))
        assertEquals("12000000", request.text("MaxStreamingBitrate"))
        assertEquals("12000000", request.profile.text("MaxStreamingBitrate"))
        assertTrue(request.profile.list("DirectPlayProfiles").isEmpty())
        assertTrue(request.profile.list("SubtitleProfiles").isEmpty())
        val target = request.profile.list("TranscodingProfiles").single()
        assertEquals(
            listOf("ts", "h264", "aac", "hls", "2"),
            listOf("Container", "VideoCodec", "AudioCodec", "Protocol", "MaxAudioChannels").map { target.text(it) },
        )
        assertEquals("1920", request.limit("Width"))
        assertEquals("1080", request.limit("Height"))
        assertEquals("8", request.limit("VideoBitDepth"))
        // What a Chromecast of the first or second generation plays.
        assertEquals("41", request.limit("VideoLevel"))
        assertEquals("30", request.limit("VideoFramerate"))
        assertEquals("high|main|baseline|constrained baseline", request.limits("VideoProfile").single())
        assertEquals("SDR", request.limit("VideoRangeType"))
        assertEquals("2", request.limit("AudioChannels"))
        assertEquals("48000", request.limit("AudioSampleRate"))
        assertEquals("the server's own choice", null, request.limit("AudioBitrate"))

        assertTrue(source.isTranscoding)
        assertEquals(12_000_000, source.negotiatedCap)
        assertTrue("no pictures to scrub by, which a TV may stop at", source.streamUrl.endsWith("&enableTrickplay=false"))
        assertEquals("the stream covers the whole film, so the TV is sent to the place", 60_000L, source.playerStartPositionMs)
        assertEquals("nothing is added to the TV's clock", 0L, source.timelineOffsetMs)
    }

    @Test
    fun `a lower quality is kept, a higher one isn't`() {
        negotiate(maxBitrate = 4_000_000, maxWidth = 1280)
        assertEquals("4000000", asked.last().text("MaxStreamingBitrate"))
        assertEquals("1280", asked.last().limit("Width"))
        negotiate(maxBitrate = 40_000_000, maxWidth = 3840)
        assertEquals("12000000", asked.last().text("MaxStreamingBitrate"))
        // All of them: a Plex server is only told the first.
        assertEquals(setOf("1920"), asked.last().limits("Width").toSet())
    }

    @Test
    fun `the lowest qualities leave the picture its share`() {
        for ((bitrate, sound) in listOf(1_000_000 to "96000", 1_500_000 to "128000", 8_000_000 to null)) {
            negotiate(maxBitrate = bitrate)
            assertEquals("$bitrate", sound, asked.last().limit("AudioBitrate"))
        }
    }

    @Test
    fun `somebody who may not have video converted is told so, though the server names a stream`() {
        policy = """"EnableVideoPlaybackTranscoding":false,"EnableAudioPlaybackTranscoding":true"""
        assertThrows(PlaybackError.NotConverted::class.java) { negotiate() }
        firstSound = """"Codec":"aac","Channels":2"""
        assertThrows(PlaybackError.NotConverted::class.java) { negotiate() }
        assertTrue("nothing is asked for", asked.isEmpty())
    }

    @Test
    fun `without converted sound only stereo AAC goes to the TV`() {
        policy = """"EnableVideoPlaybackTranscoding":true,"EnableAudioPlaybackTranscoding":false"""
        for (sound in listOf(
            """"Codec":"truehd","Channels":8""",
            """"Codec":"aac","Channels":6""",
            """"Codec":"aac"""",
            """"Codec":"ac3","Channels":2""",
        )) {
            firstSound = sound
            assertThrows(sound, PlaybackError.NotConverted::class.java) { negotiate() }
        }
        firstSound = """"Codec":"aac","Channels":2"""
        assertTrue(negotiate().isTranscoding)
        assertThrows("the other track", PlaybackError.NotConverted::class.java) { negotiate(audio = 2) }
    }

    @Test
    fun `a server that says nothing of it is asked for the stream`() {
        policy = ""
        assertTrue(negotiate().isTranscoding)
    }

    @Test
    fun `Auto on a slow link asks for the size it can carry, though the server names no reason`() {
        val slow = ReceiverStream(maxBitrate = 3_000_000)
        val source = negotiate(slow, maxBitrate = null)
        assertEquals(2, asked.count { "DeviceProfile" in it })
        assertEquals("1280", asked.last().limit("Width"))
        assertEquals(3_000_000, source.negotiatedCap)
    }

    @Test
    fun `every kind of subtitle goes into the picture`() {
        for (index in listOf(3, 4, 5)) {
            asked.clear()
            assertEquals(index, negotiate(subtitle = index).appliedSubtitleIndex)
            assertEquals("asked for once when it is known", listOf("$index"), asked.map { it.text("SubtitleStreamIndex") })
            asked.clear()
            assertEquals(index, negotiate(shown = index).appliedSubtitleIndex)
            assertEquals(listOf("-1", "$index"), asked.map { it.text("SubtitleStreamIndex") })
        }
        asked.clear()
        assertEquals(-1, negotiate(shown = -1).appliedSubtitleIndex)
        assertEquals(1, asked.size)
    }

    @Test
    fun `the sound picked is the sound sent`() {
        negotiate(audio = 2)
        assertEquals("2", asked.last().text("AudioStreamIndex"))
    }

    @Test
    fun `a server that doesn't convert is no reason to send the file as it is`() {
        transcodingUrl = null
        assertThrows(PlaybackError.NotConverted::class.java) { negotiate() }
    }

    @Test
    fun `a smart display gets no more than it can show`() {
        for (model in listOf("Google Nest Hub", "Google Nest Hub Max", "Google Home Hub")) {
            negotiate(ReceiverStream.of(model))
            val request = asked.last()
            assertEquals("6000000", request.text("MaxStreamingBitrate"))
            assertEquals(
                listOf("1280", "720", "41", "30"),
                listOf("Width", "Height", "VideoLevel", "VideoFramerate").map { request.limit(it) },
            )
        }
        for (model in listOf(
            null,
            "",
            "Chromecast",
            "Google TV Streamer",
            "Some TV",
        )) {
            assertEquals(ReceiverStream(), ReceiverStream.of(model))
        }
    }
}

package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerCaps
import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the engine actually puts on the wire, checked against the server behaviour seen live. */
class NegotiationBodyTest {
    private val bodies = mutableListOf<String>()
    private val paths = mutableListOf<String>()

    private fun engine(
        serverUrl: String = "https://remote.example",
        throughput: SustainedThroughputStore? = null,
        linkKind: LinkKind = LinkKind.WIRED,
        respond: (Request) -> String,
    ): PlaybackEngine {
        val http =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    synchronized(paths) {
                        paths += request.url.encodedPath
                        request.body?.let { b -> bodies += Buffer().also(b::writeTo).readUtf8() }
                    }
                    Response
                        .Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("ok")
                        .body(respond(request).toResponseBody("application/json".toMediaType()))
                        .build()
                }.build()
        val client = JellyfinClient("dev", httpClient = http).apply { configure(serverUrl, "t", "u") }
        return PlaybackEngine(
            client,
            DeviceProfileBuilder(FixedCodecCapabilities(emptySet())),
            throughput = throughput,
            linkKind = { linkKind },
        )
    }

    private fun widthCaps(body: String): List<String> =
        Json
            .parseToJsonElement(body)
            .jsonObject
            .getValue("DeviceProfile")
            .jsonObject
            .getValue("CodecProfiles")
            .jsonArray
            .filter { it.jsonObject["Codec"] == null }
            .flatMap { it.jsonObject.getValue("Conditions").jsonArray }
            .map {
                it.jsonObject
                    .getValue("Value")
                    .jsonPrimitive.content
            }

    @Test
    fun `every negotiation names its media source and sends SubtitleStreamIndex -1`() =
        runBlocking {
            engine { DIRECT_PLAY }.negotiate(itemId = "item-1", maxBitrate = 8_000_000, audioStreamIndex = 2)
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals("item-1", body.getValue("MediaSourceId").jsonPrimitive.content)
            assertEquals(-1, body.getValue("SubtitleStreamIndex").jsonPrimitive.int)
            assertEquals(2, body.getValue("AudioStreamIndex").jsonPrimitive.int)
        }

    /** Jellyfin's HLS playlist covers the whole title: the start isn't in the address, and has no effect on it. */
    @Test
    fun `a conversion covers the whole title, so the player goes to the resume point`() =
        runBlocking {
            for (answer in listOf(TRANSCODE_1080, DIRECT_PLAY)) {
                val source = engine { answer }.negotiate(itemId = "item-1", maxBitrate = 8_000_000, resumeTicks = 6_000_000_000)
                assertEquals(answer == TRANSCODE_1080, source.isTranscoding)
                assertEquals(600_000L, source.playerStartPositionMs)
                assertEquals("nothing is added to the player's clock", 0L, source.timelineOffsetMs)
            }
        }

    @Test
    fun `unmeasured remote Auto asks for 20 Mbps on an unmetered link`() =
        runBlocking {
            engine { r ->
                when {
                    r.url.encodedPath.endsWith("/BitrateTest") -> ""
                    else -> TRANSCODE_1080
                }
            }.negotiate(itemId = "item-1")
            assertEquals(20_000_000, postedBitrates().first())
        }

    @Test
    fun `unmeasured metered Auto asks for 4 Mbps, and a video re-encode is asked again at the width 4 Mbps carries`() =
        runBlocking {
            val engine =
                engine(linkKind = LinkKind.METERED) { r ->
                    when {
                        r.url.encodedPath.endsWith("/BitrateTest") -> ""
                        else -> TRANSCODE_1080
                    }
                }
            val source = engine.negotiate(itemId = "item-1")
            val posts = bodies.filter { it.contains("DeviceProfile") }
            assertEquals(2, posts.size)
            posts.forEach {
                assertEquals(
                    4_000_000,
                    Json
                        .parseToJsonElement(it)
                        .jsonObject
                        .getValue("MaxStreamingBitrate")
                        .jsonPrimitive.int,
                )
            }
            assertTrue(widthCaps(posts[0]).isEmpty())
            assertEquals(listOf("1280"), widthCaps(posts[1]))
            assertEquals(4_000_000, source.negotiatedCap)
            assertEquals(listOf("audio codec", "bitrate limit"), source.transcodeReasons)
            assertTrue("probe went to the server: $paths", paths.any { it.endsWith("/Playback/BitrateTest") })
        }

    private fun postedBitrates() =
        bodies.filter { it.contains("DeviceProfile") }.map {
            Json
                .parseToJsonElement(it)
                .jsonObject
                .getValue("MaxStreamingBitrate")
                .jsonPrimitive.int
        }

    @Test
    fun `local Auto over Wi-Fi with nothing remembered asks for the smooth 4K bitrate, wired for the full cap`() =
        runBlocking {
            val lan = "http://192.168.86.151:9096"
            engine(lan, SustainedThroughputStore(InMemoryThroughputPersistence()), LinkKind.WIRELESS) { DIRECT_PLAY }
                .negotiate(itemId = "item-1")
            assertEquals(listOf(24_000_000), postedBitrates())
            bodies.clear()
            engine(lan, SustainedThroughputStore(InMemoryThroughputPersistence()), LinkKind.WIRED) { DIRECT_PLAY }
                .negotiate(itemId = "item-1")
            assertEquals(listOf(100_000_000), postedBitrates())
        }

    @Test
    fun `a Wi-Fi link that has sustained 120 Mbps is trusted with 60, and the source bitrate comes back`() =
        runBlocking {
            val lan = "http://192.168.86.151:9096"
            val store = SustainedThroughputStore(InMemoryThroughputPersistence())
            store.record(lan, LinkKind.WIRELESS, 120_000_000, SustainedThroughputStore.MINIMUM_BYTES)
            // An empty probe body measures nothing, so the cap stays the LAN default.
            val engine =
                engine(lan, store, LinkKind.WIRELESS) { r -> if (r.url.encodedPath.endsWith("/BitrateTest")) "" else DIRECT_PLAY_44 }
            val source = engine.negotiate(itemId = "item-1")
            assertEquals(listOf(60_000_000), postedBitrates())
            assertEquals(60_000_000, source.negotiatedCap)
            assertEquals(44_268_472, source.sourceBitrate)
            assertEquals(PlaybackEngine.AutoStatus(100_000_000, LinkKind.WIRELESS, 120_000_000), engine.autoStatus())
        }

    @Test
    fun `an explicit cap ignores the link memory`() =
        runBlocking {
            val store = SustainedThroughputStore(InMemoryThroughputPersistence())
            engine("http://192.168.86.151:9096", store, LinkKind.WIRELESS) { DIRECT_PLAY }
                .negotiate(itemId = "item-1", maxBitrate = BitrateResolver.NO_CAP)
            assertEquals(listOf(BitrateResolver.NO_CAP), postedBitrates())
        }

    @Test
    fun `recorded readings land under the engine's server and current link`() {
        val store = SustainedThroughputStore(InMemoryThroughputPersistence())
        val lan = "http://192.168.86.151:9096"
        engine(lan, store, LinkKind.METERED) { DIRECT_PLAY }.recordThroughput(9_000_000, SustainedThroughputStore.MINIMUM_BYTES)
        assertEquals(9_000_000, store.sustainedBitrate(lan, LinkKind.METERED))
        assertEquals(null, store.sustainedBitrate(lan, LinkKind.WIRELESS))
    }

    @Test
    fun `an HDR transcode plays the chosen variant's own playlist, whatever way the server names the range`() =
        runBlocking {
            val ranges = listOf(""""VideoRange":"HDR"""", """"VideoRangeType":"DOVIWithHDR10"""", """"VideoRangeType":"HLG"""")
            for (range in ranges) {
                val answer = TRANSCODE_1080.replace(""""Type":"Video"""", """"Type":"Video",$range""")
                val url = engine { answer }.negotiate(itemId = "item-1", maxBitrate = 8_000_000).streamUrl
                assertTrue("$range: $url", url.startsWith("https://remote.example/videos/item-1/main.m3u8?VideoBitrate=3616000"))
            }
        }

    @Test
    fun `an SDR transcode plays the master, and negotiating it asks for no playlist`() =
        runBlocking {
            val source = engine { TRANSCODE_1080 }.negotiate(itemId = "item-1", maxBitrate = 8_000_000)
            assertTrue(source.streamUrl, source.streamUrl.startsWith("https://remote.example/videos/item-1/master.m3u8"))
            assertEquals(listOf("/Items/item-1/PlaybackInfo"), paths)
        }

    @Test
    fun `the hero trailer stream is a forced small transcode with no video copy`() =
        runBlocking {
            val stream = engine { TRANSCODE_1080 }.heroTrailerStream("trailer-1", HeroTrailerCaps.forWidth(isCompactWidth = true))
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals(4_000_000, body.getValue("MaxStreamingBitrate").jsonPrimitive.int)
            assertEquals("false", body.getValue("EnableDirectPlay").jsonPrimitive.content)
            assertEquals("false", body.getValue("EnableDirectStream").jsonPrimitive.content)
            assertEquals("true", body.getValue("EnableTranscoding").jsonPrimitive.content)
            assertEquals("false", body.getValue("AllowVideoStreamCopy").jsonPrimitive.content)
            assertEquals(-1, body.getValue("SubtitleStreamIndex").jsonPrimitive.int)
            assertEquals(listOf("1280"), widthCaps(bodies.single()))
            assertTrue("no bandwidth probe for a fixed cap: $paths", paths.none { it.endsWith("/BitrateTest") })
            assertTrue(stream!!.url.startsWith("https://remote.example/videos/item-1/master.m3u8"))
            assertEquals("ps", stream.playSessionId)
        }

    @Test
    fun `the wide hero trailer asks for 1920 at 8 Mbps`() =
        runBlocking {
            engine { TRANSCODE_1080 }.heroTrailerStream("trailer-1", HeroTrailerCaps.forWidth(isCompactWidth = false))
            val body = Json.parseToJsonElement(bodies.single()).jsonObject
            assertEquals(8_000_000, body.getValue("MaxStreamingBitrate").jsonPrimitive.int)
            assertEquals(listOf("1920"), widthCaps(bodies.single()))
            assertEquals("false", body.getValue("AllowVideoStreamCopy").jsonPrimitive.content)
        }

    @Test
    fun `no hero trailer stream when the server offers no transcode`() =
        runBlocking {
            assertEquals(null, engine { DIRECT_PLAY }.heroTrailerStream("trailer-1", HeroTrailerCaps.COMPACT))
        }

    @Test
    fun `transcode reasons come from the TranscodingUrl when the field is absent`() {
        val source =
            MediaSourceInfo(
                id = "abc",
                transcodingUrl =
                    "/videos/abc/master.m3u8?VideoCodec=h264" +
                        "&TranscodeReasons=AudioCodecNotSupported%2CContainerBitrateExceedsLimit",
            )
        assertEquals(listOf("AudioCodecNotSupported", "ContainerBitrateExceedsLimit"), TranscodeReasons.of(source))
        assertEquals(
            listOf("VideoCodecNotSupported"),
            TranscodeReasons.of(source.copy(transcodeReasons = listOf("VideoCodecNotSupported"))),
        )
        assertEquals(null, TranscodeReasons.of(MediaSourceInfo(id = "x")))
    }

    @Test
    fun `a malformed escape in the TranscodingUrl drops the reasons instead of failing playback`() =
        runBlocking {
            val source = MediaSourceInfo(id = "abc", transcodingUrl = "/videos/abc/master.m3u8?TranscodeReasons=Audio%E%zzCodec")
            assertEquals(null, TranscodeReasons.of(source))
            // And inside negotiate, where it used to throw out of the whole start.
            val played = engine { MALFORMED_REASONS }.negotiate(itemId = "item-1", maxBitrate = 8_000_000)
            assertEquals(PlayMethod.TRANSCODE, played.playMethod)
            assertTrue(played.transcodeReasons.isEmpty())
        }

    @Test
    fun `a comma-list container becomes one extension on the direct play URL`() =
        runBlocking {
            val url = engine { DIRECT_PLAY_ISO }.negotiate(itemId = "item-1", maxBitrate = 8_000_000).streamUrl
            assertTrue(url, url.contains("/Videos/item-1/stream.mov?"))
            assertTrue(url, url.contains("Container=mov&"))
        }

    @Test
    fun `the preferred audio language is asked for when the server chose another track`() =
        runBlocking {
            val played =
                engine { TRANSCODE_TWO_AUDIO }
                    .negotiate(itemId = "item-1", maxBitrate = 8_000_000, preferredAudioLanguage = "ja")
            assertEquals(2, bodies.size)
            assertEquals(false, Json.parseToJsonElement(bodies[0]).jsonObject.containsKey("AudioStreamIndex"))
            assertEquals(
                2,
                Json
                    .parseToJsonElement(bodies[1])
                    .jsonObject
                    .getValue("AudioStreamIndex")
                    .jsonPrimitive.int,
            )
            assertEquals(PlayMethod.TRANSCODE, played.playMethod)
        }

    @Test
    fun `no second ask when the server already chose the preferred track, on direct play, or with an explicit pick`() =
        runBlocking {
            engine { TRANSCODE_TWO_AUDIO }.negotiate(itemId = "item-1", maxBitrate = 8_000_000, preferredAudioLanguage = "eng")
            assertEquals(1, bodies.size)
            bodies.clear()
            engine { DIRECT_PLAY_TWO_AUDIO }.negotiate(itemId = "item-1", maxBitrate = 8_000_000, preferredAudioLanguage = "ja")
            assertEquals(1, bodies.size)
            bodies.clear()
            engine { TRANSCODE_TWO_AUDIO }
                .negotiate(itemId = "item-1", maxBitrate = 8_000_000, audioStreamIndex = 1, preferredAudioLanguage = "ja")
            assertEquals(1, bodies.size)
        }

    private fun asked(
        body: String,
        field: String,
    ) = Json
        .parseToJsonElement(body)
        .jsonObject[field]
        ?.jsonPrimitive
        ?.int

    @Test
    fun `remembered picks are asked for once the tracks are known, on a transcode only`() =
        runBlocking {
            val picks =
                TrackPicks(AudioPick("jpn", "Japanese"), SubtitlePick("eng", "PGS", isImage = true))
            engine { TRANSCODE_WITH_PGS }
                .negotiate(itemId = "item-1", maxBitrate = 8_000_000, preferredAudioLanguage = "eng", picks = picks)
            assertEquals("both in one more ask", 2, bodies.size)
            assertEquals(2, asked(bodies[1], "AudioStreamIndex"))
            assertEquals(3, asked(bodies[1], "SubtitleStreamIndex"))

            bodies.clear()
            engine { DIRECT_PLAY_TWO_AUDIO }.negotiate(itemId = "item-1", maxBitrate = 8_000_000, picks = picks)
            assertEquals("the player has every track itself", 1, bodies.size)
        }

    /** Plays as it is, or converted with the first audio track when it has to be. */
    private fun withPgsFile() =
        engine {
            val body = Buffer().also { b -> it.body?.writeTo(b) }.readUtf8()
            val isForced =
                Json
                    .parseToJsonElement(body)
                    .jsonObject["EnableDirectPlay"]
                    ?.jsonPrimitive
                    ?.content == "false"
            val audio = asked(body, "AudioStreamIndex") ?: 1
            if (isForced) {
                DIRECT_PLAY_PGS_FILE.replace(
                    "NONE",
                    "\"/videos/item-1/main.m3u8?AudioStreamIndex=$audio\"",
                )
            } else {
                DIRECT_PLAY_PGS_FILE.replace("NONE", "null")
            }
        }

    @Test
    fun `a remembered image subtitle in a file of its own is burned in, though the title plays as it is`() =
        runBlocking {
            val subtitle = SubtitlePick("eng", "PGS", isImage = true, isExternal = true)
            for ((audio, language) in listOf(AudioPick("jpn", "Japanese") to "eng", null to "ja")) {
                bodies.clear()
                val source =
                    withPgsFile().negotiate(
                        itemId = "item-1",
                        maxBitrate = 8_000_000,
                        forceDirectPlay = true,
                        preferredAudioLanguage = language,
                        picks = TrackPicks(audio, subtitle),
                    )
                assertEquals(3, asked(bodies[1], "SubtitleStreamIndex"))
                assertEquals(3, asked(bodies.last(), "SubtitleStreamIndex"))
                assertEquals("the wanted audio, not the server's own", 2, asked(bodies.last(), "AudioStreamIndex"))
                assertEquals(PlayMethod.TRANSCODE, source.playMethod)
            }
        }

    @Test
    fun `a remembered pick that this title doesn't have leaves the preferred language in charge`() =
        runBlocking {
            engine { TRANSCODE_TWO_AUDIO }.negotiate(
                itemId = "item-1",
                maxBitrate = 8_000_000,
                preferredAudioLanguage = "ja",
                picks = TrackPicks(AudioPick("fra", "French"), SubtitlePick("eng", "English")),
            )
            assertEquals(2, asked(bodies.last(), "AudioStreamIndex"))
            assertEquals(-1, asked(bodies.last(), "SubtitleStreamIndex"))
        }

    @Test
    fun `a bandwidth reading is kept per link kind, so Wi-Fi's does not start a title on mobile data`() =
        runBlocking {
            var kind = LinkKind.WIRELESS
            val http = OkHttpClient.Builder().build()
            val client = JellyfinClient("dev", httpClient = http).apply { configure("https://remote.example", "t", "u") }
            val shared = BandwidthMonitor()
            val engine =
                PlaybackEngine(client, DeviceProfileBuilder(FixedCodecCapabilities(emptySet())), bandwidth = shared, linkKind = { kind })
            // A 6 Mbps tier stalled on Wi-Fi: Wi-Fi's memory is capped there.
            engine.noteLinkLimit(6_000_000)
            val wifiCap = engine.autoStatus().cap
            assertEquals(6_000_000, wifiCap)
            kind = LinkKind.METERED
            assertEquals(AutoBitrate.UNMEASURED_METERED_CAP, engine.autoStatus().cap)
            kind = LinkKind.WIRELESS
            assertEquals(wifiCap, engine.autoStatus().cap)
        }

    private companion object {
        const val DIRECT_PLAY_44 =
            """{"MediaSources":[{"Id":"item-1","Container":"mkv","Bitrate":44268472,"MediaStreams":[]}],""" +
                """"PlaySessionId":"ps"}"""
        const val DIRECT_PLAY = """{"MediaSources":[{"Id":"item-1","Container":"mp4","MediaStreams":[]}],"PlaySessionId":"ps"}"""
        const val DIRECT_PLAY_ISO =
            """{"MediaSources":[{"Id":"item-1","Container":"mov,mp4,m4a,3gp,3g2,mj2","MediaStreams":[]}],"PlaySessionId":"ps"}"""
        const val MALFORMED_REASONS =
            """{"MediaSources":[{"Id":"item-1","Container":"mkv",
            "TranscodingUrl":"/videos/item-1/main.m3u8?VideoBitrate=3616000&TranscodeReasons=Audio%E%zzCodec",
            "MediaStreams":[]}],"PlaySessionId":"ps"}"""
        const val TWO_AUDIO =
            """[{"Type":"Audio","Index":1,"Language":"eng","IsDefault":true},{"Type":"Audio","Index":2,"Language":"jpn"}]"""
        const val TRANSCODE_TWO_AUDIO =
            """{"MediaSources":[{"Id":"item-1","Container":"mkv",
            "TranscodingUrl":"/videos/item-1/main.m3u8?AudioStreamIndex=1&VideoBitrate=3616000",
            "MediaStreams":$TWO_AUDIO}],"PlaySessionId":"ps"}"""
        const val TRANSCODE_WITH_PGS =
            """{"MediaSources":[{"Id":"item-1","Container":"mkv",
            "TranscodingUrl":"/videos/item-1/main.m3u8?AudioStreamIndex=1&VideoBitrate=3616000",
            "MediaStreams":[{"Type":"Audio","Index":1,"Language":"eng"},{"Type":"Audio","Index":2,"Language":"jpn"},
            {"Type":"Subtitle","Index":3,"Codec":"pgssub","Language":"eng"}]}],"PlaySessionId":"ps"}"""
        const val DIRECT_PLAY_TWO_AUDIO =
            """{"MediaSources":[{"Id":"item-1","Container":"mkv","MediaStreams":$TWO_AUDIO}],"PlaySessionId":"ps"}"""
        const val DIRECT_PLAY_PGS_FILE =
            """{"MediaSources":[{"Id":"item-1","Container":"mkv","TranscodingUrl":NONE,
            "MediaStreams":[{"Type":"Audio","Index":1,"Language":"eng"},{"Type":"Audio","Index":2,"Language":"jpn"},
            {"Type":"Subtitle","Index":3,"Codec":"pgssub","Language":"eng","IsExternal":true}]}],"PlaySessionId":"ps"}"""
        const val TRANSCODE_1080 =
            """{"MediaSources":[{"Id":"item-1","Container":"mkv",
            "TranscodingUrl":"/videos/item-1/master.m3u8?VideoBitrate=3616000&AudioBitrate=384000&TranscodeReasons=AudioCodecNotSupported,ContainerBitrateExceedsLimit",
            "MediaStreams":[{"Type":"Video","Codec":"h264","Width":1920,"Height":1080,"BitRate":13000000}]}],"PlaySessionId":"ps"}"""
    }
}

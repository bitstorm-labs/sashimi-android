package dev.bitstorm.sashimi.core.plex

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val FILM = "/library/metadata/47673"
private const val FILE = "/library/parts/83566/1700000000/file.mkv"

/** What a Plex server is asked before a download and during one, as the Apple app asks it. */
class PlexDownloadsTest {
    @get:Rule val plex = FakePlex(isSecure = true)

    private var pass: suspend () -> PlexPass = { PlexPass.ACTIVE }
    private val client by lazy { plex.client(plexPass = { pass() }) }
    private val downloads get() = client.downloads

    @Before
    fun setUp() = plex.lending()

    private fun refusal(id: String = "47673") = thrownBy<PlexDownloadRefused> { downloads.title(id) }.reason

    @Test
    fun `an allowed title gives its file, and the sign-in goes in a header`() =
        runBlocking {
            plex.answer(FILE, MockResponse().setBody("video"))
            val title = downloads.title("47673")
            assertEquals(FILE, title.file)
            downloads.open("${title.file}?download=1", resumeFrom = 0, isPrepared = false).use { assertEquals("video", it.body.string()) }
            val asked = plex.sent(FILE).single()
            assertEquals("download=1", asked.rawQuery)
            assertEquals(TEST_TOKEN, asked.headers["X-Plex-Token"] ?: asked.headers["x-plex-token"])
            assertTrue(plex.sent.none { TEST_TOKEN in it.url.toString() })
        }

    @Test
    fun `the library's own permission counts, not the one around all libraries`() {
        val sections = PlexFixture.text("sections")
        assertTrue("the answer itself says no", sections.substringBefore("Directory").contains("\"allowSync\": false"))
        runBlocking { downloads.title("47673") }

        plex.json("/library/sections", """{"MediaContainer":{"allowSync":true,"Directory":[{"key":"1","allowSync":false}]}}""")
        plex.now += 5 * 60_000
        assertEquals(PlexDownloadRefusal.OWNER_FORBIDS, refusal())
    }

    @Test
    fun `a server that doesn't say isn't taken to allow it`() {
        for (libraries in listOf("""{"key":"1"}""", """{"key":"2","allowSync":true}""")) {
            plex.json("/library/sections", """{"MediaContainer":{"allowSync":true,"Directory":[$libraries]}}""")
            assertEquals(libraries, PlexDownloadRefusal.UNCLEAR, refusal())
            plex.now += 5 * 60_000
        }
    }

    @Test
    fun `without a Plex Pass there is none, and not knowing isn't having one`() {
        pass = { PlexPass.NONE }
        assertEquals(PlexDownloadRefusal.NEEDS_PLEX_PASS, refusal())
        plex.now += 10_000
        pass = { PlexPass.UNKNOWN }
        assertEquals(PlexDownloadRefusal.UNCLEAR, refusal())
    }

    @Test
    fun `a no counts for a few seconds, unless the person asks again`() {
        pass = { PlexPass.NONE }
        assertEquals(PlexDownloadRefusal.NEEDS_PLEX_PASS, refusal())
        // They may just have got one.
        pass = { PlexPass.ACTIVE }
        plex.now += 9_999
        assertEquals(PlexDownloadRefusal.NEEDS_PLEX_PASS, refusal())
        runBlocking { downloads.forgetRefusals() }
        val allowed = runBlocking { downloads.title("47673") }
        pass = { PlexPass.NONE }
        runBlocking { downloads.forgetRefusals() }
        assertEquals("a yes stays", allowed.allowedAt, runBlocking { downloads.title("47673") }.allowedAt)
    }

    @Test
    fun `nobody to ask is not a no`() {
        pass = { throw PlexError.Network }
        thrownBy<PlexError.Network> { downloads.title("47673") }
        pass = { PlexPass.ACTIVE }
        runBlocking { downloads.title("47673") }
    }

    @Test
    fun `a permission counts for five minutes from when it was asked for`() =
        runBlocking {
            plex.now = 1_000
            val allowed = downloads.title("47673")
            assertEquals(1_000, allowed.allowedAt)
            plex.now += 4 * 60_000
            assertFalse(downloads.isOutdated(allowed.allowedAt))
            downloads.title("47673")
            assertEquals(1, plex.sent("/library/sections").size)
            plex.now += 60_000
            assertTrue(downloads.isOutdated(allowed.allowedAt))
            downloads.title("47673")
            assertEquals(2, plex.sent("/library/sections").size)
        }

    @Test
    fun `a film in two files is refused`() {
        val film = PlexFixture.text("metadata-movie")
        plex.json(FILM, film.replace("\"Part\": [", "\"Part\": [{\"id\": 1, \"key\": \"/library/parts/1/1/file.mkv\"},"))
        assertEquals(PlexDownloadRefusal.SEVERAL_FILES, refusal())
    }

    @Test
    fun `plain http is refused before anything is asked`() {
        val plain = plex.client(baseUrl = "http://localhost:1/", plexPass = { PlexPass.ACTIVE })
        assertEquals(PlexDownloadRefusal.NOT_SECURE, thrownBy<PlexDownloadRefused> { plain.downloads.title("47673") }.reason)
        thrownBy<PlexDownloadRefused> { plain.downloads.open(FILE, 0, isPrepared = false) }
        assertTrue(plex.sent.isEmpty())
    }

    @Test
    fun `a file at another address isn't fetched, and the sign-in doesn't go there`() {
        MockWebServer().use { other ->
            other.enqueue(MockResponse().setBody("video"))
            plex.answer(FILE, MockResponse().setResponseCode(302).setHeader("Location", other.url("/file.mkv").toString()))
            val refused = thrownBy<PlexDownloadRefused> { downloads.open(FILE, 0, isPrepared = false) }
            assertEquals(PlexDownloadRefusal.SENT_ELSEWHERE, refused.reason)
            assertEquals(0, other.requestCount)
        }
    }

    @Test
    fun `a redirect on the server itself is followed`() =
        runBlocking {
            plex.answer(FILE, MockResponse().setResponseCode(302).setHeader("Location", "/elsewhere.mkv"))
            plex.answer("/elsewhere.mkv", MockResponse().setBody("video"))
            downloads.open(FILE, 0, isPrepared = false).use { assertEquals("video", it.body.string()) }
        }

    @Test
    fun `a page isn't a video`() {
        plex.answer(FILE, MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody("<html>"))
        assertEquals(PlexDownloadRefusal.NO_VIDEO, thrownBy<PlexDownloadRefused> { downloads.open(FILE, 0, false) }.reason)
    }

    @Test
    fun `what the server is asked to make`() =
        runBlocking {
            val entry =
                downloads.add(
                    "47673",
                    Devices.phone(),
                    keepsHevc = false,
                    withSubtitle = true,
                    maxWidth = 1280,
                    videoBitrate = 8_000_000,
                )
            assertEquals(PlexQueueEntry(7, 1), entry)
            assertEquals("POST", plex.sent("/downloadQueue").single().method)
            val asked = plex.sent("/downloadQueue/7/add").single()
            assertEquals("POST", asked.method)
            val expected =
                mapOf(
                    "keys" to FILM,
                    "directPlay" to "0",
                    "directStream" to "1",
                    "directStreamAudio" to "1",
                    "protocol" to "http",
                    "hasMDE" to "1",
                    "mediaIndex" to "0",
                    "partIndex" to "0",
                    "subtitles" to "embedded",
                    "location" to "lan",
                    "videoBitrate" to "8000",
                    "videoResolution" to "1280x720",
                )
            assertEquals(expected, asked.url.queryParameterNames.associateWith { asked.query(it) })
            val headers = asked.headers.mapKeys { it.key.lowercase() }
            assertEquals("Generic", headers["x-plex-platform"])
            assertEquals("Generic", headers["x-plex-client-profile-name"])
            val extra = headers["x-plex-client-profile-extra"].orEmpty()
            assertTrue(extra, "container=mp4&videoCodec=h264&audioCodec=aac&subtitleCodec=mov_text&replace=true" in extra)
        }

    @Test
    fun `a picture that may stay keeps H265, and sound the device plays`() =
        runBlocking {
            downloads.add("47673", Devices.television(), keepsHevc = true, withSubtitle = false, maxWidth = null, videoBitrate = null)
            val asked = plex.sent("/downloadQueue/7/add").single()
            assertEquals("none", asked.query("subtitles"))
            assertNull(asked.query("videoBitrate"))
            assertNull(asked.query("videoResolution"))
            val extra = asked.headers.mapKeys { it.key.lowercase() }["x-plex-client-profile-extra"].orEmpty()
            assertTrue(extra, "videoCodec=h264,hevc&audioCodec=aac,ac3,eac3&" in extra)
        }

    @Test
    fun `how far the server is`() =
        runBlocking {
            val entry =
                downloads.add(
                    "47673",
                    Devices.phone(),
                    keepsHevc = false,
                    withSubtitle = false,
                    maxWidth = null,
                    videoBitrate = null,
                )
            val states =
                mapOf(
                    "deciding" to PlexQueueState.PREPARING,
                    "waiting" to PlexQueueState.PREPARING,
                    "processing" to PlexQueueState.PREPARING,
                    "available" to PlexQueueState.READY,
                    "error" to PlexQueueState.GONE,
                    "expired" to PlexQueueState.GONE,
                )
            for ((status, state) in states) {
                plex.statuses[1] = status
                assertEquals(status, state, downloads.state(entry))
            }
            downloads.remove(entry)
            assertEquals(PlexQueueState.GONE, downloads.state(entry))
        }

    @Test
    fun `a prepared video that is gone is told from a server in trouble`() {
        plex.status("/downloadQueue/7/item/1/media", 404)
        thrownBy<PlexPreparedVideoGone> { downloads.open("/downloadQueue/7/item/1/media", 0, isPrepared = true) }
        plex.status("/downloadQueue/7/item/1/media", 503)
        thrownBy<PlexError.Network> { downloads.open("/downloadQueue/7/item/1/media", 0, isPrepared = true) }
    }

    @Test
    fun `only a text subtitle inside the file goes along`() =
        runBlocking {
            for ((stored, expected) in mapOf(0 to null, 442533 to 442533, 1442534 to null, 1442535 to null)) {
                plex.subtitle = stored
                assertEquals("stored $stored", expected, downloads.title("47673").chosenSubtitle?.index)
            }
        }

    @Test
    fun `one is asked for when none of text is chosen`() =
        runBlocking {
            fun choices() = runBlocking { downloads.subtitlesToChoose("47673") }
            assertEquals("83566" to listOf(442532, 442533), choices()?.let { (file, all) -> file to all.map { it.index } })
            plex.subtitle = 1442534
            assertEquals(2, choices()?.second?.size)
            for (text in listOf(442533, 1442535)) {
                plex.subtitle = text
                assertNull(choices())
            }
        }

    @Test
    fun `a subtitle this app stored for a stream isn't the person's choice`() =
        runBlocking {
            val putBacks = MemoryPutBacks()
            val account = PlexClient.storageKey("machine", "account")
            val stored = PlexStoredSubtitles(account, putBacks)
            stored.locked { keep(PlexPutBack("47673", "83566", before = 0, stored = setOf(442533)), owner = this@PlexDownloadsTest) }
            plex.subtitle = 442533
            val other = plex.client(storedSubtitles = stored, plexPass = { PlexPass.ACTIVE })
            assertNull(other.downloads.title("47673").chosenSubtitle)
        }

    @Test
    fun `a picture comes from the server, and nothing else does`() =
        runBlocking {
            plex.answer("/photo/:/transcode", MockResponse().setBody("picture"))
            val url = client.imageURL("47673", "Primary", 400, null)!!
            assertArrayEquals("picture".toByteArray(), downloads.picture(url))
            plex.forget()
            assertNull(downloads.picture("https://elsewhere.test/library/metadata/1/thumb"))
            assertTrue(plex.sent.isEmpty())
        }
}

/** Whose Plex Pass it is. */
class PlexPassTest {
    @get:Rule val plexTv = FakePlex()

    private fun account(uuid: String) =
        runBlocking {
            val tokens = TestTokens()
            plexTv.fixture("/user", "user")
            PlexAccountStore(tokens) { PlexTvClient(it, TEST_IDENTITY, userUrl = "${plexTv.url}user") }.also {
                assertEquals(PlexAccountCheck.SIGNED_IN, it.adopt("account-token"))
                plexTv.forget()
                assertEquals(uuid, it.account.value?.uuid)
            }
        }

    @Test
    fun `the person's own, and nobody else's`() =
        runBlocking<Unit> {
            val account = account("114c62421aeb44f1")
            assertEquals(PlexPass.ACTIVE, account.plexPass("114c62421aeb44f1"))
            plexTv.forget()
            assertEquals(PlexPass.UNKNOWN, account.plexPass("somebody-else"))
            assertTrue("plex.tv isn't asked about another", plexTv.sent.isEmpty())
            plexTv.json("/user", """{"uuid":"114c62421aeb44f1","subscription":{"active":false}}""")
            assertEquals(PlexPass.NONE, account.plexPass("114c62421aeb44f1"))
            plexTv.json("/user", """{"uuid":"114c62421aeb44f1"}""")
            assertEquals(PlexPass.UNKNOWN, account.plexPass("114c62421aeb44f1"))
            plexTv.status("/user", 401)
            thrownBy<PlexError.NotSignedIn> { account.plexPass("114c62421aeb44f1") }
        }
}

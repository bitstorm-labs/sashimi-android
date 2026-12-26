package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.lists.RemoteImageUrl
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.seerr.SeerrRequestUser
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.lang.management.ManagementFactory
import java.util.concurrent.TimeUnit

/** Who gets the token, what is tried again, and what an error says. */
class PlexTransportTest {
    @get:Rule val plex = FakePlex()

    /** Another host: a redirect to it must not bring the token. */
    @get:Rule val elsewhere = MockWebServer()

    private val sections = "/library/sections"

    private fun redirect(to: String) = MockResponse().setResponseCode(302).setHeader("Location", to)

    @Test
    fun `the token goes in a header with who is asking, and not in the address`() {
        plex.fixture(sections, "sections")
        runBlocking { plex.client().getUserViews() }
        val request = plex.sent.single()
        assertEquals(TEST_TOKEN, request.headers["X-Plex-Token"])
        assertEquals("this-device", request.headers["X-Plex-Client-Identifier"])
        assertEquals("Android", request.headers["X-Plex-Platform"])
        assertEquals("1.2.3", request.headers["X-Plex-Version"])
        assertEquals("application/json", request.headers["Accept"])
        assertFalse(TEST_TOKEN in request.url.toString())
    }

    @Test
    fun `a redirect to another server is not followed`() {
        plex.answer(sections, redirect(elsewhere.url("/library/sections").toString()))
        thrownBy<PlexError.Network> { plex.client().getUserViews() }
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun `nor is one from an address handed out by plex_tv`() {
        plex.answer("/resources", redirect(elsewhere.url("/").toString()))
        thrownBy<PlexError.Network> { PlexTvClient("account", TEST_IDENTITY, resourcesUrl = plex.url + "resources").servers() }
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun `a redirect on the server itself is`() {
        plex.answer(sections, redirect("/moved"))
        plex.fixture("/moved", "sections")
        assertEquals(3, runBlocking { plex.client().getUserViews() }.size)
        assertEquals(TEST_TOKEN, plex.sent("/moved").single().headers["X-Plex-Token"])
        plex.answer(sections, redirect(sections))
        thrownBy<PlexError.Network> { plex.client().getUserViews() }
    }

    @Test
    fun `a read is tried again when the server has trouble, a refusal isn't`() {
        plex.answer(sections, MockResponse().setResponseCode(503), MockResponse().setBody(PlexFixture.text("sections")))
        assertEquals(3, runBlocking { plex.client().getUserViews() }.size)
        plex.forget()
        plex.status(sections, 500)
        assertEquals(500, thrownBy<PlexError.HttpStatus> { plex.client().getUserViews() }.code)
        assertEquals(3, plex.sent.size)
        plex.forget()
        plex.status(sections, 403)
        thrownBy<PlexError.Forbidden> { plex.client().getUserViews() }
        assertEquals(1, plex.sent.size)
    }

    @Test
    fun `a read is tried again when the connection breaks`() {
        val broken = MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
        val heard = mutableListOf<PlexClientFailure>()
        val client = plex.client()
        client.setOnFailure { heard += it }
        plex.answer(sections, broken, broken, MockResponse().setBody(PlexFixture.text("sections")))
        assertEquals(3, runBlocking { client.getUserViews() }.size)
        assertEquals("nothing to do about one that worked in the end", emptyList<PlexClientFailure>(), heard)
    }

    @Test
    fun `a call is given up while its answer is still coming in`() =
        runBlocking {
            plex.answer(sections, plex.stalled())
            val start = System.nanoTime()
            assertNull(withTimeoutOrNull(300) { plex.client().getUserViews() })
            assertTrue("it let go at once", System.nanoTime() - start < 5_000_000_000)
        }

    @Test
    fun `an answer that takes too long isn't waited for again`() {
        plex.answer(sections, plex.stalled())
        val http = OkHttpClient.Builder().callTimeout(200, TimeUnit.MILLISECONDS).build()
        val client = PlexClient("machine", "account", plex.url, TEST_TOKEN, TEST_IDENTITY, http, retryDelaysMillis = listOf(1, 1))
        thrownBy<PlexError.Network> { client.getUserViews() }
        assertEquals(1, plex.sent.size)
    }

    @Test
    fun `an answer without an end isn't read to it`() {
        val server = PlexServer("machine", plex.url, TEST_TOKEN, PlexHttp(TEST_IDENTITY, maxAnswerBytes = 1_000), listOf(1, 1))
        val long = """{"MediaContainer":{"title":"${"x".repeat(1_000)}"}}"""
        plex.answer(sections, MockResponse().setBody(long))
        thrownBy<PlexError.Decoding> { server.fetch(sections) }
        plex.answer(sections, MockResponse().setChunkedBody(long, 100))
        thrownBy<PlexError.Decoding> { server.fetch(sections) }
        assertEquals("nor asked for again", 2, plex.sent.size)
    }

    @Test
    fun `a write goes out once, even when the connection breaks`() {
        plex.answer("/:/scrobble", MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        thrownBy<PlexError.Network> { plex.client().markPlayed("1") }
        assertEquals(1, plex.sent.size)
        plex.forget()
        plex.status("/:/scrobble", 503)
        thrownBy<PlexError.HttpStatus> { plex.client().markPlayed("1") }
        assertEquals(1, plex.sent.size)
    }

    /** On a connection kept from before, OkHttp takes a break for an old connection and sends again by itself. */
    private fun sentAfterABreak(
        path: String,
        write: suspend (PlexClient) -> Unit,
    ): Int {
        val client = plex.client()
        plex.fixture("/library/metadata/7", "metadata-movie")
        runBlocking { client.getItem("7") }
        plex.answer(path, MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        runCatching { runBlocking { write(client) } }
        return plex.sent(path).size
    }

    @Test
    fun `a mark goes out once on a connection kept from before too`() {
        assertEquals(1, sentAfterABreak("/:/scrobble") { it.markPlayed("7") })
        assertEquals(1, sentAfterABreak("/:/unscrobble") { it.markUnplayed("7") })
    }

    @Test
    fun `a stop does get another try there`() {
        assertTrue(sentAfterABreak("/:/timeline") { it.reportPlaybackStopped("7", 0, "s") } > 1)
    }

    @Test
    fun `the owner hears of a refused token and of no answer, once each`() {
        val heard = mutableListOf<PlexClientFailure>()
        val client = plex.client()
        client.setOnFailure { heard += it }
        plex.status(sections, 401)
        thrownBy<PlexError.Unauthorized> { client.getUserViews() }
        plex.status(sections, 404)
        thrownBy<PlexError.HttpStatus> { client.getUserViews() }
        plex.answer(sections, MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        thrownBy<PlexError.Network> { client.getUserViews() }
        assertEquals(listOf(PlexClientFailure.UNAUTHORIZED, PlexClientFailure.NETWORK), heard)
    }

    @Test
    fun `a new token and address reach whoever holds the client`() {
        val client = plex.client(baseUrl = "https://old.test:32400/")
        client.repoint(plex.url)
        client.refresh("new token&")
        plex.fixture(sections, "sections")
        runBlocking { client.getUserViews() }
        assertEquals("new token&", plex.sent.single().headers["X-Plex-Token"])
        assertEquals("plex:machine|account", client.storageKey)
        assertTrue(client.buildURL("/a?b=c")!!.endsWith("/a?b=c&X-Plex-Token=new%20token%26"))
    }

    @Test
    fun `a request refused with a token since replaced goes out with the new one`() {
        val client = plex.client()
        plex.answer(sections, MockResponse().setResponseCode(401), MockResponse().setBody(PlexFixture.text("sections")))
        val web = plex.web.dispatcher
        plex.web.dispatcher =
            object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                    client.refresh("new")
                    return web.dispatch(request)
                }
            }
        assertEquals(3, runBlocking { client.getUserViews() }.size)
        assertEquals(listOf(TEST_TOKEN, "new"), plex.sent.map { it.headers["X-Plex-Token"] })
    }

    @Test
    fun `a server behind a path of its own keeps it`() {
        plex.fixture("/plex/library/sections", "sections")
        assertEquals(3, runBlocking { plex.client(plex.url + "plex/").getUserViews() }.size)
    }

    @Test
    fun `an error never says where or with what`() {
        val client = plex.client(baseUrl = "http://unknown-host.test:1/")
        val errors =
            listOf(
                thrownBy<PlexError> { client.getUserViews() },
                thrownBy<PlexError> { plex.client().getUserViews() },
            )
        for (error in errors) {
            val whole = error.stackTraceToString()
            assertFalse(whole, "unknown-host" in whole)
            assertFalse(whole, TEST_TOKEN in whole)
            assertNull(error.cause)
        }
    }

    @Test
    fun `a token that can't be sent is a refused one, and in no error`() {
        val token = "secret\nönly"
        val client = plex.client()
        client.refresh(token)
        val errors =
            listOf(
                thrownBy<PlexError.Unauthorized> { client.getUserViews() },
                thrownBy<PlexError.Unauthorized> { PlexTvClient(token, TEST_IDENTITY, resourcesUrl = plex.url + "resources").servers() },
            )
        for (error in errors) assertFalse("secret" in error.stackTraceToString())
        plex.json("/photo/:/transcode", "picture")
        val images = OkHttpClient.Builder().addPlexPictures { listOf(client.credential) }.build()
        images.newCall(Request.Builder().url(client.imageURL("1")!!).build()).execute().close()
        assertNull(plex.sent.single().headers["X-Plex-Token"])
    }

    @Test
    fun `two people on one server each ask for pictures as themselves`() {
        val people = listOf("one", "two").map { PlexClient("machine", it, plex.url, "token-of-$it", TEST_IDENTITY) }
        val images = OkHttpClient.Builder().addPlexPictures { people.map { it.credential } }.build()
        plex.json("/photo/:/transcode", "picture")
        plex.json("/library/parts/7/indexes/sd/0", "picture")
        for (person in people) {
            plex.forget()
            for (url in listOf(person.imageURL("1")!!, person.trickplayTileURL("7", 0)!!)) {
                images.newCall(Request.Builder().url(url).build()).execute().close()
                assertFalse("the name of the account stays here", person.accountUuid in url)
            }
            assertEquals(List(2) { "token-of-${person.accountUuid}" }, plex.sent.map { it.headers["X-Plex-Token"] })
        }
    }

    @Test
    fun `each error says what somebody can do`() {
        assertEquals(ServerFailure.UNREACHABLE, PlexError.Network.serverFailure)
        assertEquals(ServerFailure.UNREACHABLE, PlexError.HttpStatus(502).serverFailure)
        assertEquals(ServerFailure.GONE, PlexError.HttpStatus(404).serverFailure)
        assertEquals(ServerFailure.NOT_ALLOWED, PlexError.NoLongerShared.serverFailure)
        assertEquals(ServerFailure.ERROR, PlexError.HttpStatus(500).serverFailure)
        assertEquals("Plex answered with status 500.", PlexError.HttpStatus(500).userMessage)
    }

    // Pictures

    @Test
    fun `a picture is sized by the server and has no token in its address`() {
        val url = plex.client(baseUrl = "https://home.test:32400").imageURL("47673", "Primary", 400, "17")!!.substringBefore('#')
        assertEquals(
            "https://home.test:32400/photo/:/transcode?width=400&height=600&minSize=1&upscale=1" +
                "&url=%2Flibrary%2Fmetadata%2F47673%2Fthumb%2F17",
            url,
        )
        val client = plex.client()

        fun picture(type: String) = client.imageURL("1", type, 320, null)?.substringBefore('#')?.substringAfter("height=")
        assertEquals("180&minSize=1&upscale=1&url=%2Flibrary%2Fmetadata%2F1%2Fart", picture("Backdrop"))
        assertEquals(picture("Backdrop"), picture("Thumb"))
        assertEquals("160&minSize=1&upscale=1&url=%2Flibrary%2Fmetadata%2F1%2FclearLogo", picture("Logo"))
        assertNull(client.imageURL("1", "Disc", 320, null))
    }

    @Test
    fun `somebody's picture is where plex_tv says`() {
        val thumb = "https://metadata-static.plex.tv/people/one.jpg"
        val marked = "$thumb#elsewhere"
        assertEquals(marked, plex.client().personImageURL("5", tag = thumb))
        assertEquals("and not with a mark of its own", marked, plex.client().personImageURL("5", tag = "$thumb#abcd1234"))
        assertEquals(marked, plex.client().imageURL("5", "Primary", 100, thumb))
        assertNull(plex.client().personImageURL("5", tag = "17"))
        assertNull(plex.client().personImageURL("5"))
    }

    @Test
    fun `a scrubbing picture is asked for by its moment`() {
        val client = plex.client(baseUrl = "https://home.test")
        assertEquals("https://home.test/library/parts/83566/indexes/sd/30000", client.trickplayTileURL("83566", 3)?.substringBefore('#'))
        assertNull(client.trickplayTileURL("../x", 3))
    }

    @Test
    fun `the image loader's token goes to its own server, also through a redirect`() {
        val client = plex.client()
        val images =
            OkHttpClient
                .Builder()
                .addPlexPictures { listOf(client.credential) }
                .build()

        fun load(url: String) = images.newCall(Request.Builder().url(url).build()).execute().use { it.code }
        plex.json("/photo/:/transcode", "picture")
        assertEquals(200, load(client.imageURL("1")!!))
        assertEquals(TEST_TOKEN, plex.sent.single().headers["X-Plex-Token"])

        elsewhere.enqueue(MockResponse())
        assertEquals(200, load(elsewhere.url("/poster.jpg").toString()))
        assertNull(elsewhere.takeRequest().getHeader("X-Plex-Token"))

        elsewhere.enqueue(MockResponse())
        plex.answer("/photo/:/transcode", redirect(elsewhere.url("/away.jpg").toString()))
        assertEquals(200, load(client.imageURL("1")!!))
        assertNull(elsewhere.takeRequest().getHeader("X-Plex-Token"))
    }

    @Test
    fun `a person's picture is anywhere on the internet, and nowhere at home`() {
        val client = plex.client(baseUrl = "https://second.test:32400")
        val others =
            listOf(
                "https://second.test:32400/:/scrobble?key=1&identifier=com.plexapp.plugins.library",
                "https://second.test/a.jpg",
                "http://metadata-static.plex.tv/a.jpg",
                "https://plex.tv@pictures.test/a.jpg",
                "https://somebody@plex.tv/a.jpg",
                "https://192-168-1-4.0000.plex.direct:32400/a.jpg",
                "https://203-0-113-4.0000.plex.direct:32400/a.jpg",
            ) +
                listOf(
                    "192.168.1.4",
                    "10.0.0.1",
                    "172.16.0.1",
                    "169.254.1.1",
                    "127.0.0.1",
                    "127.1",
                    "2130706433",
                    "0x7f.0.0.1",
                    "0177.0.0.1",
                    "0.0.0.0",
                    "100.64.0.1",
                    "224.0.0.1",
                    "[::1]",
                    "[::]",
                    "[fe80::1]",
                    "[fd00::1]",
                    "[::ffff:127.0.0.1]",
                    "localhost",
                    "localhost.",
                    "a.localhost",
                    "nas",
                    "nas.local",
                    "nas.local.",
                    "nas.lan",
                    "nas.internal",
                    "nas.home.arpa",
                ).map { "https://$it/a.jpg" }
        for (address in others) {
            assertNull(address, client.personImageURL("5", tag = address))
            val sized = client.imageURL("5", "Primary", 100, address).orEmpty()
            assertTrue(
                sized,
                sized.startsWith("https://second.test:32400/photo/:/transcode?") && sized.substringBefore('#').endsWith("thumb"),
            )
        }
        val pictures =
            listOf(
                "https://plex.tv/users/1/avatar",
                "https://image.tmdb.org/t/p/w500/one.jpg",
                "https://pictures.test:8443/a.jpg?size=2",
                "https://8.8.8.8/a.jpg",
                "https://[2001:4860::1]/a.jpg",
            )
        for (address in pictures) assertEquals("$address#elsewhere", client.personImageURL("5", tag = address))
    }

    @Test
    fun `a picture whose address came in an answer never has a sign-in`() {
        val client = plex.client()
        val images = OkHttpClient.Builder().addPlexPictures { listOf(client.credential) }.build()
        plex.json("/photo/:/transcode", "picture")
        // The app's own, down to its mark, as an answer could have it.
        val own = client.imageURL("7")!!
        val path = own.removePrefix(plex.url.trimEnd('/'))
        val secure = own.replace("http://", "https://")
        val addresses =
            listOf(
                SeerrRequestUser(1, avatar = own).avatarUrl("https://seerr.test"),
                SeerrRequestUser(1, avatar = path).avatarUrl(plex.url),
            )
        for (address in addresses) {
            plex.forget()
            images.newCall(Request.Builder().url(address!!).build()).execute().close()
            assertEquals(listOf(null), plex.sent.map { it.headers["X-Plex-Token"] })
        }
        assertEquals(secure.substringBefore('#'), RemoteImageUrl.sanitized(secure))
        val elsewhere = "https://pictures.test/a.jpg"
        assertEquals("$elsewhere#elsewhere", client.personImageURL("5", tag = "$elsewhere#${own.substringAfter('#')}"))
    }

    @Test
    fun `the token goes with the two kinds of picture address made here, and nothing else on a saved server`() {
        val first = plex.client()
        val second =
            PlexClient("second", "account", elsewhere.url("/").toString(), "second-token", TEST_IDENTITY)
        val images =
            OkHttpClient
                .Builder()
                .addPlexPictures { listOf(first.credential, second.credential) }
                .build()

        fun tokenSentTo(
            url: String,
            method: String = "GET",
        ): String? {
            elsewhere.enqueue(MockResponse())
            images
                .newCall(
                    Request
                        .Builder()
                        .url(url)
                        .method(method, null)
                        .build(),
                ).execute()
                .close()
            return elsewhere.takeRequest().getHeader("X-Plex-Token")
        }

        elsewhere.enqueue(whoItIs("second"))
        runBlocking { second.credential.server.address() }
        assertNull("nobody needs a sign-in to say who they are", elsewhere.takeRequest().getHeader("X-Plex-Token"))

        val picture = second.imageURL("7", "Primary", 400, "17")!!
        val scrubbing = second.trickplayTileURL("7", 2)!!
        assertEquals("second-token", tokenSentTo(picture))
        assertEquals("second-token", tokenSentTo(second.imageURL("7", "Logo")!!))
        assertEquals("second-token", tokenSentTo(scrubbing))

        // Each of these is marked as this account's own, as a real one is.
        val mark = "#" + picture.substringAfter('#')
        val plain = picture.substringBefore('#')
        val home = elsewhere.url("/").toString()
        val sized = "${home}photo/:/transcode?width=1&height=1&minSize=1&upscale=1&url="
        val others =
            listOf(
                "$home:/scrobble?key=1&identifier=com.plexapp.plugins.library",
                "$home:/unscrobble?key=1",
                "${home}library/metadata/7/thumb/17",
                "${home}photo/:/transcode/../../../:/scrobble?key=1",
                "${home}photo/:/transcode/%2e%2e/%2e%2e/%2e%2e/:/scrobble?key=1",
                "${home}photo/:/transcode%2F..%2F..%2F..%2F:%2Fscrobble?key=1",
                "${home}photo%2F:%2Ftranscode" + plain.substringAfter("transcode"),
                "${home}library/parts/7/indexes/sd/..%2F..%2F..",
                "${scrubbing.substringBefore('#')}?key=1",
                sized + "http%3A%2F%2F127.0.0.1%3A32400%2F%3A%2Fscrobble%3Fkey%3D1",
                sized + "%2F%3A%2Fscrobble%3Fkey%3D1",
                sized + "%2Flibrary%2Fmetadata%2F7%2Fthumb%2F..%2F..%2F..%2F..%2F%3A%2Fscrobble",
                "$plain&url=%2F%3A%2Fscrobble",
                "$plain&key=1",
            )
        assertEquals("second-token", tokenSentTo(plain + mark))
        for (address in others) assertNull(address, tokenSentTo(address + mark))
        assertNull("whose it is isn't said", tokenSentTo(plain))
        assertNull("only for a GET", tokenSentTo(picture, "HEAD"))

        plex.answer("/photo/:/transcode", redirect(picture))
        assertNull("sent there by another server", tokenSentTo(first.imageURL("1")!!))
    }

    @Test
    fun `a picture's address is made of plain ids`() {
        val client = plex.client(baseUrl = "https://home.test")
        assertNull(client.imageURL("1/../../:/scrobble", "Primary", 100, null))
        assertEquals(client.imageURL("1", "Primary", 100, null), client.imageURL("1", "Primary", 100, "../../../:/scrobble"))
        assertNull(client.trickplayTileURL("", 1))
        assertNull(client.trickplayTileURL("1", -1))
    }

    /** Screens ask on the main thread, and a library's answer is megabytes. */
    @Test
    fun `an answer is read on another thread than the one that asked`() {
        val title = PlexFixture.container("section-movies-all")
        assertTrue(title.metadata.isNotEmpty())
        val one = PlexFixture.text("section-movies-all").substringAfter("\"Metadata\": [").substringBeforeLast("]")
        val body = """{"MediaContainer":{"Metadata":[${List(400) { one }.joinToString()}]}}"""
        plex.json("/library/sections/1/all", body)
        val server = PlexServer("machine", plex.url, TEST_TOKEN, PlexHttp(TEST_IDENTITY))
        val threads = ManagementFactory.getThreadMXBean()

        fun busy(work: () -> Unit): Long =
            threads.currentThreadCpuTime.let { before -> work().let { threads.currentThreadCpuTime - before } }
        repeat(5) { PlexJson.container(body) }
        val reading = busy { PlexJson.container(body) }
        val asking = busy { runBlocking { server.fetch("/library/sections/1/all") } }
        assertTrue("$asking ns to ask, $reading ns to read", asking < reading / 2)
    }
}

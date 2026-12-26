package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.PlexServerAddress
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

private const val ACCOUNT = "114c62421aeb44f1"
private const val SECTIONS = "/library/sections"
private const val PICTURE = "/photo/:/transcode"

/** Saved Plex servers kept going: the real client, account and lookup, over a server and a plex.tv that are fakes. */
class PlexConnectionsTest {
    @get:Rule val plex = FakePlex()

    @get:Rule val plexTv = FakePlex()

    /** At another address: the server after a move, or something else altogether. */
    @get:Rule val other = FakePlex()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refused = CopyOnWriteArrayList<String>()

    /** An address nobody is at. */
    private val dead = "http://127.0.0.1:1"
    private var now = 0L

    /** Where the server answers a lookup. */
    @Volatile private var home: FakePlex? = null

    private inner class Saved(
        lastGood: String?,
    ) : SavedPlexServers {
        @Volatile var server =
            ServerConfig(
                "club",
                "Club",
                plex.url,
                "Ada",
                ACCOUNT,
                ServerKind.PLEX,
                PlexServerInfo("machine", lastGoodUri = lastGood),
            )

        @Volatile var token: String? = "old-token"

        override fun requestsServer() = "https://requests.test/app"

        /** Another one, of either kind. */
        var second: ServerConfig? = null

        override fun all() = listOfNotNull(server, second)

        override fun server(serverId: String) = server.takeIf { it.id == serverId }

        override suspend fun update(
            serverId: String,
            change: (PlexServerInfo) -> PlexServerInfo,
        ) {
            server = server.copy(plex = change(server.plex!!))
        }

        override suspend fun saveToken(
            serverId: String,
            token: String,
        ): Boolean {
            if (this.token == null) return false
            this.token = token
            return true
        }
    }

    private object Tokens : TokenStore {
        val held = mutableMapOf<String, String>()

        override fun get(key: String) = held[key]

        override fun save(
            value: String,
            key: String,
        ) = true.also { held[key] = value }

        override fun delete(key: String) {
            held -= key
        }
    }

    private val putBacks = MemoryPutBacks()

    @After
    fun tearDown() = scope.cancel()

    /** Which of its own addresses plex.tv says the server is at, and what its token is. */
    private fun lists(
        vararg uris: String,
        token: String = "new-token",
        afterMs: Long = 0,
    ) = plexTv.answer(
        "/resources",
        MockResponse().setHeadersDelay(afterMs, TimeUnit.MILLISECONDS).setBody(
            """[{"name":"Club","provides":"server","clientIdentifier":"machine","owned":true,"accessToken":"$token",""" +
                """"connections":[${uris.joinToString { """{"uri":"$it","local":true,"relay":false}""" }}]}]""",
        ),
    )

    private fun connections(
        saved: Saved,
        isSignedIn: Boolean = true,
    ): PlexConnections {
        plexTv.fixture("/user", "user")
        Tokens.held.clear()
        val account =
            PlexAccountStore(Tokens) {
                PlexTvClient(
                    it,
                    TEST_IDENTITY,
                    userUrl = plexTv.url + "user",
                    resourcesUrl =
                        plexTv.url + "resources",
                )
            }
        if (isSignedIn) runBlocking { account.adopt("account-token") }
        // As the real one, without its rule that an address has to be safe to send a token to.
        val access = PlexServerAccess(account, { PlexConnectionPicker { it.trimEnd('/') == (home ?: plex).url.trimEnd('/') } })
        return PlexConnections(saved, { access }, "1.2.3", scope, putBacks = putBacks) { now }
    }

    private fun PlexConnections.open(
        saved: Saved,
        isActive: Boolean = true,
    ): MediaServerClient =
        create(saved.server, Credential(saved.token!!, "this-device"), if (isActive) ({ token -> refused += token }) else null)

    private fun settle() =
        runBlocking {
            scope.coroutineContext.job.children
                .toList()
                .joinAll()
        }

    @Test
    fun `it starts at the address that answered last, and saves the one found meanwhile`() {
        plex.fixture(SECTIONS, "sections")
        lists(dead, plex.url)
        val saved = Saved(lastGood = dead)
        val client = connections(saved).open(saved)
        settle()
        assertEquals(plex.url, saved.server.plex?.lastGoodUri)
        assertEquals(
            listOf(dead, plex.url),
            saved.server.plex
                ?.addresses
                ?.map { it.uri },
        )
        assertTrue(runBlocking { client.getUserViews() }.isNotEmpty())
    }

    @Test
    fun `one that isn't active is not looked for until it is needed`() {
        lists(plex.url)
        val saved = Saved(lastGood = plex.url)
        connections(saved).open(saved, isActive = false)
        settle()
        assertEquals(emptyList<Sent>(), plexTv.sent("/resources"))
    }

    @Test
    fun `a server that moved is found again under the page that asks`() {
        plex.fixture(SECTIONS, "sections")
        lists(plex.url)
        val saved = Saved(lastGood = dead)
        val client = connections(saved).open(saved, isActive = false)
        assertTrue("the same request succeeds", runBlocking { client.getUserViews() }.isNotEmpty())
        assertEquals(plex.url, saved.server.plex?.lastGoodUri)
    }

    @Test
    fun `a page's worth of failures looks once, and again only after a while`() {
        lists(dead)
        val saved = Saved(lastGood = dead)
        val client = connections(saved).open(saved, isActive = false)

        fun fail() = runBlocking { (1..6).map { async(Dispatchers.IO) { runCatching { client.getUserViews() } } }.awaitAll() }
        fail()
        fail()
        assertEquals(1, plexTv.sent("/resources").size)
        now += 30_000
        fail()
        assertEquals(2, plexTv.sent("/resources").size)
    }

    @Test
    fun `a new network looks right away`() {
        lists(plex.url)
        val saved = Saved(lastGood = plex.url)
        val connections = connections(saved)
        // Held, as whoever shows it does: one nobody uses needn't be found.
        val client = connections.open(saved, isActive = false)
        connections.networkChanged("club")
        settle()
        connections.networkChanged("club")
        settle()
        connections.networkChanged("another")
        settle()
        assertEquals(2, plexTv.sent("/resources").size)
        assertEquals(ServerKind.PLEX, client.kind)
    }

    @Test
    fun `a refused token is replaced with the one plex_tv has now, and the request goes out again`() {
        plex.answer(SECTIONS, MockResponse().setResponseCode(401), MockResponse().setBody(PlexFixture.text("sections")))
        lists(plex.url)
        val saved = Saved(lastGood = plex.url)
        val connections = connections(saved)
        val client = connections.open(saved, isActive = false)
        assertTrue(runBlocking { client.getUserViews() }.isNotEmpty())
        assertEquals(listOf("old-token", "new-token"), plex.sent(SECTIONS).map { it.headers["X-Plex-Token"] })
        assertEquals("new-token", saved.token)
        assertNull(connections.trouble.value)
    }

    @Test
    fun `with plex_tv out of reach a refused token signs nobody out`() {
        plex.status(SECTIONS, 401)
        plexTv.status("/resources", 503)
        val saved = Saved(lastGood = plex.url)
        val connections = connections(saved)
        val client = connections.open(saved)
        thrownBy<PlexError.Unauthorized> { client.getUserViews() }
        settle()
        assertEquals(emptyList<String>(), refused)
        assertNull(connections.trouble.value)
    }

    @Test
    fun `it is signed out of once plex_tv no longer lists it`() {
        plex.status(SECTIONS, 401)
        plexTv.json("/resources", "[]")
        val saved = Saved(lastGood = plex.url)
        val connections = connections(saved)
        val client = connections.open(saved)
        thrownBy<PlexError.Unauthorized> { client.getUserViews() }
        settle()
        assertEquals(listOf("old-token"), refused.distinct())
        assertEquals(PlexServerTrouble("club", PlexTrouble.NO_LONGER_SHARED), connections.trouble.value)
        connections.forgetTrouble()
        assertNull(connections.trouble.value)
    }

    @Test
    fun `without the Plex account it has to be signed in to again`() {
        plex.status(SECTIONS, 401)
        val saved = Saved(lastGood = plex.url)
        val connections = connections(saved, isSignedIn = false)
        val client = connections.open(saved)
        thrownBy<PlexError.Unauthorized> { client.getUserViews() }
        settle()
        assertEquals(listOf("old-token"), refused.distinct())
        assertEquals(PlexTrouble.SIGN_IN_NEEDED, connections.trouble.value?.reason)
    }

    @Test
    fun `a server that isn't the active one is told on, and signs nobody out`() {
        plex.status(SECTIONS, 401)
        plexTv.json("/resources", "[]")
        val saved = Saved(lastGood = plex.url)
        val connections = connections(saved)
        val client = connections.open(saved, isActive = false)
        thrownBy<PlexError.Unauthorized> { client.getUserViews() }
        assertEquals(emptyList<String>(), refused)
        assertEquals(PlexTrouble.NO_LONGER_SHARED, connections.trouble.value?.reason)
    }

    // Which addresses get the sign-in

    private fun FakePlex.tokens() = sent.mapNotNull { it.headers["X-Plex-Token"] }

    private fun load(
        connections: PlexConnections,
        url: String?,
    ): Int? {
        val images = OkHttpClient.Builder().addPlexPictures(servers = connections::pictureCredentials).build()
        return try {
            images.newCall(Request.Builder().url(url!!).build()).execute().use { it.code }
        } catch (_: IOException) {
            null
        }
    }

    @Test
    fun `at launch another server at the last http address gets no sign-in, and the page comes from the right one`() {
        other.machine = "another"
        other.fixture(SECTIONS, "sections")
        plex.fixture(SECTIONS, "sections")
        lists(plex.url)
        val saved = Saved(lastGood = other.url)
        val client = connections(saved).open(saved)
        assertTrue(runBlocking { client.getUserViews() }.isNotEmpty())
        settle()
        assertEquals(emptyList<String>(), other.tokens())
        assertTrue(plex.tokens().isNotEmpty())
    }

    @Test
    fun `nor does one there on another network`() {
        plex.fixture(SECTIONS, "sections")
        other.fixture(SECTIONS, "sections")
        lists(plex.url)
        val saved = Saved(lastGood = plex.url)
        val connections = connections(saved)
        val client = connections.open(saved)
        runBlocking { client.getUserViews() }
        settle()
        val picture = client.imageURL("1")
        plex.forget()
        plex.machine = "another"
        plex.json(PICTURE, "picture")
        other.json(PICTURE, "picture")
        // The old address is all it has for a while.
        lists(other.url, afterMs = 500)
        home = other
        connections.networkChanged("club")
        load(connections, picture)
        assertTrue(runBlocking { client.getUserViews() }.isNotEmpty())
        settle()
        assertEquals(emptyList<String>(), plex.tokens())
        assertEquals("the picture is at the new address too", 200, load(connections, picture))
        assertEquals("old-token", other.sent(PICTURE).last().headers["X-Plex-Token"])
    }

    @Test
    fun `a person's picture is never on a saved server`() {
        val saved = Saved(lastGood = "https://club.test:32400")
        saved.second = ServerConfig("films", "Films", "https://films.test/jellyfin", "Ada", "ada")
        val info = saved.server.plex!!
        saved.server = saved.server.copy(plex = info.copy(addresses = listOf(PlexServerAddress("https://away.test:32400", false, false))))
        val client = connections(saved).open(saved, isActive = false)
        for (host in listOf("club.test:32400", "club.test", "away.test", "films.test", "films.test.", "requests.test")) {
            assertNull(host, client.personImageURL("5", tag = "https://$host/a.jpg"))
        }
        assertEquals("https://pictures.test/a.jpg", client.personImageURL("5", tag = "https://pictures.test/a.jpg"))
    }

    @Test
    fun `a subtitle left over from the last run is put back when the server is active again`() {
        plex.film()
        lists(plex.url)
        val saved = Saved(lastGood = plex.url)
        val account = PlexClient.storageKey("machine", ACCOUNT)
        putBacks.save(account, listOf(PlexPutBack("47673", "83566", before = 442533, stored = setOf(1442534))))
        plex.subtitle = 1442534
        val connections = connections(saved)
        connections.open(saved, isActive = false)
        settle()
        assertEquals("nobody uses it", 1442534, plex.subtitle)
        connections.open(saved)
        settle()
        assertEquals(442533, plex.subtitle)
        assertTrue(putBacks.kept.isEmpty())
        plex.forget()
        connections.open(saved)
        settle()
        assertEquals("nothing left to do", emptyList<Sent>(), plex.sent)
    }

    @Test
    fun `what the player fetches by itself waits for the same`() {
        lists(plex.url)
        val saved = Saved(lastGood = plex.url)
        val connections = connections(saved)
        val client = connections.open(saved, isActive = false)
        val film = client.buildURL("/library/parts/1/2/film.mkv")!!
        client.awaitAddress(film)
        assertEquals(1, plex.askedWhoItIs.size)
        client.awaitAddress(film)
        assertEquals("known from then on", 1, plex.askedWhoItIs.size)
        plex.machine = "another"
        connections.networkChanged(null)
        assertThrows(IOException::class.java) { client.awaitAddress(film) }
        assertThrows(IOException::class.java) { client.awaitAddress("http://nobody.test/film.mkv?X-Plex-Token=t") }
        client.awaitAddress("http://nobody.test/film.mkv?api_key=t")
        client.awaitAddress("https://nobody.test/film.mkv?X-Plex-Token=t")
        assertTrue(plex.askedWhoItIs.all { "X-Plex-Token" !in it.headers })
    }

    @Test
    fun `a page's worth of requests asks once who is there`() {
        plex.fixture(SECTIONS, "sections")
        lists(plex.url)
        val saved = Saved(lastGood = plex.url)
        val client = connections(saved).open(saved, isActive = false)
        runBlocking { (1..6).map { async(Dispatchers.IO) { client.getUserViews() } }.awaitAll() }
        assertEquals(1, plex.askedWhoItIs.size)
        assertEquals(6, plex.sent(SECTIONS).size)
    }

    @Test
    fun `over https nobody is asked first`() {
        val paths = CopyOnWriteArrayList<String>()
        val http =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    paths += chain.request().url.encodedPath
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("stub")
                        .body(PlexFixture.text("sections").toResponseBody())
                        .build()
                }.build()
        val client = PlexClient("machine", ACCOUNT, "https://home.test:32400", "token", TEST_IDENTITY, http)
        client.networkChanged()
        runBlocking { client.getUserViews() }
        assertEquals(listOf(SECTIONS), paths)
    }

    @Test
    fun `a lookup begun on the network before is given up for a new one`() {
        plexTv.answer("/resources", plexTv.stalled())
        val saved = Saved(lastGood = dead)
        val connections = connections(saved)
        val client = connections.open(saved)
        while (plexTv.sent("/resources").isEmpty()) Thread.sleep(5)
        lists(other.url)
        home = other
        connections.networkChanged("club")
        settle()
        assertEquals(other.url, saved.server.plex?.lastGoodUri)
        assertEquals(ServerKind.PLEX, client.kind)
    }

    @Test
    fun `a renewed token goes out to where the server is now`() {
        plex.status(SECTIONS, 401)
        other.fixture(SECTIONS, "sections")
        lists(other.url)
        home = other
        val saved = Saved(lastGood = plex.url)
        val client = connections(saved).open(saved, isActive = false)
        assertTrue(runBlocking { client.getUserViews() }.isNotEmpty())
        assertEquals(listOf("old-token"), plex.tokens())
        assertEquals(listOf("new-token"), other.tokens())
    }

    @Test
    fun `a page made before a move still gets its pictures, from the new address`() {
        plex.fixture(SECTIONS, "sections")
        other.fixture(SECTIONS, "sections")
        lists(plex.url)
        val saved = Saved(lastGood = plex.url)
        val connections = connections(saved)
        val client = connections.open(saved)
        settle()
        val pictures = listOf(client.imageURL("1"), client.trickplayTileURL("7", 2))
        lists(other.url)
        home = other
        connections.networkChanged("club")
        settle()
        plex.forget()
        listOf(PICTURE, "/library/parts/7/indexes/sd/20000").forEach { other.json(it, "picture") }
        assertEquals(listOf(200, 200), pictures.map { load(connections, it) })
        assertEquals(List(2) { "old-token" }, other.tokens())
        assertEquals("nothing goes to the old one", emptyList<Sent>(), plex.sent)
    }
}

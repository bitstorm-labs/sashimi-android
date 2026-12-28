package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.lists.ConnectPlexOutcome
import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.lists.WatchlistConnectPlex
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.seerr.MemorySeerrSettings
import dev.bitstorm.sashimi.core.seerr.PlexPin
import dev.bitstorm.sashimi.core.seerr.PlexPinClient
import dev.bitstorm.sashimi.core.seerr.PlexPinSignIn
import dev.bitstorm.sashimi.core.seerr.SeerrAuthState
import dev.bitstorm.sashimi.core.seerr.SeerrClient
import dev.bitstorm.sashimi.core.seerr.SeerrFixtures
import dev.bitstorm.sashimi.core.seerr.SeerrMessage
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.seerr.SeerrStub
import dev.bitstorm.sashimi.core.server.ActiveServerClient
import dev.bitstorm.sashimi.core.server.FakePlexes
import dev.bitstorm.sashimi.core.server.RequestLog
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.core.session.PlexSignIn
import dev.bitstorm.sashimi.core.session.SessionManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import kotlin.coroutines.EmptyCoroutineContext

/** One Plex account for servers, Requests and the Watchlist: whoever signs in at one is signed in at the others. */
class PlexSharedAccountTest {
    private val web = SeerrStub()
    private val jellyfin = StubServer()
    private val tokens = TestTokens()
    private val settings = MemorySeerrSettings()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val steps = Steps()
    private val accounts =
        PlexAccountStore(
            tokens,
            steps,
        ) { PlexTvClient(it, TEST_IDENTITY, web.http, "https://plex.test/user", "https://plex.test/resources") }
    private val pins = mutableListOf<PlexPin>()

    private fun plexPins(id: String) = PlexPinClient(id, "1", web.http, "https://plex.test/pins")

    private val seerr =
        SeerrSession(
            settings,
            tokens,
            pollIntervalMillis = 0,
            clientFactory = { url, cookie -> SeerrClient(url, cookie, web.http) },
            plexFactory = ::plexPins,
            plexAccount = accounts,
        ).also {
            it.useAccount(SeerrFixtures.ACCOUNT)
            it.setServerAddress(SeerrFixtures.SERVER)
        }

    private val jellyfinClient =
        JellyfinClient(deviceId = "test", httpClient = OkHttpClient.Builder().addInterceptor(jellyfin).build()).also {
            it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "me")
        }
    private val linker = WatchlistPlexLinker(WatchlistService(jellyfinClient), scope, isAdmin = { true }, linkedNotice = "linked")
    private val watchlist = WatchlistConnectPlex(PlexPinSignIn(settings, ::plexPins, 0), linker, accounts)

    private fun plexTv(
        name: String = "moviefan",
        token: String = "account-token",
    ) {
        web.on("POST", "/pins", body = PlexTvAnswers.PIN)
        web.on("GET", "/pins/7", body = PlexTvAnswers.linked(token))
        web.on("GET", "/user", body = PlexTvAnswers.user(name))
    }

    private fun requestsTake(status: Int = 200) =
        web.on("POST", "/api/v1/auth/plex", status, SeerrFixtures.user(), mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE))

    private suspend fun signInToRequests() = seerr.signInWithPlex(strong = true) { pins += it }

    private suspend fun linkWatchlist() = watchlist.run(resume = null, onPin = { pins += it }, onToken = {}, stillWaiting = { true })

    private fun sentToRequests() =
        web.requests("POST", "/api/v1/auth/plex").map {
            it.json
                ?.get("authToken")
                .toString()
                .trim('"')
        }

    @Test
    fun `a sign-in to Requests is one for the whole app`() =
        runBlocking {
            plexTv()
            requestsTake()
            signInToRequests()
            assertTrue(seerr.isActive)
            assertTrue(seerr.isSignedInWithPlex)
            assertEquals("moviefan", accounts.account.value?.username)
            jellyfin.routes["POST /SashimiLists/Watchlist/Plex"] = 200 to """{"username":"moviefan"}"""
            assertEquals(ConnectPlexOutcome.Linked, linkWatchlist())
            assertEquals("one code for both", 1, pins.size)
        }

    @Test
    fun `and so is one from the Watchlist`() =
        runBlocking {
            plexTv()
            jellyfin.routes["POST /SashimiLists/Watchlist/Plex"] = 200 to """{"username":"moviefan"}"""
            assertEquals(ConnectPlexOutcome.Linked, linkWatchlist())
            assertEquals("account-token", accounts.token())
            requestsTake()
            signInToRequests()
            assertTrue(seerr.isActive)
            assertEquals(1, pins.size)
        }

    @Test
    fun `an account that ended on plex tv is replaced by a new sign-in`() =
        runBlocking {
            plexTv(token = "old")
            accounts.adopt("old")
            web.reset()
            web.on("GET", "/user", status = 401)
            web.on("GET", "/user", body = PlexTvAnswers.user())
            web.on("POST", "/pins", body = PlexTvAnswers.PIN)
            web.on("GET", "/pins/7", body = PlexTvAnswers.linked("new"))
            requestsTake(403)
            requestsTake()
            signInToRequests()
            assertEquals(listOf("old", "new"), sentToRequests())
            assertTrue(seerr.isActive)
            assertNull(seerr.errorMessage.value)
            assertEquals("new", accounts.token())
        }

    @Test
    fun `an account Requests turns down stays the app's, and the next try is for another`() =
        runBlocking {
            plexTv()
            accounts.adopt("account-token")
            requestsTake(403)
            signInToRequests()
            assertFalse(seerr.isActive)
            assertEquals(SeerrMessage.PlexNoAccess("Seerr"), seerr.errorMessage.value)
            assertTrue("no page without being asked again", pins.isEmpty())
            assertEquals("account-token", accounts.token())
            signInToRequests()
            assertEquals(1, pins.size)
        }

    @Test
    fun `a password sign-in to Requests is not a Plex one`() =
        runBlocking {
            plexTv()
            requestsTake()
            signInToRequests()
            seerr.signOut()
            web.on("POST", "/api/v1/auth/local", body = SeerrFixtures.user(), headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE))
            seerr.signInLocal("ada@example.test", "pw")
            assertTrue(seerr.isActive)
            assertFalse(seerr.isSignedInWithPlex)
        }

    private val session =
        RequestLog().client().let { client ->
            SessionManager(client, MemoryServers(), tokens, scope, EmptyCoroutineContext, plex = ActiveServerClient(client, FakePlexes()))
        }

    private fun server(
        name: String,
        account: String,
    ) = PlexSignIn(name, "https://$name.plex.test", account, "plex-$account", PlexServerInfo(name), Credential("$name-token", "device"))

    @Test
    fun `signing out of Plex takes with it what it says, and nothing of another account`() =
        runBlocking {
            plexTv()
            requestsTake()
            signInToRequests()
            session.addPlexServers(listOf(server("a", "moviefan"), server("b", "moviefan"), server("c", "sam")))
            jellyfin.routes["DELETE /SashimiLists/Watchlist/Plex"] = 200 to "{}"
            val out = PlexSignOut(accounts, session, seerr, linker)
            assertEquals(
                PlexSignOutImpact(2, disconnectsWatchlist = true, signsOutOfRequests = true, otherServers = 1),
                out.impact("Moviefan").copy(serverIds = emptySet()),
            )
            assertEquals(
                session.servers.value
                    .take(2)
                    .map { it.id }
                    .toSet(),
                out.impact(null).serverIds,
            )
            assertFalse("linked to somebody else", out.impact("sam").disconnectsWatchlist)
            assertEquals("sam", out.impact("sam").watchlistStaysAs)

            assertEquals(PlexSignOutResult.SIGNED_OUT, out.run("moviefan"))
            assertEquals(1, jellyfin.calls("DELETE /SashimiLists/Watchlist/Plex").size)
            assertNull(accounts.token())
            assertFalse(seerr.isActive)
            assertEquals(listOf("c"), session.servers.value.map { it.name })
            assertEquals("c", session.activeServer?.name)
        }

    @Test
    fun `signing out of Plex knows what it can't reach`() =
        runBlocking {
            plexTv()
            requestsTake()
            signInToRequests()
            seerr.signOut()
            web.on("POST", "/api/v1/auth/local", body = SeerrFixtures.user(), headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE))
            seerr.signInLocal("ada@example.test", "pw")
            session.addPlexServers(listOf(server("a", "moviefan")))
            val out = PlexSignOut(accounts, session, seerr, linker)
            assertTrue("a sign-in that isn't Plex's", out.impact(null).staysInRequests)
            assertFalse("only Plex servers here", out.impact(null).hasOtherWatchlists)
        }

    @Test
    fun `a Watchlist that can't be told keeps everything as it was`() =
        runBlocking {
            plexTv()
            requestsTake()
            signInToRequests()
            session.addPlexServers(listOf(server("a", "moviefan")))
            jellyfin.routes["DELETE /SashimiLists/Watchlist/Plex"] = 500 to "{}"
            assertEquals(PlexSignOutResult.WATCHLIST_STILL_LINKED, PlexSignOut(accounts, session, seerr, linker).run("moviefan"))
            assertEquals("account-token", accounts.token())
            assertTrue(seerr.isActive)
            assertEquals(1, session.servers.value.size)
        }

    /** The answer from Requests is on its way while they sign out of Plex. */
    @Test
    fun `a sign-in to Requests that is under way ends with the account`() =
        runBlocking {
            plexTv()
            accounts.adopt("account-token")
            requestsTake()
            web.on("POST", "/api/v1/auth/logout")
            web.meanwhile = "/api/v1/auth/plex" to { runBlocking { PlexSignOut(accounts, session, seerr, linker).run(null) } }
            signInToRequests()
            assertFalse(seerr.isActive)
            assertEquals(SeerrAuthState.NotConfigured, seerr.state.value)
            assertNull(seerr.errorMessage.value)
            assertEquals("its session there isn't left open", 1, web.requests("POST", "/api/v1/auth/logout").size)
        }

    private fun signOut() {
        runBlocking { PlexSignOut(accounts, session, seerr, linker).run(null) }
    }

    @Test
    fun `signed out just as its token was read, Requests gets nothing`() =
        runBlocking {
            plexTv()
            accounts.adopt("account-token")
            requestsTake()
            steps.after(1, ::signOut)
            signInToRequests()
            assertFalse(seerr.isActive)
            assertTrue(sentToRequests().isEmpty())
            assertTrue("and nobody is asked to sign in again", pins.isEmpty())
        }

    private val linkCall = "POST /SashimiLists/Watchlist/Plex"
    private val unlinkCall = "DELETE /SashimiLists/Watchlist/Plex"

    @Test
    fun `nor does the Watchlist`() =
        runBlocking {
            plexTv()
            jellyfin.routes[linkCall] = 200 to """{"username":"moviefan"}"""
            accounts.adopt("account-token")
            steps.after(1, ::signOut)
            assertEquals(ConnectPlexOutcome.Abandoned, linkWatchlist())
            assertTrue(jellyfin.calls(linkCall).isEmpty())
        }

    /**
     * Signs out while the Watchlist is being linked. [cut]: the one linking is gone before there is an answer.
     * Settings didn't know of a link.
     */
    private fun signOutWhileLinking(
        linkedNow: String?,
        cut: Boolean = false,
        known: String? = null,
        whileWaiting: () -> Unit = {},
    ): PlexSignOutResult =
        runBlocking {
            plexTv()
            accounts.adopt("account-token")
            val plex = linkedNow?.let { """{"username":"$it"}""" }
            jellyfin.routes["GET /SashimiLists/Watchlist"] = 200 to """{"plex":$plex,"entries":[]}"""
            // Only this link's own call counts: an earlier one in the same test has asked already.
            val askedBefore = jellyfin.calls(linkCall).size
            val isAsked = CompletableDeferred<Unit>()
            val answer = CountDownLatch(1)
            jellyfin.held[linkCall] = answer
            val link =
                launch(Dispatchers.IO) {
                    launch { while (jellyfin.calls(linkCall).size == askedBefore) delay(5) }.invokeOnCompletion { isAsked.complete(Unit) }
                    linkWatchlist()
                }
            isAsked.await()
            if (cut) {
                link.cancel()
                answer.countDown()
                link.join()
            }
            // Undispatched: the sign-out has run up to its first wait (for the link) by the time this goes on.
            val out = async(Dispatchers.IO, CoroutineStart.UNDISPATCHED) { PlexSignOut(accounts, session, seerr, linker).run(known) }
            if (!cut) assertFalse("waits for the link", out.isCompleted)
            whileWaiting()
            answer.countDown()
            link.join()
            out.await()
        }

    @Test
    fun `a link on its way while signing out is undone, whether or not its answer arrives`() {
        jellyfin.routes[unlinkCall] = 200 to "{}"
        jellyfin.routes[linkCall] = 200 to """{"username":"moviefan"}"""
        assertEquals(PlexSignOutResult.SIGNED_OUT, signOutWhileLinking("moviefan"))
        assertEquals(1, jellyfin.calls(unlinkCall).size)

        jellyfin.seen.clear()
        assertEquals(PlexSignOutResult.SIGNED_OUT, signOutWhileLinking("moviefan", cut = true))
        assertEquals("nobody waited for it", 1, jellyfin.calls(unlinkCall).size)

        jellyfin.seen.clear()
        jellyfin.unreachable += linkCall
        assertEquals(PlexSignOutResult.SIGNED_OUT, signOutWhileLinking("moviefan"))
        assertEquals("the answer was lost", 1, jellyfin.calls(unlinkCall).size)
    }

    @Test
    fun `one that came to nothing, or is somebody else's, is left alone`() {
        jellyfin.routes[unlinkCall] = 200 to "{}"
        jellyfin.unreachable += linkCall
        assertEquals(PlexSignOutResult.SIGNED_OUT, signOutWhileLinking("sam"))
        assertEquals(PlexSignOutResult.SIGNED_OUT, signOutWhileLinking(null))
        jellyfin.unreachable.clear()
        jellyfin.routes[linkCall] = 422 to "{}"
        assertEquals(PlexSignOutResult.SIGNED_OUT, signOutWhileLinking("moviefan"))
        assertTrue(jellyfin.calls(unlinkCall).isEmpty())
    }

    @Test
    fun `one that can't be undone is said, and they are still signed in`() {
        jellyfin.routes[unlinkCall] = 500 to "{}"
        jellyfin.unreachable += linkCall
        assertEquals(PlexSignOutResult.WATCHLIST_STILL_LINKED, signOutWhileLinking("moviefan"))
        assertEquals("moviefan", accounts.account.value?.username)
        jellyfin.unreachable += "GET /SashimiLists/Watchlist"
        assertEquals("nor can it be looked at", PlexSignOutResult.WATCHLIST_STILL_LINKED, signOutWhileLinking("moviefan"))
    }

    /** What was linked is the Watchlist of whoever began signing out. */
    @Test
    fun `somebody else who has signed in to Jellyfin meanwhile keeps their link, and the first one's isn't forgotten`() {
        jellyfin.routes[unlinkCall] = 200 to "{}"
        jellyfin.routes[linkCall] = 200 to """{"username":"moviefan"}"""
        for (known in listOf("moviefan", null)) {
            jellyfinClient.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "me")
            val result =
                signOutWhileLinking("moviefan", known = known) {
                    jellyfinClient.configure(serverUrl = "http://stub.local", accessToken = "other-token", userId = "other")
                }
            assertTrue("nothing is sent as the other one", jellyfin.calls(unlinkCall).isEmpty())
            assertEquals("known: $known", PlexSignOutResult.STOPPED, result)
            assertEquals("moviefan", accounts.account.value?.username)
        }
    }

    @Test
    fun `an open question about the Watchlist goes with the account`() =
        runBlocking {
            plexTv()
            accounts.adopt("account-token")
            jellyfin.routes["GET /SashimiLists/Watchlist"] = 200 to """{"items":[]}"""
            linker.autoLink("account-token")
            assertTrue(linker.prompt.value != null)
            signOut()
            assertNull(linker.prompt.value)
        }

    /** While Requests is told, the picker saves what it had begun. */
    @Test
    fun `a server that was added while signing out goes too`() =
        runBlocking {
            plexTv()
            requestsTake()
            signInToRequests()
            web.on("POST", "/api/v1/auth/logout")
            web.meanwhile = "/api/v1/auth/logout" to { runBlocking { session.addPlexServers(listOf(server("a", "moviefan"))) } }
            signOut()
            assertTrue(session.servers.value.isEmpty())
        }
}

package dev.bitstorm.sashimi.core.plex

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PlexConnectionTest {
    @get:Rule val plex = FakePlex()

    private val home = PlexConnectionInfo("https://home.test:32400", isLocal = true)
    private val typedIn = PlexConnectionInfo("https://192-168-1-9.0000.plex.direct:32400")
    private val away = PlexConnectionInfo("https://away.test:32400")
    private val relay = PlexConnectionInfo("https://relay.test:443", isRelay = true)

    /** How long each address takes to answer; one that isn't named never does. */
    private fun picker(vararg answers: Pair<PlexConnectionInfo, Long>) =
        PlexConnectionPicker { uri ->
            val wait = answers.firstOrNull { it.first.uri == uri }?.second ?: awaitCancellation()
            delay(wait)
            true
        }

    @Test
    fun `all are asked at once, and home wins over a quicker one`() =
        runTest {
            val picked = picker(home to 800, away to 10, relay to 5).pick(listOf(relay, away, home))
            assertEquals(home, picked)
            assertEquals(800, currentTime)
        }

    @Test
    fun `nothing waits once the best has answered`() =
        runTest {
            assertEquals(home, picker(home to 20).pick(listOf(away, relay, home)))
            assertEquals(20, currentTime)
        }

    @Test
    fun `a dead address at home holds nothing up for longer than the budget`() =
        runTest {
            assertEquals(away, picker(away to 100, relay to 50).pick(listOf(home, away, relay)))
            assertEquals(3_000, currentTime)
        }

    @Test
    fun `past the budget the first to answer is taken`() =
        runTest {
            assertEquals(relay, picker(relay to 4_000, home to 5_000).pick(listOf(home, relay)))
            assertEquals(4_000, currentTime)
        }

    @Test
    fun `with nobody answering it gives up`() =
        runTest {
            assertNull(picker().pick(listOf(home, away)))
            assertEquals(10_000, currentTime)
        }

    @Test
    fun `when all have failed there is nothing to wait for`() =
        runTest {
            assertNull(PlexConnectionPicker { false }.pick(listOf(home, away, relay)))
            assertEquals(0, currentTime)
        }

    @Test
    fun `an address at home that its owner typed in comes before the public one`() =
        runTest {
            assertEquals(typedIn, picker(away to 1, typedIn to 1).pick(listOf(away, typedIn)))
            assertEquals(listOf(0, 1, 2, 3), listOf(home, typedIn, away, relay).map(PlexConnectionPicker::rank))
        }

    @Test
    fun `plain http is only for a server at home that has nothing else`() {
        val plainHome = PlexConnectionInfo("http://10.0.0.5:32400", isLocal = true)
        val plainAway = PlexConnectionInfo("http://198.51.100.1:32400")
        assertEquals(listOf(away), PlexConnectionPicker.eligible(listOf(plainHome, away, plainAway)))
        assertEquals(listOf(plainHome), PlexConnectionPicker.eligible(listOf(plainHome, plainAway)))
        assertEquals(emptyList<PlexConnectionInfo>(), PlexConnectionPicker.eligible(listOf(plainAway)))
    }

    @Test
    fun `the probe takes the wanted server only, and shows nobody a token`() {
        plex.fixture("/identity", "identity")
        val here = listOf(PlexConnectionInfo(plex.url, isLocal = true))
        val wanted = "69138d3f7cc161a1a0472154cae8a6e3103da0bc"
        runBlocking {
            assertEquals(here.first(), PlexConnectionPicker.forServer(wanted, TEST_IDENTITY).pick(here))
            assertNull(PlexConnectionPicker.forServer("another", TEST_IDENTITY).pick(here))
            plex.status("/identity", 500)
            assertNull(PlexConnectionPicker.forServer(wanted, TEST_IDENTITY).pick(here))
            plex.json("/identity", "<html>")
            assertNull(PlexConnectionPicker.forServer(wanted, TEST_IDENTITY).pick(here))
        }
        assertTrue(plex.sent.isNotEmpty())
        assertTrue(plex.sent.none { sent -> sent.headers.keys.any { it.equals("X-Plex-Token", ignoreCase = true) } })
    }

    @Test
    fun `an address says whether the server is at home`() {
        assertTrue(PlexAddress.isLocal("https://192-168-1-9.0000.plex.direct:32400"))
        assertTrue(PlexAddress.isLocal("http://10.0.0.5:32400"))
        assertEquals(false, PlexAddress.isLocal("https://198-51-100-7.0000.plex.direct:32400"))
        assertEquals(false, PlexAddress.isLocal("https://999-168-1-9.0000.plex.direct"))
        assertEquals(false, PlexAddress.isLocal("https://away.test"))
        assertEquals(false, PlexAddress.isLocal(null))
    }

    // Finding a saved server again

    private val machine = "69138d3f7cc161a1a0472154cae8a6e3103da0bc"

    private suspend fun signedIn(io: CoroutineContext = EmptyCoroutineContext): PlexAccountStore {
        plex.fixture("/user", "user")
        val store = PlexAccountStore(TestTokens(), io, ::plexTv)
        store.adopt("account-token")
        return store
    }

    private fun plexTv(token: String) =
        PlexTvClient(token, TEST_IDENTITY, userUrl = plex.url + "user", resourcesUrl = plex.url + "resources")

    private fun access(
        store: PlexAccountStore,
        answers: Boolean = true,
        asked: MutableList<String> = mutableListOf(),
        wait: Long = 5_000,
    ) = PlexServerAccess(
        store,
        {
            PlexConnectionPicker { uri ->
                asked += uri
                answers
            }
        },
        wait,
    )

    @Test
    fun `the addresses are plex_tv's, and the token with them`() =
        runBlocking {
            val store = signedIn()
            plex.fixture("/resources", "resources")
            val asked = mutableListOf<String>()
            val found = access(store, asked = asked).find(machine, listOf(home), ACCOUNT) as PlexAccess.Reached
            assertTrue(found.connection.isLocal)
            assertEquals("REDACTED", found.choice?.accessToken)
            assertTrue(home.uri !in asked)
        }

    @Test
    fun `with plex_tv down the saved addresses are used`() =
        runBlocking {
            val store = signedIn()
            plex.status("/resources", 503)
            val found = access(store).find(machine, listOf(home), ACCOUNT) as PlexAccess.Reached
            assertEquals(home, found.connection)
            assertNull(found.choice)
        }

    @Test
    fun `a slow plex_tv doesn't hold up a server at home`() =
        runBlocking {
            val store = signedIn()
            plex.answer("/resources", MockResponse().setHeadersDelay(3, java.util.concurrent.TimeUnit.SECONDS).setBody("[]"))
            val found = access(store, wait = 50).find(machine, listOf(home), ACCOUNT)
            assertTrue(found is PlexAccess.Reached)
        }

    @Test
    fun `nor does one that begins to answer and stops`() =
        runBlocking {
            val store = signedIn()
            plex.answer("/resources", plex.stalled("["))
            val start = System.nanoTime()
            assertTrue(access(store, wait = 300).find(machine, listOf(home), ACCOUNT) is PlexAccess.Reached)
            assertTrue(System.nanoTime() - start < 5_000_000_000)
        }

    @Test
    fun `an address that begins to answer and stops doesn't hold up the race`() =
        runBlocking {
            plex.answer("/stuck/identity", plex.stalled())
            plex.fixture("/identity", "identity")
            val stuck = PlexConnectionInfo(plex.url + "stuck", isLocal = true)
            val good = PlexConnectionInfo(plex.url, isLocal = true)
            val probe = PlexConnectionPicker.forServer(machine, TEST_IDENTITY)
            val start = System.nanoTime()
            assertEquals(good, probe.pick(listOf(stuck, good)))
            assertTrue(System.nanoTime() - start < 5_000_000_000)
        }

    @Test
    fun `no longer shared is told apart from signed out and from out of reach`() =
        runBlocking {
            val store = signedIn()
            plex.json("/resources", "[]")
            assertEquals(PlexAccess.NoLongerShared, access(store).renew(machine, ACCOUNT))
            assertEquals(PlexAccess.NoLongerShared, access(store, answers = false).find(machine, listOf(home), ACCOUNT))
            plex.fixture("/resources", "resources")
            assertTrue(access(store, answers = false).renew(machine, ACCOUNT) is PlexAccess.Unreachable)
            assertEquals(PlexAccess.SignInNeeded, access(store).renew(machine, "somebody-else"))
            plex.status("/resources", 401)
            assertEquals(PlexAccess.SignInNeeded, access(store).renew(machine, ACCOUNT))
            assertNull("a refused account is forgotten", store.token())
        }

    @Test
    fun `a refused account is signed out, not a server out of reach`() =
        runBlocking {
            val store = signedIn()
            assertEquals(PlexAccess.SignInNeeded, access(store, answers = false).find(machine, listOf(home), "somebody-else"))
            assertTrue(access(store).find(machine, listOf(home), "somebody-else") is PlexAccess.Reached)
            plex.status("/resources", 401)
            assertEquals(PlexAccess.SignInNeeded, access(store, answers = false).find(machine, listOf(home), ACCOUNT))
            assertEquals(
                "and nobody is by now",
                PlexAccess.SignInNeeded,
                access(store, answers = false).find(machine, listOf(home), ACCOUNT),
            )
        }

    @Test
    fun `a server that isn't listed may still answer at its saved address`() =
        runBlocking {
            val store = signedIn()
            plex.json("/resources", "[]")
            assertTrue(access(store).find(machine, listOf(home), ACCOUNT) is PlexAccess.Reached)
        }

    private companion object {
        const val ACCOUNT = "114c62421aeb44f1"
    }

    @Test
    fun `somebody else signing in meanwhile doesn't put their token into this entry`() =
        runBlocking {
            val steps = Steps()
            val store = signedIn(steps)
            plex.fixture("/resources", "resources")
            steps.after(1) {
                plex.json("/user", """{"uuid":"sam","username":"sam"}""")
                runBlocking { store.adopt("sam-token") }
            }
            access(store).renew(machine, ACCOUNT)
            assertEquals("account-token", plex.sent.last { it.path.orEmpty().startsWith("/resources") }.headers["X-Plex-Token"])
        }
}

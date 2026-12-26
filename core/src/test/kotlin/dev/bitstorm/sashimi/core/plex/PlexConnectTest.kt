package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.seerr.MemorySeerrSettings
import dev.bitstorm.sashimi.core.seerr.PlexPin
import dev.bitstorm.sashimi.core.seerr.PlexPinClient
import dev.bitstorm.sashimi.core.seerr.PlexPinSignIn
import dev.bitstorm.sashimi.core.seerr.SeerrStub
import dev.bitstorm.sashimi.core.server.ActiveServerClient
import dev.bitstorm.sashimi.core.server.FakePlexes
import dev.bitstorm.sashimi.core.server.RequestLog
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

class MemoryServers(
    var saved: List<ServerConfig> = emptyList(),
    var active: String? = null,
) : ServerStore {
    override fun loadServers() = saved

    override fun saveServers(servers: List<ServerConfig>) {
        saved = servers
    }

    override fun getActiveServerId() = active

    override fun setActiveServerId(id: String?) {
        active = id
    }
}

/** plex.tv's answers, for [SeerrStub]. */
object PlexTvAnswers {
    fun user(name: String = "moviefan") = """{"uuid":"plex-$name","username":"$name"}"""

    fun server(
        id: String,
        owned: Boolean = true,
        by: String? = null,
        online: Boolean = true,
        token: String = "$id-token",
    ) = """{"name":"$id","provides":"server","clientIdentifier":"$id","owned":$owned,"presence":$online,""" +
        """"sourceTitle":${by?.let { "\"$it\"" }},"accessToken":"$token",""" +
        """"connections":[{"uri":"https://$id.plex.test:32400","local":true,"relay":false}]}"""

    const val PIN = """{"id":7,"code":"K7QF"}"""

    fun linked(token: String = "account-token") = """{"id":7,"code":"K7QF","authToken":"$token"}"""
}

/** From the choice of Plex to a server that is active, over a stand-in for plex.tv. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlexConnectTest {
    private val plex = SeerrStub()
    private val tokens = TestTokens()
    private val servers = MemoryServers()
    private val plexes = FakePlexes()

    /** Which servers answer. */
    private var alive: (String) -> Boolean = { true }
    private val accounts =
        PlexAccountStore(tokens) { PlexTvClient(it, TEST_IDENTITY, plex.http, "https://plex.test/user", "https://plex.test/resources") }
    private lateinit var session: SessionManager
    private var ids = 0
    private var main: CoroutineContext = EmptyCoroutineContext

    private fun TestScope.startSession() {
        val jellyfin = RequestLog().client()
        session =
            SessionManager(
                jellyfin,
                servers,
                tokens,
                backgroundScope,
                main,
                { "new-${++ids}" },
                plex = ActiveServerClient(jellyfin, plexes),
            )
    }

    private fun TestScope.connect(
        target: ServerConfig? = null,
        strong: Boolean = true,
    ): PlexConnect {
        if (!::session.isInitialized) startSession()
        val signIn =
            PlexPinSignIn(MemorySeerrSettings(), {
                PlexPinClient(it, "1", plex.http, "https://plex.test/pins")
            }, 1_000, 60_000, { testScheduler.currentTime })
        return PlexConnect(
            accounts,
            signIn,
            session,
            { id -> PlexConnectionPicker { alive(id) } },
            backgroundScope,
            strong,
            target,
        )
    }

    private fun answer(
        vararg list: String,
        user: String = "moviefan",
    ) {
        plex.on("GET", "/user", body = PlexTvAnswers.user(user))
        plex.on("GET", "/resources", body = list.joinToString(",", "[", "]"))
    }

    /** Not suspending: whatever the test starts after that would wait for its end. */
    private fun signInElsewhere(token: String) = assertEquals(PlexAccountCheck.SIGNED_IN, runBlocking { accounts.adopt(token) })

    private fun signsIn() {
        plex.on("POST", "/pins", body = PlexTvAnswers.PIN)
        plex.on("GET", "/pins/7", body = PlexTvAnswers.linked())
    }

    private fun PlexConnect.settle(scope: TestScope): PlexConnectState {
        // Its requests are answered on OkHttp's threads.
        repeat(400) {
            scope.advanceTimeBy(20)
            scope.testScheduler.runCurrent()
            val now = state.value
            val isBusy =
                now == PlexConnectState.LoadingServers ||
                    now == PlexConnectState.SigningIn(null) ||
                    (now is PlexConnectState.Choosing && now.isAdding) ||
                    (now is PlexConnectState.OtherAccount && now.isAdding)
            if (!isBusy && now !is PlexConnectState.SigningIn && now != PlexConnectState.Idle) return now
            Thread.sleep(5)
        }
        return state.value
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher()) { block() }

    private val three =
        arrayOf(
            PlexTvAnswers.server("living-room"),
            PlexTvAnswers.server("movie-night", owned = false, by = "sam"),
            PlexTvAnswers.server("cabin", owned = false, by = "alex", online = false),
        )

    @Test
    fun `signing in lists the servers, own and online ones ticked, and adds them all`() =
        test {
            signsIn()
            answer(*three)
            val connect = connect()
            connect.start()
            val choosing = connect.settle(this) as PlexConnectState.Choosing
            assertEquals("moviefan", choosing.accountName)
            assertEquals(listOf("living-room", "movie-night", "cabin"), choosing.servers.map { it.name })
            assertEquals(listOf(null, "sam", "alex"), choosing.servers.map { it.sharedBy })
            assertEquals(listOf(true, true, false), choosing.servers.map { it.isOnline })
            assertEquals(setOf("living-room", "movie-night"), choosing.ticked)
            assertEquals("nothing is saved before Add", emptyList<ServerConfig>(), servers.saved)

            connect.add()
            assertEquals(PlexConnectState.Done, connect.settle(this))
            assertEquals(listOf("living-room", "movie-night"), servers.saved.map { it.name })
            assertEquals("the first one is active", "living-room", session.activeServer?.name)
            assertTrue(session.isAuthenticated.value)
            assertEquals("movie-night-token", session.credentialFor("new-2")?.token)
            assertEquals("sam", servers.saved[1].plex?.sharedBy)
        }

    @Test
    fun `an own server that is off starts ticked too`() =
        test {
            signsIn()
            answer(PlexTvAnswers.server("attic", online = false))
            val connect = connect()
            connect.start()
            assertEquals(setOf("attic"), (connect.settle(this) as PlexConnectState.Choosing).ticked)
        }

    @Test
    fun `whoever is signed in already sees the servers at once, those added marked`() =
        test {
            signsIn()
            answer(*three)
            connect().also { it.start() }.let {
                it.settle(this)
                it.toggle("movie-night")
                it.add()
                it.settle(this)
            }
            val pins = plex.requests("POST", "/pins").size
            val again = connect()
            again.start()
            val choosing = again.settle(this) as PlexConnectState.Choosing
            assertEquals("no second sign-in", pins, plex.requests("POST", "/pins").size)
            assertEquals(listOf(true, false, false), choosing.servers.map { it.isAdded })
            assertEquals(setOf("movie-night"), choosing.ticked)
            again.toggle("living-room")
            assertEquals(
                "one that is there can't be added again",
                setOf("movie-night"),
                (again.state.value as PlexConnectState.Choosing).ticked,
            )
        }

    @Test
    fun `cancelled while waiting, a sign-in that goes through later saves nothing`() =
        test {
            plex.on("POST", "/pins", body = PlexTvAnswers.PIN)
            plex.on("GET", "/pins/7", body = PlexTvAnswers.PIN)
            answer(*three)
            val connect = connect()
            connect.start()
            repeat(20) {
                Thread.sleep(5)
                testScheduler.runCurrent()
            }
            assertEquals(PlexConnectState.SigningIn(PlexPin(7, "K7QF")), connect.state.value)
            connect.cancel()
            plex.reset()
            signsIn()
            answer(*three)
            repeat(20) {
                advanceTimeBy(1_000)
                Thread.sleep(2)
            }
            assertEquals(PlexConnectState.Cancelled, connect.state.value)
            assertTrue(tokens.values.isEmpty())
            assertTrue(servers.saved.isEmpty())
        }

    @Test
    fun `closing Plex's page unfinished goes back, and finished it goes on`() =
        test {
            plex.on("POST", "/pins", body = PlexTvAnswers.PIN)
            plex.on("GET", "/pins/7", body = PlexTvAnswers.PIN)
            val connect = connect()
            connect.start()
            repeat(20) {
                Thread.sleep(5)
                testScheduler.runCurrent()
            }
            connect.pageClosed()
            assertTrue("one more look first", connect.state.value is PlexConnectState.SigningIn)
            assertEquals(PlexConnectState.Cancelled, connect.settle(this))

            plex.reset()
            signsIn()
            answer(*three)
            // Back after Android had closed the app: the same PIN, and no new one.
            val restored = connect()
            restored.start(resume = PlexPin(7, "K7QF"))
            restored.pageClosed()
            assertTrue(restored.settle(this) is PlexConnectState.Choosing)
            assertTrue(plex.requests("POST", "/pins").isEmpty())
        }

    @Test
    fun `a television asks for the short code`() =
        test {
            signsIn()
            answer(*three)
            connect(strong = false).also { it.start() }.settle(this)
            connect(strong = true).also { it.useAnotherAccount() }.settle(this)
            assertEquals(listOf("false", "true"), plex.requests("POST", "/pins").map { it.query("strong") })
        }

    @Test
    fun `each thing that goes wrong has its own answer`() =
        test {
            plex.on("POST", "/pins", status = 500)
            assertEquals(PlexConnectState.Failed(PlexConnectProblem.CouldNotStart), connect().also { it.start() }.settle(this))

            plex.reset()
            signsIn()
            plex.on("GET", "/user", status = 401)
            assertEquals(PlexConnectState.Failed(PlexConnectProblem.Rejected), connect().also { it.start() }.settle(this))

            plex.reset()
            signsIn()
            plex.on("GET", "/user", status = 503)
            assertEquals(PlexConnectState.Failed(PlexConnectProblem.PlexUnreachable), connect().also { it.start() }.settle(this))

            plex.reset()
            signsIn()
            answer()
            val none = connect().also { it.start() }
            assertEquals(PlexConnectState.Failed(PlexConnectProblem.NoServers("moviefan")), none.settle(this))
            // They sign in as somebody else, who has one.
            plex.reset()
            signsIn()
            answer(PlexTvAnswers.server("living-room"), user = "sam")
            none.useAnotherAccount()
            assertEquals("sam", (none.settle(this) as PlexConnectState.Choosing).accountName)
        }

    @Test
    fun `plex tv down with somebody signed in asks for no new sign-in`() =
        test {
            signsIn()
            answer(*three)
            connect().also { it.start() }.settle(this)
            plex.reset()
            plex.on("GET", "/resources", status = 503)
            val connect = connect().also { it.start() }
            assertEquals(PlexConnectState.Failed(PlexConnectProblem.PlexUnreachable), connect.settle(this))
            plex.reset()
            answer(*three)
            connect.tryAgain()
            assertTrue(connect.settle(this) is PlexConnectState.Choosing)
        }

    @Test
    fun `an approval Plex gave is kept when plex tv drops out right after`() =
        test {
            signsIn()
            plex.on("GET", "/user", status = 503)
            val connect = connect().also { it.start() }
            assertEquals(PlexConnectState.Failed(PlexConnectProblem.PlexUnreachable), connect.settle(this))
            plex.reset()
            answer(*three)
            connect.tryAgain()
            assertTrue("${connect.state.value}", connect.settle(this) is PlexConnectState.Choosing)
            assertEquals("no second sign-in", 0, plex.requests("POST", "/pins").size)
        }

    @Test
    fun `coming back to the app looks again after a failure behind another one, and leaves the rest alone`() =
        test {
            signsIn()
            plex.on("GET", "/user", body = PlexTvAnswers.user())
            plex.on("GET", "/resources", status = 503)
            val connect = connect().also { it.start() }
            assertEquals(PlexConnectState.Failed(PlexConnectProblem.PlexUnreachable), connect.settle(this))
            plex.reset()
            answer(*three)
            connect.appReturned()
            val choosing = connect.settle(this)
            assertTrue("$choosing", choosing is PlexConnectState.Choosing)
            connect.toggle("living-room")
            val picked = connect.state.value
            connect.appReturned()
            assertEquals(picked, connect.settle(this))
        }

    @Test
    fun `a sign-in that ended on plex tv is asked for again`() =
        test {
            signsIn()
            answer(*three)
            connect().also { it.start() }.settle(this)
            plex.reset()
            signsIn()
            plex.on("GET", "/user", body = PlexTvAnswers.user())
            plex.on("GET", "/resources", status = 401)
            plex.on("GET", "/resources", body = "[${three[0]}]")
            assertEquals(1, (connect().also { it.start() }.settle(this) as PlexConnectState.Choosing).servers.size)
            assertEquals(1, plex.requests("POST", "/pins").size)
        }

    @Test
    fun `servers that don't answer are left out, and none answering keeps the list open`() =
        test {
            signsIn()
            answer(*three)
            alive = { false }
            val connect = connect().also { it.start() }
            connect.settle(this)
            connect.add()
            val still = connect.settle(this) as PlexConnectState.Choosing
            assertEquals(PlexConnectProblem.ServersUnreachable(null), still.problem)
            assertFalse(still.isAdding)
            connect.toggle("movie-night")
            connect.add()
            assertEquals(
                PlexConnectProblem.ServersUnreachable("living-room"),
                (connect.settle(this) as PlexConnectState.Choosing).problem,
            )
            assertTrue(servers.saved.isEmpty())

            alive = { it == "movie-night" }
            connect.toggle("movie-night")
            connect.add()
            assertEquals(PlexConnectState.Done, connect.settle(this))
            assertEquals(listOf("movie-night"), servers.saved.map { it.name })
        }

    @Test
    fun `a device that can't save says so, and keeps none of them`() =
        test {
            signsIn()
            answer(*three)
            val connect = connect().also { it.start() }
            connect.settle(this)
            tokens.isFull = true
            connect.add()
            assertEquals(PlexConnectProblem.NotSaved, (connect.settle(this) as PlexConnectState.Choosing).problem)
            assertTrue(servers.saved.isEmpty())
            assertEquals(setOf(PlexAccountStore.TOKEN, PlexAccountStore.ACCOUNT), tokens.values.keys)
        }

    private val saved = FakePlexes.server("club", machine = "living-room", account = "plex-moviefan")

    private suspend fun TestScope.expired() {
        servers.saved = listOf(saved)
        servers.active = saved.id
        startSession()
        session.restoreSession()
        assertFalse(session.isAuthenticated.value)
    }

    @Test
    fun `signing in again gives the entry its new token and opens it`() =
        test {
            expired()
            signsIn()
            answer(*three)
            assertEquals(PlexConnectState.Done, connect(saved).also { it.start() }.settle(this))
            assertEquals("club", session.activeServerId.value)
            assertEquals(listOf("club"), servers.saved.map { it.id })
            assertEquals("living-room-token", session.credentialFor("club")?.token)
        }

    @Test
    fun `signing in again as somebody else never touches the entry, and can add theirs`() =
        test {
            expired()
            signsIn()
            answer(three[0], user = "sam")
            val connect = connect(saved).also { it.start() }
            assertEquals(PlexConnectState.OtherAccount("sam", saved, canAdd = true), connect.settle(this))
            assertNull(session.credentialFor("club"))
            connect.addForOtherAccount()
            assertEquals(PlexConnectState.Done, connect.settle(this))
            assertEquals(listOf("plex-moviefan", "plex-sam"), servers.saved.map { it.userId })
            assertEquals("plex-sam", session.activeServer?.userId)
        }

    @Test
    fun `the wrong account signed in here already is no use for signing in again`() =
        test {
            signsIn()
            answer(three[0], user = "sam")
            connect().also { it.start() }.settle(this)
            expired()
            plex.reset()
            signsIn()
            answer(*three)
            assertEquals(PlexConnectState.Done, connect(saved).also { it.start() }.settle(this))
            assertEquals(1, plex.requests("POST", "/pins").size)
        }

    @Test
    fun `a server the account no longer lists asks whether to remove it`() =
        test {
            expired()
            signsIn()
            answer(three[1])
            assertEquals(PlexConnectState.Done, connect(saved).also { it.start() }.settle(this))
            assertEquals("club", session.unsharedServer.value?.id)
            session.answerUnshared(removes = true)
            assertNull(session.unsharedServer.value)
            assertTrue(servers.saved.isEmpty())
        }

    /** The Requests or Watchlist sign-in of somebody else, while the list is open. */
    @Test
    fun `another account signed in since the list came gets none of its tokens`() =
        test {
            signsIn()
            answer(*three)
            val connect = connect().also { it.start() }
            connect.settle(this)
            plex.reset()
            answer(PlexTvAnswers.server("living-room", token = "for-sam"), user = "sam")
            signInElsewhere("sam-token")
            connect.add()
            val again = connect.settle(this) as PlexConnectState.Choosing
            assertTrue(servers.saved.isEmpty())
            assertEquals("the list is theirs now", "sam", again.accountName)
            connect.add()
            assertEquals(PlexConnectState.Done, connect.settle(this))
            assertEquals("for-sam", session.credentialFor(servers.saved.single().id)?.token)
        }

    @Test
    fun `signed out of Plex since the list came, nothing is added`() =
        test {
            signsIn()
            answer(*three)
            val connect = connect().also { it.start() }
            connect.settle(this)
            accounts.signOut()
            connect.add()
            assertTrue("${connect.settle(this)}", connect.state.value is PlexConnectState.Failed)
            assertTrue(servers.saved.isEmpty())
        }

    @Test
    fun `somebody else signing in again to a server and leaving it changes nothing`() =
        test {
            expired()
            answer(*three)
            signInElsewhere("moviefan-token")
            plex.reset()
            signsIn()
            answer(three[0], user = "sam")
            val connect = connect(saved).also { it.useAnotherAccount() }
            assertEquals(PlexConnectState.OtherAccount("sam", saved, canAdd = true), connect.settle(this))
            connect.cancel()
            assertEquals("moviefan", accounts.account.value?.username)
            assertEquals("moviefan-token", tokens.values[PlexAccountStore.TOKEN])
        }

    @Test
    fun `a code from before that has expired is replaced at once`() =
        test {
            plex.on("GET", "/pins/7", status = 404)
            signsIn()
            answer(*three)
            val connect = connect()
            connect.start(resume = PlexPin(7, "K7QF"))
            assertTrue("${connect.settle(this)}", connect.state.value is PlexConnectState.Choosing)
            assertEquals(1, plex.requests("POST", "/pins").size)
        }

    /** Its token came back, or was never gone: there is nothing to sign in to. */
    @Test
    fun `an added server is opened from the list while nobody is signed in`() =
        test {
            expired()
            signsIn()
            answer(*three)
            tokens.values["plexToken.club"] = "still-good"
            tokens.values["plexClientId.club"] = "device"
            val connect = connect().also { it.start() }
            connect.settle(this)
            connect.toggle("living-room")
            assertEquals(PlexConnectState.Done, connect.state.value)
            assertEquals("club", session.activeServer?.id)
            assertTrue(session.isAuthenticated.value)
        }

    @Test
    fun `those that didn't answer are named once the others are added`() =
        test {
            signsIn()
            answer(*three)
            alive = { it == "living-room" }
            val connect = connect().also { it.start() }
            connect.settle(this)
            connect.toggle("cabin")
            connect.add()
            assertEquals(PlexConnectState.Done, connect.settle(this))
            assertEquals(listOf("movie-night", "cabin"), session.plexLeftOut.value)
        }

    @Test
    fun `a server that refuses a sign-in at once is not signed in to over and over`() =
        test {
            expired()
            signsIn()
            answer(*three)
            connect(saved).also { it.start() }.settle(this)
            plexes.last.onTokenRefused!!("living-room-token")
            assertFalse(session.isAuthenticated.value)
            val again = connect(saved).also { it.start() }
            assertEquals(PlexConnectState.Failed(PlexConnectProblem.Refused("Plex club")), again.settle(this))
            again.tryAgain()
            assertEquals("only when they ask", PlexConnectState.Done, again.settle(this))
        }

    @Test
    fun `only somebody else's sign-in is said to be for another account`() =
        test {
            plex.on("POST", "/pins", body = PlexTvAnswers.PIN)
            plex.on("GET", "/pins/7", body = PlexTvAnswers.PIN)

            fun isForAnother(connect: PlexConnect): Boolean {
                repeat(200) {
                    Thread.sleep(5)
                    testScheduler.runCurrent()
                    (connect.state.value as? PlexConnectState.SigningIn)?.takeIf { it.pin != null }?.let { return it.isForAnother }
                }
                error("${connect.state.value}")
            }
            assertFalse(isForAnother(connect().also { it.start() }))
            assertTrue(isForAnother(connect().also { it.useAnotherAccount() }))
            assertTrue(isForAnother(connect().also { it.start(PlexPin(7, "K7QF"), resumesForAnother = true) }))
            answer(*three, user = "sam")
            signInElsewhere("sam-token")
            assertTrue("the app's account isn't the server's", isForAnother(connect(saved).also { it.start() }))
        }

    @Test
    fun `signed out right before the servers are saved, none is`() {
        for (target in listOf(null, saved)) {
            test {
                val steps = Steps()
                main = steps
                if (target != null) expired() else startSession()
                signsIn()
                answer(*three)
                if (target != null) steps.before(1) { accounts.signOut() }
                val connect = connect(target).also { it.start() }
                if (target == null) {
                    connect.settle(this)
                    steps.before(1) { accounts.signOut() }
                    connect.add()
                }
                assertEquals(PlexConnectState.Failed(PlexConnectProblem.SignedOut), connect.settle(this))
                assertFalse(session.isAuthenticated.value)
                assertTrue(tokens.values.isEmpty())
            }
        }
    }
}

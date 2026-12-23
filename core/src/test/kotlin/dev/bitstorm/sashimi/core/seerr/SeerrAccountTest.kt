package dev.bitstorm.sashimi.core.seerr

import dev.bitstorm.sashimi.core.session.JellyfinAccount
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Requests sign-in belongs to one Jellyfin account, and so does all that is stored about it. */
class SeerrAccountTest {
    private val stub = SeerrStub()
    private val cookies = MemoryTokenStore()
    private val settings = MemorySeerrSettings()
    private val alice = SeerrFixtures.ACCOUNT
    private val bob = JellyfinAccount(alice.serverUrl, "bob")
    private val server = SeerrFixtures.SERVER
    private var saved = listOf(alice, bob)
    private val handedOn = mutableListOf<String>()

    /** Runs once, while [path] is being answered. */
    private var meanwhile: Pair<String, () -> Unit>? = null

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val hook = meanwhile
                if (hook != null && chain.request().url.encodedPath == hook.first) {
                    meanwhile = null
                    hook.second()
                }
                chain.proceed(chain.request())
            }.addInterceptor(stub)
            .build()

    /** As after a launch. */
    private fun session() =
        SeerrSession(
            settings = settings,
            cookies = cookies,
            pollIntervalMillis = 0,
            clientFactory = { url, cookie -> SeerrClient(url, cookie, http) },
            plexFactory = { PlexPinClient(it, "1.0", http) },
            onPlexToken = { handedOn += it },
            savedAccounts = { saved },
        )

    private val session = session()

    private fun signInAnswers(name: String) =
        stub.on(
            "POST",
            "/api/v1/auth/local",
            body = SeerrFixtures.user(name = name),
            headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE),
        )

    private suspend fun aliceSignsIn() {
        session.useAccount(alice)
        session.setServerAddress(server)
        signInAnswers("Alice")
        session.signInLocal("alice@example.com", "pw")
        assertEquals("Alice", session.user?.name)
        stub.reset()
        stub.on("GET", "/api/v1/auth/me", body = SeerrFixtures.user(name = "Alice"))
    }

    private fun assertNobody(session: SeerrSession = this.session) {
        assertEquals(SeerrAuthState.NotConfigured, session.state.value)
        assertNull(session.client)
        assertNull(session.errorMessage.value)
        assertEquals(SeerrPermissions.NONE, session.permissions)
    }

    // MARK: From one account to another

    @Test
    fun `switching accounts ends the session at once, and the next one has none on the same address`() =
        runTest {
            aliceSignsIn()

            session.useAccount(bob)
            assertNobody()
            assertNull("nor the address Alice typed", session.serverUrl.value)

            session.setServerAddress(server)
            session.restore()
            assertNobody()
            assertTrue("nothing is asked with somebody else's sign-in", stub.requests.isEmpty())

            session.useAccount(alice)
            assertEquals(server, session.serverUrl.value)
            session.restore()
            assertEquals("Alice", session.user?.name)
        }

    @Test
    fun `an expired Jellyfin session ends this one at once, and only the same account gets it back`() =
        runTest {
            aliceSignsIn()

            session.useAccount(null)
            assertNobody()
            assertFalse("there is nobody to keep it for", session.setServerAddress(server))
            session.restore()
            assertNobody()

            session.useAccount(bob)
            session.setServerAddress(server)
            session.restore()
            assertNobody()

            // Another launch, another saved entry for the same person.
            val later = session()
            later.useAccount(JellyfinAccount(alice.serverUrl + "/", alice.userId))
            later.restore()
            assertEquals("Alice", later.user?.name)
        }

    @Test
    fun `an address both servers set brings back each account's own sign-in, and asks each whether to use it`() =
        runTest {
            session.useAccount(alice)
            session.syncServerSetAddress { server }
            assertEquals(server, session.addressNeedingConfirmation())
            assertTrue(session.confirmServerSetAddress(server))
            signInAnswers("Alice")
            session.signInLocal("alice@example.com", "pw")
            assertTrue(session.isActive)
            stub.reset()
            stub.on("GET", "/api/v1/auth/me", body = SeerrFixtures.user(name = "Alice"))

            session.useAccount(bob)
            assertFalse(session.isServerSet)
            session.syncServerSetAddress { server }
            assertNobody()
            assertEquals("Bob hasn't said yes to it", server, session.addressNeedingConfirmation())

            session.useAccount(alice)
            session.syncServerSetAddress { server }
            assertEquals("Alice", session.user?.name)
            assertNull(session.addressNeedingConfirmation())
        }

    @Test
    fun `two people keep a sign-in each on one address, also offline`() =
        runTest {
            aliceSignsIn()
            session.useAccount(bob)
            session.setServerAddress(server)
            signInAnswers("Bob")
            session.signInLocal("bob@example.com", "pw")
            stub.reset()
            stub.on("GET", "/api/v1/auth/me", status = 502, body = "Bad gateway")

            for ((account, name) in listOf(alice to "Alice", bob to "Bob", alice to "Alice")) {
                session.useAccount(account)
                session.restore()
                assertEquals(name, session.user?.name)
            }
            session.signOut()
            session.useAccount(bob)
            session.restore()
            assertEquals("Alice signing out of Requests is no matter of Bob's", "Bob", session.user?.name)
        }

    // MARK: An account that is gone

    private val other = "https://other.test"

    /** At two request servers, one of them set by the Jellyfin server and said yes to. */
    private suspend fun aliceSignsInTwice() {
        aliceSignsIn()
        session.syncServerSetAddress { other }
        assertTrue(session.confirmServerSetAddress(other))
        signInAnswers("Alice")
        session.signInLocal("alice@example.com", "pw")
        assertTrue(session.isActive)
        assertEquals(2, cookies.values.size)
    }

    private fun keptFor(account: JellyfinAccount) =
        (settings.strings.keys + settings.ints.keys + cookies.values.keys).filter {
            it.contains(account.key)
        }

    @Test
    fun `a removed account leaves nothing of Requests behind, and signs in again when it is added again`() =
        runTest {
            aliceSignsInTwice()
            session.useAccount(bob)
            session.setServerAddress(server)
            stub.reset()
            signInAnswers("Bob")
            session.signInLocal("bob@example.com", "pw")

            session.forgetAccount(alice, keepsAddress = false)
            assertEquals(emptyList<String>(), keptFor(alice))
            assertEquals("Bob is still signed in", "Bob", session.user?.name)

            session.useAccount(alice)
            session.restore()
            assertNobody()
            assertNull(session.serverUrl.value)
            session.syncServerSetAddress { other }
            assertEquals("asked again", other, session.addressNeedingConfirmation())
            session.useAccount(bob)
            stub.on("GET", "/api/v1/auth/me", body = SeerrFixtures.user(name = "Bob"))
            session.restore()
            assertTrue("and Bob keeps his", session.isActive)
        }

    @Test
    fun `an account signed out by hand keeps only the address it typed`() =
        runTest {
            aliceSignsInTwice()
            session.useAccount(null)
            session.forgetAccount(alice, keepsAddress = true)
            assertEquals(listOf(SeerrSession.accountKey(SeerrSession.KEY_SERVER, alice)), keptFor(alice))

            session.useAccount(alice)
            session.restore()
            assertNobody()
            assertEquals(server, session.serverUrl.value)
        }

    // MARK: A sign-in while the stored one is checked

    @Test
    fun `a stored sign-in checked late, whatever the answer, leaves a new one alone`() =
        runTest {
            for (status in listOf(200, 401, 502)) {
                aliceSignsIn()
                stub.reset()
                val renewed = "connect.sid=s%3Arenewed.sig"
                stub.on(
                    "POST",
                    "/api/v1/auth/local",
                    body = SeerrFixtures.user(name = "Alice Again"),
                    headers = mapOf("Set-Cookie" to "$renewed; Path=/; HttpOnly"),
                )
                stub.on("GET", "/api/v1/auth/me", status = status, body = SeerrFixtures.user(name = "Alice"))
                val relaunched = session()
                relaunched.useAccount(alice)
                meanwhile = "/api/v1/auth/me" to { runBlocking { relaunched.signInLocal("alice@example.com", "pw") } }
                relaunched.restore()
                assertNull("the check was under way", meanwhile)
                assertEquals("after $status", "Alice Again", relaunched.user?.name)
                assertEquals(renewed, relaunched.client?.sessionCookie)
                assertEquals(renewed, cookies.get(SeerrSession.cookieKey(alice, server)))
                stub.reset()
                stub.on("GET", "/api/v1/auth/me", status = 502, body = "Bad gateway")
                val later = session()
                later.useAccount(alice)
                later.restore()
                assertEquals("also at the next launch", "Alice Again", later.user?.name)
                session.useAccount(null)
            }
        }

    @Test
    fun `a stored sign-in the server refuses is dropped`() =
        runTest {
            aliceSignsIn()
            stub.reset()
            stub.on("GET", "/api/v1/auth/me", status = 401, body = "{}")
            val relaunched = session()
            relaunched.useAccount(alice)
            relaunched.restore()
            assertEquals(SeerrAuthState.Expired, relaunched.state.value)
            assertTrue(cookies.values.isEmpty())
        }

    // MARK: Late answers

    private fun assertNothingLateFor(next: JellyfinAccount) {
        assertNobody()
        assertNull(cookies.get(SeerrSession.cookieKey(next, server)))
        assertTrue(settings.strings.keys.none { it.contains(next.key) && it != SeerrSession.accountKey(SeerrSession.KEY_SERVER, next) })
    }

    private fun bobTakesOver() {
        session.useAccount(bob)
        session.setServerAddress(server)
    }

    @Test
    fun `a sign-in answered after the switch is neither stored nor shown`() =
        runTest {
            session.useAccount(alice)
            session.setServerAddress(server)
            signInAnswers("Alice")
            meanwhile = "/api/v1/auth/local" to ::bobTakesOver
            session.signInLocal("alice@example.com", "pw")
            assertNothingLateFor(bob)
            assertTrue(cookies.values.isEmpty())
        }

    @Test
    fun `a sign-in refused after the switch says nothing to the next one`() =
        runTest {
            session.useAccount(alice)
            session.setServerAddress(server)
            stub.on("POST", "/api/v1/auth/local", status = 403, body = "{}")
            meanwhile = "/api/v1/auth/local" to ::bobTakesOver
            session.signInLocal("alice@example.com", "wrong")
            assertNothingLateFor(bob)
        }

    @Test
    fun `a launch check answered after the switch signs nobody in, whatever it says`() =
        runTest {
            for (status in listOf(200, 401, 502)) {
                aliceSignsIn()
                stub.reset()
                stub.on("GET", "/api/v1/auth/me", status = status, body = SeerrFixtures.user(name = "Alice"))
                stub.on("GET", "/api/v1/settings/public", body = """{"applicationTitle":"Movie Night"}""")
                val relaunched = session()
                relaunched.useAccount(alice)
                meanwhile = "/api/v1/auth/me" to {
                    relaunched.useAccount(bob)
                    relaunched.setServerAddress(server)
                }
                relaunched.restore()
                assertNobody(relaunched)
                assertEquals("Seerr", relaunched.applicationTitle.value)
                session.useAccount(null)
            }
        }

    @Test
    fun `the name of a request server that answers late is not given to the next one`() =
        runTest {
            session.useAccount(alice)
            session.setServerAddress(server)
            stub.on("GET", "/api/v1/settings/public", body = """{"applicationTitle":"Movie Night","localLogin":false}""")
            meanwhile = "/api/v1/settings/public" to ::bobTakesOver
            session.refreshPublicSettings()
            assertEquals("Seerr", session.applicationTitle.value)
            assertTrue(session.localLoginEnabled)
            assertNothingLateFor(bob)
        }

    @Test
    fun `an address read for one account is not set for the next`() =
        runTest {
            session.useAccount(alice)
            session.syncServerSetAddress {
                session.useAccount(bob)
                server
            }
            assertNull(session.serverUrl.value)
            assertFalse(session.isServerSet)
        }

    @Test
    fun `a Plex sign-in under way ends with the account it was for`() =
        runTest {
            stub.on("POST", "/api/v2/pins", body = """{"id":5,"code":"ABCD"}""")
            stub.on("GET", "/api/v2/pins/5", body = """{"id":5,"code":"ABCD","authToken":"plex-token"}""")
            stub.on("POST", "/api/v1/auth/plex", body = SeerrFixtures.user(), headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE))

            for (path in listOf("/api/v2/pins", "/api/v2/pins/5", "/api/v1/auth/plex", "/api/v1/settings/public")) {
                session.useAccount(alice)
                session.setServerAddress(server)
                meanwhile = path to ::bobTakesOver
                session.beginPlexSignIn()?.let { session.completePlexSignIn(it) }
                assertNull("$path was reached", meanwhile)
                assertNothingLateFor(bob)
                assertTrue("the Plex token stays with Alice", handedOn.isEmpty())
                session.useAccount(null)
            }
        }

    @Test
    fun `what a page asked for the last account is not shown to the next one, nor why it failed`() =
        runTest {
            for (status in listOf(200, 500)) {
                val discover = SeerrDiscover(session)
                val list = SeerrRequestList(session)
                val home = SeerrHomeRequests(session)
                val search = SeerrSearch(session)
                val title = SeerrTitle(SeerrTarget(SeerrMediaKind.MOVIE, 1, "Salt and Thunder"), session) { _, _, _ -> null }
                val requests =
                    """{"pageInfo":{"results":1},"results":[{"id":1,"status":1,"type":"movie","createdAt":"2026-11-01T10:00:00.000Z",""" +
                        """"media":{"tmdbId":1,"mediaType":"movie","status":2},"requestedBy":{"id":7}}]}"""
                val movie = """{"id":1,"mediaType":"movie","title":"Salt and Thunder"}"""
                val found = """{"page":1,"totalPages":1,"results":[$movie]}"""
                val asked =
                    listOf<Triple<String, String, suspend () -> Unit>>(
                        Triple("/api/v1/discover/trending", found) { discover.load() },
                        Triple("/api/v1/request", requests) { list.reload() },
                        Triple("/api/v1/request", requests) { home.load() },
                        Triple("/api/v1/search", found) { search.search("salt", emptyList()) },
                        Triple("/api/v1/movie/1", movie) { title.load() },
                    )
                for ((path, answer, ask) in asked) {
                    aliceSignsIn()
                    stub.on("GET", path, status = status, body = answer)
                    meanwhile = path to ::bobTakesOver
                    ask()
                    assertNull("$path was asked", meanwhile)
                    session.useAccount(null)
                    stub.reset()
                }
                assertEquals(emptyList<SeerrDiscoverRow>(), discover.rows)
                assertNull(discover.state.value.errorMessage)
                assertEquals(emptyList<SeerrRequestRow>(), list.rows)
                assertNull(list.state.value.errorMessage)
                assertEquals(emptyList<SeerrRequestRow>(), home.rows.value)
                assertNull(home.errorMessage)
                assertEquals(emptyList<SeerrSearchItem>(), search.items.value)
                assertNull(search.answer.value)
                assertEquals(SeerrTitle.State(), title.state.value)
            }
        }

    // MARK: Sign-ins kept for the whole device by earlier versions

    private fun keptByAnEarlierVersion(confirmed: Boolean = false) {
        if (confirmed) {
            settings.putString(SeerrSession.KEY_CONFIRMED_SERVER_SET, SeerrSession.writeConfirmed(setOf(server)))
        } else {
            settings.putString(SeerrSession.KEY_SERVER, server)
        }
        settings.putString(SeerrSession.KEY_TITLE, "Movie Night")
        settings.putInt(SeerrSession.sharedUserKey(SeerrSession.KEY_USER_ID, server), 7)
        settings.putString(SeerrSession.sharedUserKey(SeerrSession.KEY_USER_NAME, server), "Alice")
        cookies.save(SeerrFixtures.SESSION_COOKIE, SeerrSession.sharedCookieKey(server))
    }

    private fun meIs(
        linkedTo: String?,
        status: Int = 200,
    ) = stub.on(
        "GET",
        "/api/v1/auth/me",
        status = status,
        body = """{"id":7,"displayName":"Alice","jellyfinUserId":${linkedTo?.let { "\"$it\"" }}}""",
    )

    private fun assertNothingShared() {
        assertNull(cookies.get(SeerrSession.sharedCookieKey(server)))
        val shared =
            listOf(SeerrSession.KEY_SERVER, SeerrSession.KEY_TITLE, SeerrSession.KEY_CONFIRMED_SERVER_SET) +
                listOf(SeerrSession.KEY_USER_ID, SeerrSession.KEY_USER_NAME).map { SeerrSession.sharedUserKey(it, server) }
        assertEquals(emptyList<String>(), (settings.strings.keys + settings.ints.keys).filter { it in shared })
    }

    @Test
    fun `an earlier sign-in goes to the account its user is linked to, whoever is signed in`() =
        runTest {
            val withDashes = JellyfinAccount(alice.serverUrl, "0A1B2C3D-0000-0000-0000-00000000000A")
            saved = listOf(bob, withDashes)
            keptByAnEarlierVersion()
            meIs(linkedTo = "0a1b2c3d00000000000000000000000a")

            session.useAccount(bob)
            session.restore()
            assertNobody()
            assertNull(session.serverUrl.value)
            assertNothingShared()

            session.useAccount(withDashes)
            session.restore()
            assertEquals("Alice", session.user?.name)
        }

    /** Forgotten: whoever is signed in has the address at most, and is asked before it is used when the server sets it. */
    private suspend fun assertForgotten(account: JellyfinAccount) {
        session.useAccount(account)
        session.restore()
        assertNobody()
        assertNothingShared()
        assertTrue(cookies.values.isEmpty())
        session.syncServerSetAddress { server }
        assertNobody()
        assertEquals("the yes wasn't theirs", server, session.addressNeedingConfirmation())
        session.useAccount(null)
        settings.strings.clear()
        stub.reset()
    }

    @Test
    fun `an earlier sign-in that isn't linked is nobody's, even with one account saved`() =
        runTest {
            for (accounts in listOf(listOf(alice), listOf(alice, bob))) {
                saved = accounts
                keptByAnEarlierVersion()
                keptByAnEarlierVersion(confirmed = true)
                meIs(linkedTo = null)
                assertForgotten(alice)
            }
        }

    @Test
    fun `an earlier sign-in isn't the only saved account's when its user is somebody who has signed out`() =
        runTest {
            saved = listOf(bob)
            keptByAnEarlierVersion()
            keptByAnEarlierVersion(confirmed = true)
            meIs(linkedTo = alice.userId)
            assertForgotten(bob)
        }

    @Test
    fun `an earlier sign-in is forgotten when its user is on two saved servers, or can't be read`() =
        runTest {
            saved = listOf(alice, JellyfinAccount("https://another.test", alice.userId))
            keptByAnEarlierVersion()
            meIs(linkedTo = alice.userId)
            assertForgotten(alice)

            saved = listOf(alice)
            for (status in listOf(401, 502)) {
                keptByAnEarlierVersion()
                meIs(linkedTo = alice.userId, status = status)
                assertForgotten(alice)
            }
        }

    @Test
    fun `with nobody saved an earlier sign-in is gone before anybody signs in`() =
        runTest {
            saved = emptyList()
            keptByAnEarlierVersion()
            meIs(linkedTo = alice.userId)
            session.restore()
            assertNothingShared()
            assertTrue(cookies.values.isEmpty())
            assertTrue("nobody's sign-in is used to ask", stub.requests.isEmpty())

            saved = listOf(alice)
            assertForgotten(alice)
        }

    @Test
    fun `a move that is cut off leaves nothing for the next start`() =
        runTest {
            saved = listOf(alice)
            keptByAnEarlierVersion()
            meIs(linkedTo = alice.userId)
            session.useAccount(alice)
            var left: List<String>? = null
            // The app ends here: what the next start finds is what is stored now.
            meanwhile = "/api/v1/auth/me" to {
                assertNothingShared()
                left = cookies.values.keys.toList()
            }
            session.restore()
            assertEquals(emptyList<String>(), left)
            assertEquals("not cut off, it arrives", "Alice", session.user?.name)
        }

    @Test
    fun `switching while an earlier sign-in is being moved doesn't lose it or give it to the next one`() =
        runTest {
            keptByAnEarlierVersion()
            meIs(linkedTo = alice.userId)
            session.useAccount(alice)
            lateinit var restoring: Job
            meanwhile = "/api/v1/auth/me" to {
                session.useAccount(bob)
                restoring.cancel()
            }
            restoring = launch { session.restore() }
            restoring.join()
            session.restore()
            assertNobody()

            session.useAccount(alice)
            session.restore()
            assertEquals("Alice", session.user?.name)
        }

    @Test
    fun `an earlier yes to an address the server sets moves with the sign-in`() =
        runTest {
            keptByAnEarlierVersion(confirmed = true)
            meIs(linkedTo = alice.userId)
            session.useAccount(alice)
            session.syncServerSetAddress { server }
            assertEquals("Alice", session.user?.name)
            assertNull(session.addressNeedingConfirmation())

            session.useAccount(bob)
            session.syncServerSetAddress { server }
            assertNobody()
            assertEquals(server, session.addressNeedingConfirmation())
            assertNothingShared()
        }

    @Test
    fun `an address without its sign-in is there for the one signed in, who can agree by entering it`() =
        runTest {
            saved = listOf(alice)
            keptByAnEarlierVersion()
            meIs(linkedTo = null)
            session.useAccount(alice)
            session.restore()
            assertNobody()
            assertEquals(server, session.serverUrl.value)

            session.syncServerSetAddress { server }
            assertEquals(server, session.addressNeedingConfirmation())
            session.syncServerSetAddress { null }
            assertTrue(session.setServerAddress(server))
            session.syncServerSetAddress { server }
            assertNull("typed by themselves now", session.addressNeedingConfirmation())
        }

    @Test
    fun `a sign-in made since the update is not replaced by an earlier one`() =
        runTest {
            aliceSignsIn()
            val own = SeerrSession.cookieKey(alice, server)
            cookies.save("connect.sid=newer", own)
            keptByAnEarlierVersion()
            stub.reset()
            meIs(linkedTo = alice.userId)
            val relaunched = session()
            relaunched.useAccount(alice)
            relaunched.restore()
            assertEquals("connect.sid=newer", cookies.get(own))
            assertNothingShared()
        }
}

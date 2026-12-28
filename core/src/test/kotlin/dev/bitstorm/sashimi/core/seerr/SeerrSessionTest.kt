package dev.bitstorm.sashimi.core.seerr

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of sashimi-apple SeerrSessionTests: signing in to Seerr and staying signed in. */
class SeerrSessionTest {
    private val stub = SeerrStub()
    private val cookies = MemoryTokenStore()
    private val settings = MemorySeerrSettings()
    private val cookieKey = SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, SeerrFixtures.SERVER)

    private fun session() = SeerrFixtures.session(stub, cookies, settings)

    private fun signInReply(user: String = SeerrFixtures.user()) =
        stub.on("POST", "/api/v1/auth/local", body = user, headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE))

    @Test
    fun `a new install has no server and is not set up`() {
        val session = SeerrSession(settings, cookies).also { it.useAccount(SeerrFixtures.ACCOUNT) }
        assertEquals(SeerrAuthState.NotConfigured, session.state.value)
        assertFalse(session.isActive)
        assertNull(session.client)
        assertNull("no server is assumed", session.serverUrl.value)
        assertFalse(session.hasServer)
        assertFalse(session.state.value.showsRequestsEntry)
    }

    @Test
    fun `a saved server address survives a relaunch`() {
        settings.putString(SeerrSession.accountKey(SeerrSession.KEY_SERVER, SeerrFixtures.ACCOUNT), "https://requests.example.com/")
        val session = SeerrSession(settings, cookies).also { it.useAccount(SeerrFixtures.ACCOUNT) }
        assertEquals("https://requests.example.com", session.serverUrl.value)
        assertTrue(session.hasServer)
    }

    @Test
    fun `an address entered on a fresh install is saved for next launch`() {
        assertTrue(SeerrSession(settings, cookies).also { it.useAccount(SeerrFixtures.ACCOUNT) }.setServerAddress("requests.example.com"))
        assertEquals(
            "https://requests.example.com",
            SeerrSession(settings, cookies).also { it.useAccount(SeerrFixtures.ACCOUNT) }.serverUrl.value,
        )
    }

    @Test
    fun `an invalid address leaves a fresh install without a server`() {
        val session = SeerrSession(settings, cookies).also { it.useAccount(SeerrFixtures.ACCOUNT) }
        assertFalse(session.setServerAddress("   "))
        assertFalse(session.setServerAddress("ftp://example.com"))
        assertNull(session.serverUrl.value)
        assertNull(settings.getString(SeerrSession.accountKey(SeerrSession.KEY_SERVER, SeerrFixtures.ACCOUNT)))
    }

    private fun sessionWithoutServer() =
        SeerrSession(
            settings = settings,
            cookies = cookies,
            pollIntervalMillis = 0,
            clientFactory = { url, cookie -> SeerrClient(url, cookie, stub.http) },
            plexFactory = { PlexPinClient(it, "1.0", stub.http) },
        ).also { it.useAccount(SeerrFixtures.ACCOUNT) }

    @Test
    fun `sign-in is refused without a server and never touches the network`() =
        runTest {
            signInReply()
            stub.on("POST", "/api/v2/pins", body = """{"id":42,"code":"ABCD"}""")
            val session = sessionWithoutServer()
            session.signInLocal("mom@example.com", "pw")
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertFalse(session.isActive)
            assertNotNull("the person is told why", session.errorMessage.value)
            assertNull("Plex sign-in is gated too", session.beginPlexSignIn())
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            session.restore()
            session.refreshPublicSettings()
            assertTrue("no Seerr or Plex calls without an address", stub.requests.isEmpty())
            assertFalse(session.state.value.showsRequestsEntry)
        }

    @Test
    fun `local sign-in stores the cookie under the server and signs in`() =
        runTest {
            signInReply(SeerrFixtures.user(3, "guest"))
            val session = session()
            session.signInLocal("guest@example.com", "pw")
            assertEquals(SeerrAuthState.SignedIn(SeerrUser(id = 3, displayName = "guest", email = "mom@example.com")), session.state.value)
            assertTrue(session.isActive)
            assertNotNull(session.client)
            assertEquals(SeerrFixtures.SESSION_COOKIE, cookies.get(cookieKey))
            assertFalse("the cookie never goes in plain prefs", settings.strings.values.any { it.contains("connect.sid") })
        }

    @Test
    fun `a failed sign-in stays signed out with a message`() =
        runTest {
            stub.on("POST", "/api/v1/auth/local", status = 403, body = """{"message":"Access denied."}""")
            val session = session()
            session.signInLocal("guest@example.com", "nope")
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertEquals(SeerrMessage.Failed(SeerrError.InvalidCredentials), session.errorMessage.value)
            assertTrue(cookies.values.isEmpty())
        }

    @Test
    fun `plex sign-in shows the code, then signs in once linked`() =
        runTest {
            stub.on("POST", "/api/v2/pins", status = 201, body = """{"id":42,"code":"K7QF"}""")
            stub.on("GET", "/api/v2/pins/42", body = """{"id":42,"code":"K7QF","authToken":null}""")
            stub.on("GET", "/api/v2/pins/42", body = """{"id":42,"code":"K7QF","authToken":"plex-token"}""")
            stub.on("POST", "/api/v1/auth/plex", body = SeerrFixtures.user(), headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE))
            val session = session()

            val pin = session.beginPlexSignIn(strong = true)
            assertEquals(SeerrAuthState.AwaitingPlex("K7QF"), session.state.value)
            assertEquals("true", stub.requests("POST", "/api/v2/pins").single().query("strong"))

            session.completePlexSignIn(pin!!)

            assertEquals(
                7,
                session.state.value.user
                    ?.id,
            )
            assertEquals(2, stub.requests("GET", "/api/v2/pins/42").size)
            assertEquals(
                "plex-token",
                stub
                    .requests("POST", "/api/v1/auth/plex")
                    .single()
                    .json!!["authToken"]!!
                    .jsonPrimitive.content,
            )
            assertEquals(SeerrFixtures.SESSION_COOKIE, cookies.get(cookieKey))
            assertFalse(
                "the Plex token is never stored",
                cookies.values.values.any { it.contains("plex-token") } || settings.strings.values.contains("plex-token"),
            )
        }

    @Test
    fun `the plex client id is stable per install`() =
        runTest {
            stub.on("POST", "/api/v2/pins", status = 201, body = """{"id":42,"code":"K7QF"}""")
            val session = session()
            session.beginPlexSignIn()
            session.beginPlexSignIn()
            val ids = stub.requests("POST", "/api/v2/pins").map { it.headers["X-Plex-Client-Identifier"] }
            assertEquals(1, ids.toSet().size)
            assertTrue(session.plexWebSignInUrl(PlexPin(42, "K7QF")).contains("clientID=${ids.first()}"))
        }

    @Test
    fun `cancelling plex sign-in goes back to signed out and stops polling`() =
        runTest {
            stub.on("POST", "/api/v2/pins", status = 201, body = """{"id":42,"code":"K7QF"}""")
            val session = session()
            val pin = session.beginPlexSignIn()!!
            session.cancelPlexSignIn()
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            session.completePlexSignIn(pin)
            assertTrue(stub.requests("GET", "/api/v2/pins/42").isEmpty())
        }

    @Test
    fun `restore with a stored cookie checks it with the server`() =
        runTest {
            cookies.save(SeerrFixtures.SESSION_COOKIE, cookieKey)
            stub.on("GET", "/api/v1/auth/me", body = SeerrFixtures.user())
            stub.on("GET", "/api/v1/settings/public", body = """{"applicationTitle":"Movie Night","partialRequestsEnabled":false}""")
            val session = session()
            session.restore()
            assertEquals(
                "mom",
                session.state.value.user
                    ?.name,
            )
            assertEquals("Movie Night", session.applicationTitle.value)
            assertFalse(session.partialRequestsEnabled)
        }

    @Test
    fun `restore without an account never contacts the server`() =
        runTest {
            val session = session()
            session.restore()
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertTrue("installs that never set up requests stay off the network", stub.requests.isEmpty())
        }

    @Test
    fun `restore with an expired cookie asks to sign in again`() =
        runTest {
            cookies.save(SeerrFixtures.SESSION_COOKIE, cookieKey)
            stub.on("GET", "/api/v1/auth/me", status = 401, body = "{}")
            val session = session()
            session.restore()
            assertEquals(SeerrAuthState.Expired, session.state.value)
            assertFalse(session.isActive)
            assertTrue("the page stays so it can say so", session.state.value.showsRequestsEntry)
            assertNull("a dead cookie is dropped", cookies.get(cookieKey))
        }

    @Test
    fun `restore offline shows the account of the server being restored, not the last one signed in`() =
        runTest {
            // Server A: an admin who can manage requests.
            signInReply("""{"id":1,"displayName":"owner","permissions":2}""")
            session().signInLocal("a@example.com", "pw")
            // Server B (another Jellyfin server sets another address): a plain user.
            val other = "https://other-seerr.test"
            settings.putString(SeerrSession.accountKey(SeerrSession.KEY_SERVER, SeerrFixtures.ACCOUNT), other)
            signInReply("""{"id":9,"displayName":"guest","permissions":0}""")
            SeerrSession(settings, cookies, clientFactory = {
                url,
                cookie,
                ->
                SeerrClient(url, cookie, stub.http)
            })
                .also { it.useAccount(SeerrFixtures.ACCOUNT) }
                .signInLocal("b@example.com", "pw")
            assertNotNull(cookies.get(SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, other)))

            // Back on A while it is unreachable: A's cookie is still stored.
            stub.reset()
            stub.on("GET", "/api/v1/auth/me", status = 502, body = "Bad gateway")
            val relaunched = session()
            relaunched.restore()

            assertEquals(
                1,
                relaunched.state.value.user
                    ?.id,
            )
            assertTrue(relaunched.permissions.canManageRequests)
        }

    @Test
    fun `restore offline keeps the last known account and its permissions`() =
        runTest {
            signInReply("""{"id":1,"displayName":"owner","permissions":2}""")
            session().signInLocal("a@example.com", "pw")
            stub.reset()
            stub.on("GET", "/api/v1/auth/me", status = 502, body = "Bad gateway")

            val relaunched = session()
            relaunched.restore()

            assertEquals(
                "a server hiccup is not a sign-out",
                1,
                relaunched.state.value.user
                    ?.id,
            )
            assertEquals(
                2,
                relaunched.state.value.user
                    ?.permissions,
            )
            assertTrue(relaunched.permissions.canManageRequests)
        }

    @Test
    fun `an unauthorized answer later is checked and falls back to expired`() =
        runTest {
            signInReply()
            stub.on("GET", "/api/v1/auth/me", status = 403, body = "{}")
            val session = session()
            session.signInLocal("mom@example.com", "pw")
            session.handle(SeerrError.Unauthorized)
            assertEquals(SeerrAuthState.Expired, session.state.value)
        }

    @Test
    fun `an unauthorized answer with a still good session stays signed in`() =
        runTest {
            signInReply()
            stub.on("GET", "/api/v1/auth/me", body = SeerrFixtures.user())
            val session = session()
            session.signInLocal("mom@example.com", "pw")
            session.handle(SeerrError.Unauthorized)
            assertTrue("e.g. a 401 for cancelling a request that is no longer pending", session.isActive)
        }

    @Test
    fun `other errors never sign out`() =
        runTest {
            signInReply()
            val session = session()
            session.signInLocal("mom@example.com", "pw")
            session.handle(SeerrError.Server(500, null))
            session.handle(SeerrError.Network(SeerrError.Problem.UNREACHABLE))
            assertTrue(session.isActive)
            assertTrue(stub.requests("GET", "/api/v1/auth/me").isEmpty())
        }

    @Test
    fun `sign out tells the server and forgets the cookie`() =
        runTest {
            signInReply()
            stub.on("POST", "/api/v1/auth/logout", body = """{"status":"ok"}""")
            val session = session()
            session.signInLocal("mom@example.com", "pw")
            session.signOut()
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertNull(session.client)
            assertNull(cookies.get(cookieKey))
            assertEquals(SeerrFixtures.SESSION_COOKIE, stub.requests("POST", "/api/v1/auth/logout").single().headers["Cookie"])
        }

    @Test
    fun `the server can only change while signed out`() =
        runTest {
            signInReply()
            val session = session()
            session.signInLocal("mom@example.com", "pw")
            assertFalse(session.setServerAddress("other.example.com"))
            assertEquals(SeerrFixtures.SERVER, session.serverUrl.value)
        }

    @Test
    fun `cookies are scoped per server`() {
        assertNotEquals(
            SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, "https://requests.example.com"),
            SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, "http://192.168.1.10:5055"),
        )
    }

    // MARK: - Requests address set by the server (watchlist v2 §4)

    private val serverSet = "https://requests.server-set.test"

    @Test
    fun `an address the server sets wins, locked, and the device's own is kept for later`() =
        runTest {
            val session = session()
            session.syncServerSetAddress { "$serverSet/" }
            assertEquals(serverSet, session.serverUrl.value)
            assertTrue(session.isServerSet)
            assertEquals(serverSet, session.serverSetUrl.value)
            assertEquals(
                "the device's own stays stored",
                SeerrFixtures.SERVER,
                settings.getString(SeerrSession.accountKey(SeerrSession.KEY_SERVER, SeerrFixtures.ACCOUNT)),
            )
            session.syncServerSetAddress { null }
            assertFalse(session.isServerSet)
            assertEquals("cleared on the server: the device's own comes back", SeerrFixtures.SERVER, session.serverUrl.value)
        }

    @Test
    fun `an invalid server-set address counts as none`() =
        runTest {
            val session = session()
            session.syncServerSetAddress { "ftp://nope" }
            assertFalse(session.isServerSet)
            assertEquals(SeerrFixtures.SERVER, session.serverUrl.value)
        }

    @Test
    fun `typing an address while the server sets one only stores it`() =
        runTest {
            val session = sessionWithoutServer()
            session.syncServerSetAddress { serverSet }
            assertTrue(session.setServerAddress("typed.example.com"))
            assertEquals(serverSet, session.serverUrl.value)
            assertEquals(
                "https://typed.example.com",
                settings.getString(SeerrSession.accountKey(SeerrSession.KEY_SERVER, SeerrFixtures.ACCOUNT)),
            )
            session.syncServerSetAddress { null }
            assertEquals("https://typed.example.com", session.serverUrl.value)
        }

    @Test
    fun `switching to the server's address drops a session from the device's own server`() =
        runTest {
            val session = SeerrFixtures.signedIn(stub, cookies = cookies, settings = settings)
            assertTrue(session.isActive)
            session.syncServerSetAddress { serverSet }
            assertFalse("that sign-in belonged to the other server", session.isActive)
            assertNull(session.client)
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertNotNull("the old server's cookie is kept for if it comes back", cookies.get(cookieKey))
        }

    @Test
    fun `switching to the server's address restores this device's sign-in there`() =
        runTest {
            cookies.save(SeerrFixtures.SESSION_COOKIE, SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, serverSet))
            stub.on("GET", "/api/v1/auth/me", body = SeerrFixtures.user(9, "chad"))
            val session = session()
            session.syncServerSetAddress { serverSet }
            assertTrue(session.isActive)
            assertEquals(9, session.user?.id)
            assertTrue(stub.requests("GET", "/api/v1/auth/me").all { it.url.host == "requests.server-set.test" })
        }

    @Test
    fun `the same server-set address again changes nothing`() =
        runTest {
            val session = SeerrFixtures.signedIn(stub, cookies = cookies, settings = settings)
            session.syncServerSetAddress { SeerrFixtures.SERVER }
            assertTrue("same address as the device's own: the session stays", session.isActive)
            session.syncServerSetAddress { SeerrFixtures.SERVER }
            assertTrue(session.isActive)
            assertTrue(stub.requests.isEmpty())
        }

    @Test
    fun `a failed read of the server's address counts as none`() =
        runTest {
            val session = session()
            session.syncServerSetAddress { serverSet }
            assertTrue(session.isServerSet)
            session.syncServerSetAddress { error("offline") }
            assertFalse(session.isServerSet)
            assertEquals(SeerrFixtures.SERVER, session.serverUrl.value)
        }

    // MARK: - A server-set address must not silently receive credentials

    @Test
    fun `a plain http server-set address on the internet is refused`() =
        runTest {
            val session = session()
            session.syncServerSetAddress { "http://requests.example.com" }
            assertFalse(session.isServerSet)
            assertTrue(session.serverSetRefused.value)
            assertEquals("the device's own address stays in use", SeerrFixtures.SERVER, session.serverUrl.value)
            session.syncServerSetAddress { serverSet }
            assertFalse("an https address clears the notice", session.serverSetRefused.value)
        }

    @Test
    fun `a plain http server-set address on the local network is used`() =
        runTest {
            val session = session()
            session.syncServerSetAddress { "http://192.168.1.20:5055" }
            assertTrue(session.isServerSet)
            assertFalse(session.serverSetRefused.value)
            assertEquals("http://192.168.1.20:5055", session.serverUrl.value)
        }

    @Test
    fun `sign-in to a server-set address waits for the viewer's yes`() =
        runTest {
            signInReply()
            stub.on("POST", "/api/v2/pins", status = 201, body = """{"id":42,"code":"ABCD"}""")
            val session = sessionWithoutServer()
            session.syncServerSetAddress { serverSet }
            assertEquals(serverSet, session.addressNeedingConfirmation())
            session.signInLocal("mom@example.com", "pw")
            assertFalse(session.isActive)
            assertNotNull("the person is told why", session.errorMessage.value)
            assertNull("Plex sign-in is gated too", session.beginPlexSignIn())
            assertTrue("nothing was sent before the yes", stub.requests.isEmpty())

            session.confirmServerSetAddress(serverSet)
            assertNull(session.addressNeedingConfirmation())
            session.signInLocal("mom@example.com", "pw")
            assertTrue(session.isActive)
        }

    @Test
    fun `the yes is remembered per address`() =
        runTest {
            val first = sessionWithoutServer()
            first.syncServerSetAddress { serverSet }
            first.confirmServerSetAddress(serverSet)
            val relaunched = sessionWithoutServer()
            relaunched.syncServerSetAddress { serverSet }
            assertNull("asked once per address", relaunched.addressNeedingConfirmation())
            relaunched.syncServerSetAddress { "https://requests.elsewhere.test" }
            assertEquals("https://requests.elsewhere.test", relaunched.addressNeedingConfirmation())
        }

    @Test
    fun `an address the viewer typed needs no confirmation`() =
        runTest {
            val session = session()
            assertNull(session.addressNeedingConfirmation())
            session.syncServerSetAddress { SeerrFixtures.SERVER }
            assertTrue(session.isServerSet)
            assertNull("the server suggests what they typed themselves", session.addressNeedingConfirmation())
        }

    @Test
    fun `an address with a newline or control character is rejected and never confirmed`() =
        runTest {
            val injected = "https://requests.example.com\nhttps://evil.example.com"
            assertNull(SeerrSession.normalizedServerUrl(injected))
            assertNull(SeerrSession.canonicalServerSetUrl(injected))
            assertNull(SeerrSession.normalizedServerUrl("https://requests.example.com/\u0000x"))
            assertNull(SeerrSession.normalizedServerUrl("https://requests.example.com /x"))

            val session = sessionWithoutServer()
            session.syncServerSetAddress { injected }
            assertFalse("counts as none", session.isServerSet)
            session.confirmServerSetAddress(injected)
            val relaunched = sessionWithoutServer()
            relaunched.syncServerSetAddress { "https://evil.example.com" }
            assertEquals("nothing was confirmed", "https://evil.example.com", relaunched.addressNeedingConfirmation())
            relaunched.syncServerSetAddress { "https://requests.example.com" }
            assertEquals("https://requests.example.com", relaunched.addressNeedingConfirmation())
        }

    @Test
    fun `the confirmed set is stored as a list that can't be split`() {
        val stored = SeerrSession.writeConfirmed(setOf("https://a.example.com", "https://b.example.com/seerr"))
        assertEquals(setOf("https://a.example.com", "https://b.example.com/seerr"), SeerrSession.readConfirmed(stored))
        // A tampered or old-format value: entries that aren't canonical addresses are dropped.
        assertTrue(SeerrSession.readConfirmed("https://a.example.com\nhttps://evil.example.com").isEmpty())
        assertEquals(emptySet<String>(), SeerrSession.readConfirmed("[\"https://a.example.com\\nhttps://evil.example.com\"]"))
    }

    @Test
    fun `addresses are rebuilt canonically`() {
        assertEquals("https://requests.example.com", SeerrSession.canonicalServerSetUrl("Requests.Example.com/"))
        assertEquals("http://10.0.0.5:5055/seerr", SeerrSession.canonicalServerSetUrl("HTTP://user@10.0.0.5:5055/seerr/?q=1#f"))
        assertEquals("requests.example.com", SeerrSession.displayHost("https://requests.example.com:443/x"))
    }

    @Test
    fun `plain http is set by the server only for private literals and local names`() {
        val allowed =
            listOf(
                "http://10.1.2.3:5055",
                "http://172.20.0.4",
                "http://192.168.1.20:5055/seerr",
                "http://127.0.0.1:5055",
                "http://[::1]:5055",
                "http://[fe80::1]",
                "http://[fd12:3456::1]",
                "http://seerr.local:5055",
                "https://requests.example.com",
                "requests.example.com",
            )
        val refused =
            listOf(
                "http://requests.example.com",
                "http://2130706433",
                "http://0x7f000001",
                "http://seerr",
                "http://user@evil.example",
                "https://user@requests.example.com",
                "http://user@192.168.1.5",
                "http://192.168.1.5.evil.example",
                "http://172.32.0.1",
                "http://169.254.1.1",
                "http://8.8.8.8",
                "http://[2001:db8::1]",
                "http://010.0.0.1",
                "http://0177.0.0.1",
                "http://192.168.01.5",
            )
        allowed.forEach { assertTrue(it, SeerrSession.isAcceptableServerSet(it)) }
        refused.forEach { assertFalse(it, SeerrSession.isAcceptableServerSet(it)) }
    }

    @Test
    fun `a yes for an address the server has since changed confirms nothing`() =
        runTest {
            val session = sessionWithoutServer()
            session.syncServerSetAddress { serverSet }
            val shown = session.addressNeedingConfirmation()!!
            session.syncServerSetAddress { "https://requests.elsewhere.test" }
            assertFalse(session.confirmServerSetAddress(shown))
            assertEquals("https://requests.elsewhere.test", session.addressNeedingConfirmation())
            session.syncServerSetAddress { serverSet }
            assertEquals("the old yes was not recorded either", serverSet, session.addressNeedingConfirmation())
        }

    @Test
    fun `a sign-in is refused when the address changed between the question and the tap`() =
        runTest {
            signInReply()
            val session = session()
            val shown = session.serverUrl.value
            // The server sets an address the person already confirmed once, between showing and tapping.
            settings.putString(
                SeerrSession.accountKey(SeerrSession.KEY_CONFIRMED_SERVER_SET, SeerrFixtures.ACCOUNT),
                SeerrSession.writeConfirmed(setOf(serverSet)),
            )
            val relaunched = session()
            relaunched.syncServerSetAddress { serverSet }
            relaunched.signInLocal("mom@example.com", "pw", expectedServer = shown)
            assertFalse(relaunched.isActive)
            assertNotNull(relaunched.errorMessage.value)
            assertNull(relaunched.beginPlexSignIn(expectedServer = shown))
            assertTrue("nothing was sent", stub.requests.isEmpty())
        }

    @Test
    fun `a plex token only goes to the address sign-in began with`() =
        runTest {
            stub.on("POST", "/api/v2/pins", status = 201, body = """{"id":42,"code":"ABCD"}""")
            stub.on("GET", "/api/v2/pins/42", body = """{"id":42,"code":"ABCD","authToken":"plex-token"}""")
            stub.on("POST", "/api/v1/auth/plex", body = SeerrFixtures.user(), headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE))
            val session = session()
            val pin = session.beginPlexSignIn()!!
            // While Plex's page is open the person retypes the address.
            assertTrue(session.setServerAddress("https://other.example.com"))
            session.completePlexSignIn(pin)
            assertFalse(session.isActive)
            assertTrue(stub.requests("POST", "/api/v1/auth/plex").isEmpty())
        }

    @Test
    fun `an address that changes while plex sign-in is starting gets no token`() =
        runTest {
            stub.on("POST", "/api/v2/pins", status = 201, body = """{"id":42,"code":"ABCD"}""")
            stub.on("GET", "/api/v2/pins/42", body = """{"id":42,"code":"ABCD","authToken":"plex-token"}""")
            stub.on("POST", "/api/v1/auth/plex", body = SeerrFixtures.user(), headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE))
            lateinit var session: SeerrSession
            // The address changes while begin() is waiting on Plex.
            val switching =
                okhttp3.OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        if (chain.request().url.encodedPath == "/api/v2/pins") session.setServerAddress("https://other.example.com")
                        chain.proceed(chain.request())
                    }.addInterceptor(stub)
                    .build()
            session =
                SeerrSession(
                    settings = settings,
                    cookies = cookies,
                    pollIntervalMillis = 0,
                    clientFactory = { url, cookie -> SeerrClient(url, cookie, stub.http) },
                    plexFactory = { PlexPinClient(it, "1.0", switching) },
                ).also(SeerrFixtures::open)
            assertNull(session.beginPlexSignIn(expectedServer = SeerrFixtures.SERVER))
            assertNotNull(session.errorMessage.value)
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertTrue(stub.requests("POST", "/api/v1/auth/plex").isEmpty())
        }

    @Test
    fun `a saved address with an underscore host survives the upgrade`() {
        settings.putString(SeerrSession.accountKey(SeerrSession.KEY_SERVER, SeerrFixtures.ACCOUNT), "http://seerr_app:5055")
        val session = SeerrSession(settings, cookies).also { it.useAccount(SeerrFixtures.ACCOUNT) }
        assertEquals("http://seerr_app:5055", session.serverUrl.value)
        assertNull("nothing to complain about", session.errorMessage.value)
        // Typing it works too: only server-set addresses get the strict check.
        assertEquals("http://seerr_app:5055", SeerrSession.normalizedServerUrl("http://seerr_app:5055/"))
        assertNull(SeerrSession.canonicalServerSetUrl("http://seerr_app:5055"))
    }

    @Test
    fun `a saved address that can't be used is kept, reported, and sign-in errors instead of crashing`() =
        runTest {
            settings.putString(SeerrSession.accountKey(SeerrSession.KEY_SERVER, SeerrFixtures.ACCOUNT), "http://seerr.example.com:70000")
            val session =
                SeerrSession(
                    settings = settings,
                    cookies = cookies,
                    pollIntervalMillis = 0,
                    // Like Retrofit's baseUrl: an address OkHttp can't parse throws while the client is built.
                    clientFactory = { url, cookie ->
                        require(url.toHttpUrlOrNull() != null) { "Invalid URL: $url" }
                        SeerrClient(url, cookie, stub.http)
                    },
                    plexFactory = { PlexPinClient(it, "1.0", stub.http) },
                ).also { it.useAccount(SeerrFixtures.ACCOUNT) }
            assertEquals("never silently dropped", "http://seerr.example.com:70000", session.serverUrl.value)
            assertNotNull(session.errorMessage.value)
            session.signInLocal("mom@example.com", "pw")
            assertFalse(session.isActive)
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertNotNull(session.errorMessage.value)
            assertNull("a typed bad port is refused up front", SeerrSession.normalizedServerUrl("seerr.example.com:70000"))
        }
}

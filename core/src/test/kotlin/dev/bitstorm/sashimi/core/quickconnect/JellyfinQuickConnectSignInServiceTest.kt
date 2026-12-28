package dev.bitstorm.sashimi.core.quickconnect

import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.SignInFailure
import dev.bitstorm.sashimi.core.network.signInFailure
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

private const val HOME = "http://home.local"
private const val CANDIDATE = "http://candidate.local"
private const val PENDING =
    """{"Authenticated":false,"Secret":"abc123","Code":"482917","DeviceId":"d","DateAdded":"2026-10-29T12:00:00Z"}"""

/** Answers from a "METHOD host/path" -> (status, body) table and records each request. */
private class TwoServers : Interceptor {
    val routes = mutableMapOf<String, Pair<Int, String>>()
    val requests = mutableListOf<Request>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        requests += request
        val (status, body) = routes["${request.method} ${request.url.host}${request.url.encodedPath}"] ?: (404 to "")
        return Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("stub")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }
}

private class MemoryServers : ServerStore {
    var servers = listOf(ServerConfig("a", "Home", HOME, "Alice", "user-a"))
    var active: String? = "a"

    override fun loadServers() = servers

    override fun saveServers(servers: List<ServerConfig>) {
        this.servers = servers
    }

    override fun getActiveServerId() = active

    override fun setActiveServerId(id: String?) {
        active = id
    }
}

private class MemoryTokens : TokenStore {
    val tokens = mutableMapOf("accessToken.a" to "home-token")

    override fun get(key: String) = tokens[key]

    override fun save(
        value: String,
        key: String,
    ): Boolean {
        tokens[key] = value
        return true
    }

    override fun delete(key: String) {
        tokens.remove(key)
    }
}

/** The live service, over the real client and session manager, adding a server while signed in to another. */
class JellyfinQuickConnectSignInServiceTest {
    private val stub = TwoServers()
    private val servers = MemoryServers()
    private val tokens = MemoryTokens()
    private val client = JellyfinClient(deviceId = "test", httpClient = OkHttpClient.Builder().addInterceptor(stub).build())

    private var devices = 0
    private var now = 0L

    private suspend fun TestScope.signedInAtHome(): Pair<SessionManager, QuickConnectSignInService> {
        val session =
            SessionManager(client, servers, tokens, backgroundScope, EmptyCoroutineContext, idGenerator = {
                "b"
            }, newDeviceId = { "device-${devices++}" }, nowMillis = { now })
        session.restoreSession()
        return session to JellyfinQuickConnectSignInService(client, session)
    }

    private val pending = PendingQuickConnect("asked-with", QuickConnectRequest(secret = "abc123", code = "482917"))

    private fun deviceIdOf(request: Request) =
        Regex("DeviceId=\"([^\"]*)\"").find(request.header("Authorization").orEmpty())!!.groupValues[1]

    /** [call] is "METHOD /path" on the candidate server. */
    private fun route(
        call: String,
        status: Int,
        body: String = "",
    ) {
        stub.routes[call.replace(" ", " candidate.local")] = status to body
    }

    private suspend fun failureOf(block: suspend () -> Unit): Throwable? = runCatching { block() }.exceptionOrNull()

    @Test
    fun `asking for a code sends no token, and the live session keeps its server`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("GET /QuickConnect/Enabled", 200, "true")
            route("POST /QuickConnect/Initiate", 200, PENDING)
            route("GET /QuickConnect/Connect", 200, PENDING)

            assertTrue(service.isEnabled(CANDIDATE))
            val request = service.initiate(CANDIDATE)
            assertFalse(service.isApproved(CANDIDATE, request))

            assertEquals("482917", request.request.code)
            assertEquals(
                "the code belongs to the id that asks for it",
                listOf("test", "device-0", "device-0"),
                stub.requests.map(::deviceIdOf),
            )
            assertEquals(listOf("GET", "POST", "GET"), stub.requests.map { it.method })
            assertEquals(
                "abc123",
                stub.requests
                    .last()
                    .url
                    .queryParameter("secret"),
            )
            assertTrue(stub.requests.none { it.header("Authorization").orEmpty().contains("Token=") })
            assertEquals(HOME, client.currentServerUrl)
            assertTrue(
                client
                    .connection()
                    ?.authorization
                    .orEmpty()
                    .contains("home-token"),
            )
        }

    @Test
    fun `an approved request is saved and made active like a password sign-in`() =
        runTest {
            val (session, service) = signedInAtHome()
            route(
                "POST /Users/AuthenticateWithQuickConnect",
                200,
                """{"User":{"Id":"user-b","Name":"Bob"},"AccessToken":"new-token"}""",
            )
            route("GET /System/Info/Public", 200, """{"ServerName":"Candidate"}""")

            service.signIn(CANDIDATE, pending)

            val exchange = stub.requests.first()
            assertEquals("POST", exchange.method)
            assertEquals("""{"Secret":"abc123"}""", Buffer().also { exchange.body?.writeTo(it) }.readUtf8())
            assertEquals("b", session.activeServerId.value)
            assertEquals(ServerConfig("b", "Candidate", CANDIDATE, "Bob", "user-b"), servers.servers.last())
            assertEquals("asked-with", deviceIdOf(exchange))
            assertEquals("new-token", tokens.get("accessToken.b"))
            assertEquals("asked-with", tokens.get("deviceId.b"))
            assertFalse("the secret is never stored", tokens.tokens.values.contains("abc123"))
        }

    /** Counted from the last call. */
    private fun QuickConnectSignInService.showCodeFor(millis: Long) {
        onCodeShown(true)
        now += millis
        onCodeShown(false)
        // Once its page is closed it doesn't count.
        now += 60_000
    }

    @Test
    fun `after a code that was there for thirty seconds, the next for that server is asked for as this install`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("POST /QuickConnect/Initiate", 200, PENDING)
            stub.routes["POST home.local/QuickConnect/Initiate"] = 200 to PENDING
            route("GET /QuickConnect/Connect", 200, PENDING)

            val first = service.initiate(CANDIDATE)
            service.showCodeFor(10_000)
            assertFalse(service.isApproved(CANDIDATE, first))
            service.showCodeFor(19_999)
            assertEquals("a moment short", "device-1", service.initiate(CANDIDATE).deviceId)

            service.showCodeFor(10_000)
            service.showCodeFor(20_000)
            val second = service.initiate(CANDIDATE)
            assertEquals("test", second.deviceId)
            service.isApproved(CANDIDATE, second)
            assertEquals("test", deviceIdOf(stub.requests.last()))
            service.showCodeFor(5_000)
            assertEquals("each code for itself", "device-2", service.initiate(CANDIDATE).deviceId)

            service.showCodeFor(30_000)
            assertEquals("another server", "device-3", service.initiate(HOME).deviceId)

            service.initiate(CANDIDATE) // device-4
            service.onCodeShown(true)
            now += 30_000
            assertEquals("its page is still open", "test", service.initiate(CANDIDATE).deviceId)
        }

    @Test
    fun `an expired code counts however short it was seen, an approved one and any sign-in start afresh`() =
        runTest {
            val (session, service) = signedInAtHome()
            route("POST /QuickConnect/Initiate", 200, PENDING)
            route("POST /Users/AuthenticateByName", 200, """{"User":{"Id":"user-b","Name":"Bob"},"AccessToken":"new-token"}""")

            val first = service.initiate(CANDIDATE)
            route("GET /QuickConnect/Connect", 404)
            assertEquals(QuickConnectError.Expired, failureOf { service.isApproved(CANDIDATE, first) })
            val second = service.initiate(CANDIDATE)
            assertEquals("test", second.deviceId)

            service.showCodeFor(30_000)
            route("GET /QuickConnect/Connect", 200, PENDING.replace("false", "true"))
            assertTrue(service.isApproved(CANDIDATE, second))
            assertEquals("approved, whatever comes of it", "device-1", service.initiate(CANDIDATE).deviceId)

            service.showCodeFor(30_000)
            session.login(CANDIDATE, "bob", "pw") // with device-2
            assertEquals("signed in with a password", "device-3", service.initiate(CANDIDATE).deviceId)
        }

    @Test
    fun `a 403 is about the account once there is one, and before that Quick Connect is off`() =
        runTest {
            val (session, service) = signedInAtHome()
            route("POST /QuickConnect/Initiate", 403)
            route("GET /QuickConnect/Connect", 403)
            route("POST /Users/AuthenticateWithQuickConnect", 403)
            route("POST /Users/AuthenticateByName", 403)

            assertEquals(QuickConnectError.Disabled, failureOf { service.initiate(CANDIDATE) })
            assertEquals(QuickConnectError.Disabled, failureOf { service.isApproved(CANDIDATE, pending) })
            val refused = failureOf { service.signIn(CANDIDATE, pending) }!!
            assertEquals(QuickConnectFailure.SignIn(SignInFailure.NOT_ALLOWED), QuickConnectSignIn.failure(refused))
            val password = failureOf { session.login(CANDIDATE, "bob", "pw") }!!
            assertEquals(SignInFailure.NOT_ALLOWED, signInFailure(password))
            assertTrue(session.isAuthenticated.value)
        }

    @Test
    fun `a new server is saved with its Jellyfin id`() =
        runTest {
            val (session, _) = signedInAtHome()
            route("POST /Users/AuthenticateByName", 200, """{"User":{"Id":"user-b","Name":"Bob","ServerId":"j1"},"AccessToken":"t"}""")
            session.login(CANDIDATE, "bob", "pw")
            assertEquals("j1", servers.loadServers().single { it.url == CANDIDATE }.jellyfinId)
        }

    @Test
    fun `a refused exchange leaves the live session as it was`() =
        runTest {
            val (session, service) = signedInAtHome()
            route("POST /Users/AuthenticateWithQuickConnect", 401)

            val error = failureOf { service.signIn(CANDIDATE, pending) }

            assertEquals(QuickConnectFailure.SignInRefused, QuickConnectSignIn.failure(requireNotNull(error)))
            assertTrue(session.isAuthenticated.value)
            assertEquals("a", session.activeServerId.value)
            assertEquals(HOME, client.currentServerUrl)
            assertTrue(
                client
                    .connection()
                    ?.authorization
                    .orEmpty()
                    .contains("home-token"),
            )
        }

    @Test
    fun `a dropped request reads as expired`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("GET /QuickConnect/Connect", 404)
            assertEquals(QuickConnectError.Expired, failureOf { service.isApproved(CANDIDATE, pending) })
        }

    @Test
    fun `a server without Quick Connect, or with it off, reads as turned off`() =
        runTest {
            val (session, service) = signedInAtHome()
            for (status in listOf(404, 401)) {
                route("POST /QuickConnect/Initiate", status)
                route("GET /QuickConnect/Enabled", status)
                assertFalse(service.isEnabled(CANDIDATE))
                assertEquals(QuickConnectError.Disabled, failureOf { service.initiate(CANDIDATE) })
            }
            assertTrue("a 401 while adding a server is not a sign-out", session.isAuthenticated.value)
        }

    @Test
    fun `a server that only takes GET for a code is asked again with GET`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("POST /QuickConnect/Initiate", 405)
            route("GET /QuickConnect/Initiate", 200, PENDING)

            assertEquals("482917", service.initiate(CANDIDATE).request.code)
            assertEquals(listOf("POST", "GET"), stub.requests.map { it.method })
        }

    @Test
    fun `any other failure to get a code is not asked again`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("POST /QuickConnect/Initiate", 503)
            route("GET /QuickConnect/Initiate", 200, PENDING)

            assertEquals(JellyfinError.HttpError(503), failureOf { service.initiate(CANDIDATE) })
            assertEquals(1, stub.requests.size)
        }

    @Test
    fun `an approval the server has already dropped reads as expired`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("POST /Users/AuthenticateWithQuickConnect", 404)
            assertEquals(QuickConnectError.Expired, failureOf { service.signIn(CANDIDATE, pending) })
        }

    @Test
    fun `one failed poll is one request, since the caller polls again`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("GET /QuickConnect/Connect", 503)
            failureOf { service.isApproved(CANDIDATE, pending) }
            assertEquals(1, stub.requests.size)
        }
}

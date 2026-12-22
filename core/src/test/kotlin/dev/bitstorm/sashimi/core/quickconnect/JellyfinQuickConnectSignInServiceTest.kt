package dev.bitstorm.sashimi.core.quickconnect

import dev.bitstorm.sashimi.core.network.JellyfinClient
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

private const val HOME = "http://home.local"
private const val CANDIDATE = "http://candidate.local"
private const val PENDING =
    """{"Authenticated":false,"Secret":"abc123","Code":"482917","DeviceId":"d","DateAdded":"2026-10-29T12:00:00Z"}"""

/** Answers from a "host/path" -> (status, body) table and records each request. */
private class TwoServers : Interceptor {
    val routes = mutableMapOf<String, Pair<Int, String>>()
    val requests = mutableListOf<Request>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        requests += request
        val (status, body) = routes[request.url.host + request.url.encodedPath] ?: (404 to "")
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

    private suspend fun TestScope.signedInAtHome(): Pair<SessionManager, QuickConnectSignInService> {
        val session = SessionManager(client, servers, tokens, backgroundScope, idGenerator = { "b" })
        session.restoreSession()
        return session to JellyfinQuickConnectSignInService(client, session)
    }

    private fun route(
        path: String,
        status: Int,
        body: String = "",
    ) {
        stub.routes["candidate.local$path"] = status to body
    }

    private suspend fun failureOf(block: suspend () -> Unit): Throwable? = runCatching { block() }.exceptionOrNull()

    @Test
    fun `asking for a code sends no token, and the live session keeps its server`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("/QuickConnect/Enabled", 200, "true")
            route("/QuickConnect/Initiate", 200, PENDING)
            route("/QuickConnect/Connect", 200, PENDING)

            assertTrue(service.isEnabled(CANDIDATE))
            val request = service.initiate(CANDIDATE)
            assertFalse(service.isApproved(CANDIDATE, request.secret))

            assertEquals("482917", request.code)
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
            assertTrue(client.currentAuthorization.orEmpty().contains("home-token"))
        }

    @Test
    fun `an approved request is saved and made active like a password sign-in`() =
        runTest {
            val (session, service) = signedInAtHome()
            route(
                "/Users/AuthenticateWithQuickConnect",
                200,
                """{"User":{"Id":"user-b","Name":"Bob"},"AccessToken":"new-token"}""",
            )
            route("/System/Info/Public", 200, """{"ServerName":"Candidate"}""")

            service.signIn(CANDIDATE, "abc123")

            val exchange = stub.requests.first()
            assertEquals("POST", exchange.method)
            assertEquals("""{"Secret":"abc123"}""", Buffer().also { exchange.body?.writeTo(it) }.readUtf8())
            assertEquals("b", session.activeServerId.value)
            assertEquals(ServerConfig("b", "Candidate", CANDIDATE, "Bob", "user-b"), servers.servers.last())
            assertEquals("new-token", tokens.get("accessToken.b"))
            assertFalse("the secret is never stored", tokens.tokens.values.contains("abc123"))
        }

    @Test
    fun `a refused exchange leaves the live session as it was`() =
        runTest {
            val (session, service) = signedInAtHome()
            route("/Users/AuthenticateWithQuickConnect", 401)

            val error = failureOf { service.signIn(CANDIDATE, "abc123") }

            assertEquals(QuickConnectSignIn.REFUSED_MESSAGE, QuickConnectSignIn.message(requireNotNull(error)))
            assertTrue(session.isAuthenticated.value)
            assertEquals("a", session.activeServerId.value)
            assertEquals(HOME, client.currentServerUrl)
            assertTrue(client.currentAuthorization.orEmpty().contains("home-token"))
        }

    @Test
    fun `a dropped request reads as expired`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("/QuickConnect/Connect", 404)
            assertEquals(QuickConnectError.Expired, failureOf { service.isApproved(CANDIDATE, "abc123") })
        }

    @Test
    fun `a server without Quick Connect, or with it off, reads as turned off`() =
        runTest {
            val (session, service) = signedInAtHome()
            for (status in listOf(404, 401)) {
                route("/QuickConnect/Initiate", status)
                route("/QuickConnect/Enabled", status)
                assertFalse(service.isEnabled(CANDIDATE))
                assertEquals(QuickConnectError.Disabled, failureOf { service.initiate(CANDIDATE) })
            }
            assertTrue("a 401 while adding a server is not a sign-out", session.isAuthenticated.value)
        }

    @Test
    fun `one failed poll is one request, since the caller polls again`() =
        runTest {
            val (_, service) = signedInAtHome()
            route("/QuickConnect/Connect", 503)
            failureOf { service.isApproved(CANDIDATE, "abc123") }
            assertEquals(1, stub.requests.size)
        }
}

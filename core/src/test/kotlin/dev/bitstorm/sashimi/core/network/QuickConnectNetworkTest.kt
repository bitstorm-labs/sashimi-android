package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.network.SignInFailure
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectApproval
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectFailure
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Answers from a path -> (status, body) table and records each request. */
private class QuickConnectStub : Interceptor {
    val routes = mutableMapOf<String, Pair<Int, String>>()
    val requests = mutableListOf<Request>()
    var failWith: IOException? = null

    override fun intercept(chain: Interceptor.Chain): Response {
        requests += chain.request()
        failWith?.let { throw it }
        val (status, body) = routes[chain.request().url.encodedPath] ?: (404 to "")
        return Response
            .Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("stub")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }
}

/** The two calls behind Settings › Sign In a TV. */
class QuickConnectNetworkTest {
    private val stub = QuickConnectStub()
    private var expiredFor: String? = null

    private fun signedInClient() =
        JellyfinClient(
            deviceId = "test",
            httpClient = OkHttpClient.Builder().addInterceptor(stub).build(),
        ).also {
            it.configure(serverUrl = "http://stub.local", accessToken = "phone-token", userId = "user-a")
            it.sessionExpiredHandler = { url, _ -> expiredFor = url }
        }

    @Test
    fun `enabled reads the server's true`() =
        runTest {
            stub.routes["/QuickConnect/Enabled"] = 200 to "true"
            assertTrue(signedInClient().isQuickConnectEnabled())
            assertEquals("GET", stub.requests.single().method)
        }

    @Test
    fun `enabled reads false as false`() =
        runTest {
            stub.routes["/QuickConnect/Enabled"] = 200 to "false"
            assertFalse(signedInClient().isQuickConnectEnabled())
        }

    @Test
    fun `any failure to ask reads as off and never expires the session`() =
        runTest {
            stub.routes["/QuickConnect/Enabled"] = 401 to ""
            assertFalse(signedInClient().isQuickConnectEnabled())
            stub.routes["/QuickConnect/Enabled"] = 200 to "not json"
            assertFalse(signedInClient().isQuickConnectEnabled())
            stub.failWith = IOException("offline")
            assertFalse(signedInClient().isQuickConnectEnabled())
            assertEquals(null, expiredFor)
        }

    @Test
    fun `authorize posts the code with this device's token`() =
        runTest {
            stub.routes["/QuickConnect/Authorize"] = 200 to "true"

            val approved = signedInClient().authorizeQuickConnect("482917")

            assertTrue(approved)
            val request = stub.requests.single()
            assertEquals("POST", request.method)
            assertEquals("482917", request.url.queryParameter("code"))
            assertTrue(request.header("Authorization").orEmpty().contains("Token=\"phone-token\""))
        }

    @Test
    fun `authorizing an unknown code is a 404 that reads as not found`() =
        runTest {
            try {
                signedInClient().authorizeQuickConnect("000000")
                fail("expected a 404")
            } catch (e: JellyfinError.HttpError) {
                assertEquals(404, e.statusCode)
            }
        }

    @Test
    fun `a 401 from authorize does not read as an expired session`() =
        runTest {
            stub.routes["/QuickConnect/Authorize"] = 401 to "\"Quick connect is disabled\""
            try {
                signedInClient().authorizeQuickConnect("482917")
                fail("expected an error")
            } catch (e: JellyfinError.InvalidCredentials) {
                // Quick Connect off: reported, and the phone's session survives.
            }
            assertEquals(null, expiredFor)
        }

    @Test
    fun `approving for an account the server doesn't let in doesn't blame Quick Connect`() =
        runTest {
            stub.routes["/QuickConnect/Authorize"] = 403 to ""
            val error = runCatching { signedInClient().authorizeQuickConnect("482917") }.exceptionOrNull()!!
            assertEquals(QuickConnectFailure.SignIn(SignInFailure.NOT_ALLOWED), QuickConnectApproval.failure(error))
            assertEquals(null, expiredFor)
        }

    @Test
    fun `authorize is a POST and is never retried`() =
        runTest {
            stub.routes["/QuickConnect/Authorize"] = 503 to ""
            try {
                signedInClient().authorizeQuickConnect("482917")
                fail("expected an error")
            } catch (e: JellyfinError.HttpError) {
                assertEquals(503, e.statusCode)
            }
            assertEquals(1, stub.requests.size)
        }
}

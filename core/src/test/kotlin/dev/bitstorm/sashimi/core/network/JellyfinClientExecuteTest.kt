package dev.bitstorm.sashimi.core.network

import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** Retry and session-expiry rules of `JellyfinClient.execute`, through real HTTP responses. */
class JellyfinClientExecuteTest {
    private class Scripted(
        private val statuses: MutableList<Int>,
        private val body: String = """{"Id":"x","Name":"n","Type":"Movie"}""",
    ) : Interceptor {
        val methods = mutableListOf<String>()
        val bodies = mutableListOf<String>()

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            methods += request.method
            bodies += request.body?.let { Buffer().also { b -> it.writeTo(b) }.readUtf8() }.orEmpty()
            val status = if (statuses.size > 1) statuses.removeAt(0) else statuses.first()
            return Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("stub")
                .body((if (status in 200..299) body else "").toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private var expiredFor: String? = null

    private fun client(script: Scripted) =
        JellyfinClient(deviceId = "test", httpClient = OkHttpClient.Builder().addInterceptor(script).build())
            .also {
                it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "u1")
                it.sessionExpiredHandler = { url -> expiredFor = url }
            }

    @Test
    fun `a GET is retried after a 5xx and then succeeds`() =
        runTest {
            val script = Scripted(mutableListOf(500, 200))
            assertEquals("x", client(script).getItem("x").id)
            assertEquals(listOf("GET", "GET"), script.methods)
        }

    @Test
    fun `a POST is never retried`() =
        runTest {
            val script = Scripted(mutableListOf(500, 200))
            try {
                client(script).reportPlaybackProgress("x", 10L, isPaused = false)
                fail("expected HttpError")
            } catch (e: JellyfinError.HttpError) {
                assertEquals(500, e.statusCode)
            }
            assertEquals(listOf("POST"), script.methods)
        }

    @Test
    fun `a 401 expires the session`() =
        runTest {
            val script = Scripted(mutableListOf(401))
            try {
                client(script).getItem("x")
                fail("expected SessionExpired")
            } catch (e: JellyfinError.SessionExpired) {
                assertEquals("http://stub.local", expiredFor)
            }
            assertEquals(1, script.methods.size)
        }

    @Test
    fun `a 403 is Forbidden and never signs out`() =
        runTest {
            val script = Scripted(mutableListOf(403))
            try {
                client(script).getItem("x")
                fail("expected Forbidden")
            } catch (e: JellyfinError.Forbidden) {
                assertNull(expiredFor)
            }
        }
}

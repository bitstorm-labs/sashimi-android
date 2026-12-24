package dev.bitstorm.sashimi.core.network

import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which refusals sign the user out: a dead token (401), never a lack of permission (403). */
class SessionExpiryTest {
    private var status = 403
    private var expiredFor = mutableListOf<String>()
    private val refused = mutableListOf<String?>()

    /** Runs while a request is out, before its answer. */
    private var whileOut: () -> Unit = {}

    private val client =
        JellyfinClient(
            deviceId = "test",
            httpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor(
                        Interceptor { chain ->
                            whileOut()
                            Response
                                .Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(status)
                                .message("x")
                                .body("".toResponseBody("application/json".toMediaType()))
                                .build()
                        },
                    ).build(),
        ).also {
            it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "me")
            it.sessionExpiredHandler = { url, token ->
                expiredFor += url
                refused += token
            }
        }

    @Test
    fun `a 403 on delete is not allowed, not a sign-out`() =
        runTest {
            status = 403
            val error = runCatching { client.deleteItem("item") }.exceptionOrNull()
            assertEquals(JellyfinError.Forbidden, error)
            assertTrue("the session stays", expiredFor.isEmpty())
        }

    @Test
    fun `a 403 on a library restriction is not a sign-out`() =
        runTest {
            status = 403
            runCatching { client.markPlayed("item") }
            assertTrue(expiredFor.isEmpty())
        }

    @Test
    fun `a 401 still expires the session`() =
        runTest {
            status = 401
            val error = runCatching { client.markPlayed("item") }.exceptionOrNull()
            assertEquals(JellyfinError.SessionExpired, error)
            assertEquals(listOf("http://stub.local"), expiredFor)
        }

    @Test
    fun `a 401 about a token replaced meanwhile is not a sign-out`() =
        runTest {
            status = 401
            whileOut = { client.configure(serverUrl = "http://stub.local", accessToken = "token-new", userId = "me") }
            runCatching { client.markPlayed("item") }
            assertTrue("the new session stays", expiredFor.isEmpty())

            whileOut = {}
            runCatching { client.markPlayed("item") }
            assertEquals("its own 401 still counts", listOf("http://stub.local"), expiredFor)
            assertEquals("and says which token it was", listOf("token-new"), refused)
        }
}

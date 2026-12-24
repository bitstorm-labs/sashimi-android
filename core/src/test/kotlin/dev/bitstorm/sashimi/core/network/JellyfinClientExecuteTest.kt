package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.lists.SharedListsService
import dev.bitstorm.sashimi.core.lists.WatchlistService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** Retry and session-expiry rules of `JellyfinClient.execute`, through real HTTP responses. */
class JellyfinClientExecuteTest {
    private class Scripted(
        private val statuses: MutableList<Int>,
        private val body: String = """{"Id":"x","Name":"n","Type":"Movie"}""",
        private val errorBody: String = "",
        /** After each request, by its number. A status of 0 is a lost connection. */
        private val onSent: (Int) -> Unit = {},
    ) : Interceptor {
        val sentTo = mutableListOf<String>()
        val tokens = mutableListOf<String>()
        val methods = mutableListOf<String>()
        val bodies = mutableListOf<String>()

        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            methods += request.method
            bodies += request.body?.let { Buffer().also { b -> it.writeTo(b) }.readUtf8() }.orEmpty()
            sentTo += request.url.host
            tokens +=
                request
                    .header("Authorization")
                    .orEmpty()
                    .substringAfter("Token=\"")
                    .substringBefore('"')
            val status = if (statuses.size > 1) statuses.removeAt(0) else statuses.first()
            onSent(methods.size)
            if (status == 0) throw IOException("lost")
            return Response
                .Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(status)
                .message("stub")
                .body((if (status in 200..299) body else errorBody).toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private var expiredFor: String? = null

    private fun client(script: Scripted) =
        JellyfinClient(deviceId = "test", httpClient = OkHttpClient.Builder().addInterceptor(script).build())
            .also {
                it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "u1")
                it.sessionExpiredHandler = { url, _ -> expiredFor = url }
            }

    @Test
    fun `a GET is retried after a 5xx and then succeeds`() =
        runTest {
            val script = Scripted(mutableListOf(500, 200))
            assertEquals("x", client(script).getItem("x").id)
            assertEquals(listOf("GET", "GET"), script.methods)
        }

    @Test
    fun `a removal is tried again for the person who made it`() =
        runTest {
            val script = Scripted(mutableListOf(503, 0, 204))
            WatchlistService(client(script)).remove("a")
            assertEquals(listOf("token", "token", "token"), script.tokens)
        }

    @Test
    fun `a removal is never tried again as somebody else, on another server or after signing out`() =
        runTest {
            val changes =
                mapOf<String, (JellyfinClient) -> Unit>(
                    "another user" to { it.configure("http://stub.local", "their token", "u2") },
                    "another server" to { it.configure("http://other.local", "token", "u1") },
                    "signed out" to { it.clearCredentials() },
                )
            for ((name, change) in changes) {
                for (firstAnswer in listOf(503, 0)) {
                    lateinit var client: JellyfinClient
                    val script = Scripted(mutableListOf(firstAnswer, 204), onSent = { if (it == 1) change(client) })
                    client = client(script)
                    val failure = failureOf { client.removeFavorite("a") }
                    val what = "$name after $firstAnswer"
                    assertEquals(what, listOf("token"), script.tokens)
                    assertEquals(what, listOf("stub.local"), script.sentTo)
                    if (firstAnswer == 0) {
                        assertTrue(what, failure is JellyfinError.NetworkError)
                    } else {
                        assertEquals(what, JellyfinError.HttpError(503), failure)
                    }
                }
            }
        }

    @Test
    fun `a read is tried again for the person who asked, also after they signed in again`() =
        runTest {
            for (firstAnswer in listOf(503, 0)) {
                lateinit var client: JellyfinClient
                val script =
                    Scripted(mutableListOf(firstAnswer, 200), onSent = {
                        if (it == 1) client.configure("http://stub.local", "new token", "u1")
                    })
                client = client(script)
                assertEquals("x", client.getItem("x").id)
                assertEquals(listOf("token", "new token"), script.tokens)
            }
        }

    @Test
    fun `a read is never tried again for somebody else, on another server or after signing out`() =
        runTest {
            val changes =
                mapOf<String, (JellyfinClient) -> Unit>(
                    "another user" to { it.configure("http://stub.local", "their token", "u2") },
                    "another server" to { it.configure("http://other.local", "token", "u1") },
                    "signed out" to { it.clearCredentials() },
                )
            for ((name, change) in changes) {
                for (firstAnswer in listOf(503, 0)) {
                    lateinit var client: JellyfinClient
                    val script = Scripted(mutableListOf(firstAnswer, 200), onSent = { if (it == 1) change(client) })
                    client = client(script)
                    val failure = failureOf { client.getItem("x") }
                    val what = "$name after $firstAnswer"
                    assertEquals(what, listOf("token"), script.tokens)
                    assertEquals(what, listOf("stub.local"), script.sentTo)
                    if (firstAnswer == 0) {
                        assertTrue(what, failure is JellyfinError.NetworkError)
                    } else {
                        assertEquals(what, JellyfinError.HttpError(503), failure)
                    }
                }
            }
        }

    /** Read once for each time the request is put together. */
    private class Query(
        private val onRead: (times: Int) -> Unit,
    ) : AbstractList<Pair<String, String>>() {
        private var times = 0
        override val size = 1

        override fun get(index: Int): Pair<String, String> {
            onRead(++times)
            return "a" to "b"
        }
    }

    @Test
    fun `a read isn't tried again as somebody who signs in while it is being put together`() =
        runTest {
            for (firstAnswer in listOf(503, 0)) {
                val script = Scripted(mutableListOf(firstAnswer, 200))
                val client = client(script)
                val query = Query { if (it == 2) client.configure("http://stub.local", "their token", "u2") }
                val failure = failureOf { client.listsExchange("GET", "/SashimiLists/Watchlist", query) }
                assertEquals("after $firstAnswer", JellyfinError.SessionExpired, failure)
                assertEquals("after $firstAnswer", listOf("token"), script.tokens)
                assertNull(expiredFor)
            }
        }

    @Test
    fun `work for one session ends when somebody else signs in between its requests`() =
        runTest {
            val prefs = """{"Id":"x","CustomPrefs":{}}"""
            // After its first answer, good or bad, and after the change itself.
            for ((answers, switchAfter) in listOf(listOf(200) to 1, listOf(500, 200) to 1, listOf(200, 500) to 2)) {
                lateinit var client: JellyfinClient
                val script =
                    Scripted(answers.toMutableList(), body = prefs, onSent = {
                        if (it == switchAfter) client.configure("http://stub.local", "their token", "u2")
                    })
                client = client(script)
                val failure = failureOf { withContext(client.forThisSession()) { SharedListsService(client).unsubscribe("a") } }
                assertTrue("$answers: $failure", failure is CancellationException)
                assertEquals("$answers", List(switchAfter) { "token" }, script.tokens)
            }
        }

    @Test
    fun `the same person signing in again ends nothing, and their new token is used`() =
        runTest {
            lateinit var client: JellyfinClient
            val script =
                Scripted(mutableListOf(200, 200), body = """{"Id":"x","CustomPrefs":{}}""", onSent = {
                    client.configure("http://stub.local", "new token", client.currentUserId)
                })
            client = client(script)
            withContext(client.forThisSession()) { SharedListsService(client).unsubscribe("a") }
            assertEquals(listOf("token", "new token"), script.tokens)
        }

    @Test
    fun `work for one session goes on while it lasts`() =
        runTest {
            val script = Scripted(mutableListOf(500, 200), body = """{"Id":"x","CustomPrefs":{}}""")
            val client = client(script)
            withContext(client.forThisSession()) { SharedListsService(client).unsubscribe("a") }
            assertEquals(listOf("GET", "GET", "POST"), script.methods)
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
    fun `a read refused because the same person has signed in again is made with their new token`() =
        runTest {
            lateinit var client: JellyfinClient
            val script =
                Scripted(mutableListOf(401, 200), onSent = {
                    if (it == 1) client.configure("http://stub.local", "new token", "u1")
                })
            client = client(script)
            assertEquals("x", client.getItem("x").id)
            assertEquals(listOf("token", "new token"), script.tokens)
            assertNull(expiredFor)
        }

    @Test
    fun `a refused read isn't made for somebody else, nor a refused change again`() =
        runTest {
            val asks =
                mapOf<String, suspend (JellyfinClient) -> Unit>("u2" to { it.getItem("x") }, "u1" to { it.removeFavorite("a") })
            for ((nextUser, ask) in asks) {
                lateinit var client: JellyfinClient
                val script =
                    Scripted(mutableListOf(401, 200), onSent = {
                        if (it == 1) client.configure("http://stub.local", "new token", nextUser)
                    })
                client = client(script)
                assertEquals(nextUser, JellyfinError.SessionExpired, failureOf { ask(client) })
                assertEquals(nextUser, listOf("token"), script.tokens)
                assertNull(expiredFor)
            }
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

    // MARK: - listsExchange: the same rules, but every other status comes back with its body

    private suspend fun JellyfinClient.exchange(method: String): RawReply =
        listsExchange(method, "/SashimiLists/Watchlist/Plex", listOf("a" to "b"), """{"x":1}""".takeIf { method == "POST" })

    @Test
    fun `a list call hands back an error status and its body`() =
        runTest {
            for (status in listOf(404, 409, 422)) {
                val script = Scripted(mutableListOf(status), errorBody = "why $status")
                assertEquals(RawReply(status, "why $status"), client(script).exchange("POST"))
                assertEquals(listOf("POST"), script.methods)
                assertEquals(listOf("""{"x":1}"""), script.bodies)
            }
            assertNull(expiredFor)
        }

    @Test
    fun `a list GET is retried after a 5xx, and hands back a 5xx that stays`() =
        runTest {
            val recovers = Scripted(mutableListOf(503, 200), body = "ok")
            assertEquals(RawReply(200, "ok"), client(recovers).exchange("GET"))
            assertEquals(2, recovers.methods.size)

            val stays = Scripted(mutableListOf(503), errorBody = "down")
            assertEquals(RawReply(503, "down"), client(stays).exchange("GET"))
            assertEquals(4, stays.methods.size)
        }

    @Test
    fun `a list POST that gets a 5xx is not sent again`() =
        runTest {
            val script = Scripted(mutableListOf(502, 200), errorBody = "plex is down")
            assertEquals(RawReply(502, "plex is down"), client(script).exchange("POST"))
            assertEquals(1, script.methods.size)
        }

    @Test
    fun `a list call still treats 401 as a dead session and 403 as forbidden`() =
        runTest {
            assertEquals(JellyfinError.Forbidden, failureOf { client(Scripted(mutableListOf(403))).exchange("GET") })
            assertNull(expiredFor)
            assertEquals(JellyfinError.SessionExpired, failureOf { client(Scripted(mutableListOf(401))).exchange("GET") })
            assertEquals("http://stub.local", expiredFor)
        }

    @Test
    fun `an ordinary call turns every other status into HttpError`() =
        runTest {
            for (status in listOf(404, 409, 422)) {
                assertEquals(JellyfinError.HttpError(status), failureOf { client(Scripted(mutableListOf(status))).getItem("x") })
            }
        }

    @Test
    fun `a dropped connection is retried for a GET and fails a POST at once, as a network error`() =
        runTest {
            var calls = 0
            val dropping =
                JellyfinClient(
                    deviceId = "test",
                    httpClient =
                        OkHttpClient
                            .Builder()
                            .addInterceptor { _ ->
                                calls++
                                throw java.io.IOException("reset")
                            }.build(),
                ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "u1") }

            // Not for a page, which only tries once more here: ConnectLimitTest.
            assertTrue(failureOf { withContext(KeepsTrying) { dropping.exchange("GET") } } is JellyfinError.NetworkError)
            assertEquals(4, calls)
            calls = 0
            assertTrue(failureOf { dropping.exchange("POST") } is JellyfinError.NetworkError)
            assertEquals(1, calls)
            calls = 0
            assertTrue(failureOf { withContext(KeepsTrying) { dropping.getItem("x") } } is JellyfinError.NetworkError)
            assertEquals(4, calls)
        }

    private suspend fun failureOf(call: suspend () -> Unit): Throwable? = runCatching { call() }.exceptionOrNull()
}

package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.EmptyCoroutineContext

private const val HOME = "http://home.local"
private const val CABIN = "http://cabin.local"

/** Signing out here also ends the session on the server, over the real client. */
class SignOutOnServerTest {
    private data class Sent(
        val call: String,
        val authorization: String,
        val timeoutSeconds: Long,
    )

    private val sent = LinkedBlockingQueue<Sent>()

    /** What the server answers; may throw or wait. */
    @Volatile private var answer: () -> Int = { 204 }

    private val client =
        JellyfinClient(
            deviceId = "test",
            httpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor(
                        Interceptor { chain ->
                            val request = chain.request()
                            sent +=
                                Sent(
                                    call = "${request.method} ${request.url}",
                                    authorization = request.header("Authorization").orEmpty(),
                                    timeoutSeconds = TimeUnit.NANOSECONDS.toSeconds(chain.call().timeout().timeoutNanos()),
                                )
                            Response
                                .Builder()
                                .request(request)
                                .protocol(Protocol.HTTP_1_1)
                                .code(answer())
                                .message("stub")
                                .body("".toResponseBody())
                                .build()
                        },
                    ).build(),
        )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val tokens = mutableMapOf<String, String>()

    @After
    fun tearDown() = scope.cancel()

    /** Signed in to the first of [servers], with a token "token-<id>" for each. */
    private suspend fun signedIn(vararg servers: ServerConfig): SessionManager {
        servers.forEach { tokens["accessToken.${it.id}"] = "token-${it.id}" }
        val serverStore =
            object : ServerStore {
                override fun loadServers() = servers.toList()

                override fun saveServers(servers: List<ServerConfig>) = Unit

                override fun getActiveServerId() = servers.first().id

                override fun setActiveServerId(id: String?) = Unit
            }
        val tokenStore =
            object : TokenStore {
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
        return SessionManager(client, serverStore, tokenStore, scope, EmptyCoroutineContext).also { it.restoreSession() }
    }

    private fun server(
        id: String,
        url: String,
    ) = ServerConfig(id = id, name = id, url = url, username = id, userId = "user-$id")

    /** Everything the session manager started has ended, and what that started too. */
    private suspend fun settle() =
        withTimeout(10_000) {
            val jobs = scope.coroutineContext.job
            while (true) {
                val running = jobs.children.firstOrNull() ?: break
                running.join()
            }
        }

    private fun assertEnded(
        url: String,
        token: String,
    ) {
        val request = sent.single()
        assertEquals("POST $url/Sessions/Logout", request.call)
        assertTrue(request.authorization, request.authorization.contains("Token=\"$token\""))
    }

    @Test
    fun `signing out ends the session on the server`() =
        runBlocking {
            val session = signedIn(server("maple", HOME))

            session.logout()
            settle()

            assertEnded(HOME, "token-maple")
            assertFalse(session.isAuthenticated.value)
            assertNull(tokens["accessToken.maple"])
        }

    @Test
    fun `signing out one of two users on a server leaves the other signed in`() =
        runBlocking {
            val session = signedIn(server("maple", HOME), server("birch", HOME))
            // The server already dropped it: nothing to do with the session that goes on.
            answer = { 401 }

            session.logout()
            settle()

            assertEnded(HOME, "token-maple")
            assertTrue(session.isAuthenticated.value)
            assertEquals("birch", session.activeServerId.value)
            assertEquals("token-birch", tokens["accessToken.birch"])
            assertTrue(
                client
                    .connection()
                    ?.authorization
                    .orEmpty()
                    .contains("token-birch"),
            )
        }

    @Test
    fun `removing the active server ends its session, not the next one's`() =
        runBlocking {
            val session = signedIn(server("maple", HOME), server("birch", CABIN))

            session.removeServer("maple")
            settle()

            assertEnded(HOME, "token-maple")
            assertEquals("birch", session.activeServerId.value)
            assertEquals(CABIN, client.currentServerUrl)
        }

    @Test
    fun `removing another server ends its session and leaves the live one alone`() =
        runBlocking {
            val session = signedIn(server("maple", HOME), server("birch", CABIN))

            session.removeServer("birch")
            settle()

            assertEnded(CABIN, "token-birch")
            assertTrue(session.isAuthenticated.value)
            assertEquals("maple", session.activeServerId.value)
            assertEquals(HOME, client.currentServerUrl)
            assertTrue(
                client
                    .connection()
                    ?.authorization
                    .orEmpty()
                    .contains("token-maple"),
            )
        }

    @Test
    fun `signing out does not wait for the server, and asks only once`() =
        runBlocking {
            val session = signedIn(server("maple", HOME))
            val release = CountDownLatch(1)
            answer = {
                release.await(20, TimeUnit.SECONDS)
                throw IOException("offline")
            }

            session.logout()

            try {
                val request = sent.poll(10, TimeUnit.SECONDS)
                assertNotNull("the server is told", request)
                assertTrue("a short limit: ${request!!.timeoutSeconds} s", request.timeoutSeconds in 1..5)
                // Still no answer, and already signed out.
                assertFalse(session.isAuthenticated.value)
                assertNull(tokens["accessToken.maple"])
            } finally {
                release.countDown()
            }
            settle()
            assertTrue("no second try", sent.isEmpty())
            assertFalse(session.isAuthenticated.value)
        }

    @Test
    fun `an expired session is not ended again, nor when its server is removed`() =
        runBlocking {
            val session = signedIn(server("maple", HOME))

            session.logout(LogoutReason.SESSION_EXPIRED)
            session.removeServer("maple")
            settle()

            assertTrue(sent.toString(), sent.isEmpty())
        }
}

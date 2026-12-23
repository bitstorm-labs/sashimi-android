package dev.bitstorm.sashimi.core.seerr

import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A Seerr session belongs to the server that issued it: its cookie is stored,
 * forgotten and sent only for that server, whatever the address in use does
 * meanwhile, and a sign-out on this device always happens.
 */
class SeerrSessionBindingTest {
    private val stub = SeerrStub()
    private val cookies = MemoryTokenStore()
    private val settings = MemorySeerrSettings()

    @Test
    fun `a sign-in that finishes after the address changed keeps the cookie under the server it went to`() =
        runTest {
            val other = "https://other.test"
            lateinit var session: SeerrSession
            // The Jellyfin server sets another Requests address while the sign-in is in flight.
            val switching =
                Interceptor { chain ->
                    if (chain.request().url.encodedPath == "/api/v1/auth/local") {
                        runBlocking { session.syncServerSetAddress { other } }
                    }
                    chain.proceed(chain.request())
                }
            val http =
                OkHttpClient
                    .Builder()
                    .addInterceptor(switching)
                    .addInterceptor(stub)
                    .build()
            session =
                SeerrSession(
                    settings = settings,
                    cookies = cookies,
                    pollIntervalMillis = 0,
                    clientFactory = { url, cookie -> SeerrClient(url, cookie, http) },
                ).also(SeerrFixtures::open)
            stub.on(
                "POST",
                "/api/v1/auth/local",
                body = SeerrFixtures.user(),
                headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE),
            )

            withContext(Dispatchers.Default) { session.signInLocal("mom@example.com", "pw") }

            assertEquals(other, session.serverUrl.value)
            assertNull("no cookie for the server that didn't issue it", cookies.get(SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, other)))
            assertEquals(SeerrFixtures.SESSION_COOKIE, cookies.get(SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, SeerrFixtures.SERVER)))
            assertFalse("not signed in to the other server", session.isActive)
            assertNotEquals(SeerrAuthState.SigningIn, session.state.value)
        }

    @Test
    fun `a sign-in whose cookie can't be stored fails with a message instead of vanishing next launch`() =
        runTest {
            val broken =
                object : TokenStore {
                    override fun get(key: String): String? = null

                    override fun save(
                        value: String,
                        key: String,
                    ) = false

                    override fun delete(key: String) {}
                }
            val session =
                SeerrSession(
                    settings = settings,
                    cookies = broken,
                    pollIntervalMillis = 0,
                    clientFactory = { url, cookie -> SeerrClient(url, cookie, stub.http) },
                ).also(SeerrFixtures::open)
            stub.on(
                "POST",
                "/api/v1/auth/local",
                body = SeerrFixtures.user(),
                headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE),
            )

            session.signInLocal("mom@example.com", "pw")

            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertFalse(session.isActive)
            assertTrue(
                session.errorMessage.value
                    .orEmpty()
                    .contains("Couldn't save"),
            )
        }

    @Test
    fun `sign-out forgets the session even when the logout call is cancelled`() =
        runTest {
            val session = SeerrFixtures.signedIn(stub, cookies = cookies, settings = settings)
            val key = SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, SeerrFixtures.SERVER)
            assertEquals(SeerrFixtures.SESSION_COOKIE, cookies.get(key))
            // The server never answers the logout; the screen goes away and cancels it.
            val reached = CountDownLatch(1)
            val release = CountDownLatch(1)
            val hanging =
                Interceptor { chain ->
                    reached.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    chain.proceed(chain.request())
                }
            val hangingClient =
                SeerrClient(
                    SeerrFixtures.SERVER,
                    SeerrFixtures.SESSION_COOKIE,
                    OkHttpClient
                        .Builder()
                        .addInterceptor(hanging)
                        .addInterceptor(stub)
                        .build(),
                )
            val field = SeerrSession::class.java.getDeclaredField("client").apply { isAccessible = true }
            field.set(session, hangingClient)

            val job = launch(Dispatchers.Default) { session.signOut() }
            withContext(Dispatchers.Default) { withTimeout(5_000) { while (!reached.await(10, TimeUnit.MILLISECONDS)) Unit } }
            job.cancelAndJoin()
            release.countDown()

            assertNull("the cookie is gone", cookies.get(key))
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertNull(session.client)
        }

    @Test
    fun `a redirect to another host never receives the cookie or the sign-in`() =
        runTest {
            MockWebServer().use { elsewhere ->
                MockWebServer().use { seerr ->
                    elsewhere.start()
                    seerr.start()
                    // "localhost" and "127.0.0.1" are different hosts to OkHttp.
                    val away =
                        elsewhere
                            .url("/api/v1/auth/me")
                            .newBuilder()
                            .host("127.0.0.1")
                            .build()
                    seerr.enqueue(MockResponse().setResponseCode(307).addHeader("Location", away.toString()))
                    seerr.enqueue(MockResponse().setResponseCode(307).addHeader("Location", away.toString()))
                    elsewhere.enqueue(MockResponse().setResponseCode(200).setBody(SeerrFixtures.user()))
                    elsewhere.enqueue(MockResponse().setResponseCode(200).setBody(SeerrFixtures.user()))
                    val base =
                        seerr
                            .url("/")
                            .newBuilder()
                            .host("localhost")
                            .build()
                            .toString()

                    val signedIn = SeerrClient(base, SeerrFixtures.SESSION_COOKIE)
                    val me = runCatching { withContext(Dispatchers.IO) { signedIn.currentUser() } }.exceptionOrNull()
                    assertEquals(SeerrClient.REDIRECTED_AWAY, me?.message)

                    val fresh = SeerrClient(base, null)
                    val login = runCatching { withContext(Dispatchers.IO) { fresh.signInLocal("mom@example.com", "pw") } }.exceptionOrNull()
                    assertEquals(SeerrClient.REDIRECTED_AWAY, login?.message)

                    assertEquals("nothing reached the other host", 0, elsewhere.requestCount)
                }
            }
        }

    @Test
    fun `a redirect on the same host still works`() =
        runTest {
            MockWebServer().use { seerr ->
                seerr.start()
                val moved =
                    seerr
                        .url("/api/v1/auth/me/")
                        .newBuilder()
                        .host("localhost")
                        .build()
                seerr.enqueue(MockResponse().setResponseCode(301).addHeader("Location", moved.toString()))
                seerr.enqueue(MockResponse().setResponseCode(200).setBody(SeerrFixtures.user(id = 9)))
                val base =
                    seerr
                        .url("/")
                        .newBuilder()
                        .host("localhost")
                        .build()
                        .toString()

                val user = withContext(Dispatchers.IO) { SeerrClient(base, SeerrFixtures.SESSION_COOKIE).currentUser() }

                assertEquals(9, user.id)
                seerr.takeRequest()
                assertEquals(SeerrFixtures.SESSION_COOKIE, seerr.takeRequest().getHeader("Cookie"))
            }
        }
}

class SeerrUnencryptedAddressTest {
    @Test
    fun `a typed http address is flagged, https and bare hosts are not`() {
        assertTrue(SeerrSession.isUnencrypted("http://192.168.1.20:5055"))
        assertTrue(SeerrSession.isUnencrypted("  HTTP://requests.example.com/ "))
        assertFalse(SeerrSession.isUnencrypted("https://requests.example.com"))
        assertFalse("a bare host is sent over https", SeerrSession.isUnencrypted("requests.example.com"))
        assertFalse("not an address at all", SeerrSession.isUnencrypted("http://"))
    }
}

class SeerrTrailerKeyTest {
    private fun details(key: String) =
        SeerrTitleDetails.parse(
            """{"id":1,"title":"T","relatedVideos":[{"site":"YouTube","type":"Trailer","key":${kotlinx.serialization.json.JsonPrimitive(
                key,
            )}}]}""",
        )

    @Test
    fun `a YouTube id becomes the trailer link`() {
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", details("dQw4w9WgXcQ").trailerUrl)
    }

    @Test
    fun `a key that isn't a YouTube id gives no trailer link`() {
        for (bad in listOf("x&list=y", "a/../b", "x#frag", "a b", "", "x?y=1", "%2F")) {
            val parsed = details(bad)
            assertNull(bad, parsed.trailerUrl)
            assertNull(bad, parsed.trailerKey)
        }
    }
}

class SeerrRestoreReadOnlyStoreTest {
    @Test
    fun `a launch check signs in with the stored cookie even if the store won't take writes`() =
        runTest {
            val stub = SeerrStub()
            val settings = MemorySeerrSettings()
            val readOnly =
                object : TokenStore {
                    override fun get(key: String): String? =
                        if (key ==
                            SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, SeerrFixtures.SERVER)
                        ) {
                            SeerrFixtures.SESSION_COOKIE
                        } else {
                            null
                        }

                    override fun save(
                        value: String,
                        key: String,
                    ) = false

                    override fun delete(key: String) {}
                }
            val session =
                SeerrSession(
                    settings = settings,
                    cookies = readOnly,
                    pollIntervalMillis = 0,
                    clientFactory = { url, cookie -> SeerrClient(url, cookie, stub.http) },
                ).also(SeerrFixtures::open)
            stub.on("GET", "/api/v1/auth/me", body = SeerrFixtures.user(id = 5))

            session.restore()

            assertEquals(5, session.user?.id)
            assertTrue(session.isActive)
            assertNull(session.errorMessage.value)
        }
}

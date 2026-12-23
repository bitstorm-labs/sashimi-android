package dev.bitstorm.sashimi.core.seerr

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The Requests address can change while a call to the old one is in flight
 * (the Jellyfin server sets another, or the viewer switches server). Whatever
 * that call answers, the new address's own account and settings stand.
 */
class SeerrSessionInFlightTest {
    private val stub = SeerrStub()
    private val cookies = MemoryTokenStore()
    private val settings = MemorySeerrSettings()
    private val other = "https://other.test"

    /** Runs once, on the wire, when [path] is asked of the first server. */
    private var onOldServer: Pair<String, () -> Unit>? = null

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor(
                Interceptor { chain ->
                    val url = chain.request().url
                    val hook = onOldServer
                    if (hook != null && url.host == "seerr.test" && url.encodedPath == hook.first) {
                        onOldServer = null
                        hook.second()
                    }
                    chain.proceed(chain.request())
                },
            ).addInterceptor(stub)
            .build()

    private val session =
        SeerrSession(
            settings = settings,
            cookies = cookies,
            pollIntervalMillis = 0,
            clientFactory = { url, cookie -> SeerrClient(url, cookie, http) },
            plexFactory = { PlexPinClient(it, "1.0", stub.http) },
        ).also(SeerrFixtures::open)

    /** The other server has a working session for user 9 on this device. */
    private fun otherServerIsSignedIn() {
        cookies.save(SeerrFixtures.SESSION_COOKIE, SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, other))
        stub.on("GET", "/api/v1/auth/me", body = SeerrFixtures.user(id = 9, name = "sam"))
    }

    private fun switchAddress() = runBlocking { session.syncServerSetAddress { other } }

    private fun assertSignedInToOther() {
        assertEquals(other, session.serverUrl.value)
        assertEquals(9, session.user?.id)
        assertEquals(other, session.client?.baseUrl)
    }

    @Test
    fun `a sign-in refused after the address changed leaves the new server's account signed in`() =
        runBlocking {
            otherServerIsSignedIn()
            stub.on("POST", "/api/v1/auth/local", status = 403, body = """{"message":"Access denied"}""")
            onOldServer = "/api/v1/auth/local" to ::switchAddress

            session.signInLocal("mom@example.com", "wrong")

            assertSignedInToOther()
        }

    @Test
    fun `a sign-in cancelled after the address changed leaves the new server's account signed in`() =
        runBlocking {
            otherServerIsSignedIn()
            stub.on("POST", "/api/v1/auth/local", body = SeerrFixtures.user())
            val switched = CountDownLatch(1)
            val release = CountDownLatch(1)
            onOldServer = "/api/v1/auth/local" to {
                switchAddress()
                switched.countDown()
                release.await(10, TimeUnit.SECONDS)
            }

            val job = launch(Dispatchers.IO) { session.signInLocal("mom@example.com", "pw") }
            assertTrue(switched.await(10, TimeUnit.SECONDS))
            job.cancelAndJoin()
            release.countDown()

            assertSignedInToOther()
        }

    @Test
    fun `a Plex sign-in refused after the address changed leaves the new server's account signed in`() =
        runBlocking {
            otherServerIsSignedIn()
            stub.on("POST", "/api/v2/pins", body = """{"id":5,"code":"ABCD"}""")
            stub.on("GET", "/api/v2/pins/5", body = """{"id":5,"code":"ABCD","authToken":"plex-token"}""")
            stub.on("POST", "/api/v1/auth/plex", status = 403, body = """{"message":"Access denied"}""")
            onOldServer = "/api/v1/auth/plex" to ::switchAddress

            session.completePlexSignIn(session.beginPlexSignIn()!!)

            assertSignedInToOther()
        }

    @Test
    fun `settings the old server answers late are not applied to the new one`() =
        runBlocking {
            stub.on(
                "GET",
                "/api/v1/settings/public",
                body = """{"applicationTitle":"Old","partialRequestsEnabled":false,"localLogin":false}""",
            )
            onOldServer = "/api/v1/settings/public" to ::switchAddress

            session.refreshPublicSettings()

            assertEquals("Seerr", session.applicationTitle.value)
            assertTrue(session.partialRequestsEnabled)
            assertTrue(session.localLoginEnabled)
        }

    @Test
    fun `closing the screen right after a sign-in went through keeps it signed in`() =
        runBlocking {
            stub.on(
                "POST",
                "/api/v1/auth/local",
                body = SeerrFixtures.user(),
                headers = mapOf("Set-Cookie" to SeerrFixtures.SET_COOKIE),
            )
            val reading = CountDownLatch(1)
            val release = CountDownLatch(1)
            onOldServer = "/api/v1/settings/public" to {
                reading.countDown()
                release.await(10, TimeUnit.SECONDS)
            }

            val job = launch(Dispatchers.IO) { session.signInLocal("mom@example.com", "pw") }
            assertTrue(reading.await(10, TimeUnit.SECONDS))
            job.cancelAndJoin()
            release.countDown()

            assertEquals(SeerrFixtures.SESSION_COOKIE, cookies.get(SeerrSession.cookieKey(SeerrFixtures.ACCOUNT, SeerrFixtures.SERVER)))
            assertEquals(7, session.user?.id)
        }

    @Test
    fun `the address cannot be changed by hand during a sign-in, which then ends as usual`() =
        runBlocking {
            stub.on("POST", "/api/v1/auth/local", status = 403, body = """{"message":"Access denied"}""")
            var changed: Boolean? = null
            onOldServer = "/api/v1/auth/local" to { changed = session.setServerAddress(other) }

            session.signInLocal("mom@example.com", "wrong")

            assertEquals(false, changed)
            assertEquals(SeerrFixtures.SERVER, session.serverUrl.value)
            assertEquals(SeerrAuthState.NotConfigured, session.state.value)
            assertTrue("free to change once it has ended", session.setServerAddress(other))
        }
}

package dev.bitstorm.sashimi.ui.auth

import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The Add Server sheet runs on top of a signed-in session, so nothing it does
 * before a successful sign-in may touch the shared client (#318).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val stub = StubJellyfin()
    private val client = stub.client()

    private val session = sessionFor(client)

    private fun sessionFor(client: JellyfinClient) =
        SessionManager(
            gateway = client,
            serverStore =
                object : ServerStore {
                    override fun loadServers(): List<ServerConfig> = emptyList()

                    override fun saveServers(servers: List<ServerConfig>) = Unit

                    override fun getActiveServerId(): String? = null

                    override fun setActiveServerId(id: String?) = Unit
                },
            tokenStore =
                object : TokenStore {
                    override fun get(key: String): String? = null

                    override fun save(
                        value: String,
                        key: String,
                    ) = true

                    override fun delete(key: String) = Unit
                },
            scope = CoroutineScope(Dispatchers.Unconfined),
        )

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        Dispatchers.resetMain()
        main.close()
    }

    /** Runs [block] on the main dispatcher and waits for queued work there to finish. */
    private fun <T> onMain(block: () -> T): T = runBlocking { withContext(main) { block() } }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            Thread.sleep(10)
        }
    }

    @Test
    fun `probing a candidate server leaves the signed-in client alone`() {
        stub.routes["/System/Info/Public"] = 200 to """{"ServerName":"Other"}"""
        val vm = AuthViewModel(client, session)
        onMain {
            vm.onServerUrlChange("http://candidate.local")
            vm.connect()
        }
        waitFor { onMain { vm.state.value.showLogin } }

        assertEquals("GET /System/Info/Public", stub.requested.last())
        assertEquals("http://stub.local", client.currentServerUrl)
    }

    @Test
    fun `a failed probe leaves the signed-in client alone`() {
        val vm = AuthViewModel(client, session)
        onMain {
            vm.onServerUrlChange("http://candidate.local")
            vm.connect() // unlisted: 404
        }
        waitFor { onMain { vm.state.value.errorMessage != null } }

        assertEquals("http://stub.local", client.currentServerUrl)
    }

    @Test
    fun `a re-auth prefill does not repoint the shared client`() {
        val vm = AuthViewModel(client, session)
        onMain { vm.prefill(serverUrl = "http://expired.local", username = "alice") }

        assertEquals("http://stub.local", client.currentServerUrl)
        assertEquals("http://expired.local", vm.state.value.normalizedUrl)
    }

    @Test
    fun `a second Go while a probe runs does not start another`() {
        val probes = AtomicInteger()
        val vm = AuthViewModel(client, session, probe = { probes.incrementAndGet().also { awaitCancellation() } })
        onMain {
            vm.onServerUrlChange("http://candidate.local")
            vm.connect()
        }
        waitFor { probes.get() == 1 }
        onMain { vm.connect() }
        onMain { } // let anything the second call launched start

        assertEquals(1, probes.get())
        assertEquals(true, vm.state.value.isConnecting)
    }

    @Test
    fun `a second Go while signing in does not send the password again`() {
        // The first sign-in is held in flight on the wire, as on a slow server.
        val release = CountDownLatch(1)
        val signIns = AtomicInteger()
        val slow =
            JellyfinClient(
                deviceId = "test",
                httpClient =
                    OkHttpClient
                        .Builder()
                        .addInterceptor { chain ->
                            if (chain.request().url.encodedPath == "/Users/AuthenticateByName") {
                                signIns.incrementAndGet()
                                release.await(5, TimeUnit.SECONDS)
                            }
                            chain.proceed(chain.request())
                        }.addInterceptor(stub)
                        .build(),
            ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = StubJellyfin.USER) }
        val vm = AuthViewModel(slow, sessionFor(slow), probe = { })
        onMain {
            vm.onServerUrlChange("http://candidate.local")
            vm.connect()
        }
        waitFor { onMain { vm.state.value.showLogin } }
        onMain {
            vm.onUsernameChange("alice")
            vm.onPasswordChange("pw")
            vm.signIn {}
        }
        waitFor { signIns.get() == 1 }
        onMain { vm.signIn {} }
        Thread.sleep(200)
        release.countDown()
        waitFor { onMain { !vm.state.value.isConnecting } }

        assertEquals(1, signIns.get())
    }
}

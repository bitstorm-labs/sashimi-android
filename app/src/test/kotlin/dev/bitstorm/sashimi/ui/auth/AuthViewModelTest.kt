package dev.bitstorm.sashimi.ui.auth

import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.JellyfinOnLan
import dev.bitstorm.sashimi.NoTokens
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.network.isUnencryptedServerUrl
import dev.bitstorm.sashimi.core.quickconnect.JellyfinQuickConnectSignInService
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignIn
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.core.server.FoundServer
import dev.bitstorm.sashimi.core.server.LocalServerSearch
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.coroutines.EmptyCoroutineContext

/**
 * The two-step connect form. The Add Server sheet runs on top of a signed-in
 * session, so nothing it does before a successful sign-in may touch the
 * shared client (#318).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val client get() = rule.server.client

    private var saved = emptyList<ServerConfig>()

    private val session by lazy {
        SessionManager(
            gateway = client,
            serverStore =
                object : ServerStore {
                    override fun loadServers(): List<ServerConfig> = saved

                    override fun saveServers(servers: List<ServerConfig>) = Unit

                    override fun getActiveServerId(): String? = saved.firstOrNull()?.id

                    override fun setActiveServerId(id: String?) = Unit
                },
            tokenStore = NoTokens,
            scope = rule.appScope,
            main = EmptyCoroutineContext,
        )
    }

    private fun viewModel(probe: suspend (String) -> Unit = {}) = AuthViewModel(client, session, probe)

    /** On the password step for http://candidate.local, with a name and password filled in. */
    private fun atPassword(): AuthViewModel =
        viewModel().apply {
            prefill(serverUrl = "http://candidate.local", username = "alice")
            onPasswordChange("pw")
        }

    private val signIn = "POST /Users/AuthenticateByName"

    @Test
    fun `probing a candidate server leaves the signed-in client alone`() =
        rule.test {
            server.json("/System/Info/Public", """{"ServerName":"Other"}""")
            val vm = AuthViewModel(client, session)
            vm.onServerUrlChange("http://candidate.local")
            vm.connect()
            assertTrue(vm.state.value.isConnecting)
            advanceUntilIdle()

            assertTrue(vm.state.value.showLogin)
            assertFalse(vm.state.value.isConnecting)
            assertEquals("GET /System/Info/Public", server.requested.last())
            assertEquals("http://stub.local", client.currentServerUrl)
        }

    @Test
    fun `a failed probe says so, stays on the address and leaves the signed-in client alone`() =
        rule.test {
            val vm = AuthViewModel(client, session)
            vm.onServerUrlChange("http://candidate.local")
            vm.connect() // unlisted: 404
            advanceUntilIdle()

            assertNotNull(vm.state.value.errorMessage)
            assertFalse(vm.state.value.showLogin)
            assertFalse(vm.state.value.isConnecting)
            assertEquals("http://stub.local", client.currentServerUrl)
        }

    @Test
    fun `an address that is not one is refused without asking anything`() =
        rule.test {
            val vm = AuthViewModel(client, session)
            vm.onServerUrlChange("   ")
            vm.connect()
            advanceUntilIdle()

            assertNotNull(vm.state.value.errorMessage)
            assertTrue(server.requested.isEmpty())
        }

    @Test
    fun `a re-auth prefill does not repoint the shared client`() =
        rule.test {
            val vm = viewModel()
            vm.prefill(serverUrl = "http://expired.local", username = "alice")

            assertEquals("http://stub.local", client.currentServerUrl)
            assertEquals("http://expired.local", vm.state.value.normalizedUrl)
            assertTrue(vm.state.value.showLogin)
        }

    @Test
    fun `a second Go while a probe runs does not start another`() =
        rule.test {
            var probes = 0
            val vm =
                viewModel {
                    probes++
                    awaitCancellation()
                }
            vm.onServerUrlChange("http://candidate.local")
            vm.connect()
            runCurrent()
            vm.connect()
            runCurrent()

            assertEquals(1, probes)
            assertTrue(vm.state.value.isConnecting)
        }

    @Test
    fun `cancelling a probe returns to an idle form without an error, and Go works again`() =
        rule.test {
            var probes = 0
            val vm =
                viewModel {
                    if (probes++ == 0) awaitCancellation()
                }
            vm.onServerUrlChange("http://candidate.local")
            vm.connect()
            runCurrent()
            vm.cancelAttempt()
            advanceUntilIdle()

            assertFalse(vm.state.value.isConnecting)
            assertNull(vm.state.value.errorMessage)
            assertFalse(vm.state.value.showLogin)

            vm.connect()
            advanceUntilIdle()
            assertTrue(vm.state.value.showLogin)
        }

    @Test
    fun `a second Go while signing in does not send the password again`() =
        rule.test {
            val vm = atPassword()
            val held = server.hold()
            vm.signIn {}
            runCurrent()
            assertEquals(1, held.count)
            vm.signIn {}
            runCurrent()
            assertEquals(1, held.count)

            server.resume()
            held.release()
            advanceUntilIdle()

            assertFalse(vm.state.value.isConnecting)
            assertEquals(1, server.asked(signIn))
        }

    @Test
    fun `a sign-in that works closes the sheet once and signs in to that server`() =
        rule.test {
            server.json(signIn, """{"User":{"Id":"u9","Name":"alice"},"AccessToken":"t9","ServerId":"s"}""")
            val vm = atPassword()
            var closed = 0
            vm.signIn { closed++ }
            advanceUntilIdle()

            assertEquals(1, closed)
            assertNull(vm.state.value.errorMessage)
            assertEquals("http://candidate.local", client.currentServerUrl)
            assertEquals("u9", session.currentUser.value?.id)
        }

    @Test
    fun `after a sign-in the form starts over, with no password left in it`() =
        rule.test {
            server.json(signIn, """{"User":{"Id":"u9","Name":"alice"},"AccessToken":"t9","ServerId":"s"}""")
            val vm = atPassword()
            vm.signIn {}
            advanceUntilIdle()

            assertEquals(AuthUiState(), vm.state.value)
        }

    @Test
    fun `closing the form forgets what was typed and stops the attempt`() =
        rule.test {
            val vm = atPassword()
            vm.reset()
            assertEquals(AuthUiState(), vm.state.value)

            var probing = true
            val slow =
                viewModel {
                    try {
                        awaitCancellation()
                    } finally {
                        probing = false
                    }
                }
            slow.onServerUrlChange("http://candidate.local")
            slow.connect()
            runCurrent()
            slow.reset()
            advanceUntilIdle()
            assertFalse("the attempt is over", probing)
            assertEquals(AuthUiState(), slow.state.value)
        }

    @Test
    fun `an expired session asks for the password of the same server and user`() =
        rule.test {
            saved = listOf(ServerConfig("a", "A", "http://a.local", "alice", "u1"))
            session.restoreSession()
            val vm = viewModel()
            vm.prefillExpired()
            assertEquals("not signed out by an expiry", AuthUiState(), vm.state.value)

            session.logout(LogoutReason.SESSION_EXPIRED)
            vm.prefillExpired()
            val expected =
                AuthUiState(serverUrl = "http://a.local", normalizedUrl = "http://a.local", username = "alice", showLogin = true)
            assertEquals(expected, vm.state.value)

            vm.useDifferentServer()
            vm.onServerUrlChange("http://b.local")
            vm.prefillExpired()
            assertEquals("what the user typed since stays", "http://b.local", vm.state.value.serverUrl)
        }

    @Test
    fun `a wrong password says so and keeps the form as typed`() =
        rule.test {
            server.fail(signIn, 401)
            val vm = atPassword()
            var closed = 0
            vm.signIn { closed++ }
            advanceUntilIdle()

            assertEquals(0, closed)
            assertNotNull(vm.state.value.errorMessage)
            assertEquals("alice", vm.state.value.username)
            assertFalse(vm.state.value.isConnecting)
            vm.dismissError()
            assertNull(vm.state.value.errorMessage)
        }

    @Test
    fun `choosing a different server goes back to an empty address and forgets the password`() =
        rule.test {
            val vm = atPassword()
            vm.useDifferentServer()

            val state = vm.state.value
            assertFalse(state.showLogin)
            assertEquals("", state.serverUrl)
            assertEquals("", state.password)
            assertNull(state.normalizedUrl)
        }

    @Test
    fun `a step back to the address keeps it, to be corrected, and forgets the password`() =
        rule.test {
            val vm = viewModel()
            vm.onServerUrlChange("candidate.local")
            vm.connect()
            advanceUntilIdle()
            vm.onPasswordChange("pw")
            vm.backToAddress()

            assertEquals(AuthUiState(serverUrl = "candidate.local"), vm.state.value)
        }

    // MARK: - Quick Connect

    /** The TV's form: offers Quick Connect, and starts with it. */
    private fun tvViewModel() =
        AuthViewModel(
            client = client,
            session = session,
            quickConnectService = JellyfinQuickConnectSignInService(client, session),
            startsWithQuickConnect = true,
        )

    private fun serverWithQuickConnect(enabled: Boolean) {
        server.json("/System/Info/Public", """{"ServerName":"Other"}""")
        server.json("/QuickConnect/Enabled", "$enabled")
        server.json("/QuickConnect/Initiate", """{"Secret":"abc123","Code":"482917"}""")
        server.json("/QuickConnect/Connect", """{"Secret":"abc123","Code":"482917"}""")
    }

    /** The phone's form: offers Quick Connect, and waits to be asked. */
    private fun phoneViewModel() =
        AuthViewModel(client = client, session = session, quickConnectService = JellyfinQuickConnectSignInService(client, session))

    @Test
    fun `the phone offers a code and gets one only when asked`() =
        rule.test {
            serverWithQuickConnect(enabled = true)
            val vm = phoneViewModel()
            vm.onServerUrlChange("http://candidate.local")
            vm.connect()
            advanceUntilIdle()

            assertTrue(vm.state.value.showLogin)
            assertTrue(vm.state.value.quickConnectOffered)
            assertEquals(QuickConnectSignInPhase.Idle, vm.quickConnectPhase.value)

            vm.startQuickConnect()
            runCurrent()
            assertEquals(QuickConnectSignInPhase.Waiting("482917"), vm.quickConnectPhase.value)
            vm.cancelQuickConnect()
        }

    @Test
    fun `signing in again offers a code once the server says it can`() =
        rule.test {
            serverWithQuickConnect(enabled = true)
            val vm = phoneViewModel()
            vm.prefill("http://candidate.local", "alice")
            assertTrue("the password can be typed at once", vm.state.value.showLogin)
            assertFalse(vm.state.value.quickConnectOffered)
            advanceUntilIdle()
            assertTrue(vm.state.value.quickConnectOffered)
        }

    @Test
    fun `on TV a saved server is asked again and shows a code, and approving it signs in`() =
        rule.test {
            serverWithQuickConnect(enabled = true)
            val vm = tvViewModel()
            vm.signInAgain("http://candidate.local", "alice")
            runCurrent()

            assertEquals("alice", vm.state.value.username)
            assertEquals(QuickConnectSignInPhase.Waiting("482917"), vm.quickConnectPhase.value)
            assertEquals("the live session is left alone", "http://stub.local", client.currentServerUrl)

            server.json("/QuickConnect/Connect", """{"Secret":"abc123","Code":"482917","Authenticated":true}""")
            server.json("/Users/AuthenticateWithQuickConnect", """{"User":{"Id":"u9","Name":"alice"},"AccessToken":"t9"}""")
            advanceTimeBy(QuickConnectSignIn.POLL_INTERVAL_MILLIS)
            runCurrent()

            assertEquals(QuickConnectSignInPhase.SignedIn, vm.quickConnectPhase.value)
            assertEquals("nothing typed before is left for the next sign-in", AuthUiState(), vm.state.value)
            assertEquals("u9", session.currentUser.value?.id)
        }

    @Test
    fun `on TV a server with Quick Connect off goes to the password`() =
        rule.test {
            serverWithQuickConnect(enabled = false)
            val vm = tvViewModel()
            vm.onServerUrlChange("http://candidate.local")
            vm.connect()
            advanceUntilIdle()

            assertTrue(vm.state.value.showLogin)
            assertFalse(vm.state.value.quickConnectOffered)
            assertEquals(QuickConnectSignInPhase.Idle, vm.quickConnectPhase.value)
        }

    @Test
    fun `choosing the password or another server stops the code`() =
        rule.test {
            serverWithQuickConnect(enabled = true)
            val leave = listOf(AuthViewModel::cancelQuickConnect, AuthViewModel::useDifferentServer, AuthViewModel::reset)
            for (leaveCode in leave) {
                val vm = tvViewModel()
                vm.onServerUrlChange("http://candidate.local")
                vm.connect()
                runCurrent()
                assertEquals(QuickConnectSignInPhase.Waiting("482917"), vm.quickConnectPhase.value)
                leaveCode(vm)
                val asked = server.requested.size
                advanceTimeBy(QuickConnectSignIn.POLL_INTERVAL_MILLIS * 5)
                runCurrent()

                assertEquals(QuickConnectSignInPhase.Idle, vm.quickConnectPhase.value)
                assertEquals(asked, server.requested.size)
            }
        }

    // region Servers on the network

    private fun finding(
        lan: JellyfinOnLan,
        probed: MutableList<String>,
    ) = AuthViewModel(client, session, probe = { probed += it }, localNetworks = { listOf(lan.network) })

    /** The network answers in its own time, which a test's clock knows nothing of. */
    private fun TestScope.found(vm: AuthViewModel): FoundServer {
        val end = System.nanoTime() + 10_000_000_000
        while (vm.localServers.value.servers
                .isEmpty() &&
            System.nanoTime() < end
        ) {
            runCurrent()
            Thread.sleep(10)
        }
        return vm.localServers.value.servers
            .single()
    }

    /**
     * Ends with the search really over: it listens on a thread of its own, and one that comes back to
     * `Dispatchers.Main` after its test fails the next.
     */
    private fun TestScope.with(
        vm: AuthViewModel,
        body: TestScope.() -> Unit,
    ) {
        try {
            body()
        } finally {
            val work = vm.viewModelScope.coroutineContext.job
            work.cancel()
            val end = System.nanoTime() + 10_000_000_000
            while (!work.isCompleted && System.nanoTime() < end) {
                runCurrent()
                Thread.sleep(10)
            }
        }
    }

    @Test
    fun `nobody is asked or contacted before the person says so`() =
        JellyfinOnLan("Attic", port = 8097).use { lan ->
            rule.test {
                val probed = mutableListOf<String>()
                val vm = finding(lan, probed)
                with(vm) {
                    assertEquals(LocalServerSearch(), vm.localServers.value)
                    assertEquals("without being asked", 0, lan.questions)

                    vm.findServers()
                    val server = found(vm)
                    assertEquals("found, and only listed", emptyList<String>(), probed)
                    assertEquals("", vm.state.value.serverUrl)

                    vm.pickServer(server)
                    assertEquals("http://127.0.0.1:8097", vm.state.value.serverUrl)
                    assertEquals("picked, and only filled in", emptyList<String>(), probed)

                    vm.connect()
                    advanceUntilIdle()
                    assertEquals("checked as a typed one is", listOf("http://127.0.0.1:8097"), probed)
                    assertTrue(vm.state.value.showLogin)
                    assertTrue("with its warning", isUnencryptedServerUrl(vm.state.value.normalizedUrl))
                    assertEquals("the search ends with its page", LocalServerSearch.Status.IDLE, vm.localServers.value.status)
                }
            }
        }

    @Test
    fun `an address is typed and connected to while the search goes on`() =
        JellyfinOnLan("Attic").use { lan ->
            rule.test {
                val probed = mutableListOf<String>()
                val vm = finding(lan, probed)
                with(vm) {
                    vm.findServers()
                    vm.onServerUrlChange("typed.example.com")
                    val server = found(vm)
                    assertEquals("what is typed stays", "typed.example.com", vm.state.value.serverUrl)
                    vm.connect()
                    vm.pickServer(server)
                    assertEquals("also from a late press", "typed.example.com", vm.state.value.serverUrl)
                    advanceUntilIdle()
                    assertEquals(listOf("https://typed.example.com"), probed)
                }
            }
        }

    @Test
    fun `a closed form forgets the servers it found`() =
        JellyfinOnLan("Attic").use { lan ->
            rule.test {
                val vm = finding(lan, mutableListOf())
                with(vm) {
                    vm.findServers()
                    found(vm)
                    vm.reset()
                    assertEquals(LocalServerSearch(), vm.localServers.value)
                }
            }
        }

    @Test
    fun `on TV too, a server found gets no request before the person connects, and no code until then`() =
        JellyfinOnLan("Attic").use { lan ->
            rule.test {
                serverWithQuickConnect(enabled = true)
                val vm =
                    AuthViewModel(
                        client = client,
                        session = session,
                        quickConnectService = JellyfinQuickConnectSignInService(client, session),
                        startsWithQuickConnect = true,
                        localNetworks = { listOf(lan.network) },
                    )
                with(vm) {
                    vm.findServers()
                    vm.pickServer(found(vm))
                    advanceTimeBy(10_000)
                    assertEquals(emptyList<String>(), server.requested)
                    assertEquals(QuickConnectSignInPhase.Idle, vm.quickConnectPhase.value)

                    vm.connect()
                    runCurrent()
                    assertTrue("${server.requested}", server.requested.any { "/QuickConnect/Initiate" in it })
                }
            }
        }

    // endregion
}

package dev.bitstorm.sashimi.ui.tv.auth

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import dev.bitstorm.sashimi.core.network.SignInFailure
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectFailure
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.core.quickconnect.ShownCode
import dev.bitstorm.sashimi.core.server.FoundServer
import dev.bitstorm.sashimi.core.server.LocalServerSearch
import dev.bitstorm.sashimi.core.server.LocalServerSearch.Status
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.auth.AuthUiState
import dev.bitstorm.sashimi.ui.auth.assertIsWhole
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.words
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val MESSAGE = "Your session has expired. Please sign in again."

private const val CODE = "482915"
private const val SERVER = "http://jellyfin.test"

/** The sign-in screen with a remote: what has focus on each step, and where Back goes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvSignInTest {
    @get:Rule
    val tv = TvComposeRule()

    private var state by mutableStateOf(AuthUiState())
    private var phase: QuickConnectSignInPhase by mutableStateOf(QuickConnectSignInPhase.Idle)
    private var search by mutableStateOf(LocalServerSearch())
    private var saved by mutableStateOf(emptyList<ServerConfig>())
    private val done = mutableListOf<String>()
    private var now = 0L
    private val shownCode = ShownCode { now }

    private val actions =
        TvSignInActions(
            onConnect = { done += "connect" },
            onCancelAttempt = { done += "cancel attempt" },
            onSignIn = { done += "sign in" },
            onStartQuickConnect = { done += "start code" },
            onCodeShown = shownCode::onShown,
            onCancelQuickConnect = { done += "password instead" },
            onUseDifferentServer = { done += "different server" },
            onBackToAddress = { done += "address" },
            onFindServers = { done += "find" },
            onPickServer = { done += "pick ${it.url}" },
        )

    private fun show(
        state: AuthUiState,
        phase: QuickConnectSignInPhase = QuickConnectSignInPhase.Idle,
        message: String? = null,
        onLeave: (() -> Unit)? = { done += "leave" },
    ) {
        this.state = state
        this.phase = phase
        tv.show { TvSignIn(this.state, this.phase, actions, message, onLeave, search, saved) }
    }

    private val connected = AuthUiState(showLogin = true, normalizedUrl = "http://jellyfin.test", quickConnectOffered = true)

    private fun assertShows(
        text: String,
        times: Int = 1,
    ) = tv.compose.onAllNodesWithText(text).assertCountEquals(times)

    @Test
    fun `the address has focus first, and Down then OK connects`() {
        show(AuthUiState(serverUrl = "jellyfin.test"))
        assertEquals("Server URL", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Connect", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("connect"), done)
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Server URL", tv.focusedText())
    }

    @Test
    fun `an empty address can't be sent`() {
        show(AuthUiState())
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `while connecting, focus stays put and Back stops the attempt`() {
        show(AuthUiState(serverUrl = "jellyfin.test"))
        tv.press(KEYCODE_DPAD_DOWN)
        state = state.copy(isConnecting = true)
        tv.compose.waitForIdle()
        assertEquals("Connecting…", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertEquals(listOf("cancel attempt"), done)
    }

    @Test
    fun `the code comes with the other ways in, and focus on the password one`() {
        show(connected, QuickConnectSignInPhase.Waiting(CODE))
        assertShows("482 915")
        assertShows("Sign in to jellyfin.test")
        assertEquals("Use Username and Password", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Use Different Server", tv.focusedText())
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("password instead"), done)
    }

    @Test
    fun `a code counts while its page is open, also with the app in the background`() {
        shownCode.onIssued(SERVER)
        show(connected, QuickConnectSignInPhase.Waiting(CODE))
        phase = QuickConnectSignInPhase.Requesting
        tv.compose.waitForIdle()
        now += 40_000
        assertFalse("its page isn't open", shownCode.wasPassedOver(SERVER))

        phase = QuickConnectSignInPhase.Waiting(CODE)
        tv.compose.waitForIdle()
        val app = tv.compose.activityRule.scenario
        app.moveToState(Lifecycle.State.CREATED)
        now += 40_000
        app.moveToState(Lifecycle.State.RESUMED)
        phase = QuickConnectSignInPhase.Requesting
        tv.compose.waitForIdle()
        assertTrue(shownCode.wasPassedOver(SERVER))
    }

    @Test
    fun `focus follows the retry button as it comes and goes`() {
        show(connected, QuickConnectSignInPhase.Waiting(CODE))
        phase = QuickConnectSignInPhase.Expired
        tv.compose.waitForIdle()
        assertShows("Code expired")
        assertEquals("Get New Code", tv.focusedText())

        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("start code"), done)
        phase = QuickConnectSignInPhase.Requesting
        tv.compose.waitForIdle()
        assertEquals("Use Username and Password", tv.focusedText())

        phase = QuickConnectSignInPhase.Failed(QuickConnectFailure.TurnedOff)
        tv.compose.waitForIdle()
        assertShows("Quick Connect is turned off on this server.")
        assertEquals("Try Again", tv.focusedText())
    }

    @Test
    fun `every control on the password step can be reached`() {
        show(connected.copy(username = ""))
        val seen = mutableListOf(tv.focusedText())
        repeat(2) {
            tv.press(KEYCODE_DPAD_DOWN)
            seen += tv.focusedText()
        }
        assertEquals(listOf("Username", "Password", "Sign In"), seen)
        // Down lands on whichever of the two is nearer; both are in reach.
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Use Quick Connect", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Use Different Server", tv.focusedText())
    }

    @Test
    fun `without Quick Connect the password step doesn't offer it`() {
        show(connected.copy(quickConnectOffered = false, username = "alice"))
        assertShows("Use Quick Connect", times = 0)
        // The name is known, so typing starts at the password.
        assertEquals("Password", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertEquals(listOf("address"), done)
    }

    @Test
    fun `Back goes from the password to the code to the address, then leaves`() {
        show(connected)
        tv.press(KEYCODE_BACK)
        phase = QuickConnectSignInPhase.Waiting(CODE)
        tv.compose.waitForIdle()
        tv.press(KEYCODE_BACK)
        state = AuthUiState()
        phase = QuickConnectSignInPhase.Idle
        tv.compose.waitForIdle()
        tv.press(KEYCODE_BACK)
        assertEquals(listOf("start code", "address", "leave"), done)
    }

    @Test
    fun `an expired session says so on every step`() {
        show(AuthUiState(), message = MESSAGE)
        assertShows(MESSAGE)
        state = connected
        phase = QuickConnectSignInPhase.Waiting(CODE)
        tv.compose.waitForIdle()
        assertShows(MESSAGE)
        phase = QuickConnectSignInPhase.Idle
        tv.compose.waitForIdle()
        assertShows(MESSAGE)
    }

    private fun found(count: Int) = List(count) { FoundServer("Server ${it + 1}", "http://192.0.2.${it + 1}:8096", "$it") }

    private fun titleTop() =
        tv.compose
            .onNodeWithText("Enter your Jellyfin server address")
            .fetchSemanticsNode()
            .positionInRoot.y

    @Test
    fun `with a remote alone, the servers on the network are found and one is picked`() {
        show(AuthUiState())
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertEquals("Find Servers on Network", tv.focusedText())
        assertEquals("nobody asked yet", emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_CENTER)

        search = LocalServerSearch(Status.SEARCHING)
        tv.compose.waitForIdle()
        assertEquals("Looking for Servers…", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("once is enough", listOf("find"), done)

        // Listed while it still looks, and the focus stays where it is.
        search = LocalServerSearch(Status.SEARCHING, found(1))
        tv.compose.waitForIdle()
        assertEquals("Looking for Servers…", tv.focusedText())
        search = LocalServerSearch(Status.FINISHED, found(8))
        tv.compose.waitForIdle()
        assertEquals("Find Servers on Network", tv.focusedText())
        assertEquals("Discovered Servers. 8.", tv.announced().last())
        repeat(8) {
            tv.press(KEYCODE_DPAD_DOWN)
            assertEquals("Server ${it + 1} 192.0.2.${it + 1}:8096", tv.focusedText())
            assertTrue("in view", tv.focusIsOnScreen())
        }
        assertTrue("wound on", titleTop() < 0)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("only filled in", listOf("find", "pick http://192.0.2.8:8096"), done)
        state = AuthUiState(serverUrl = "http://192.0.2.8:8096")
        tv.compose.waitForIdle()
        assertEquals("Connect", tv.focusedText())
        tv.compose.onNodeWithText("http://192.0.2.8:8096").assertIsDisplayed()
        val address = tv.compose.onNodeWithText("http://192.0.2.8:8096").fetchSemanticsNode()
        assertEquals("all of it in view", address.size.height.toFloat(), address.boundsInRoot.height, 1f)
        assertTrue("the page's start is back", titleTop() >= 0)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("connect", done.last())
    }

    @Test
    fun `the code's page says when nothing is encrypted`() {
        val warning = "This server uses http://, so your sign-in is sent unencrypted."
        show(connected, QuickConnectSignInPhase.Waiting(CODE))
        assertShows("Sign in to jellyfin.test")
        assertShows(warning)
        assertTrue(tv.focusedState().orEmpty().endsWith(warning))
        state = connected.copy(normalizedUrl = "https://jellyfin.test")
        tv.compose.waitForIdle()
        assertShows(warning, times = 0)
    }

    @Test
    @Config(fontScale = 2f)
    fun `a long address is there to the end`() {
        show(AuthUiState())
        val address = "192.0.2.124:18096/media/jellyfin-for-everybody-in-the-house"
        search = LocalServerSearch(Status.FINISHED, listOf(FoundServer("Attic", "http://$address", "1")))
        tv.compose.waitForIdle()
        tv.compose.onNodeWithText(address, useUnmergedTree = true).assertIsWhole()
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        assertEquals("Attic $address", tv.focusedText())
        tv.screenshot("signin-servers-largest-text")
        tv.press(KEYCODE_DPAD_CENTER)
        state = AuthUiState(serverUrl = "http://$address")
        tv.compose.waitForIdle()
        assertEquals("Connect", tv.focusedText())
        tv.compose.onNodeWithText("http://$address").assertIsDisplayed()
        tv.screenshot("signin-servers-largest-text-picked")
    }

    @Test
    fun `servers with one name are told apart`() {
        saved = listOf(ServerConfig("saved", "Attic", "https://media.example.com", "alice", "u1", jellyfinId = "1"))
        show(AuthUiState())
        search =
            LocalServerSearch(
                Status.FINISHED,
                listOf(FoundServer("Attic", "http://192.0.2.24:8096", "1"), FoundServer("Attic", "http://192.0.2.66:8096", "2")),
            )
        tv.compose.waitForIdle()
        val name = "Same name as your saved server at media.example.com"
        val twin = "Another server here has the same name"
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        assertEquals("Attic 192.0.2.24:8096 $name $twin", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Attic 192.0.2.66:8096 $name, but a different server $twin", tv.focusedText())
        tv.screenshot("signin-servers-same-name")
    }

    @Test
    fun `a typed address that fails leaves the focus where it was`() {
        show(AuthUiState(serverUrl = "jellyfin.test"))
        search = LocalServerSearch(Status.SEARCHING, found(1))
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("a search holds nothing up", listOf("connect"), done)
        state = state.copy(errorMessage = SignInFailure.UNREACHABLE.words)
        tv.compose.waitForIdle()
        assertEquals("Connect", tv.focusedText())
    }

    @Test
    fun `a search that came to nothing says why`() {
        show(AuthUiState())
        val reasons =
            listOf(
                Status.FINISHED to "No servers found on your network. Type the server's address above.",
                Status.NO_NETWORK to "Sashimi can only look for servers on Wi-Fi or a wired network. Type the server's address above.",
                Status.BLOCKED to
                    "Sashimi couldn't look for servers on your network. A VPN can prevent it. Type the server's address above.",
            )
        for ((status, reason) in reasons) {
            search = LocalServerSearch(status)
            tv.compose.waitForIdle()
            assertShows(reason)
            assertEquals(reason, tv.announced().last())
        }
    }

    @Test
    fun screenshots() {
        val named = connected.copy(normalizedUrl = "https://jellyfin.example.com")
        show(AuthUiState())
        tv.screenshot("signin-server")
        state = AuthUiState(serverUrl = "jellyfin.example.com", errorMessage = SignInFailure.UNREACHABLE.words)
        tv.screenshot("signin-server-error")
        state = AuthUiState()
        search =
            LocalServerSearch(
                Status.FINISHED,
                listOf(FoundServer("Lantern House", "http://192.0.2.10:8096", "1"), FoundServer("Attic", "http://192.0.2.24:8096", "2")),
            )
        tv.press(KEYCODE_DPAD_DOWN, times = 3)
        tv.screenshot("signin-servers-found")
        search = LocalServerSearch(Status.FINISHED)
        tv.screenshot("signin-servers-none")
        state = named
        phase = QuickConnectSignInPhase.Waiting(CODE)
        tv.screenshot("signin-quick")
        state = connected
        tv.screenshot("signin-quick-http")
        state = named
        phase = QuickConnectSignInPhase.Expired
        tv.screenshot("signin-quick-expired")
        phase = QuickConnectSignInPhase.Idle
        tv.screenshot("signin-password")
    }

    @Test
    fun `TalkBack reads out where to sign in, the code and what went wrong`() {
        show(connected, QuickConnectSignInPhase.Waiting(CODE), MESSAGE)
        assertEquals(listOf("Sign in to jellyfin.test. $MESSAGE"), tv.announced())
        // On the button, where the focus moving there can't cut it off.
        val code = tv.focusedState().orEmpty()
        assertTrue(code, code.startsWith("Your code is 4 8 2 9 1 5. On your phone or computer, open Jellyfin"))
        phase = QuickConnectSignInPhase.Expired
        tv.compose.waitForIdle()
        assertEquals("Get New Code", tv.focusedText())
        assertTrue(tv.focusedState().orEmpty().startsWith("Code expired"))
        phase = QuickConnectSignInPhase.Idle
        state = connected.copy(errorMessage = UiText.Raw("Wrong username or password."))
        tv.compose.waitForIdle()
        assertEquals("Wrong username or password.", tv.announced().last())
    }
}

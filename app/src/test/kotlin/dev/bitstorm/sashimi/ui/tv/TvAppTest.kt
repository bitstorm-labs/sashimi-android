package dev.bitstorm.sashimi.ui.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.quickconnect.JellyfinQuickConnectSignInService
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.session.TokenStore
import dev.bitstorm.sashimi.ui.auth.AuthViewModel
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.EmptyCoroutineContext

private const val EXPIRED = "Your session has expired. Please sign in again."

/** Which screen the TV app shows as the session changes, over a real session manager. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
class TvAppTest {
    @get:Rule
    val tv = TvComposeRule()

    private val server =
        HeldServer().apply {
            json("/System/Info/Public", """{"ServerName":"Attic"}""")
            json("/QuickConnect/Enabled", "true")
            json("/QuickConnect/Initiate", """{"Secret":"s","Code":"482915"}""")
            json("/QuickConnect/Connect", """{"Secret":"s","Code":"482915"}""")
        }

    private val saved =
        object : ServerStore {
            var servers =
                listOf(
                    ServerConfig("a", "Attic", "http://attic.test", "Alice", "1"),
                    ServerConfig("b", "Barn", "http://barn.test", "Bob", "2"),
                )
            var active: String? = "a"

            override fun loadServers() = servers

            override fun saveServers(servers: List<ServerConfig>) {
                this.servers = servers
            }

            override fun getActiveServerId() = active

            override fun setActiveServerId(id: String?) {
                active = id
            }
        }

    private val tokens =
        object : TokenStore {
            val values = mutableMapOf("accessToken.a" to "token")

            override fun get(key: String) = values[key]

            override fun save(
                value: String,
                key: String,
            ) = true.also { values[key] = value }

            override fun delete(key: String) {
                values.remove(key)
            }
        }

    private val session = SessionManager(server.client, saved, tokens, CoroutineScope(Dispatchers.Unconfined), EmptyCoroutineContext)

    private var timesOpened = 0

    private fun show() {
        val factory =
            viewModelFactory {
                initializer {
                    AuthViewModel(
                        client = server.client,
                        session = session,
                        quickConnectService = JellyfinQuickConnectSignInService(server.client, session),
                        startsWithQuickConnect = true,
                    )
                }
            }
        tv.show {
            // As where only Jellyfin is offered: the choice before it is TvPlexConnectTest's.
            TvApp(session, factory, offersPlex = false) { signInAgain ->
                LaunchedEffect(Unit) { timesOpened++ }
                TvButton("Signed in", onClick = {})
                signInAgain?.invoke()
            }
        }
    }

    private fun assertShows(
        text: String,
        times: Int = 1,
    ) = tv.compose.onAllNodesWithText(text).assertCountEquals(times)

    @Test
    fun `the sign-in screen stays away while the saved session is read`() {
        show()
        assertShows("Sashimi", times = 0)
        runBlocking { session.restoreSession() }
        tv.compose.waitForIdle()
        assertShows("Signed in")
    }

    @Test
    fun `an expired session returns to the same server with its message and a code`() {
        runBlocking { session.restoreSession() }
        show()
        session.logout(LogoutReason.SESSION_EXPIRED)
        tv.compose.waitForIdle()

        assertShows(EXPIRED)
        assertShows("Sign in to attic.test")
        assertShows("482 915")
    }

    @Test
    fun `signing out on purpose asks for an address, with no message`() {
        tokens.values.remove("accessToken.b")
        runBlocking { session.restoreSession() }
        show()
        session.logout()
        tv.compose.waitForIdle()

        assertShows(EXPIRED, times = 0)
        assertEquals("Server URL", tv.focusedText())
    }

    @Test
    fun `a saved server whose session expired asks to sign in, and Back returns to the live one`() {
        runBlocking { session.restoreSession() }
        show()
        session.switchServer("b")
        tv.compose.waitForIdle()
        assertShows("Sign in to barn.test")

        // From the code to the address, then out.
        tv.press(KEYCODE_BACK)
        tv.press(KEYCODE_BACK)

        assertNull(session.reauthServer.value)
        assertShows("Signed in")
        assertEquals("a", session.activeServerId.value)
        assertEquals("the app stayed as it was underneath", 1, timesOpened)
    }
}

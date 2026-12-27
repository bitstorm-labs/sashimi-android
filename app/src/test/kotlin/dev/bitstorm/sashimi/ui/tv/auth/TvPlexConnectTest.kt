package dev.bitstorm.sashimi.ui.tv.auth

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.PlexStandIn
import dev.bitstorm.sashimi.PlexStandIn.Companion.json
import dev.bitstorm.sashimi.core.quickconnect.JellyfinQuickConnectSignInService
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.ui.auth.AuthViewModel
import dev.bitstorm.sashimi.ui.tv.TvApp
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** Connecting a Plex server with a remote and with TalkBack, from the first run to a server that is active. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvPlexConnectTest {
    @get:Rule
    val tv = TvComposeRule()

    private val plex = PlexStandIn()
    private val session = plex.session
    private var timesOpened = 0

    private val signIn =
        viewModelFactory {
            initializer {
                val client = HeldServer().client
                AuthViewModel(client, session, quickConnectService = JellyfinQuickConnectSignInService(client, session))
            }
        }

    private fun show(offersPlex: Boolean = true) {
        runBlocking { session.restoreSession() }
        tv.show {
            TvApp(session, signIn, offersPlex, plex.connect) { cover ->
                LaunchedEffect(Unit) { timesOpened++ }
                if (cover == null) TvButton("Signed in", onClick = {}) else cover()
            }
        }
    }

    private fun shows(text: String) =
        tv.compose
            .onAllNodesWithText(text)
            .fetchSemanticsNodes()
            .isNotEmpty()

    /** Main's own queue only moves while the test is idle. */
    private fun untilShown(text: String) =
        tv.compose.waitUntil(5_000) {
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            tv.compose.waitForIdle()
            shows(text)
        }

    private fun choosePlex() {
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Sign in with Plex", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
    }

    @Test
    fun `without Plex the first run is the address of a Jellyfin server, as ever`() {
        show(offersPlex = false)
        assertEquals("Server URL", tv.focusedText())
        assertFalse(shows("Sign in with Plex"))
    }

    @Test
    fun `Jellyfin leads to its address, and Back to the choice`() {
        show()
        assertEquals("Sign in with Jellyfin", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Server URL", tv.focusedText())
        tv.press(KEYCODE_BACK)
        assertEquals("Sign in with Jellyfin", tv.focusedText())
    }

    @Test
    fun `a code signs in, and the ticked servers are added with the remote alone`() {
        show()
        choosePlex()
        untilShown("K 7 Q F")
        assertEquals("Cancel", tv.focusedText())
        assertTrue(tv.focusedState().orEmpty().contains("plex.tv/link and enter K 7 Q F"))
        assertTrue("the short code, not the page's", plex.asked.contains("POST /pins?strong=false"))
        plex.pinToken = "account-token"
        untilShown("Choose your Plex servers")
        assertEquals("Add 2 servers", tv.focusedText())
        assertTrue(tv.focusedState().orEmpty().contains("Signed in as moviefan"))
        assertTrue(tv.focusIsVisible())
        tv.press(KEYCODE_DPAD_RIGHT)
        // Whichever is beside it: the rest are one press away.
        val beside = tv.focusedWords()
        assertTrue("$beside", beside.any { it.startsWith("Your server") || it.startsWith("Shared by") })
        repeat(3) { tv.press(android.view.KeyEvent.KEYCODE_DPAD_UP) }
        assertEquals(listOf("Living Room", "Your server"), tv.focusedSpeech())
        tv.press(KEYCODE_DPAD_CENTER)
        assertTrue(shows("Add 1 server"))
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertEquals(listOf("Cabin (offline)", "Shared by Alex"), tv.focusedSpeech())
        tv.press(KEYCODE_DPAD_LEFT)
        while (tv.focusedText() != "Add 1 server") tv.press(android.view.KeyEvent.KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_CENTER)
        untilShown("Signed in")
        assertEquals(listOf("Movie Night"), session.servers.value.map { it.name })
    }

    @Test
    fun `Back on the code returns to the choice with nothing saved`() {
        show()
        choosePlex()
        untilShown("K 7 Q F")
        tv.press(KEYCODE_BACK)
        assertEquals("Sign in with Jellyfin", tv.focusedText())
        assertTrue(plex.tokens.values.isEmpty())
    }

    @Test
    fun `an account without servers says what to do, on the button`() {
        plex.servers = emptyList<String>().json()
        plex.pinToken = "account-token"
        show()
        choosePlex()
        untilShown("No Plex Servers")
        assertEquals("Check Again", tv.focusedText())
        assertTrue(tv.focusedState().orEmpty().contains("no servers you can use"))
        plex.servers = listOf(PlexStandIn.server("Living Room")).json()
        tv.press(KEYCODE_DPAD_CENTER)
        untilShown("Choose your Plex servers")
        assertEquals("Add 1 server", tv.focusedText())
    }

    @Test
    fun `an expired Plex session asks for a code, never a password`() {
        plex.saved("Living Room", token = "old")
        show()
        session.logout(LogoutReason.SESSION_EXPIRED)
        untilShown("K 7 Q F")
        assertTrue(shows("Your Plex session has expired. Please sign in again."))
        plex.pinToken = "account-token"
        untilShown("Signed in")
        assertEquals("the entry is the same one", listOf("Living Room"), session.servers.value.map { it.id })
    }

    @Test
    fun `a server that is no longer shared asks over the app, and Remove takes it away`() {
        plex.saved("Living Room", token = "one")
        val attic = plex.saved("Attic", token = "two", sharedBy = "Sam")
        show()
        session.reportUnshared(attic)
        untilShown("“Attic” is no longer shared with you")
        assertEquals("Not now", tv.focusedText())
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        untilShown("Signed in")
        assertEquals(listOf("Living Room"), session.servers.value.map { it.name })
        assertEquals("the app stayed as it was underneath", 1, timesOpened)
    }

    @Test
    fun `a kept server that refuses again is left for another one, which is named`() {
        plex.saved("Attic", token = "two", sharedBy = "Sam")
        plex.saved("Living Room", token = "one")
        show()
        session.reportUnshared(session.servers.value.first())
        untilShown("Not now")
        tv.press(KEYCODE_DPAD_CENTER)
        session.logout(LogoutReason.SESSION_EXPIRED)
        untilShown("Switched to “Living Room”")
        assertEquals("Living Room", session.activeServer?.name)
    }

    @Test
    fun `many servers scroll, with the one in focus always on screen`() {
        plex.servers = (1..14).map { PlexStandIn.server("Server $it") }.json()
        plex.pinToken = "account-token"
        show()
        choosePlex()
        untilShown("Add 14 servers")
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_DOWN, times = 14)
        assertEquals(listOf("Server 14", "Your server"), tv.focusedSpeech())
        assertTrue(tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_LEFT)
        assertTrue(tv.focusIsOnScreen())
    }
}

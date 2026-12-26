package dev.bitstorm.sashimi.ui.auth

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.PlexStandIn
import dev.bitstorm.sashimi.PlexStandIn.Companion.json
import dev.bitstorm.sashimi.core.quickconnect.JellyfinQuickConnectSignInService
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** First run, Add Server and signing in again on the phone, from the choice of server to one that is active. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h640dp-xhdpi")
class ConnectFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val plex = PlexStandIn()
    private val session = plex.session
    private var pagesOpened = 0
    private var pagesClosed = 0
    private val page = PlexPage({ pagesOpened++ }, { pagesClosed++ }, isPartOfApp = true)

    private val signIn =
        viewModelFactory {
            initializer {
                val client = HeldServer().client
                AuthViewModel(client, session, quickConnectService = JellyfinQuickConnectSignInService(client, session))
            }
        }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent { SashimiTheme { CompositionLocalProvider(LocalPlexPage provides page, content = content) } }
        compose.waitForIdle()
    }

    private fun showSignedOut(offersPlex: Boolean = true) {
        runBlocking { session.restoreSession() }
        show { SignedOut(session, offersPlex, signIn, plex.connect) }
    }

    private fun text(text: String): SemanticsNodeInteraction = compose.onNodeWithText(text)

    private fun shows(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** Main's own queue only moves while the test is idle. */
    private fun until(condition: () -> Boolean) =
        compose.waitUntil(5_000) {
            ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
            compose.waitForIdle()
            condition()
        }

    private fun untilShown(text: String) = until { shows(text) }

    private fun assertGone(text: String) = compose.onAllNodesWithText(text).assertCountEquals(0)

    @Test
    fun `without Plex the first run is the address of a Jellyfin server, as ever`() {
        showSignedOut(offersPlex = false)
        text("Connect to Server").assertExists()
        assertGone("Sign in with Plex")
        assertGone("Cancel")
    }

    @Test
    fun `Jellyfin leads to its form and back`() {
        showSignedOut()
        text("Connect to your media server").assertExists()
        text("Sign in with Jellyfin").performClick()
        text("Connect to Server").assertExists()
        text("Cancel").performClick()
        text("Sign in with Plex").assertExists()
        text("Sign in with Jellyfin").performClick()
        compose.waitForIdle()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        text("Sign in with Plex").assertExists()
    }

    @Test
    fun `Plex opens its page, lists the servers and adds the ticked ones`() {
        showSignedOut()
        text("Sign in with Plex").performClick()
        until { pagesOpened == 1 }
        text("Waiting for Plex…").assertExists()
        plex.pinToken = "account-token"
        untilShown("Choose your Plex servers")
        assertEquals("Plex's page is put away", 1, pagesClosed)
        text("Living Room").assertIsOn()
        text("Shared by Sam").assertExists()
        text("Cabin (offline)").assertIsOff()
        text("Add 2 servers").assertExists()
        text("Movie Night").performClick()
        text("Add 1 server").performClick()
        until { session.isAuthenticated.value }
        assertEquals(listOf("Living Room"), session.servers.value.map { it.name })
    }

    @Test
    fun `closing Plex's page halfway returns to the choice with nothing saved`() {
        showSignedOut()
        text("Sign in with Plex").performClick()
        until { pagesOpened == 1 }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        untilShown("Sign in with Jellyfin")
        assertTrue(plex.tokens.values.isEmpty())
        assertTrue(plex.store.saved.isEmpty())
    }

    @Test
    fun `turning the phone keeps the sign-in, and opens no second page`() {
        runBlocking { session.restoreSession() }
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            SashimiTheme { CompositionLocalProvider(LocalPlexPage provides page) { SignedOut(session, true, signIn, plex.connect) } }
        }
        text("Sign in with Plex").performClick()
        until { pagesOpened == 1 }
        restoration.emulateSavedInstanceStateRestore()
        plex.pinToken = "account-token"
        untilShown("Choose your Plex servers")
        assertEquals(1, pagesOpened)
        assertEquals(1, plex.asked.count { it.startsWith("POST") })
    }

    @Test
    fun `an expired Plex session opens Plex, never the Jellyfin form, and can be left`() {
        plex.saved("Living Room", token = "old")
        showSignedOut()
        compose.runOnUiThread { session.logout(LogoutReason.SESSION_EXPIRED) }
        until { pagesOpened == 1 }
        text("Your Plex session has expired. Please sign in again.").assertExists()
        assertGone("Username")
        text("Cancel").performClick()
        text("Connect to your media server").assertExists()
        assertEquals("it is still there to sign in to", 1, session.servers.value.size)
    }

    @Test
    fun `a server that is gone from the account asks to be removed`() {
        plex.saved("Attic", token = "old", sharedBy = "Sam")
        runBlocking { session.restoreSession() }
        show {
            SignedOut(session, true, signIn, plex.connect)
            UnsharedServerDialog(session)
        }
        compose.runOnUiThread { session.logout(LogoutReason.SESSION_EXPIRED) }
        plex.pinToken = "account-token"
        untilShown("“Attic” is no longer shared with you")
        text("Not now").performClick()
        text("Connect to your media server").assertExists()
        compose.runOnUiThread { session.reportUnshared(session.servers.value.single(), asksAgain = true) }
        text("Remove").performClick()
        compose.waitForIdle()
        assertTrue(session.servers.value.isEmpty())
        assertNull(session.unsharedServer.value)
    }

    @Test
    fun `an account without servers can be left for another`() {
        plex.servers = emptyList<String>().json()
        plex.pinToken = "account-token"
        showSignedOut()
        text("Sign in with Plex").performClick()
        untilShown("No Plex Servers")
        plex.username = "sam"
        plex.servers = listOf(PlexStandIn.server("Living Room")).json()
        text("Use Another Account").performClick()
        untilShown("Signed in as sam")
    }

    @Test
    fun `plex tv out of reach says so, and tries again`() {
        plex.servers = null
        plex.pinToken = "account-token"
        showSignedOut()
        text("Sign in with Plex").performClick()
        untilShown("Couldn't reach Plex. Check your connection and try again.")
        plex.servers = listOf(PlexStandIn.server("Living Room")).json()
        text("Try Again").performClick()
        untilShown("Choose your Plex servers")
    }

    @Test
    fun `Add Server marks what is there, and Cancel goes back to the choice`() {
        plex.saved("Living Room", token = "token")
        runBlocking {
            session.restoreSession()
            plex.account.adopt("account-token")
        }
        var closed = 0
        show { AddServerSheet(onClose = { closed++ }, offersPlex = true, signIn, plex.connect) }
        text("Sign in with Plex").performClick()
        untilShown("Your server · Added")
        text("Living Room").assertIsNotEnabled()
        text("Add 1 server").assertExists()
        text("Cancel").performClick()
        text("Sign in with Jellyfin").assertExists()
        text("Cancel").performClick()
        assertEquals(1, closed)
        assertEquals("no sign-in was needed", 0, pagesOpened)
    }

    @Test
    fun `at twice the text size everything can still be reached`() {
        plex.pinToken = "account-token"
        runBlocking { session.restoreSession() }
        show {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                SignedOut(session, true, signIn, plex.connect)
            }
        }
        text("Sign in with Plex").performScrollTo().performClick()
        untilShown("Choose your Plex servers")
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Cabin (offline)"))
        list.performScrollToNode(hasText("Use Another Account"))
        text("Add 2 servers").performClick()
        until { session.servers.value.size == 2 }
    }
}

package dev.bitstorm.sashimi.ui.auth

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.core.quickconnect.ShownCode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The phone's Quick Connect code. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class QuickConnectEntryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var phase: QuickConnectSignInPhase by mutableStateOf(QuickConnectSignInPhase.Requesting)

    private fun go(to: QuickConnectSignInPhase) {
        phase = to
        compose.waitForIdle()
    }

    @Test
    fun `a code counts while its page is open, also with the app in the background`() {
        var now = 0L
        val code = ShownCode { now }
        compose.setContent { QuickConnectEntry(phase, SERVER, onNewCode = {}, onCodeShown = code::onShown, onCancel = {}, Modifier) }
        code.onIssued(SERVER)
        go(QuickConnectSignInPhase.Waiting("482917"))
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        now += 29_999
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        go(QuickConnectSignInPhase.Requesting)
        now += 40_000
        assertFalse("a moment short, and its page is closed", code.wasPassedOver(SERVER))

        go(QuickConnectSignInPhase.Waiting("482917"))
        now += 1
        go(QuickConnectSignInPhase.Requesting)
        assertTrue(code.wasPassedOver(SERVER))
    }

    @Test
    fun `the page says which server the code is for, and when nothing is encrypted`() {
        var server by mutableStateOf("http://192.0.2.9:8096")
        compose.setContent { QuickConnectEntry(phase, server, onNewCode = {}, onCodeShown = {}, onCancel = {}, Modifier) }
        for (each in listOf(
            QuickConnectSignInPhase.Requesting,
            QuickConnectSignInPhase.Waiting("482917"),
            QuickConnectSignInPhase.Expired,
        )) {
            go(each)
            compose.onNodeWithText("Sign in to 192.0.2.9:8096").assertExists()
            compose.onNodeWithText("This server uses http://, so your sign-in is sent unencrypted.").assertExists()
        }
        server = "https://media.example.com"
        compose.onNodeWithText("Sign in to media.example.com").assertExists()
        compose.onNodeWithText("This server uses http://", substring = true).assertDoesNotExist()
    }

    private companion object {
        const val SERVER = "http://jellyfin.test"
    }
}

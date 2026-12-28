package dev.bitstorm.sashimi.ui.requests

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Signing in to Requests with another Plex account than the one the browser knows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlexSignInButtonTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var signIns = 0

    private val useAnother =
        "Your browser may still be signed in to Plex, and would sign you in with the same account again. " +
            "On Plex's page, sign out first, then sign in with the other account."

    private fun press(signsOutFirst: Boolean) {
        compose.setContent { PlexSignInButton(isEnabled = true, signsOutFirst = { signsOutFirst }) { signIns++ } }
        compose.onNodeWithText("Sign in with Plex").performClick()
    }

    @Test
    fun `it says to sign out on Plex's page first where the browser would go on as the same one`() {
        press(signsOutFirst = true)
        compose.onNodeWithText(useAnother).assertExists()
        assertEquals(0, signIns)
        compose.onNodeWithText("Open Plex's Page").performClick()
        assertEquals(1, signIns)
        compose.onNodeWithText(useAnother).assertDoesNotExist()
    }

    @Test
    fun `cancelled, nothing opens`() {
        press(signsOutFirst = true)
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, signIns)
        compose.onNodeWithText(useAnother).assertDoesNotExist()
    }

    @Test
    fun `otherwise Plex's page opens at once`() {
        press(signsOutFirst = false)
        assertEquals(1, signIns)
    }
}

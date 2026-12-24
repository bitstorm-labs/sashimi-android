package dev.bitstorm.sashimi.ui.tv.lists

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.bitstorm.sashimi.core.lists.ConnectPlexOutcome
import dev.bitstorm.sashimi.core.seerr.PlexPin
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Linking Plex from a TV: a code to enter elsewhere, and no browser. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvPlexCodeTest {
    @get:Rule
    val tv = TvComposeRule()

    /** One per try. */
    private val attempts = mutableListOf<Attempt>()

    private class Attempt(
        val resumed: PlexPin?,
        val onPin: (PlexPin) -> Unit,
        val stillWaiting: () -> Boolean,
    ) {
        val outcome = CompletableDeferred<ConnectPlexOutcome>()
    }

    private var isShown by mutableStateOf(true)

    private fun show() =
        tv.show {
            if (isShown) {
                TvPlexCode(onDone = { isShown = false }, scope = CoroutineScope(Dispatchers.Main)) { resume, onPin, stillWaiting ->
                    Attempt(resume, onPin, stillWaiting).also { attempts += it }.outcome.await()
                }
            }
        }

    private fun giveCode(code: String) {
        attempts.last().onPin(PlexPin(attempts.size, code))
        tv.compose.waitForIdle()
    }

    private fun end(outcome: ConnectPlexOutcome) {
        attempts.last().outcome.complete(outcome)
        tv.compose.waitForIdle()
    }

    @Test
    fun `it shows the code, starts no browser, and closes by itself once linked`() {
        show()
        tv.text("Getting a code…").assertExists()
        giveCode("QK7M")
        tv.text("plex.tv/link").assertExists()
        tv.text("Q K 7 M").assertExists()
        val spoken = "On your phone or computer, go to plex.tv/link and enter Q K 7 M. Waiting… this screen continues on its own."
        assertEquals(listOf(spoken), tv.announced())
        assertEquals("Cancel", tv.focusedText())
        tv.screenshot("plex-code")
        assertNull("nothing else may open", shadowOf(tv.compose.activity).nextStartedActivity)
        end(ConnectPlexOutcome.Linked)
        assertFalse(isShown)
        assertNull(shadowOf(tv.compose.activity).nextStartedActivity)
    }

    @Test
    fun `an expired code can be replaced by a new one`() {
        show()
        giveCode("QK7M")
        end(ConnectPlexOutcome.Expired)
        tv.text("The Plex code expired. Try again.").assertExists()
        assertEquals(listOf("The Plex code expired. Try again."), tv.announced())
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(2, attempts.size)
        assertNull("the old code is not used again", attempts.last().resumed)
        assertEquals("Cancel", tv.focusedText())
        giveCode("AB12")
        tv.text("A B 1 2").assertExists()
    }

    @Test
    fun `Back and Cancel close it, and stop the waiting`() {
        show()
        giveCode("QK7M")
        assertTrue(attempts.last().stillWaiting())
        tv.press(KEYCODE_BACK)
        assertFalse(isShown)
        assertFalse(attempts.last().stillWaiting())
        isShown = true
        tv.compose.waitForIdle()
        tv.press(KEYCODE_DPAD_CENTER)
        assertFalse(isShown)
    }
}

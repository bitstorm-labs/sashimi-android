package dev.bitstorm.sashimi.ui.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_A
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_ENTER
import android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.input.ImeAction
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.ui.auth.AuthUiState
import dev.bitstorm.sashimi.ui.tv.auth.TvSignIn
import dev.bitstorm.sashimi.ui.tv.auth.TvSignInActions
import dev.bitstorm.sashimi.ui.tv.focus.SECOND_NEXT_MS
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvTextField
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** When the TV's own keyboard opens. */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
class TvTextFieldTest {
    @get:Rule
    val tv = TvComposeRule()

    /** Typing sessions open now. Android shows its keyboard for as long as there is one. */
    private var sessions = 0

    private val keyboard =
        object : PlatformTextInputInterceptor {
            override suspend fun interceptStartInputMethod(
                request: PlatformTextInputMethodRequest,
                nextHandler: PlatformTextInputSession,
            ): Nothing {
                sessions++
                isUp = true
                try {
                    awaitCancellation()
                } finally {
                    sessions--
                    isUp = sessions > 0
                }
            }
        }

    private var isUp = false

    private val controller =
        object : SoftwareKeyboardController {
            override fun show() {
                isUp = true
            }

            override fun hide() {
                isUp = false
            }
        }

    private fun showWithKeyboard(content: @Composable () -> Unit) =
        tv.show(isKeyboardShown = { isUp }) {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides controller) {
                InterceptPlatformTextInput(keyboard, content)
            }
        }

    private var submitted = 0

    private fun showField() {
        val field = FocusRequester()
        showWithKeyboard {
            var text by remember { mutableStateOf("") }
            Column {
                TvTextField(
                    "Server URL",
                    text,
                    { text = it },
                    Modifier.focusRequester(field),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { submitted++ }),
                )
                TvButton("Connect", onClick = {})
            }
            LaunchedEffect(Unit) { field.requestFocus() }
        }
    }

    @Test
    fun `the keyboard stays away on focus, opens on OK, and closes on leaving`() {
        showField()
        assertEquals("Server URL", tv.focusedText())
        assertEquals("moving onto the field", 0, sessions)

        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("OK", 1, sessions)

        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Connect", tv.focusedText())
        assertEquals("leaving", 0, sessions)

        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Server URL", tv.focusedText())
        assertEquals("coming back", 0, sessions)
    }

    @Test
    fun `submitting closes the keyboard, or it hides what went wrong`() {
        showField()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_ENTER)
        assertEquals(1, submitted)
        assertEquals(0, sessions)
        assertEquals("Server URL", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("to correct it", 1, sessions)
    }

    @Test
    fun `a pointer's click opens the keyboard`() {
        showField()
        tv.compose.onNodeWithContentDescription("Server URL").performClick()
        tv.compose.waitForIdle()
        assertEquals(1, sessions)
    }

    @Test
    fun `Enter opens the keyboard like OK, and submits once typing`() {
        for (key in listOf(KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER)) {
            if (key == KEYCODE_ENTER) showField() else tv.press(KEYCODE_DPAD_DOWN).also { tv.press(KEYCODE_DPAD_UP) }
            submitted = 0
            assertEquals(0, sessions)

            tv.hold(key, repeats = 5)
            tv.release(key)
            assertEquals("Enter", 1, sessions)
            assertEquals("holding it doesn't submit an empty field", 0, submitted)

            tv.press(key)
            assertEquals("Enter while typing", 1, submitted)
        }
    }

    @Test
    fun `Next on the username goes on typing in the password, and the keyboard never closes between`() {
        showWithKeyboard {
            TvSignIn(
                AuthUiState(showLogin = true, normalizedUrl = "https://jellyfin.example.com"),
                QuickConnectSignInPhase.Idle,
                TvSignInActions(),
            )
        }
        assertEquals("Username", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.compose.mainClock.autoAdvance = false
        tv.press(KEYCODE_ENTER)
        val open = mutableListOf(sessions)
        repeat(10) {
            tv.compose.mainClock.advanceTimeByFrame()
            tv.compose.waitForIdle()
            open += sessions
        }
        tv.compose.mainClock.autoAdvance = true
        assertEquals("Password", tv.focusedText())
        // One that closes for a moment comes back for good only sometimes.
        assertEquals("the keyboard is up in every frame", List(11) { 1 }, open)
    }

    /** On the password, with the username's Next just pressed. */
    private fun pressNext() {
        showWithKeyboard {
            var state by remember {
                mutableStateOf(AuthUiState(showLogin = true, normalizedUrl = "https://jellyfin.example.com", username = "ash"))
            }
            TvSignIn(
                state,
                QuickConnectSignInPhase.Idle,
                TvSignInActions(onPasswordChange = { state = state.copy(password = it) }, onSignIn = { submitted++ }),
            )
        }
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Username", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_ENTER)
        assertEquals("Password", tv.focusedText())
    }

    @Test
    fun `Next pressed twice doesn't sign in without a password`() {
        pressNext()
        ShadowSystemClock.advanceBy(Duration.ofMillis(SECOND_NEXT_MS - 100))
        tv.press(KEYCODE_ENTER)
        assertEquals(0, submitted)
        assertEquals("still typing", 1, sessions)
    }

    @Test
    fun `a password left empty can be sent a moment after Next`() {
        pressNext()
        ShadowSystemClock.advanceBy(Duration.ofMillis(SECOND_NEXT_MS))
        tv.press(KEYCODE_ENTER)
        assertEquals(1, submitted)
    }

    @Test
    fun `a password typed at once can be sent at once`() {
        pressNext()
        tv.press(KEYCODE_A)
        tv.press(KEYCODE_ENTER)
        assertEquals(1, submitted)
    }
}

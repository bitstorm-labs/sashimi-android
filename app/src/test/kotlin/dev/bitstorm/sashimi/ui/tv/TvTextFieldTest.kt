package dev.bitstorm.sashimi.ui.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvTextField
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
                try {
                    awaitCancellation()
                } finally {
                    sessions--
                }
            }
        }

    @Test
    fun `the keyboard stays away on focus, opens on OK, and closes on leaving`() {
        val field = FocusRequester()
        tv.show {
            InterceptPlatformTextInput(keyboard) {
                var text by remember { mutableStateOf("") }
                Column {
                    TvTextField("Server URL", text, { text = it }, Modifier.focusRequester(field))
                    TvButton("Connect", onClick = {})
                }
                LaunchedEffect(Unit) { field.requestFocus() }
            }
        }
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
}

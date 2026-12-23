package dev.bitstorm.sashimi.ui.tv

import android.app.Application
import android.view.KeyEvent
import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.ACTION_UP
import android.view.KeyEvent.KEYCODE_A
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_ENTER
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.input.ImeAction
import dev.bitstorm.sashimi.ui.tv.focus.KEYBOARD_CLOSES_MS
import dev.bitstorm.sashimi.ui.tv.focus.KEYBOARD_OPENS_MS
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvTextField
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/**
 * A remote's keys beside a TV keyboard that never lets go of them, as Google's
 * does once a submitted field has closed it: whatever it is offered is gone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
class TvKeyFrameTest {
    @get:Rule
    val tv = TvComposeRule()

    private var isKeyboardShown = false
    private var isSubmitted by mutableStateOf(false)
    private var hasLeft by mutableStateOf(false)
    private var submissions = 0
    private var pressed = 0

    /** What Android does with a key: the views above the keyboard, the keyboard, the app. */
    private fun send(
        key: Int,
        action: Int,
        repeatCount: Int = 0,
    ): Boolean {
        val event = KeyEvent(1_000, 1_000, action, key, repeatCount)
        var reachedKeyboard = false
        tv.compose.runOnUiThread {
            reachedKeyboard =
                !tv.compose.activity.window.decorView
                    .dispatchKeyEventPreIme(event)
        }
        tv.compose.waitForIdle()
        return reachedKeyboard
    }

    /** Whether the keyboard got any of it. */
    private fun press(key: Int): Boolean = listOf(send(key, ACTION_DOWN), send(key, ACTION_UP)).any { it }

    private fun showAddress(onBack: (() -> Unit)? = null) =
        tv.show(isKeyboardShown = { isKeyboardShown }) {
            BackHandler(enabled = onBack != null) { onBack?.invoke() }
            val first = remember(isSubmitted, hasLeft) { FocusRequester() }
            LaunchedEffect(isSubmitted, hasLeft) { first.requestFocus() }
            Row {
                if (hasLeft) {
                    TvButton("Elsewhere", onClick = {}, Modifier.focusRequester(first))
                } else if (isSubmitted) {
                    TvButton("Password", onClick = { pressed++ }, Modifier.focusRequester(first))
                    TvButton("Different Server", onClick = {})
                } else {
                    TvTextField(
                        "Server URL",
                        "jellyfin.example.com",
                        onValueChange = {},
                        Modifier.focusRequester(first),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submissions++.also { isSubmitted = true } }),
                    )
                }
            }
        }

    /** The keyboard's own Go key, which reaches the field as Enter while OK is still down. */
    private fun pressGo() {
        press(KEYCODE_DPAD_CENTER)
        isKeyboardShown = true
        send(KEYCODE_DPAD_CENTER, ACTION_DOWN)
        tv.press(KEYCODE_ENTER)
    }

    private fun submit() {
        pressGo()
        isKeyboardShown = false
        pass(KEYBOARD_CLOSES_MS)
        assertEquals("Password", tv.focusedText())
    }

    private fun pass(ms: Long) {
        tv.compose.mainClock.advanceTimeBy(ms)
        tv.compose.waitForIdle()
    }

    @Test
    fun `after typing, OK and the arrows reach the next page`() {
        showAddress()
        submit()
        send(KEYCODE_DPAD_CENTER, ACTION_UP)

        press(KEYCODE_DPAD_CENTER)
        assertEquals("OK", 1, pressed)
        press(KEYCODE_DPAD_RIGHT)
        assertEquals("Different Server", tv.focusedText())
    }

    @Test
    fun `a field is submitted once the keyboard has closed`() {
        showAddress()
        pressGo()
        pass(KEYBOARD_CLOSES_MS / 2)
        assertEquals("still closing", 0, submissions)
        isKeyboardShown = false
        pass(100)
        assertEquals(1, submissions)
    }

    @Test
    fun `a keyboard that never says it closed doesn't hold the field up for good`() {
        showAddress()
        pressGo()
        pass(KEYBOARD_CLOSES_MS + 100)
        assertEquals(1, submissions)
    }

    /** On a page that stays, as the address does while it connects. */
    private fun assertChangesNothing(another: () -> Unit) {
        val field = FocusRequester()
        val calls = mutableListOf<String>()
        val controller =
            object : SoftwareKeyboardController {
                override fun show() {
                    calls += "show"
                }

                override fun hide() {
                    calls += "hide"
                }
            }
        tv.show(isKeyboardShown = { isKeyboardShown }) {
            CompositionLocalProvider(LocalSoftwareKeyboardController provides controller) {
                TvTextField(
                    "Server URL",
                    "jellyfin.example.com",
                    onValueChange = {},
                    Modifier.focusRequester(field),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { calls += "submit" }),
                )
            }
            LaunchedEffect(Unit) { field.requestFocus() }
        }
        pressGo()
        send(KEYCODE_DPAD_CENTER, ACTION_UP)
        another()
        isKeyboardShown = false
        pass(KEYBOARD_CLOSES_MS + 100)
        assertEquals(listOf("hide", "submit"), calls)
    }

    @Test
    fun `Go again while the keyboard closes doesn't submit twice`() =
        assertChangesNothing {
            // The keyboard's Go comes straight to the field, a real keyboard's Enter as a key.
            tv.compose.onNodeWithContentDescription("Server URL").performImeAction()
            tv.press(KEYCODE_ENTER)
        }

    @Test
    fun `OK while the keyboard closes doesn't bring it back`() = assertChangesNothing { tv.press(KEYCODE_DPAD_CENTER) }

    @Test
    fun `leaving while the keyboard closes submits nothing`() {
        showAddress()
        pressGo()
        tv.compose.runOnUiThread { hasLeft = true }
        tv.compose.waitForIdle()
        isKeyboardShown = false
        pass(KEYBOARD_CLOSES_MS + 100)
        assertEquals("Elsewhere", tv.focusedText())
        assertEquals(0, submissions)
    }

    @Test
    fun `Back while the keyboard closes submits nothing`() {
        showAddress()
        pressGo()
        tv.compose.runOnUiThread { tv.compose.activity.dispatchKeyEvent(KeyEvent(ACTION_DOWN, KEYCODE_BACK)) }
        isKeyboardShown = false
        pass(KEYBOARD_CLOSES_MS + 100)
        assertEquals(0, submissions)
    }

    @Test
    fun `while a field is typed in, every key is the keyboard's, held ones and Back too`() {
        showAddress()
        assertEquals("OK opens it", false, press(KEYCODE_DPAD_CENTER))
        for (stage in listOf("on its way up", "up")) {
            isKeyboardShown = stage == "up"
            for (key in listOf(
                KEYCODE_DPAD_CENTER,
                KEYCODE_DPAD_LEFT,
                KEYCODE_DPAD_RIGHT,
                KEYCODE_DPAD_UP,
                KEYCODE_DPAD_DOWN,
                KEYCODE_BACK,
            )) {
                assertEquals("$key, $stage", true, send(key, ACTION_DOWN))
                assertEquals("$key held, $stage", true, send(key, ACTION_DOWN, repeatCount = 5))
                assertEquals("$key let go, $stage", true, send(key, ACTION_UP))
            }
        }
    }

    @Test
    fun `the OK that submits, held, doesn't press the next page`() {
        showAddress()
        submit()
        assertEquals("a repeat", true, send(KEYCODE_DPAD_CENTER, ACTION_DOWN, repeatCount = 5))
        assertEquals("its release", true, send(KEYCODE_DPAD_CENTER, ACTION_UP))
        assertEquals(0, pressed)
    }

    @Test
    fun `a keyboard closed with Back gives the remote back, and OK opens it again`() {
        showAddress()
        press(KEYCODE_DPAD_CENTER)
        isKeyboardShown = true
        press(KEYCODE_BACK)
        isKeyboardShown = false
        assertEquals("OK", false, press(KEYCODE_DPAD_CENTER))
        assertEquals("the keyboard is wanted again", true, press(KEYCODE_DPAD_DOWN))
    }

    @Test
    fun `a keyboard that doesn't come up gives the remote back, and OK asks for it again`() {
        showAddress()
        press(KEYCODE_DPAD_CENTER)
        assertEquals("it may be on its way", true, press(KEYCODE_DPAD_CENTER))
        ShadowSystemClock.advanceBy(Duration.ofMillis(KEYBOARD_OPENS_MS))
        assertEquals("OK", false, press(KEYCODE_DPAD_CENTER))
        assertEquals("the keyboard is wanted again", true, press(KEYCODE_DPAD_DOWN))
    }

    /** As on a slow TV that has just started: nothing shows for seconds, and people press again. */
    @Test
    fun `a keyboard that comes up late gets the keys as soon as it does`() {
        showAddress()
        for (late in listOf(3, 5)) {
            repeat(late) {
                press(KEYCODE_DPAD_CENTER)
                ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
            }
            ShadowSystemClock.advanceBy(Duration.ofMillis(KEYBOARD_OPENS_MS))
            isKeyboardShown = true
            for (key in listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN, KEYCODE_BACK)) {
                assertEquals("$key after $late s", true, press(key))
            }
            assertEquals("Server URL", tv.focusedText())
            assertEquals("submitted meanwhile", 0, submissions)
            isKeyboardShown = false
        }
    }

    @Test
    fun `Enter for OK doesn't submit before the keyboard is up`() {
        showAddress()
        repeat(4) { tv.press(KEYCODE_ENTER) }
        pass(KEYBOARD_CLOSES_MS + 100)
        assertEquals(0, submissions)
        assertEquals("Server URL", tv.focusedText())
        isKeyboardShown = true
        tv.press(KEYCODE_ENTER)
        pass(KEYBOARD_CLOSES_MS + 100)
        assertEquals("once it is up", 1, submissions)
    }

    @Test
    fun `Enter submits what a real keyboard typed`() {
        showAddress()
        tv.press(KEYCODE_ENTER)
        tv.press(KEYCODE_A)
        tv.press(KEYCODE_ENTER)
        pass(KEYBOARD_CLOSES_MS + 100)
        assertEquals(1, submissions)
    }

    @Test
    fun `Enter submits text that a phone's remote app put in`() {
        showAddress()
        tv.press(KEYCODE_ENTER)
        tv.compose.onNodeWithContentDescription("Server URL").performTextInput("a")
        tv.press(KEYCODE_ENTER)
        pass(KEYBOARD_CLOSES_MS + 100)
        assertEquals(1, submissions)
    }

    @Test
    fun `Back before the keyboard is up takes back the OK, and only the next one leaves`() {
        var left = 0
        showAddress(onBack = { left++ })
        press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertEquals("left", 0, left)
        assertEquals("Server URL", tv.focusedText())
        assertEquals("no longer waiting for the keyboard", false, press(KEYCODE_DPAD_LEFT))
        tv.press(KEYCODE_BACK)
        assertEquals(1, left)
    }

    /** Back only comes past a keyboard that is up when that one no longer listens. */
    @Test
    fun `Back that a stuck keyboard lets through ends the typing, and OK starts it again`() {
        var left = 0
        showAddress(onBack = { left++ })
        press(KEYCODE_DPAD_CENTER)
        isKeyboardShown = true
        press(KEYCODE_BACK)
        tv.press(KEYCODE_BACK)
        assertEquals("left", 0, left)
        assertEquals("OK", false, press(KEYCODE_DPAD_CENTER))
        assertEquals("the keyboard's again", true, press(KEYCODE_DPAD_DOWN))
    }

    @Test
    fun `Back once the keyboard has closed leaves at once`() {
        var left = 0
        showAddress(onBack = { left++ })
        press(KEYCODE_DPAD_CENTER)
        isKeyboardShown = true
        press(KEYCODE_BACK)
        isKeyboardShown = false
        tv.press(KEYCODE_BACK)
        assertEquals(1, left)
    }

    @Test
    fun `a held arrow reaches the app as Android sent it`() {
        val seen = mutableListOf<Pair<Int, Int>>()
        tv.show {
            TvButton(
                "Play",
                onClick = {},
                Modifier.onPreviewKeyEvent {
                    seen += it.nativeKeyEvent.action to it.nativeKeyEvent.repeatCount
                    true
                },
            )
        }
        tv.compose.onNodeWithText("Play").requestFocus()
        send(KEYCODE_DPAD_LEFT, ACTION_DOWN)
        send(KEYCODE_DPAD_LEFT, ACTION_DOWN, repeatCount = 1)
        send(KEYCODE_DPAD_LEFT, ACTION_DOWN, repeatCount = 2)
        send(KEYCODE_DPAD_LEFT, ACTION_UP)
        assertEquals(listOf(ACTION_DOWN to 0, ACTION_DOWN to 1, ACTION_DOWN to 2, ACTION_UP to 0), seen)
    }
}

package dev.bitstorm.sashimi.ui.tv.focus

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Like `setContent`, with a remote whose keys always arrive: see [TvKeyFrame]. */
internal fun ComponentActivity.setTvContent(
    isKeyboardShown: (TvKeyFrame) -> Boolean = TvKeyFrame::showsKeyboard,
    content: @Composable () -> Unit,
) {
    val frame = TvKeyFrame(this, isKeyboardShown)
    val compose = ComposeView(this)
    compose.setContent { CompositionLocalProvider(LocalTvTyping provides frame.typing, content = content) }
    frame.addView(compose)
    val wholeScreen = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    setContentView(frame, wholeScreen)
}

/** At the latest: on the Android TV emulator it takes well under 100 ms. */
internal const val KEYBOARD_CLOSES_MS = 1_000L

/** Until then a keyboard on its way up gets the keys. Later the app does, until it does come up. */
internal const val KEYBOARD_OPENS_MS = 1_500L

/** The text field being typed in, and how the TV's keyboard is doing. */
internal class TvTyping(
    private val isKeyboardShown: () -> Boolean = { false },
) {
    private var field: Any? = null

    /** Seen as keys go by, Back among them. */
    private var hasShown = false
    private var askedAt = 0L

    /** [field] asks for the keyboard. */
    fun start(field: Any) {
        this.field = field
        hasShown = false
        askedAt = SystemClock.uptimeMillis()
    }

    fun stop(field: Any) {
        if (this.field == field) this.field = null
    }

    /**
     * Whether keys belong to the keyboard: from the moment it is wanted until it is
     * closed again. One that doesn't come up loses them again, or there would be no way
     * out: OK on the field asks for it once more.
     */
    fun isKeyboards(): Boolean {
        if (field == null) return false
        if (!hasOpened()) return SystemClock.uptimeMillis() - askedAt < KEYBOARD_OPENS_MS
        return isKeyboardShown()
    }

    /** Whether the keyboard has come up since it was last asked to. */
    fun hasOpened(): Boolean {
        if (isKeyboardShown()) hasShown = true
        return hasShown
    }

    /** Whether the keyboard came up and has closed again. One that is up takes Back itself, unless it is stuck. */
    fun hasClosed(): Boolean = hasShown && !isKeyboardShown()

    /**
     * Waits until the keyboard says it has closed. If its field goes first, Google's one
     * for TVs swallows the next presses of the remote, even on the TV's own home screen,
     * and may not type into the next field either.
     */
    suspend fun awaitKeyboardClosed() {
        withTimeoutOrNull(if (saysWhenClosed) KEYBOARD_CLOSES_MS else UNKNOWN_CLOSES_MS) { while (isKeyboardShown()) delay(POLL_MS) }
    }

    private companion object {
        const val POLL_MS = 20L

        /** Before Android 11 a keyboard doesn't say. */
        val saysWhenClosed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        const val UNKNOWN_CLOSES_MS = 400L
    }
}

internal val LocalTvTyping = staticCompositionLocalOf { TvTyping() }

/**
 * Says that [field] is being typed in, while it is part of the screen.
 *
 * Back with the keyboard still on its way, or on screen and stuck, would leave the page or
 * the app: it calls [onStop] instead. Once the keyboard has closed, Back is the page's again.
 */
@Composable
internal fun WhileTyping(
    field: Any,
    onStop: () -> Unit,
) {
    val typing = LocalTvTyping.current
    val stop by rememberUpdatedState(onStop)
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    DisposableEffect(typing, field, dispatcher) {
        typing.start(field)
        val back =
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val isPages = typing.hasClosed()
                    stop()
                    isEnabled = false
                    if (isPages) dispatcher?.onBackPressed()
                }
            }
        dispatcher?.addCallback(back)
        onDispose {
            back.remove()
            typing.stop(field)
        }
    }
}

/**
 * Hands the arrows and OK straight to the app unless the TV's keyboard is up.
 *
 * Android offers every key to the keyboard first, and Google's one for TVs can go
 * on taking these after it has closed: nothing on the page could then be reached
 * or pressed, even after opening the app again (#164). [TvTextField] closes it
 * in the way that avoids this; here the app no longer depends on it.
 *
 * It sees only its own window's keys, so TV code opens no other window (TvBoundaryTest).
 */
internal class TvKeyFrame(
    context: Context,
    isKeyboardShown: (TvKeyFrame) -> Boolean,
) : FrameLayout(context) {
    val typing = TvTyping { isKeyboardShown(this) }

    /** Keys held down now that went to the app. A press belongs whole to whoever got its start. */
    private val ours = mutableSetOf<Int>()

    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        val key = event.keyCode
        // Asked for every key: Back is how a keyboard closes.
        val isKeyboards = typing.isKeyboards()
        if (key !in REMOTE_KEYS) return super.dispatchKeyEventPreIme(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            // After a click or a touch, Android spends the first of these on bringing the highlight back.
            if (isInTouchMode || isKeyboards) ours -= key else ours += key
        }
        val isOurs = if (event.action == KeyEvent.ACTION_UP) ours.remove(key) else key in ours
        if (!isOurs) return super.dispatchKeyEventPreIme(event)
        // From the top, by way of the activity, as when it comes from the keyboard.
        rootView.dispatchKeyEvent(event)
        // Used or not: passed on, it would come round again by way of the keyboard.
        return true
    }

    private val spokenFocus = TvSpokenFocus(this)

    override fun onRequestSendAccessibilityEvent(
        child: View,
        event: AccessibilityEvent,
    ): Boolean {
        spokenFocus.onEvent(event)
        return super.onRequestSendAccessibilityEvent(child, event)
    }

    /** One that doesn't say counts as shown for as long as a field is typed in. */
    fun showsKeyboard(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || rootWindowInsets?.isVisible(WindowInsets.Type.ime()) != false

    private companion object {
        val REMOTE_KEYS =
            setOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,
            )
    }
}

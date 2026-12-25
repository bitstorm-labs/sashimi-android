package dev.bitstorm.sashimi.ui.tv.focus

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull

/**
 * Tells TalkBack where the focus is when Compose doesn't: it reports a move only between things that were
 * on screen before. Of what appears with the focus already on it, such as the first title of a group that
 * was just opened, TalkBack hears nothing, and goes to the first thing on the page, which is the side menu.
 *
 * And it tells it a second time when TalkBack hasn't gone there: it passes over what has no words yet, and
 * those of a card or a menu line can come to be on screen a moment after the focus did.
 */
internal class TvSpokenFocus(
    private val frame: ViewGroup,
) {
    private val manager = frame.context.getSystemService(AccessibilityManager::class.java)
    private var told: Int? = null
    private var isWaiting = false

    /** One of the app's own on its way to TalkBack. There are none while nothing listens. */
    fun onEvent(event: AccessibilityEvent) {
        when (event.eventType) {
            // The view as a whole has none of the page's words.
            AccessibilityEvent.TYPE_VIEW_FOCUSED ->
                if (event.className != ViewGroup::class.java.name) {
                    val now = focused()
                    if (now != told && now != null) frame.postDelayed({ tellAgain(now) }, AGAIN_MS)
                    told = now
                }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (isWaiting) return
                isWaiting = true
                // Compose has said what it is going to by then.
                frame.postDelayed({
                    isWaiting = false
                    tell()
                }, WAIT_MS)
            }
        }
    }

    private fun page(): View? = (frame.getChildAt(0) as? ViewGroup)?.getChildAt(0)

    private fun focused(): Int? =
        (page() as? RootForTest)
            ?.semanticsOwner
            ?.getAllSemanticsNodes(mergingEnabled = true)
            ?.lastOrNull { it.config.getOrNull(SemanticsProperties.Focused) == true }
            ?.id

    private fun tell() {
        // Turned off meanwhile: Android stops the app for an event sent then.
        if (manager?.isEnabled != true) return
        val now = focused()
        if (now != null && now != told) send(now)
    }

    private fun tellAgain(id: Int) {
        // Without touch exploration nothing has a place of its own to be somewhere else.
        if (manager?.isTouchExplorationEnabled != true || focused() != id) return
        val isThere = page()?.accessibilityNodeProvider?.createAccessibilityNodeInfo(id)?.isAccessibilityFocused
        if (isThere == false) send(id)
    }

    private fun send(id: Int) {
        val page = page() ?: return

        @Suppress("DEPRECATION")
        val event = AccessibilityEvent.obtain(AccessibilityEvent.TYPE_VIEW_FOCUSED)
        event.className = View::class.java.name
        event.packageName = page.context.packageName
        event.isEnabled = true
        event.setSource(page, id)
        frame.requestSendAccessibilityEvent(frame.getChildAt(0), event)
    }

    private companion object {
        const val WAIT_MS = 100L

        /** Longer than the side menu takes to open. */
        const val AGAIN_MS = 600L
    }
}

/**
 * Whether TalkBack or another service speaks. It goes where the remote goes, so what is only there
 * to read needs the focus then, and for everybody else would only be in the way.
 */
@Composable
internal fun rememberIsSpoken(context: Context = LocalContext.current): Boolean {
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }

    fun isSpoken() =
        manager?.isEnabled == true &&
            manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN).isNotEmpty()
    var answer by remember(manager) { mutableStateOf(isSpoken()) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.AccessibilityStateChangeListener { answer = isSpoken() }
        manager?.addAccessibilityStateChangeListener(listener)
        answer = isSpoken()
        onDispose { manager?.removeAccessibilityStateChangeListener(listener) }
    }
    return answer
}

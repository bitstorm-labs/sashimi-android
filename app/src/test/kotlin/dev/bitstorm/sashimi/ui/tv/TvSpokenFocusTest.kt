package dev.bitstorm.sashimi.ui.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithText
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvNextFocus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/** What reaches TalkBack about where the focus went. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
class TvSpokenFocusTest {
    @get:Rule
    val tv = TvComposeRule()

    /** What each report of a moved focus was about. */
    private val reported = mutableListOf<Int>()

    /** How many of them TalkBack passes over, as it does what has no words yet. */
    private var passedOver = 0
    private var page by mutableStateOf("Groups")

    private fun show() {
        tv.turnOnTalkBack()
        tv.compose.runOnUiThread {
            tv.compose.activity
                .findViewById<ViewGroup>(android.R.id.content)
                .accessibilityDelegate =
                object : View.AccessibilityDelegate() {
                    override fun onRequestSendAccessibilityEvent(
                        host: ViewGroup,
                        child: View,
                        event: AccessibilityEvent,
                    ): Boolean {
                        if (event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED && event.className == View::class.java.name) {
                            // The half that says which of the things in the view it is.
                            val id = (ReflectionHelpers.getField<Long>(event, "mSourceNodeId") shr Int.SIZE_BITS).toInt()
                            reported += id
                            if (passedOver-- <= 0) host.post { goTo(id) }
                        }
                        return true
                    }
                }
        }
        tv.show {
            val first = remember { FocusRequester() }
            TvFirstFocus(first)
            TvNextFocus(page, first)
            Column {
                TvButton("Menu", {})
                key(page) {
                    TvButton("$page 1", { page = "Titles" }, Modifier.focusRequester(first))
                    TvButton("$page 2", {})
                }
            }
        }
        pass()
    }

    private fun goTo(id: Int) = page().accessibilityNodeProvider.performAction(id, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)

    private fun page(): View {
        val content = tv.compose.activity.findViewById<ViewGroup>(android.R.id.content)
        return generateSequence<View>(content) { (it as? ViewGroup)?.getChildAt(0) }.first { it is RootForTest }
    }

    private fun pass(times: Int = 4) =
        repeat(times) {
            tv.compose.mainClock.advanceTimeBy(200)
            shadowOf(tv.compose.activity.mainLooper).idleFor(Duration.ofMillis(200))
            tv.compose.waitForIdle()
        }

    private fun focused() =
        tv.compose
            .onNode(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true))
            .fetchSemanticsNode()
            .id

    @Test
    fun `what appears with the focus on it is reported, and once`() {
        show()
        assertEquals("Groups 1", tv.focusedText())
        assertEquals(listOf(focused()), reported)
        reported.clear()
        tv.press(KEYCODE_DPAD_CENTER)
        pass()
        assertEquals("Titles 1", tv.focusedText())
        assertEquals(listOf(focused()), reported)
    }

    @Test
    fun `the view saying that it has the focus doesn't count as saying where`() {
        show()
        reported.clear()
        tv.press(KEYCODE_DPAD_CENTER)
        // As Android does when the button that was pressed is gone.
        tv.compose.runOnUiThread { page().sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED) }
        // Not only once it is told again.
        pass(times = 1)
        assertEquals(listOf(focused()), reported)
    }

    @Test
    fun `what TalkBack passed over is reported again, once`() {
        show()
        reported.clear()
        passedOver = 1
        tv.press(KEYCODE_DPAD_CENTER)
        pass()
        assertEquals("one that appeared", listOf(focused(), focused()), reported)
        reported.clear()
        passedOver = 5
        tv.press(KEYCODE_DPAD_DOWN)
        pass()
        pass()
        assertEquals("one that was there, and not for ever", listOf(focused(), focused()), reported)
    }

    @Test
    fun `when TalkBack chooses a place itself it is told again, until it has been there`() {
        show()
        reported.clear()
        passedOver = 2
        tv.press(KEYCODE_DPAD_CENTER)
        pass()
        val menu =
            tv.compose
                .onNodeWithText("Menu")
                .fetchSemanticsNode()
                .id
        tv.compose.runOnUiThread { goTo(menu) }
        pass()
        assertEquals(List(3) { focused() }, reported)
        // The viewer has it read out something else.
        tv.compose.runOnUiThread { goTo(menu) }
        pass()
        assertEquals(List(3) { focused() }, reported)
    }

    @Test
    fun `nothing is reported once TalkBack is off, which Android would stop the app for`() {
        show()
        reported.clear()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.turnOffTalkBack()
        pass()
        assertEquals("Titles 1", tv.focusedText())
        assertEquals(emptyList<Int>(), reported)
        tv.turnOnTalkBack()
        passedOver = 5
        tv.press(KEYCODE_DPAD_DOWN)
        tv.turnOffTalkBack()
        val before = reported.size
        pass()
        assertEquals("nor a second time", before, reported.size)
    }

    @Test
    fun `a move on the page is Compose's own to report`() {
        show()
        reported.clear()
        tv.press(KEYCODE_DPAD_DOWN)
        pass()
        assertEquals("Groups 2", tv.focusedText())
        assertEquals(listOf(focused()), reported)
    }
}

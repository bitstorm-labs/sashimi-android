package dev.bitstorm.sashimi.ui.tv.channels

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.core.channels.GuideJump
import dev.bitstorm.sashimi.core.channels.GuideState
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.ui.channels.Channels
import dev.bitstorm.sashimi.ui.channels.Evening
import dev.bitstorm.sashimi.ui.channels.aFilm
import dev.bitstorm.sashimi.ui.channels.aGuide
import dev.bitstorm.sashimi.ui.channels.guideChannel
import dev.bitstorm.sashimi.ui.channels.rememberReminderUi
import dev.bitstorm.sashimi.ui.channels.set
import dev.bitstorm.sashimi.ui.channels.someReminders
import dev.bitstorm.sashimi.ui.channels.week
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvPageFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvGuideTest {
    @get:Rule
    val tv = TvComposeRule()

    private var state by mutableStateOf(aGuide())
    private var time by mutableStateOf(Evening)
    private var jump by mutableStateOf<GuideJump?>(null)
    private val turnedTo = mutableStateMapOf<String, Instant>()
    private var isInMenu = false

    /** Until then Android gives the focus to the menu, where nobody went. */
    private var isOpen = false

    /** False while another page is in its place, such as the player. */
    private var isThere by mutableStateOf(true)
    private val page = FocusRequester()
    private val done = mutableListOf<String>()
    private val reminders = someReminders()

    /** Beside a stand-in for the side menu, or over a channel. */
    private fun show(over: String? = null) {
        tv.show {
            Row {
                if (over == null) {
                    Box(
                        Modifier.width(84.dp).onFocusChanged { isInMenu = isOpen && it.hasFocus },
                    ) { TvButton("Menu", { page.requestFocus() }, Modifier.fillMaxHeight()) }
                }
                Box(Modifier.focusRequester(page).focusGroup()) {
                    TvPageFocus(isElsewhere = { isInMenu }) {
                        val pages = rememberSaveableStateHolder()
                        if (isThere) {
                            if (over == null) pages.SaveableStateProvider("guide") { Guide(null) } else Guide(over)
                        }
                    }
                }
            }
        }
        isOpen = true
    }

    @Composable
    private fun Guide(over: String?) {
        TvGuide(
            state = state,
            time = time,
            use24Hour = false,
            jump = jump,
            turnedTo = turnedTo,
            actions =
                TvGuideActions(
                    onJump = {
                        jump = it.takeIf { place -> place.kind != GuideJump.Kind.NOW }
                        turnedTo.clear()
                    },
                    onTurn = { id, to -> turnedTo[id] = to },
                    onWatch = { done += it.name },
                    onRetry = { done += "retry" },
                    loadItem = ::aFilm,
                    reminders = rememberReminderUi(reminders),
                ),
            startsAt = over,
            onClose = if (over == null) null else ({ done += "close" }),
        )
    }

    private fun leaveAndReturn() {
        isOpen = false
        isThere = false
        tv.compose.waitForIdle()
        isThere = true
        tv.compose.waitForIdle()
        isOpen = true
    }

    private fun at(words: String) {
        assertTrue("$words, not: ${tv.focusedText()}", words in tv.focusedText())
        assertTrue("seen", tv.focusIsVisible())
        assertTrue("in view", tv.focusIsOnScreen())
    }

    @Test
    fun `it opens at what the first channel has on, and OK watches it`() {
        show()
        at("Late Films, ")
        at("now, 40 minutes left")
        tv.screenshot("guide")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("Late Films"), done)
    }

    @Test
    fun `Up and Down keep the place in the row, past a channel with nothing planned`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        at("8:40 PM")
        tv.press(KEYCODE_DPAD_DOWN)
        at("Deep Space")
        at("8:40 PM")
        tv.press(KEYCODE_DPAD_DOWN)
        at("The Reel")
        at("8:40 PM")
        tv.press(KEYCODE_DPAD_DOWN, 9)
        at(Channels.last())
        at("8:40 PM")
        tv.screenshot("guide-below")
        tv.press(KEYCODE_DPAD_UP, 9)
        assertEquals("above them are the days", "Now", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        at("Late Films")
    }

    @Test
    fun `a row turns its own pages, there and back, and the focus stays on the button`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, 3)
        at("Later on Late Films")
        assertTrue(tv.focusedState().orEmpty(), tv.focusedState().orEmpty().endsWith("now, 40 minutes left"))
        tv.press(KEYCODE_DPAD_CENTER)
        at("Later on Late Films")
        assertTrue("where that led: ${tv.focusedState()}", tv.focusedState().orEmpty().endsWith("10:00 PM"))
        tv.press(KEYCODE_DPAD_LEFT)
        at("11:20 PM")
        tv.press(KEYCODE_DPAD_DOWN)
        at("9:20 PM")
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_LEFT, 3)
        at("Earlier on Late Films")
        tv.screenshot("guide-turned")
        tv.press(KEYCODE_DPAD_CENTER)
        at("Earlier on Late Films")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        at("now, 40 minutes left")
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("nothing earlier to turn to", "Menu", tv.focusedText())
    }

    @Test
    fun `Left leaves for the menu, though the row below has been turned`() {
        turnedTo["deep space"] = Evening.plusSeconds(7_200)
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Menu", tv.focusedText())
    }

    @Test
    fun `OK in the menu leads to the programmes, not to the days above them`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_CENTER)
        at("now, 40 minutes left")
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        tv.press(KEYCODE_DPAD_LEFT, 3)
        assertEquals("Menu", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        at("Deep Space")
        at("now, 40 minutes left")
    }

    @Test
    fun `back from watching, the focus is on the card it was started from`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN, 2)
        at("The Reel")
        leaveAndReturn()
        at("The Reel")
        tv.press(KEYCODE_DPAD_DOWN, 9)
        at(Channels.last())
        leaveAndReturn()
        at(Channels.last())
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals("Menu", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        at(Channels.last())
    }

    @Test
    fun `over a channel it opens at now, whatever day was looked at before`() {
        show(over = "trains")
        tv.press(KEYCODE_DPAD_UP, 9)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Friday", tv.focusedText())
        leaveAndReturn()
        at("Trains")
        at("now, 40 minutes left")
    }

    @Test
    fun `a day turns every row to that evening`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Friday", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Friday", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        at("Friday 6:00 PM")
        tv.screenshot("guide-friday")
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("back at the day that was picked", "Friday", tv.focusedText())
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        at("now, 40 minutes left")
    }

    @Test
    fun `OK on what is still to come says what it is, and closing returns there`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT, 2)
        val before = tv.focusedText()
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Remind Me", tv.focusedText())
        tv.text("Thu, Dec 24 · 9:20 PM – 10:00 PM").assertIsDisplayed()
        tv.text("Airs later. Tune in when it starts.").assertIsDisplayed()
        val said = tv.announced().joinToString()
        assertTrue(said, "Thursday, December 24, 9:20 PM to 10:00 PM" in said)
        tv.text("The tide stops coming in one winter, and only the lighthouse keeper seems to notice.").assertIsDisplayed()
        tv.screenshot("guide-later")
        tv.press(KEYCODE_BACK)
        assertEquals(before, tv.focusedText())
        assertEquals("nothing plays", emptyList<String>(), done)
    }

    @Test
    fun `a reminder is set where the programme is explained, and the button above the guide lists them`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        val before = tv.focusedText()
        tv.press(KEYCODE_DPAD_CENTER, 2)
        assertEquals("Cancel Reminder", tv.focusedText())
        assertEquals("Reminder set", tv.focusedState())
        assertEquals(1, reminders.reminders.value.size)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Remind Me", tv.focusedText())
        assertEquals("No reminder", tv.focusedState())
        assertEquals(0, reminders.reminders.value.size)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Close", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(before, tv.focusedText())
        tv.compose.runOnIdle { reminders.set("Night Desk", Evening.plusSeconds(90_000), "Kitchen") }

        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, 8)
        assertEquals("Reminders, 2", tv.focusedText())
        assertTrue("in view", tv.focusIsOnScreen())
        tv.press(KEYCODE_DPAD_CENTER)
        at("Remove ")
        at("Thursday, December 24, 8:40 PM, Late Films")
        tv.screenshot("guide-reminders")
        tv.press(KEYCODE_BACK)
        assertEquals("Reminders, 2", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER, 2)
        at("Remove Night Desk")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("with the last one it closes", 0, reminders.reminders.value.size)
        at("Late Films")
    }

    @Test
    fun `time passes, and the focus stays where it was`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        time = Evening.plusSeconds(2_500)
        tv.compose.waitForIdle()
        at("9:20 PM")
        state = GuideState(listOf(guideChannel("Late Films", week("Late Films", 2))), isLoading = false)
        tv.compose.waitForIdle()
        assertTrue("what it was on is gone: ${tv.focusedText()}", tv.hasFocus())
    }

    @Test
    fun `over a channel it starts at that one, and Back closes it`() {
        show(over = "trains")
        at("Trains")
        tv.screenshot("guide-over")
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertEquals("first what is open over it", emptyList<String>(), done)
        tv.press(KEYCODE_BACK)
        assertEquals(listOf("close"), done)
    }

    @Test
    fun `a server out of reach says so, and is asked again`() {
        state = GuideState(isLoading = false, failure = ServerFailure.UNREACHABLE)
        show(over = "trains")
        assertEquals("Try Again", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("retry"), done)
        state = aGuide()
        tv.compose.waitForIdle()
        at("Trains")
    }
}

package dev.bitstorm.sashimi.ui.tv.channels

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.ui.channels.set
import dev.bitstorm.sashimi.ui.channels.someReminders
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** A reminder that is due, on a TV. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvReminderTest {
    @get:Rule
    val tv = TvComposeRule()

    private var time = Instant.now()
    private val reminders = someReminders { time }.apply { set("Low Tide", time.plusSeconds(200)) }
    private var isPlaying by mutableStateOf(false)
    private val watched = mutableListOf<String>()

    private fun show() =
        tv.show {
            WithTvReminders(reminders, isPlaying, { watched += it }) {
                Column {
                    TvButton("Page", { pressed++ })
                    TvButton("Below", { pressed++ })
                }
            }
        }

    private var pressed = 0

    @Test
    fun `it asks, Right and OK go to the channel, and the page keeps its place`() {
        time = Instant.now().minusSeconds(3_600)
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Below", tv.focusedText())
        time = Instant.now()
        tv.compose.mainClock.advanceTimeBy(20_100)
        tv.text("Low Tide").assertIsDisplayed()
        val said = tv.announced().joinToString()
        assertTrue(said, "Low Tide. Starts in " in said && " minutes on " in said)
        tv.screenshot("reminder-asks")
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertTrue("Watch" in tv.announced())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("late films"), watched)
        assertNull(reminders.due.value)
        tv.text("Low Tide").assertDoesNotExist()
        assertEquals("Below", tv.focusedText())
        assertEquals("OK wasn't for the page", 0, pressed)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("now it is", 1, pressed)
    }

    @Test
    fun `OK at once, or Back, changes nothing`() {
        show()
        tv.repeat(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertNotNull("held since before", reminders.due.value)
        tv.press(KEYCODE_DPAD_CENTER)
        assertNull(reminders.due.value)
        tv.compose.runOnIdle {
            reminders.set("Salt Road", Instant.now().plusSeconds(100))
            reminders.tick()
        }
        tv.text("Salt Road").assertIsDisplayed()
        tv.press(KEYCODE_BACK)
        assertNull(reminders.due.value)
        assertEquals(emptyList<String>(), watched)
    }

    @Test
    fun `a pointer can answer too`() {
        show()
        tv.text("Watch").performClick()
        assertEquals(listOf("late films"), watched)
    }

    @Test
    fun `over a film it only says so for a while, and asks afterwards`() {
        isPlaying = true
        show()
        tv.text("Low Tide").assertIsDisplayed()
        tv.text("Watch").assertDoesNotExist()
        assertEquals("the film keeps the remote", "Page", tv.focusedText())
        val said = tv.announced()
        assertTrue("$said", said.single().let { it.startsWith("Low Tide. Starts in ") && " minutes on " in it })
        tv.screenshot("reminder-over-film")
        tv.compose.mainClock.advanceTimeBy(46_000)
        tv.text("Low Tide").assertDoesNotExist()
        assertNotNull(reminders.due.value)
        isPlaying = false
        tv.compose.waitForIdle()
        tv.text("Watch").assertIsDisplayed()
    }

    @Test
    fun `two for the same start are both said over a film, and both asked after it`() {
        reminders.set("Salt Road", time.plusSeconds(200), "Night Shift")
        isPlaying = true
        show()
        tv.text("Low Tide").assertIsDisplayed()
        tv.compose.mainClock.advanceTimeBy(46_000)
        tv.text("Low Tide").assertDoesNotExist()
        tv.text("Salt Road").assertIsDisplayed()
        tv.compose.mainClock.advanceTimeBy(46_000)
        tv.text("Salt Road").assertDoesNotExist()
        isPlaying = false
        tv.compose.waitForIdle()
        tv.text("Salt Road").assertIsDisplayed()
        tv.press(KEYCODE_BACK)
        tv.text("Low Tide").assertIsDisplayed()
    }
}

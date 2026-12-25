package dev.bitstorm.sashimi.ui.tv.channels

import android.app.Application
import androidx.compose.foundation.layout.Box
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
            Box {
                TvButton("Page", {})
                TvReminder(reminders, isPlaying) { watched += it }
            }
        }

    @Test
    fun `it asks, and Watch goes to the channel`() {
        show()
        tv.text("Low Tide").assertIsDisplayed()
        tv.text("Watch").performClick()
        assertEquals(listOf("late films"), watched)
        assertNull(reminders.due.value)
        tv.text("Low Tide").assertDoesNotExist()
    }

    @Test
    fun `Not Now changes nothing`() {
        show()
        tv.text("Not Now").performClick()
        assertNull(reminders.due.value)
        assertEquals(emptyList<String>(), watched)
    }

    @Test
    fun `over a film it only says so for a while, and asks afterwards`() {
        isPlaying = true
        show()
        tv.text("Low Tide").assertIsDisplayed()
        tv.text("Watch").assertDoesNotExist()
        assertEquals("the film keeps the remote", "Page", tv.focusedText())
        tv.screenshot("reminder-over-film")
        tv.compose.mainClock.advanceTimeBy(46_000)
        tv.text("Low Tide").assertDoesNotExist()
        assertNotNull(reminders.due.value)
        isPlaying = false
        tv.compose.waitForIdle()
        tv.text("Watch").assertIsDisplayed()
    }
}

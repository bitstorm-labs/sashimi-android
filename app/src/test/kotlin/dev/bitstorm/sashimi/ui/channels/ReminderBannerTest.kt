package dev.bitstorm.sashimi.ui.channels

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** A reminder that is due, on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
class ReminderBannerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    // The banner says how long there is by the clock on the wall.
    private var time = Instant.now()
    private val start = time.plusSeconds(600)
    private val reminders = someReminders { time }.apply { set("Low Tide", start) }
    private var isInPip by mutableStateOf(false)
    private val watched = mutableListOf<String>()

    private fun show() =
        compose.setContent {
            SashimiTheme {
                Box(Modifier.fillMaxSize()) { ReminderBanner(reminders, { watched += it }, Modifier.align(Alignment.TopCenter), isInPip) }
            }
        }

    private fun passes(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    @Test
    fun `it comes by itself, and a tap goes to the channel`() {
        show()
        compose.onNodeWithText("Low Tide").assertDoesNotExist()
        time = start.minusSeconds(290)
        passes(20_100)
        compose.onNodeWithText("Low Tide").assertIsDisplayed()
        compose.onNodeWithText("Low Tide").performClick()
        assertEquals(listOf("late films"), watched)
        assertNull(reminders.due.value)
    }

    @Test
    fun `it can be sent away, and leaves by itself`() {
        time = start
        show()
        passes(1_000)
        compose.onNodeWithContentDescription("Dismiss").performClick()
        assertNull(reminders.due.value)
        compose.runOnIdle { reminders.set("Salt Road", start.plusSeconds(60)) }
        passes(20_100)
        compose.onNodeWithText("Salt Road").assertIsDisplayed()
        passes(46_000)
        assertNull(reminders.due.value)
        assertEquals(emptyList<String>(), watched)
    }

    @Test
    fun `in a small window it is left to a notification`() {
        show()
        assertTrue(reminders.isOnScreen)
        isInPip = true
        compose.waitForIdle()
        assertFalse(reminders.isOnScreen)
        time = start.minusSeconds(290)
        passes(20_100)
        assertNull(reminders.due.value)
        assertEquals(1, reminders.takeForNotification().size)
    }
}

package dev.bitstorm.sashimi.ui.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
class TvPlaceholderTest {
    @get:Rule
    val tv = TvComposeRule()

    @Test
    fun `it opens with something focused, and every control can be reached`() {
        tv.show { TvPlaceholder() }
        assertEquals("Play", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        assertEquals("Card 0", tv.focusedText())
        tv.press(KEYCODE_DPAD_CENTER)
        // The heading names the last thing pressed.
        tv.compose.onAllNodesWithText("Card 0").assertCountEquals(2)
    }
}

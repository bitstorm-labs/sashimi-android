package dev.bitstorm.sashimi.ui.tv.channels

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import dev.bitstorm.sashimi.core.channels.ChannelEditorState
import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.channels.ChannelTrouble
import dev.bitstorm.sashimi.core.channels.GuideState
import dev.bitstorm.sashimi.ui.channels.Evening
import dev.bitstorm.sashimi.ui.channels.SomeChannels
import dev.bitstorm.sashimi.ui.channels.TheTitle
import dev.bitstorm.sashimi.ui.channels.aGuide
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The channels, to change them with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvManageChannelsTest {
    @get:Rule
    val tv = TvComposeRule()

    private val channels = SomeChannels()
    private val done get() = channels.done

    private fun show(
        title: ChannelTitle? = null,
        textSize: Float = 1f,
    ) = tv.show {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, textSize)) {
            TvChannels(title, channels.state, channels.actions, use24Hour = false, onDismiss = { done += "close" })
        }
    }

    /** Overlaid on the guide, as it is there. */
    private fun showInGuide(state: GuideState = aGuide()) =
        tv.show {
            TvGuide(
                state,
                Evening,
                use24Hour = false,
                jump = null,
                turnedTo = emptyMap(),
                actions = TvGuideActions(manage = { onDone -> TvChannels(null, channels.state, channels.actions, false, onDone) }),
            )
        }

    private fun ok() = tv.press(KEYCODE_DPAD_CENTER)

    private fun down(times: Int = 1) = tv.press(KEYCODE_DPAD_DOWN, times)

    private fun type(words: String) {
        ok()
        tv.compose.onNode(isFocused()).performTextReplacement(words)
    }

    private fun back() = tv.press(KEYCODE_BACK)

    /** Down until [words] has the focus. */
    private fun goTo(words: String) {
        repeat(30) {
            if (words in tv.focusedText()) return
            down()
        }
        throw AssertionError("no way down to $words, but to ${tv.focusedText()}")
    }

    @Test
    fun `Back returns to where the viewer was, a page at a time`() {
        show()
        assertTrue(tv.focusedText(), "Late Films" in tv.focusedText())
        assertTrue(tv.focusIsVisible())
        tv.screenshot("tv-manage-channels")
        goTo("All Day Long")
        ok()
        assertTrue(tv.focusedText(), "Channel name" in tv.focusedText())
        tv.screenshot("tv-manage-channel")
        down()
        ok()
        assertTrue("the logo it has", "All Day Long" in tv.focusedText())
        tv.screenshot("tv-channel-logo")
        back()
        assertTrue("Logo" in tv.focusedText())
        back()
        assertTrue("All Day Long" in tv.focusedText())
        back()
        assertEquals(listOf("close"), done)
    }

    @Test
    fun `every line of a channel can be reached, and is in sight`() {
        show()
        goTo("All Day Long")
        ok()
        for (words in listOf("Logo", "Remove Night Desk", "Nothing added here yet.", "Nothing added here yet.", "Delete Channel")) {
            down()
            assertTrue("$words, not ${tv.focusedText()}", words in tv.focusedText())
            assertTrue(words, tv.focusIsOnScreen())
        }
        tv.press(KEYCODE_DPAD_UP, 3)
        tv.text("Morning").assertIsDisplayed()
    }

    @Test
    fun `deleting asks first, on Cancel, and the focus stays near`() {
        show()
        ok()
        goTo("Delete Channel")
        ok()
        assertEquals("Cancel", tv.focusedText())
        tv.text("The channel and its guide are removed from every device. The titles stay in your library.").assertIsDisplayed()
        tv.screenshot("tv-delete-channel")
        ok()
        assertEquals("Delete Channel", tv.focusedText())
        assertEquals(emptyList<String>(), done)
        ok()
        tv.press(KEYCODE_DPAD_RIGHT)
        ok()
        assertEquals(listOf("delete late"), done)
        assertTrue("the next one: ${tv.focusedText()}", "Lantern Nights" in tv.focusedText())
    }

    @Test
    fun `a title that is taken off leaves the focus on the next`() {
        show()
        ok()
        goTo("Remove Low Tide")
        ok()
        assertEquals(listOf("remove late f1 0"), done)
        assertTrue(tv.focusedText(), "Remove The Paper Regatta" in tv.focusedText())
        ok()
        assertEquals("the last one is asked about", "Cancel", tv.focusedText())
        back()
        assertTrue("Remove The Paper Regatta" in tv.focusedText())
        assertEquals(1, done.size)
    }

    @Test
    fun `another name, and no logo`() {
        show()
        ok()
        ok()
        type("Night Films")
        tv.text("Save").assertIsDisplayed()
        down()
        assertEquals("Save", tv.focusedText())
        ok()
        assertEquals(listOf("rename late Night Films"), done)
        assertTrue(tv.focusedText(), "Channel name" in tv.focusedText())
        down()
        ok()
        tv.press(KEYCODE_DPAD_UP)
        assertTrue("No logo" in tv.focusedText())
        ok()
        assertEquals("logo late null", done.last())
        assertTrue("Logo" in tv.focusedText())
    }

    @Test
    fun `a new channel is named first`() {
        show()
        goTo("New Channel")
        ok()
        type("Kitchen Table")
        tv.screenshot("tv-new-channel-name")
        down()
        ok()
        assertEquals("Create", tv.focusedText())
        tv.screenshot("tv-new-channel")
        ok()
        assertEquals(listOf("create Kitchen Table null"), done)
        assertTrue(tv.focusedText(), "New Channel" in tv.focusedText())
        tv.text("Kitchen Table").assertIsDisplayed()
    }

    @Test
    fun `Back from the name of a new channel goes back to the channels`() {
        show()
        goTo("New Channel")
        ok()
        back()
        assertTrue(tv.focusedText(), "New Channel" in tv.focusedText())
        back()
        assertEquals(listOf("close"), done)
    }

    @Test
    fun `a title goes on a channel, and a rule's stays`() {
        show(TheTitle)
        ok()
        assertEquals(listOf("toggle late null"), done)
        goTo("Deep Space")
        ok()
        assertEquals("OK does nothing", 1, done.size)
        tv.screenshot("tv-add-to-channel")
        tv.press(KEYCODE_DPAD_UP)
        ok()
        tv.text("Take Lantern Nights off air?").assertIsDisplayed()
        tv.screenshot("tv-off-air")
        tv.press(KEYCODE_DPAD_RIGHT)
        ok()
        assertEquals("toggle lamp 0", done.last())
        assertTrue("Lantern Nights" in tv.focusedText())
    }

    @Test
    fun `on a scheduled channel the part of the day is picked`() {
        show(TheTitle)
        goTo("All Day Long")
        ok()
        assertEquals("Morning", tv.focusedText())
        ok()
        assertEquals(listOf("toggle day 0"), done)
        tv.screenshot("tv-add-to-daypart")
        back()
        assertTrue(tv.focusedText(), "All Day Long" in tv.focusedText())
    }

    @Test
    fun `the remote stays in the panel while the channels are on their way, and when they don't come`() {
        channels.state = ChannelEditorState()
        show()
        assertEquals("Cancel", tv.focusedText())
        tv.compose.runOnIdle { channels.state = ChannelEditorState(isLoading = false, cannotLoad = ChannelTrouble.NotAdmin) }
        assertEquals("Try Again", tv.focusedText())
        ok()
        assertEquals(listOf("retry"), done)
        tv.compose.runOnIdle { channels.state = SomeChannels().state }
        assertTrue(tv.focusedText(), "Late Films" in tv.focusedText())
    }

    @Test
    fun `at the largest text everything can be reached`() {
        show(textSize = 1.5f)
        goTo("All Day Long")
        ok()
        tv.screenshot("tv-manage-channel-large")
        goTo("Nothing added here yet.")
        tv.text("Evening").assertIsDisplayed()
        assertTrue(tv.focusIsOnScreen())
        goTo("Delete Channel")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `it opens from the guide, and the focus comes back to its button`() {
        showInGuide()
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, 8)
        assertEquals("Manage Channels", tv.focusedText())
        tv.screenshot("tv-guide-manage")
        ok()
        assertTrue(tv.focusedText(), "Late Films" in tv.focusedText())
        back()
        assertEquals("Manage Channels", tv.focusedText())
    }

    @Test
    fun `without a channel the guide still leads there`() {
        showInGuide(GuideState(isLoading = false))
        assertEquals("Manage Channels", tv.focusedText())
        ok()
        back()
        assertEquals("Manage Channels", tv.focusedText())
    }
}

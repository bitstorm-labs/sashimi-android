package dev.bitstorm.sashimi.core.wrapped

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class WrappedStoryTest {
    private val last = 7

    @Test
    fun `tick advances progress by elapsed over six seconds`() {
        assertEquals(0.5f, WrappedStory.tick(StoryPosition(0, 0f), 3_000, last).progress)
    }

    @Test
    fun `tick past the end moves to the next card`() {
        assertEquals(StoryPosition(3, 0f), WrappedStory.tick(StoryPosition(2, 0.9f), 1_000, last))
    }

    @Test
    fun `tick on the last card never closes`() {
        assertEquals(StoryPosition(7, 1f), WrappedStory.tick(StoryPosition(7, 0f), 60_000, last))
    }

    @Test
    fun `next on the last card closes`() {
        assertEquals(StoryMove.Close, WrappedStory.next(StoryPosition(7, 1f), last))
    }

    @Test
    fun `previous on the first card restarts it`() {
        assertEquals(StoryPosition(0, 0f), WrappedStory.previous(StoryPosition(0, 0.7f)))
    }

    @Test
    fun `dpad right center and enter go next, left goes back`() {
        val p = StoryPosition(1, 0.4f)
        listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER).forEach {
            assertEquals(StoryMove.To(StoryPosition(2, 0f)), WrappedStory.onKey(it, p, last))
        }
        assertEquals(StoryMove.To(StoryPosition(0, 0f)), WrappedStory.onKey(KeyEvent.KEYCODE_DPAD_LEFT, p, last))
    }

    @Test
    fun `back is not handled`() {
        assertEquals(StoryMove.Unhandled, WrappedStory.onKey(KeyEvent.KEYCODE_BACK, StoryPosition(1, 0.4f), last))
    }
}

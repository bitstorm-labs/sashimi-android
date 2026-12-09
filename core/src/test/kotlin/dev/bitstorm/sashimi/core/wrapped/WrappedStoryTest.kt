package dev.bitstorm.sashimi.core.wrapped

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class WrappedStoryTest {
    private val last = 7

    @Test
    fun `a long gap advances one frame's worth, not a card`() {
        // Back from the background, the first frame's delta is the whole time away.
        assertEquals(StoryPosition(2, 0.5f + 100f / 6_000f), WrappedStory.tick(StoryPosition(2, 0.5f), 10_000, last))
        assertEquals(StoryPosition(2, 0.5f), WrappedStory.tick(StoryPosition(2, 0.5f), -5, last))
    }

    @Test
    fun `tick advances progress by the frame over six seconds`() {
        assertEquals(0.51f, WrappedStory.tick(StoryPosition(0, 0.5f), 60, last).progress, 1e-6f)
    }

    @Test
    fun `tick past the end moves to the next card`() {
        assertEquals(StoryPosition(3, 0f), WrappedStory.tick(StoryPosition(2, 0.99f), 100, last))
    }

    @Test
    fun `tick on the last card never closes`() {
        assertEquals(StoryPosition(7, 1f), WrappedStory.tick(StoryPosition(7, 0.99f), 100, last))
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

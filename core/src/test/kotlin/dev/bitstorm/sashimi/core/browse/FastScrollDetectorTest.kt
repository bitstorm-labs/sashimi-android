package dev.bitstorm.sashimi.core.browse

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FastScrollDetectorTest {
    @Test
    fun `a slow scroll never counts as fast`() {
        val d = FastScrollDetector()
        var t = 0L
        for (i in 0..40) {
            assertFalse(d.onScroll(t, firstVisibleIndex = i, itemsPerScreen = 12))
            t += 300
        }
    }

    @Test
    fun `covering a screen of items within the window is fast`() {
        val d = FastScrollDetector()
        assertFalse(d.onScroll(0, 0, 12))
        assertFalse(d.onScroll(100, 6, 12))
        assertTrue(d.onScroll(250, 15, 12))
    }

    @Test
    fun `flinging back up counts too`() {
        val d = FastScrollDetector()
        d.onScroll(0, 200, 12)
        assertTrue(d.onScroll(200, 180, 12))
    }

    @Test
    fun `samples older than the window are forgotten`() {
        val d = FastScrollDetector()
        d.onScroll(0, 0, 12)
        // Same distance, but spread over well past the window.
        assertFalse(d.onScroll(2_000, 15, 12))
    }

    @Test
    fun `reset forgets the last scroll`() {
        val d = FastScrollDetector()
        d.onScroll(0, 0, 12)
        d.reset()
        assertFalse(d.onScroll(100, 15, 12))
    }
}

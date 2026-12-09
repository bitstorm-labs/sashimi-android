package dev.bitstorm.sashimi.ui.wrapped

import org.junit.Assert.assertEquals
import org.junit.Test

class WrappedFitTest {
    @Test
    fun `content that fits is not scaled`() {
        assertEquals(1f, fitScale(500, 600))
        assertEquals(1f, fitScale(600, 600))
        assertEquals(1f, fitScale(0, 0))
        assertEquals(1f, fitScale(800, 0))
        assertEquals(1f, fitScale(800, -5))
    }

    @Test
    fun `overflowing content scales down to the available height`() {
        assertEquals(0.5f, fitScale(800, 400))
    }
}

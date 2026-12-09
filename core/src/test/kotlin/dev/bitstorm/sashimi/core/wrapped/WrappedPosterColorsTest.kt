package dev.bitstorm.sashimi.core.wrapped

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WrappedPosterColorsTest {
    @Test
    fun `text reads on every swatch`() {
        listOf(0xFFFFFF00, 0xFFFFFFFF, 0xFF808080, 0xFFE53935, 0xFF1E88E5, 0xFF000000).forEach {
            val c = WrappedPosterColors.fromSwatch(it.toInt())
            assertTrue("text on $it", WrappedPosterColors.contrast(c.text, c.background) >= 4.5)
            assertTrue("secondary on $it", WrappedPosterColors.contrast(c.secondary, c.background) >= 3.0)
        }
    }

    @Test
    fun `an already dark swatch is kept`() {
        assertEquals(0xFF101820.toInt(), WrappedPosterColors.fromSwatch(0xFF101820.toInt()).background)
    }

    @Test
    fun `background keeps the swatch hue`() {
        val bg = WrappedPosterColors.fromSwatch(0xFFE53935.toInt()).background
        val r = (bg shr 16) and 0xFF
        val g = (bg shr 8) and 0xFF
        val b = bg and 0xFF
        assertTrue(r > g && r > b)
    }
}

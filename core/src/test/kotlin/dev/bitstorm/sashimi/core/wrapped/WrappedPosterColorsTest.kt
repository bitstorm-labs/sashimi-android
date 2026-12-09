package dev.bitstorm.sashimi.core.wrapped

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WrappedPosterColorsTest {
    private val swatches =
        listOf(0xFFFFE135, 0xFFFFFF00, 0xFF1E88E5, 0xFFFFFFFF, 0xFF000000, 0xFF808080, 0xFFE53935).map { it.toInt() }

    @Test
    fun `background is dark and text is legible for any swatch`() {
        for (swatch in swatches) {
            val c = WrappedPosterColors.fromSwatch(swatch)
            assertTrue("bg lightness $swatch", WrappedPosterColors.lightness(c.background) <= 0.22f)
            assertTrue("text $swatch", WrappedPosterColors.contrast(c.text, c.background) >= 7.0)
            assertTrue("secondary $swatch", WrappedPosterColors.contrast(c.secondary, c.background) >= 4.5)
        }
    }

    @Test
    fun `background keeps the swatch hue`() {
        val bg = WrappedPosterColors.fromSwatch(0xFF1E88E5.toInt()).background
        val r = (bg shr 16) and 0xFF
        val g = (bg shr 8) and 0xFF
        val b = bg and 0xFF
        assertTrue(b > r && b > g)
    }

    @Test
    fun `an already dark swatch is kept as is`() {
        val dark = 0xFF2A1A0A.toInt()
        assertEquals(dark, WrappedPosterColors.fromSwatch(dark).background)
    }

    @Test
    fun `a saturated dark swatch is returned unchanged`() {
        val dark = 0xFF100000.toInt()
        assertEquals(dark, WrappedPosterColors.fromSwatch(dark).background)
    }
}

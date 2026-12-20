package dev.bitstorm.sashimi.core.wrapped

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class WrappedPosterColorsTest {
    private val swatches =
        listOf(0xFFFFE135, 0xFFFFFF00, 0xFF1E88E5, 0xFFFFFFFF, 0xFF000000, 0xFF808080, 0xFFE53935).map { it.toInt() }

    private fun channels(argb: Int) = listOf((argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF)

    /** HSL lightness, the way the card's own conversion defines it. */
    private fun lightness(argb: Int): Float = (channels(argb).max() + channels(argb).min()) / 510f

    /** WCAG contrast ratio. */
    private fun contrast(
        a: Int,
        b: Int,
    ): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(argb: Int): Double {
        fun ch(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        val (r, g, b) = channels(argb)
        return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)
    }

    @Test
    fun `background is dark and text is legible for any swatch`() {
        for (swatch in swatches) {
            val c = WrappedPosterColors.fromSwatch(swatch)
            assertTrue("bg lightness $swatch", lightness(c.background) <= 0.22f)
            assertTrue("text $swatch", contrast(c.text, c.background) >= 7.0)
            assertTrue("secondary $swatch", contrast(c.secondary, c.background) >= 4.5)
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

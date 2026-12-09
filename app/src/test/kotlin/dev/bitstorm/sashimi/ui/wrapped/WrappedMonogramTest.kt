package dev.bitstorm.sashimi.ui.wrapped

import org.junit.Assert.assertEquals
import org.junit.Test

class WrappedMonogramTest {
    @Test
    fun `monogram is the first letter or digit, uppercased`() {
        assertEquals("S", monogram("severance"))
        assertEquals("T", monogram("  The Bear"))
        assertEquals("M", monogram("(Mostly) Harmless"))
        assertEquals("1", monogram("1923"))
    }

    @Test
    fun `monogram falls back to the first character, or nothing`() {
        assertEquals("!", monogram("!!!"))
        assertEquals("", monogram("   "))
    }
}

package dev.bitstorm.sashimi.ui.wrapped

import org.junit.Assert.assertEquals
import org.junit.Test

class WrappedHomeRowTest {
    @Test
    fun `the card title matches Roku and the Apple apps`() {
        assertEquals("Your 2026, wrapped", wrappedHomeTitle(2026))
    }
}

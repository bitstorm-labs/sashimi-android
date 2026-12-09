package dev.bitstorm.sashimi.core.wrapped

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WrappedFormatTest {
    @Test
    fun `hours floors and pluralises`() {
        assertEquals("789 hours", WrappedFormat.hours(2_840_400))
        assertEquals("1 hour", WrappedFormat.hours(3_600))
        assertEquals("1 hour", WrappedFormat.hours(7_199))
    }

    @Test
    fun `days rounds half up and hides under a day`() {
        assertEquals("That's 33 days of watching", WrappedFormat.days(2_840_400))
        assertNull(WrappedFormat.days(86_399))
        assertEquals("That's 1 day of watching", WrappedFormat.days(86_400))
    }

    @Test
    fun `shortHours rounds with a floor of one`() {
        // The unit is glued to its number with a no-break space so it never wraps alone.
        assertEquals("70\u00A0h", WrappedFormat.shortHours(252_000))
        assertEquals("1\u00A0h", WrappedFormat.shortHours(600))
    }

    @Test
    fun `count headlines episodes and adds movies`() {
        assertEquals("2,237 episodes" to "plus 20 movies", WrappedFormat.count(2237, 20))
        assertEquals("1 episode" to "plus 1 movie", WrappedFormat.count(1, 1))
        assertEquals("20 movies" to null, WrappedFormat.count(0, 20))
        assertEquals("5 episodes" to null, WrappedFormat.count(5, 0))
        assertEquals("1 movie" to null, WrappedFormat.count(0, 1))
    }

    @Test
    fun `episodes dayCount and plays`() {
        assertEquals("2,237", WrappedFormat.episodes(2237))
        assertEquals("12 days", WrappedFormat.dayCount(12))
        assertEquals("1 day", WrappedFormat.dayCount(1))
        assertEquals("Watched once", WrappedFormat.plays(1))
        assertEquals("Watched 11 times", WrappedFormat.plays(11))
    }

    @Test
    fun `monthDay parses ISO dates`() {
        assertEquals("Jan 26", WrappedFormat.monthDay("2026-01-26"))
        assertNull(WrappedFormat.monthDay("x"))
        assertNull(WrappedFormat.monthDay(null))
    }

    @Test
    fun `hourOfDay uses a 12 hour clock`() {
        assertEquals("12\u00A0am", WrappedFormat.hourOfDay(0))
        assertEquals("9\u00A0am", WrappedFormat.hourOfDay(9))
        assertEquals("12\u00A0pm", WrappedFormat.hourOfDay(12))
        assertEquals("9\u00A0pm", WrappedFormat.hourOfDay(21))
        assertNull(WrappedFormat.hourOfDay(24))
        assertNull(WrappedFormat.hourOfDay(null))
    }

    @Test
    fun `viewerType maps the four keys`() {
        assertEquals("You're an" to "Early bird", WrappedFormat.viewerType("early_bird"))
        assertEquals("You're a" to "Daytime viewer", WrappedFormat.viewerType("daytime"))
        assertEquals("You're a" to "Prime-time viewer", WrappedFormat.viewerType("prime_time"))
        assertEquals("You're a" to "Night owl", WrappedFormat.viewerType("night_owl"))
        assertNull(WrappedFormat.viewerType("evening"))
        assertNull(WrappedFormat.viewerType(null))
    }
}

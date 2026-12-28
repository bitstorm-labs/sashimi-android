package dev.bitstorm.sashimi.ui.wrapped

import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WrappedFormatTest {
    @Test
    fun `hours floors and pluralises`() {
        assertEquals("789 hours", WrappedFormat.hours(2_840_400).english())
        assertEquals("1 hour", WrappedFormat.hours(3_600).english())
        assertEquals("1 hour", WrappedFormat.hours(7_199).english())
    }

    @Test
    fun `days rounds half up and hides under a day`() {
        assertEquals("That's 33 days of watching", WrappedFormat.days(2_840_400)!!.english())
        assertNull(WrappedFormat.days(86_399))
        assertEquals("That's 1 day of watching", WrappedFormat.days(86_400)!!.english())
    }

    @Test
    fun `shortHours rounds with a floor of one`() {
        // The unit is glued to its number with a no-break space so it never wraps alone.
        assertEquals("70\u00A0h", WrappedFormat.shortHours(252_000).english())
        assertEquals("1\u00A0h", WrappedFormat.shortHours(600).english())
    }

    @Test
    fun `count headlines episodes and adds movies`() {
        assertEquals("2,237 episodes" to "plus 20 movies", english(WrappedFormat.count(2237, 20)))
        assertEquals("1 episode" to "plus 1 movie", english(WrappedFormat.count(1, 1)))
        assertEquals("20 movies" to null, english(WrappedFormat.count(0, 20)))
        assertEquals("5 episodes" to null, english(WrappedFormat.count(5, 0)))
        assertEquals("1 movie" to null, english(WrappedFormat.count(0, 1)))
    }

    @Test
    fun `episodes dayCount and plays`() {
        assertEquals("2,237", WrappedFormat.episodes(2237).english())
        assertEquals("12 days", WrappedFormat.dayCount(12).english())
        assertEquals("1 day", WrappedFormat.dayCount(1).english())
        assertEquals("Watched once", WrappedFormat.plays(1).english())
        assertEquals("Watched 11 times", WrappedFormat.plays(11).english())
    }

    @Test
    fun `monthDay parses ISO dates`() {
        assertEquals("Jan 26", WrappedFormat.monthDay("2026-01-26"))
        assertNull(WrappedFormat.monthDay("x"))
        assertNull(WrappedFormat.monthDay(null))
    }

    @Test
    fun `hourOfDay uses a 12 hour clock`() {
        assertEquals("12\u00A0am", WrappedFormat.hourOfDay(0)!!.english())
        assertEquals("9\u00A0am", WrappedFormat.hourOfDay(9)!!.english())
        assertEquals("12\u00A0pm", WrappedFormat.hourOfDay(12)!!.english())
        assertEquals("9\u00A0pm", WrappedFormat.hourOfDay(21)!!.english())
        assertNull(WrappedFormat.hourOfDay(24))
        assertNull(WrappedFormat.hourOfDay(null))
    }

    @Test
    fun `viewerType maps the four keys`() {
        assertEquals("You're an" to "Early bird", english(WrappedFormat.viewerType("early_bird")!!))
        assertEquals("You're a" to "Daytime viewer", english(WrappedFormat.viewerType("daytime")!!))
        assertEquals("You're a" to "Prime-time viewer", english(WrappedFormat.viewerType("prime_time")!!))
        assertEquals("You're a" to "Night owl", english(WrappedFormat.viewerType("night_owl")!!))
        assertNull(WrappedFormat.viewerType("evening"))
        assertNull(WrappedFormat.viewerType(null))
    }

    private fun english(pair: Pair<UiText, UiText?>) = pair.first.english() to pair.second?.english()
}

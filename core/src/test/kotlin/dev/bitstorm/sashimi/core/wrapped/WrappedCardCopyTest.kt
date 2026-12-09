package dev.bitstorm.sashimi.core.wrapped

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WrappedCardCopyTest {
    private fun full() = WrappedJson.decodeFromString<Wrapped>(WRAPPED_FULL)

    @Test
    fun `show line joins hours and episodes, dropping zero episodes`() {
        assertEquals("70\u00A0h · 214 episodes", WrappedFormat.showLine(252_000, 214))
        assertEquals("1\u00A0h · 1 episode", WrappedFormat.showLine(600, 1))
        assertEquals("70\u00A0h", WrappedFormat.showLine(252_000, 0))
    }

    @Test
    fun `top shows eyebrow counts the list`() {
        assertEquals("Your top 5 shows", WrappedFormat.topShows(5))
    }

    @Test
    fun `biggest day reads date and short hours, null when the date is bad`() {
        assertEquals("Mar 20 · 9\u00A0h", WrappedFormat.biggestDay(BiggestDay("2026-03-20", 32_400)))
        assertNull(WrappedFormat.biggestDay(BiggestDay("soon", 32_400)))
        assertNull(WrappedFormat.biggestDay(null))
    }

    @Test
    fun `peak hour line`() {
        assertEquals("Most of your watching was around\u00A09\u00A0pm", WrappedFormat.peakHour(21))
        assertNull(WrappedFormat.peakHour(null))
        assertNull(WrappedFormat.peakHour(24))
    }

    @Test
    fun `since line`() {
        assertEquals("Since Jan 26", WrappedFormat.since("2026-01-26"))
        assertNull(WrappedFormat.since(null))
        assertNull(WrappedFormat.since("Jan"))
    }

    @Test
    fun `summary stats in order`() {
        assertEquals(
            listOf(
                "Watched" to "789 hours",
                "Episodes" to "2,237",
                "Movies" to "20",
                "Top genre" to "Drama",
                "Viewer" to "Night owl",
                "Longest streak" to "12 days",
            ),
            WrappedFormat.summaryStats(full()),
        )
    }

    @Test
    fun `summary stats skip empty pieces`() {
        val w =
            full().copy(
                episodes = 0,
                topGenre = " ",
                viewerType = "vampire",
                longestStreakDays = 1,
            )
        assertEquals(listOf("Watched" to "789 hours", "Movies" to "20"), WrappedFormat.summaryStats(w))
    }

    @Test
    fun `summary favourite prefers the show, then the movie`() {
        val w = full()
        assertEquals(
            SummaryFavourite("Show of the year", "a1b2c3d4e5f60718293a4b5c6d7e8f90", "Doctor Who"),
            WrappedFormat.summaryFavourite(w),
        )
        assertEquals(
            SummaryFavourite("Movie of the year", "m1", "The King's Speech"),
            WrappedFormat.summaryFavourite(w.copy(showOfYear = null)),
        )
        assertNull(WrappedFormat.summaryFavourite(w.copy(showOfYear = null, movieOfYear = null)))
    }
}

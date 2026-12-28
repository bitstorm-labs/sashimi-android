package dev.bitstorm.sashimi.ui.wrapped

import dev.bitstorm.sashimi.core.wrapped.BiggestDay
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedJson
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val WRAPPED_FULL = """
{
  "year": 2026,
  "window": {"opens": "2026-12-01", "closes": "2027-01-07", "open": true},
  "preview": false,
  "eligible": true,
  "since": "2026-01-26",
  "totalSeconds": 2840400,
  "episodes": 2237,
  "movies": 20,
  "showOfYear": {"id": "a1b2c3d4e5f60718293a4b5c6d7e8f90", "name": "Doctor Who", "seconds": 252000, "episodes": 214},
  "topShows": [
    {"id": "a1b2c3d4e5f60718293a4b5c6d7e8f90", "name": "Doctor Who", "seconds": 252000},
    {"id": null, "name": "Plex Only Show", "seconds": 200000},
    {"id": "s3", "name": "Third Show", "seconds": 150000},
    {"id": "s4", "name": "Fourth Show", "seconds": 100000},
    {"id": "s5", "name": "Fifth Show", "seconds": 50000}
  ],
  "movieOfYear": {"id": "m1", "name": "The King's Speech", "plays": 11},
  "topGenre": "Drama",
  "viewerType": "night_owl",
  "peakHour": 21,
  "biggestDay": {"date": "2026-03-20", "seconds": 32400},
  "longestStreakDays": 12,
  "pastYears": [2025, 2024],
  "future": 1
}
"""

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WrappedCardCopyTest {
    private fun full() = WrappedJson.decodeFromString<Wrapped>(WRAPPED_FULL)

    @Test
    fun `show line joins hours and episodes, dropping zero episodes`() {
        assertEquals("70\u00A0h · 214 episodes", WrappedFormat.showLine(252_000, 214)!!.english())
        assertEquals("1\u00A0h · 1 episode", WrappedFormat.showLine(600, 1)!!.english())
        assertEquals("70\u00A0h", WrappedFormat.showLine(252_000, 0)!!.english())
    }

    @Test
    fun `top shows eyebrow counts the list`() {
        assertEquals("Your top 5 shows", WrappedFormat.topShows(5)!!.english())
    }

    @Test
    fun `biggest day reads date and short hours, null when the date is bad`() {
        assertEquals("Mar 20 · 9\u00A0h", WrappedFormat.biggestDay(BiggestDay("2026-03-20", 32_400))!!.english())
        assertNull(WrappedFormat.biggestDay(BiggestDay("soon", 32_400)))
        assertNull(WrappedFormat.biggestDay(null))
    }

    @Test
    fun `peak hour line`() {
        assertEquals("Most of your watching was around\u00A09\u00A0pm", WrappedFormat.peakHour(21)!!.english())
        assertNull(WrappedFormat.peakHour(null))
        assertNull(WrappedFormat.peakHour(24))
    }

    @Test
    fun `since line`() {
        assertEquals("Since Jan 26", WrappedFormat.since("2026-01-26")!!.english())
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
            english(WrappedFormat.summaryStats(full())),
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
        assertEquals(listOf("Watched" to "789 hours", "Movies" to "20"), english(WrappedFormat.summaryStats(w)))
    }

    @Test
    fun `summary favourite prefers the show, then the movie`() {
        val w = full()
        assertEquals(
            Triple("Show of the year", "a1b2c3d4e5f60718293a4b5c6d7e8f90", "Doctor Who"),
            english(WrappedFormat.summaryFavourite(w)),
        )
        assertEquals(
            Triple("Movie of the year", "m1", "The King's Speech"),
            english(WrappedFormat.summaryFavourite(w.copy(showOfYear = null))),
        )
        assertNull(WrappedFormat.summaryFavourite(w.copy(showOfYear = null, movieOfYear = null)))
    }

    private fun english(stats: List<Pair<UiText, UiText>>) = stats.map { it.first.english() to it.second.english() }

    private fun english(favourite: SummaryFavourite?) = favourite?.let { Triple(it.label.english(), it.itemId, it.name) }
}

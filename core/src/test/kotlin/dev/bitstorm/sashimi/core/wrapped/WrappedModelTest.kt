package dev.bitstorm.sashimi.core.wrapped

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

internal const val WRAPPED_FULL = """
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

private const val WRAPPED_CLOSED = """
{
  "year": 2026,
  "window": {"opens": "2026-12-01", "closes": "2027-01-07", "open": false},
  "preview": false,
  "eligible": false,
  "since": null,
  "totalSeconds": 0,
  "episodes": 0,
  "movies": 0,
  "showOfYear": null,
  "topShows": [],
  "movieOfYear": null,
  "topGenre": null,
  "viewerType": null,
  "peakHour": null,
  "biggestDay": null,
  "longestStreakDays": 0
}
"""

class WrappedModelTest {
    private fun full() = WrappedJson.decodeFromString<Wrapped>(WRAPPED_FULL)

    @Test
    fun `full contract decodes`() {
        val w = full()
        assertEquals(2026, w.year)
        assertEquals(WrappedWindow("2026-12-01", "2027-01-07", true), w.window)
        assertFalse(w.preview)
        assertTrue(w.eligible)
        assertEquals("2026-01-26", w.since)
        assertEquals(2840400L, w.totalSeconds)
        assertEquals(2237, w.episodes)
        assertEquals(20, w.movies)
        assertEquals(ShowOfYear("a1b2c3d4e5f60718293a4b5c6d7e8f90", "Doctor Who", 252000, 214), w.showOfYear)
        assertEquals(5, w.topShows.size)
        assertEquals(MovieOfYear("m1", "The King's Speech", 11), w.movieOfYear)
        assertEquals("Drama", w.topGenre)
        assertEquals("night_owl", w.viewerType)
        assertEquals(21, w.peakHour)
        assertEquals(BiggestDay("2026-03-20", 32400), w.biggestDay)
        assertEquals(12, w.longestStreakDays)
    }

    @Test
    fun `unmatched items decode with a null id`() {
        val show = full().topShows[1]
        assertNull(show.id)
        assertEquals("Plex Only Show", show.name)
    }

    @Test
    fun `closed window decodes with no stats`() {
        val w = WrappedJson.decodeFromString<Wrapped>(WRAPPED_CLOSED)
        assertFalse(w.window.open)
        assertFalse(w.eligible)
        assertNull(w.showOfYear)
        assertTrue(w.topShows.isEmpty())
    }

    @Test
    fun `showsEntry needs an open window and eligibility`() {
        val w = full()
        assertTrue(w.showsEntry)
        assertFalse(w.copy(eligible = false).showsEntry)
        assertFalse(w.copy(window = w.window.copy(open = false)).showsEntry)
        assertFalse((null as Wrapped?).showsEntry)
    }

    @Test
    fun `pastYears decodes newest first`() {
        assertEquals(listOf(2025, 2024), full().pastYears)
    }

    @Test
    fun `an older server without pastYears decodes to none`() {
        assertEquals(emptyList<Int>(), WrappedJson.decodeFromString<Wrapped>(WRAPPED_CLOSED).pastYears)
    }

    @Test
    fun `row years put this year first, then the past years`() {
        assertEquals(listOf(2026, 2025, 2024), full().rowYears)
    }

    @Test
    fun `row years drop a repeat of this year and duplicates`() {
        assertEquals(listOf(2026, 2025), full().copy(pastYears = listOf(2026, 2025, 2025)).rowYears)
    }

    @Test
    fun `row years without past years is just this year`() {
        assertEquals(listOf(2026), full().copy(pastYears = emptyList()).rowYears)
    }
}

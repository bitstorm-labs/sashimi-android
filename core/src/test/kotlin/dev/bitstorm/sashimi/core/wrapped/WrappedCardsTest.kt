package dev.bitstorm.sashimi.core.wrapped

import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.COUNT
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.HABITS
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.INTRO
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.MOVIES
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.SHOW_OF_YEAR
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.SUMMARY
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.TIME
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.TOP_SHOWS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WrappedCardsTest {
    private fun full() = WrappedJson.decodeFromString<Wrapped>(WRAPPED_FULL)

    private fun moviesOnly() = full().copy(showOfYear = null, topShows = emptyList(), episodes = 0)

    private fun bareHabits() = full().copy(viewerType = "unknown", biggestDay = BiggestDay("bad"), longestStreakDays = 1)

    @Test
    fun `full year plays all eight in order`() {
        assertEquals(
            listOf(INTRO, TIME, COUNT, SHOW_OF_YEAR, TOP_SHOWS, MOVIES, HABITS, SUMMARY),
            wrappedCards(full()),
        )
    }

    @Test
    fun `ineligible plays nothing`() {
        assertEquals(emptyList<WrappedCard>(), wrappedCards(full().copy(eligible = false)))
    }

    @Test
    fun `movies only skips show cards and colours the movie card`() {
        val w = moviesOnly()
        assertEquals(listOf(INTRO, TIME, COUNT, MOVIES, HABITS, SUMMARY), wrappedCards(w))
        assertEquals(PosterSource(MOVIES, "m1"), posterSource(w))
    }

    @Test
    fun `one top show plays no top-shows card`() {
        val w = full().copy(topShows = full().topShows.take(1))
        assertEquals(
            listOf(INTRO, TIME, COUNT, SHOW_OF_YEAR, MOVIES, HABITS, SUMMARY),
            wrappedCards(w),
        )
    }

    @Test
    fun `genre alone keeps the movies card`() {
        val w = full().copy(movieOfYear = null, topGenre = "Drama")
        assertEquals(true, MOVIES in wrappedCards(w))
        assertEquals(false, MOVIES in wrappedCards(w.copy(topGenre = " ")))
    }

    @Test
    fun `habits needs a known type, a parseable day, or a streak of two`() {
        assertEquals(false, HABITS in wrappedCards(bareHabits()))
        assertEquals(true, HABITS in wrappedCards(bareHabits().copy(viewerType = "night_owl")))
        assertEquals(true, HABITS in wrappedCards(bareHabits().copy(biggestDay = BiggestDay("2026-03-20"))))
        assertEquals(true, HABITS in wrappedCards(bareHabits().copy(longestStreakDays = 2)))
    }

    @Test
    fun `posterSource uses the show of the year`() {
        assertEquals(PosterSource(SHOW_OF_YEAR, "a1b2c3d4e5f60718293a4b5c6d7e8f90"), posterSource(full()))
    }

    @Test
    fun `an unmatched show of the year falls through to the movie's poster`() {
        val w = full().copy(showOfYear = full().showOfYear!!.copy(id = null))
        assertEquals(PosterSource(MOVIES, w.movieOfYear!!.id!!), posterSource(w))
        val blank = full().copy(showOfYear = full().showOfYear!!.copy(id = " "))
        assertEquals(PosterSource(MOVIES, w.movieOfYear!!.id!!), posterSource(blank))
    }

    @Test
    fun `posterSource is null when the show is unmatched and there is no movie`() {
        val w = full().copy(showOfYear = full().showOfYear!!.copy(id = null), movieOfYear = null)
        assertNull(posterSource(w))
    }

    @Test
    fun `posterSource is null with neither show nor movie`() {
        assertNull(posterSource(moviesOnly().copy(movieOfYear = null)))
    }

    @Test
    fun `posterRef is null for a blank id`() {
        assertNull(posterRef(null))
        assertNull(posterRef(""))
        assertNull(posterRef(" "))
        assertEquals(ImageRef("abc", "Primary", null), posterRef("abc"))
    }
}

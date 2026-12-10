package dev.bitstorm.sashimi.ui.wrapped

import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedCard
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.COUNT
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.HABITS
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.INTRO
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.MOVIES
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.SHOW_OF_YEAR
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.SUMMARY
import dev.bitstorm.sashimi.core.wrapped.WrappedCard.TIME
import dev.bitstorm.sashimi.core.wrapped.WrappedJson
import dev.bitstorm.sashimi.core.wrapped.posterSource
import dev.bitstorm.sashimi.core.wrapped.rowYears
import dev.bitstorm.sashimi.core.wrapped.showsEntry
import dev.bitstorm.sashimi.core.wrapped.wrappedCards
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Keeps the debug fixtures (WrappedFixtureActivity) in step with the plugin contract. */
class WrappedFixturesTest {
    private fun fixture(name: String): Wrapped =
        WrappedJson.decodeFromString<Wrapped>(File("src/debug/assets/wrapped/$name.json").readText())

    @Test
    fun `every fixture opens the story`() {
        listOf("full", "movies-only", "sparse", "unmatched", "past-years").forEach { assertTrue(it, fixture(it).showsEntry) }
    }

    @Test
    fun `full plays all eight cards`() {
        assertEquals(WrappedCard.entries.toList(), wrappedCards(fixture("full")))
    }

    @Test
    fun `movies only skips the show cards`() {
        assertEquals(listOf(INTRO, TIME, COUNT, MOVIES, HABITS, SUMMARY), wrappedCards(fixture("movies-only")))
    }

    @Test
    fun `sparse plays one show and no habits`() {
        assertEquals(listOf(INTRO, TIME, COUNT, SHOW_OF_YEAR, SUMMARY), wrappedCards(fixture("sparse")))
    }

    @Test
    fun `unmatched has no ids and no poster source`() {
        val w = fixture("unmatched")
        assertNull(w.showOfYear?.id)
        assertNull(w.movieOfYear?.id)
        assertTrue(w.topShows.size >= 2)
        w.topShows.forEach { assertNull(it.name, it.id) }
        assertNull(posterSource(w))
    }

    @Test
    fun `past years shows this year's card then 2025's`() {
        assertEquals(listOf(2026, 2025), fixture("past-years").rowYears)
        assertEquals(listOf(2026), fixture("full").rowYears)
    }
}

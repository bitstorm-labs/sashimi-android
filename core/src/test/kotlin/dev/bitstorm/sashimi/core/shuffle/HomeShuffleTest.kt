package dev.bitstorm.sashimi.core.shuffle

import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeShuffleTest {
    private val films = JellyfinLibrary("f", "Films", "movies")
    private val shows = JellyfinLibrary("s", "Shows", "tvshows")

    @Test
    fun `it asks until a library is chosen, and only where there is a choice`() {
        val both = listOf(films, shows)
        assertNull(HomeShuffle.direct(both, null))
        assertEquals(shows, HomeShuffle.direct(both, "s"))
        assertEquals("the only one", films, HomeShuffle.direct(listOf(films), null))
        assertNull("gone from the server", HomeShuffle.direct(both, "old"))
        assertNull(HomeShuffle.direct(emptyList(), "s"))
    }

    @Test
    fun `only libraries that Shuffle finds something in`() {
        val mixed = JellyfinLibrary("x", "Attic")
        val others =
            listOf(
                JellyfinLibrary("y", "YouTube", "tvshows"),
                JellyfinLibrary("m", "Records", "music"),
                JellyfinLibrary("h", "Holidays", "homevideos"),
            )
        assertEquals(listOf(films, mixed, shows), HomeShuffle.offered(listOf(films, mixed) + others + shows))
    }

    @Test
    fun `two servers whose libraries have the same id choose apart`() {
        val one = HomeShuffle.choose(emptySet(), "one", "movies")
        assertNull("the other still asks", HomeShuffle.chosen(one, "two"))
        val both = HomeShuffle.choose(HomeShuffle.choose(one, "two", "shows"), "two", "movies")
        assertEquals("movies", HomeShuffle.chosen(both, "two"))
        val asks = HomeShuffle.choose(both, "two", null)
        assertNull(HomeShuffle.chosen(asks, "two"))
        assertEquals("movies", HomeShuffle.chosen(asks, "one"))
        assertNull("signed out", HomeShuffle.chosen(asks, null))
    }

    @Test
    fun `when the button is there`() {
        assertEquals(listOf(true, true, false), HomeShuffleButton.entries.map { it.isShown(isPortrait = true) })
        assertEquals(listOf(true, false, false), HomeShuffleButton.entries.map { it.isShown(isPortrait = false) })
        assertTrue(HomeShuffleButton.fromKey(null).isShown(isPortrait = false))
        assertFalse(HomeShuffleButton.fromKey("off").isShown(isPortrait = true))
    }
}

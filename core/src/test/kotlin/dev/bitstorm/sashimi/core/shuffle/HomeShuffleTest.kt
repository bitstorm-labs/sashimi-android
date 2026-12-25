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
        assertNull(HomeShuffle.direct(both, emptySet()))
        assertEquals(shows, HomeShuffle.direct(both, setOf("s")))
        assertEquals("the only one", films, HomeShuffle.direct(listOf(films), emptySet()))
        assertNull("gone from the server", HomeShuffle.direct(both, setOf("old")))
        assertNull(HomeShuffle.direct(emptyList(), setOf("s")))
    }

    @Test
    fun `YouTube has no Shuffle of its own either`() {
        assertEquals(listOf(films), HomeShuffle.offered(listOf(JellyfinLibrary("y", "YouTube", "tvshows"), films)))
    }

    @Test
    fun `a choice on one server leaves another server's alone`() {
        val both = HomeShuffle.choose(setOf("elsewhere"), listOf("f", "s"), "f")
        assertEquals(setOf("elsewhere", "f"), both)
        assertEquals(setOf("elsewhere", "s"), HomeShuffle.choose(both, listOf("f", "s"), "s"))
        assertEquals("ask each time", setOf("elsewhere"), HomeShuffle.choose(both, listOf("f", "s"), null))
    }

    @Test
    fun `when the button is there`() {
        assertEquals(listOf(true, true, false), HomeShuffleButton.entries.map { it.isShown(isPortrait = true) })
        assertEquals(listOf(true, false, false), HomeShuffleButton.entries.map { it.isShown(isPortrait = false) })
        assertTrue(HomeShuffleButton.fromKey(null).isShown(isPortrait = false))
        assertFalse(HomeShuffleButton.fromKey("off").isShown(isPortrait = true))
    }
}

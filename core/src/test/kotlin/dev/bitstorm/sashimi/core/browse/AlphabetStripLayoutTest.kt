package dev.bitstorm.sashimi.core.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlphabetStripLayoutTest {
    private val minSlot = 14f

    // Strip heights in dp as the library screen measures them (below the top
    // bar and search field): a 1080x2400@420 phone in portrait and landscape,
    // a 2560x1600@320 tablet both ways, and a very short window.
    private val heights =
        mapOf(
            "portrait phone" to 690f,
            "landscape phone" to 235f,
            "landscape tablet" to 600f,
            "portrait tablet" to 1350f,
            "split screen" to 120f,
        )

    private fun eachCase(block: (String, AlphabetStripLayout) -> Unit) {
        for ((name, height) in heights) {
            for (direction in SortDirection.entries) {
                block("$name $direction", AlphabetStripLayout.of(height, AlphabetIndex.letters(direction), minSlot))
            }
        }
    }

    @Test
    fun `every letter has a slot inside the strip`() =
        eachCase { case, layout ->
            assertEquals(case, 27, layout.entries.size)
            layout.entries.forEach { e ->
                assertTrue("$case ${e.letter} at ${e.centerY}", e.centerY > 0f && e.centerY < layout.height)
            }
        }

    @Test
    fun `the last letter is drawn and reachable`() =
        eachCase { case, layout ->
            val last = layout.letters.last()
            assertTrue(case, layout.entries.last().isLabel)
            assertEquals(case, last, layout.letterAt(layout.height - 0.5f))
            assertEquals(case, last, layout.letterAt(layout.height + 40f))
            assertEquals(case, layout.letters.first(), layout.letterAt(-10f))
        }

    @Test
    fun `a touch at a drawn letter's centre picks that letter`() =
        eachCase { case, layout ->
            layout.entries.forEach { e -> assertEquals("$case ${e.letter}", e.letter, layout.letterAt(e.centerY)) }
        }

    @Test
    fun `labels never crowd each other`() =
        eachCase { case, layout ->
            val labels = layout.entries.filter { it.isLabel }
            assertTrue(case, labels.size >= 2)
            labels.zipWithNext().forEach { (a, b) ->
                assertTrue("$case ${a.letter}-${b.letter}", b.centerY - a.centerY >= minSlot - 0.01f)
            }
            assertTrue(case, layout.labelRoom >= minSlot - 0.01f || layout.step == layout.letters.size)
        }

    @Test
    fun `a portrait phone and a tablet draw every letter`() {
        listOf(690f, 600f, 1350f).forEach { h ->
            val layout = AlphabetStripLayout.of(h, AlphabetIndex.letters(SortDirection.ASCENDING), minSlot)
            assertEquals(1, layout.step)
            assertTrue(layout.entries.all { it.isLabel })
        }
    }

    @Test
    fun `a landscape phone draws every other letter with dots between`() {
        val layout = AlphabetStripLayout.of(235f, AlphabetIndex.letters(SortDirection.ASCENDING), minSlot)
        assertEquals(2, layout.step)
        val labels = layout.entries.filter { it.isLabel }.map { it.letter }
        assertEquals(listOf('#', 'B', 'D', 'F', 'H', 'J', 'L', 'N', 'P', 'R', 'T', 'V', 'X', 'Z'), labels)
        // The dots are still touchable letters.
        val c = layout.entries.first { it.letter == 'C' }
        assertEquals('C', layout.letterAt(c.centerY))
    }
}

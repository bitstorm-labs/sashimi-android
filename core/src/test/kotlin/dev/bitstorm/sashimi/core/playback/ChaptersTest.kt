package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ChapterInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChaptersTest {
    private fun of(vararg starts: Pair<String?, Long>) = starts.map { (title, ms) -> PlayerChapter(title, ms) }

    @Test
    fun `they come in playing order, and one alone is none`() {
        fun item(vararg chapters: ChapterInfo) = BaseItemDto(id = "f", name = "Film", chapters = chapters.toList())
        assertEquals(
            of("Opening" to 0, "The Storm" to 600_000),
            item(ChapterInfo(6_000_000_000, "The Storm"), ChapterInfo(0, "Opening")).playerChapters,
        )
        assertEquals(of(), item(ChapterInfo(0, "Chapter 1")).playerChapters)
        assertEquals(of(), BaseItemDto(id = "f", name = "Film").playerChapters)
    }

    @Test
    fun `the bar is marked where one starts, but not at its ends`() {
        val chapters = of(null to 0, "B" to 900_000, "C" to 1_800_000, "past the end" to 4_000_000, "at it" to 3_600_000)
        assertEquals(listOf(0.25f, 0.5f), Chapters.marks(chapters, 3_600_000))
        assertEquals(emptyList<Float>(), Chapters.marks(chapters, 0))
    }

    @Test
    fun `a time is in the last one that has started`() {
        val chapters = of("Opening" to 30_000, "  " to 900_000, "The Beetles" to 1_800_000)
        assertNull("before the first", Chapters.nameAt(chapters, 10_000))
        assertEquals("Chapter 1 · Opening", Chapters.nameAt(chapters, 30_000))
        assertEquals("Chapter 2", Chapters.nameAt(chapters, 900_000))
        assertEquals("Chapter 3 · The Beetles", Chapters.nameAt(chapters, 5_000_000))
        assertEquals("a seek that landed a hair early", 1, Chapters.indexAt(chapters, 899_995))
        assertEquals(0, Chapters.indexAt(chapters, 899_900))
        assertNull(Chapters.nameAt(emptyList(), 0))
    }

    @Test
    fun `a number isn't said twice`() {
        val chapters = of("Chapter 1" to 0, "Part 02" to 60_000, "Room 237" to 120_000, "Chapter 7" to 180_000)
        assertEquals(
            listOf("Chapter 1", "Part 02", "Chapter 3 · Room 237", "Chapter 4 · Chapter 7"),
            chapters.indices.map { Chapters.name(chapters, it) },
        )
    }
}

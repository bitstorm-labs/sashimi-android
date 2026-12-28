package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ChapterInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChaptersTest {
    private fun of(vararg starts: Pair<String?, Long>) = starts.map { (title, ms) -> PlayerChapter(title, ms) }

    @Test
    fun `they come in playing order, and one alone is none`() {
        fun item(vararg chapters: ChapterInfo) = BaseItemDto(id = "f", name = "Film", chapters = chapters.toList())
        assertEquals(
            of("Opening" to 0, "The Storm" to 600_000),
            item(ChapterInfo(6_000_000_000, "The Storm"), ChapterInfo(0, "Opening")).playerChapters(),
        )
        assertEquals(of(), item(ChapterInfo(0, "Chapter 1")).playerChapters())
        assertEquals(of(), BaseItemDto(id = "f", name = "Film").playerChapters())
    }

    @Test
    fun `one at or past the end is none, and when only one is left there are none`() {
        fun item(
            vararg startMinutes: Long,
            runtimeMinutes: Long? = 60,
        ) = BaseItemDto(
            id = "f",
            name = "Film",
            runTimeTicks = runtimeMinutes?.let { it * 600_000_000 },
            chapters = startMinutes.map { ChapterInfo(it * 600_000_000) },
        )

        fun starts(chapters: List<PlayerChapter>) = chapters.map { it.startMs / 60_000 }
        assertEquals(listOf(0L, 59L), starts(item(0, 59, 60, 61).playerChapters()))
        assertEquals(emptyList<Long>(), starts(item(0, 60).playerChapters()))
        val long = item(0, 30, 50, 55)
        assertEquals("the video is shorter than said", listOf(0L, 30L), starts(long.playerChapters(videoEndMs = 50 * 60_000)))
        assertEquals("or longer", listOf(0L, 30L, 50L, 55L), starts(long.playerChapters(videoEndMs = 70 * 60_000)))
        val unsaid = item(0, 30, 50, runtimeMinutes = null)
        assertEquals("nobody knows yet", listOf(0L, 30L, 50L), starts(unsaid.playerChapters()))
        assertEquals(listOf(0L, 30L), starts(unsaid.playerChapters(videoEndMs = 40 * 60_000)))
        assertEquals("no runtime at all is said as 0", 3, item(0, 30, 50, runtimeMinutes = 0).playerChapters().size)
    }

    @Test
    fun `hundreds of marks leave the bar to be seen`() {
        val marks = List(600) { it / 600f }
        val apart = Chapters.apart(marks, least = 0.02f)
        assertTrue("${apart.size}", apart.size in 40..50)
        assertTrue(apart.zipWithNext().all { (one, next) -> next - one >= 0.02f })
        assertEquals("a few all stay", listOf(0.1f, 0.5f, 0.9f), Chapters.apart(listOf(0.1f, 0.5f, 0.9f), least = 0.02f))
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
        assertEquals(ChapterName(1, "Opening"), Chapters.nameAt(chapters, 30_000))
        assertEquals(ChapterName(2, null), Chapters.nameAt(chapters, 900_000))
        assertEquals(ChapterName(3, "The Beetles"), Chapters.nameAt(chapters, 5_000_000))
        assertEquals("a seek that landed a hair early", 1, Chapters.indexAt(chapters, 899_995))
        assertEquals(0, Chapters.indexAt(chapters, 899_900))
        assertNull(Chapters.nameAt(emptyList(), 0))
    }

    @Test
    fun `a number isn't said twice`() {
        val chapters = of("Chapter 1" to 0, "Part 02" to 60_000, "Room 237" to 120_000, "Chapter 7" to 180_000)
        assertEquals(
            listOf(ChapterName(null, "Chapter 1"), ChapterName(null, "Part 02"), ChapterName(3, "Room 237"), ChapterName(4, "Chapter 7")),
            chapters.indices.map { Chapters.name(chapters, it) },
        )
    }
}

package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.time.Ticks

data class PlayerChapter(
    val title: String?,
    val startMs: Long,
)

/** In playing order. A single chapter is the whole title, so it is none. */
val BaseItemDto.playerChapters: List<PlayerChapter>
    get() =
        chapters
            .orEmpty()
            .takeIf { it.size > 1 }
            .orEmpty()
            .map { PlayerChapter(it.name, it.startPositionTicks / Ticks.PER_MS) }
            .sortedBy { it.startMs }

/** What the players say of a title's chapters, as on Apple. */
object Chapters {
    /** Where each starts, as a fraction of the bar. The opening one and any past the end have no mark. */
    fun marks(
        chapters: List<PlayerChapter>,
        durationMs: Long,
    ): List<Float> =
        if (durationMs <= 0) {
            emptyList()
        } else {
            chapters.filter { it.startMs in 1 until durationMs }.map { it.startMs.toFloat() / durationMs }
        }

    /** The one [positionMs] is in, or null before the first. A seek to its start can land a hair early. */
    fun indexAt(
        chapters: List<PlayerChapter>,
        positionMs: Long,
    ): Int? = chapters.indexOfLast { it.startMs <= positionMs + SEEK_SLACK_MS }.takeIf { it >= 0 }

    /** "Chapter 7 · The Beetles". One that is only numbered ("Chapter 7", "Part 07") isn't numbered twice. */
    fun name(
        chapters: List<PlayerChapter>,
        index: Int,
    ): String {
        val number = index + 1
        val title = chapters[index].title?.trim().orEmpty()
        return when {
            title.isEmpty() -> "Chapter $number"
            Regex("\\p{L}+ 0*$number").matches(title) -> title
            else -> "Chapter $number · $title"
        }
    }

    fun nameAt(
        chapters: List<PlayerChapter>,
        positionMs: Long,
    ): String? = indexAt(chapters, positionMs)?.let { name(chapters, it) }

    private const val SEEK_SLACK_MS = 10
}

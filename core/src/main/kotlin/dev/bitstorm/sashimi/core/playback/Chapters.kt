package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.time.Ticks

data class PlayerChapter(
    val title: String?,
    val startMs: Long,
)

/**
 * In playing order. A single chapter is the whole title, so it is none. Neither is one at or past the end: going there
 * would end the title. [videoEndMs] is where the video itself ends, once that is known: a title can be said to be longer.
 */
fun BaseItemDto.playerChapters(videoEndMs: Long? = null): List<PlayerChapter> {
    val runtimeMs = runTimeTicks?.let { it / Ticks.PER_MS }
    val endMs = listOfNotNull(runtimeMs, videoEndMs).filter { it > 0 }.minOrNull() ?: Long.MAX_VALUE
    return chapters
        .orEmpty()
        .map { PlayerChapter(it.name, it.startPositionTicks / Ticks.PER_MS) }
        .filter { it.startMs < endMs }
        .sortedBy { it.startMs }
        .takeIf { it.size > 1 }
        .orEmpty()
}

/** What a chapter is called; the app words it. A null [number] is not said (the [title] has it), nor a null [title]. */
data class ChapterName(
    val number: Int?,
    val title: String?,
)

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

    /** [marks] without those closer than [least] to the one before: hundreds of them would paint the bar over. */
    fun apart(
        marks: List<Float>,
        least: Float,
    ): List<Float> {
        var last = Float.NEGATIVE_INFINITY
        return marks.filter { mark -> (mark - last >= least).also { if (it) last = mark } }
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
    ): ChapterName {
        val number = index + 1
        val title = chapters[index].title?.trim().orEmpty()
        return when {
            title.isEmpty() -> ChapterName(number, null)
            Regex("\\p{L}+ 0*$number").matches(title) -> ChapterName(null, title)
            else -> ChapterName(number, title)
        }
    }

    fun nameAt(
        chapters: List<PlayerChapter>,
        positionMs: Long,
    ): ChapterName? = indexAt(chapters, positionMs)?.let { name(chapters, it) }

    private const val SEEK_SLACK_MS = 10
}

package dev.bitstorm.sashimi.core.wrapped

import dev.bitstorm.sashimi.core.model.ImageRef

enum class WrappedCard { INTRO, TIME, COUNT, SHOW_OF_YEAR, TOP_SHOWS, MOVIES, HABITS, SUMMARY }

/** The cards the story plays, in order. Empty when the viewer is not eligible. */
fun wrappedCards(w: Wrapped): List<WrappedCard> {
    if (!w.eligible) return emptyList()
    return buildList {
        add(WrappedCard.INTRO)
        if (w.totalSeconds > 0) add(WrappedCard.TIME)
        if (w.episodes + w.movies > 0) add(WrappedCard.COUNT)
        if (w.showOfYear != null) add(WrappedCard.SHOW_OF_YEAR)
        if (w.topShows.size >= 2) add(WrappedCard.TOP_SHOWS)
        if (w.movieOfYear != null || !w.topGenre.isNullOrBlank()) add(WrappedCard.MOVIES)
        if (WrappedFormat.viewerType(w.viewerType) != null ||
            WrappedFormat.monthDay(w.biggestDay?.date) != null ||
            w.longestStreakDays >= 2
        ) {
            add(WrappedCard.HABITS)
        }
        add(WrappedCard.SUMMARY)
    }
}

/** Which card's poster colours the story, and the item whose poster it is. */
data class PosterSource(
    val card: WrappedCard,
    val itemId: String,
)

fun posterSource(w: Wrapped): PosterSource? {
    // An unmatched show of the year has no poster; the movie's still colours the story.
    w.showOfYear
        ?.id
        ?.takeIf { it.isNotBlank() }
        ?.let { return PosterSource(WrappedCard.SHOW_OF_YEAR, it) }
    return w.movieOfYear
        ?.id
        ?.takeIf { it.isNotBlank() }
        ?.let { PosterSource(WrappedCard.MOVIES, it) }
}

fun posterRef(itemId: String?): ImageRef? = itemId?.takeIf { it.isNotBlank() }?.let { ImageRef(it, "Primary", null) }

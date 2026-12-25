package dev.bitstorm.sashimi.core.home

import dev.bitstorm.sashimi.core.model.BaseItemDto

/**
 * The titles that take turns in the TV Home's hero: each library's newest few,
 * mixed together (port of the Apple TV app's rule).
 */
object HeroTitles {
    /** How long each title stays up. */
    const val SLIDE_MS = 6_000L
    private const val PER_LIBRARY = 5

    /**
     * The rotation for [latest], each library's recent titles, newest first.
     * Shuffled once: a refresh keeps [current]'s order, drops what is gone and
     * adds what is new at the end. A reshuffle would cut the picture to an
     * unrelated title every time Home refreshed.
     */
    fun next(
        current: List<BaseItemDto>,
        latest: List<List<BaseItemDto>>,
        shuffle: (List<BaseItemDto>) -> List<BaseItemDto> = { it.shuffled() },
    ): List<BaseItemDto> {
        val recent = latest.flatMap { it.take(PER_LIBRARY) }.distinctBy { it.id }
        val byId = recent.associateBy { it.id }
        val kept = current.mapNotNull { byId[it.id] }
        if (kept.isEmpty()) return shuffle(recent)
        val keptIds = kept.map { it.id }.toSet()
        return kept + recent.filterNot { it.id in keptIds }
    }

    /** [others] spread through [titles]: together, six channels would be half a minute of nothing else. */
    fun <T> spread(
        titles: List<T>,
        others: List<T>,
    ): List<T> {
        if (others.isEmpty()) return titles
        val step = (titles.size / others.size).coerceAtLeast(1)
        val groups = titles.chunked(step)
        val mixed =
            groups.flatMapIndexed { index, group ->
                if (group.size ==
                    step
                ) {
                    group + listOfNotNull(others.getOrNull(index))
                } else {
                    group
                }
            }
        return mixed + others.drop(titles.size / step)
    }
}

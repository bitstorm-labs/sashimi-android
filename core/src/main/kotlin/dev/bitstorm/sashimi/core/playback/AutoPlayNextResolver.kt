package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType

/** Which way to go from an episode. */
enum class EpisodeStep(
    internal val by: Int,
) {
    PREVIOUS(-1),
    NEXT(1),
}

/** The episodes either side of the one playing; null where there is none, or none is known of yet. */
data class EpisodeNeighbours(
    val previous: BaseItemDto? = null,
    val next: BaseItemDto? = null,
)

/**
 * The episode before or after another one, in the order of the series: what plays when one ends, what
 * Up Next's Skip shows, and where the player's previous and next buttons go. Kept separate from
 * [dev.bitstorm.sashimi.core.home.NextUpSelector], which drives the *detail* page's next-up button.
 */
object AutoPlayNextResolver {
    /**
     * The episode [step] away from [current]: the one beside it in its season, else the first of the
     * following season or the last of the one before, else [fallback] (the downloads database, when the
     * server cannot be asked).
     *
     * The seasons go by their numbers, so the specials come before season 1 wherever the server lists
     * them. A server can also list specials inside the season they aired in: those are passed over, since
     * the way on from one leads through the other specials and not back into the season.
     *
     * The fetchers return null when the request failed. A season rolls over only when its episode list
     * actually loaded and [current] is at its end: a failed fetch used to read as an empty list, i.e. "the
     * season is over", so a blip on the first call plus a successful seasons call auto-played the next
     * season's first episode and skipped the rest of this one. Anything not known for sure goes to
     * [fallback], which is also what makes offline (every fetch failing) use the downloads database.
     */
    suspend fun resolve(
        current: BaseItemDto,
        step: EpisodeStep = EpisodeStep.NEXT,
        episodesOf: suspend (seriesId: String, seasonId: String?) -> List<BaseItemDto>?,
        seasonsOf: suspend (seriesId: String) -> List<BaseItemDto>?,
        fallback: suspend (seriesId: String) -> BaseItemDto? = { null },
    ): BaseItemDto? {
        if (current.type != ItemType.EPISODE) return null
        val seriesId = current.seriesId ?: return null
        val listed = episodesOf(seriesId, current.seasonId) ?: return fallback(seriesId)
        val episodes = if (current.isSpecial) listed else listed.filterNot { it.isSpecial }
        val index = episodes.indexOfFirst { it.id == current.id }
        // Not found in a list that did load: where it sits is unknown, so
        // rolling over could skip episodes too.
        if (index < 0) return fallback(seriesId)
        episodes.getOrNull(index + step.by)?.let { return it }
        val seasons = seasonsOf(seriesId) ?: return fallback(seriesId)
        for (season in seasonsFrom(current, seasons, step)) {
            val there = episodesOf(seriesId, season.id) ?: return fallback(seriesId)
            // An empty season is passed over.
            edgeOf(there, step, isSpecials = season.indexNumber == SPECIALS)?.let { return it }
        }
        return fallback(seriesId)
    }

    /** The seasons after the one of [current], nearest first, or those before it. None when it isn't among them. */
    private fun seasonsFrom(
        current: BaseItemDto,
        seasons: List<BaseItemDto>,
        step: EpisodeStep,
    ): List<BaseItemDto> {
        if (current.seasonId == null) return emptyList()
        val ordered = seasons.sortedBy { it.indexNumber ?: Int.MAX_VALUE }
        val index =
            ordered.indexOfFirst { it.id == current.seasonId }.takeIf { it >= 0 }
                ?: ordered.indexOfFirst { it.indexNumber != null && it.indexNumber == current.parentIndexNumber }
        return when {
            index < 0 -> emptyList()
            step == EpisodeStep.NEXT -> ordered.drop(index + 1)
            else -> ordered.take(index).reversed()
        }
    }

    /** Where a season is entered: its first episode from before, not counting a pilot numbered 0, or its last from after. */
    private fun edgeOf(
        listed: List<BaseItemDto>,
        step: EpisodeStep,
        isSpecials: Boolean,
    ): BaseItemDto? {
        val episodes = if (isSpecials) listed else listed.filterNot { it.isSpecial }
        return when (step) {
            EpisodeStep.PREVIOUS -> episodes.lastOrNull()
            EpisodeStep.NEXT -> episodes.firstOrNull { (it.indexNumber ?: 1) >= 1 } ?: episodes.firstOrNull()
        }
    }

    private val BaseItemDto.isSpecial get() = parentIndexNumber == SPECIALS

    private const val SPECIALS = 0
}

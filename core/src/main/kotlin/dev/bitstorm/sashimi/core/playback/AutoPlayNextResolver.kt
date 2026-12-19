package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType

/**
 * Player auto-play-next-episode logic, factored out of the Swift
 * PlayerViewModel `playNextEpisode()` / `findNextEpisode()`. Kept separate from
 * [dev.bitstorm.sashimi.core.home.NextUpSelector] (which drives the *detail*
 * page's next-up button): this resolves the episode that plays automatically
 * when the current one ends, including season rollover and the YouTube
 * index-based ordering.
 *
 * The two decisions are pure functions over already-loaded data; the player
 * ViewModel orchestrates the fetch of the next season's episodes when
 * [nextSeasonId] returns non-null.
 */
object AutoPlayNextResolver {
    /**
     * The episode immediately after [current] within [episodes] (same season, or
     * the flat ordered list a YouTube "series" exposes). Matches the Swift
     * index-based lookup: find the current item, return the following one.
     * Null when [current] is not found or is the last entry.
     */
    fun nextInList(
        current: BaseItemDto,
        episodes: List<BaseItemDto>,
    ): BaseItemDto? {
        val index = episodes.indexOfFirst { it.id == current.id }
        if (index < 0 || index + 1 >= episodes.size) return null
        return episodes[index + 1]
    }

    /**
     * The episode after [current]: the next one in its season, else the first
     * of the following season, else [fallback] (the downloads database, when
     * the server cannot be asked). Used both when an episode ends and by the Up
     * Next screen's Skip, which asks for the episode after the one it shows.
     *
     * The fetchers return null when the request failed. A season rolls over
     * only when its episode list actually loaded and [current] is its last
     * entry: a failed fetch used to read as an empty list, i.e. "the season is
     * over", so a blip on the first call plus a successful seasons call
     * auto-played the next season's first episode and skipped the rest of this
     * one. Anything not known for sure goes to [fallback], which is also what
     * makes offline (every fetch failing) use the downloads database.
     */
    suspend fun resolve(
        current: BaseItemDto,
        episodesOf: suspend (seriesId: String, seasonId: String?) -> List<BaseItemDto>?,
        seasonsOf: suspend (seriesId: String) -> List<BaseItemDto>?,
        fallback: suspend (seriesId: String) -> BaseItemDto? = { null },
    ): BaseItemDto? {
        if (current.type != ItemType.EPISODE) return null
        val seriesId = current.seriesId ?: return null
        val seasonId = current.seasonId
        val episodes = episodesOf(seriesId, seasonId) ?: return fallback(seriesId)
        nextInList(current, episodes)?.let { return it }
        // Not found in a list that did load: where it sits is unknown, so
        // rolling over could skip episodes too.
        if (episodes.lastOrNull()?.id != current.id) return fallback(seriesId)
        val seasons = seasonsOf(seriesId) ?: return fallback(seriesId)
        val nextSeason = nextSeasonId(seasonId, seasons) ?: return fallback(seriesId)
        return episodesOf(seriesId, nextSeason)?.firstOrNull() ?: fallback(seriesId)
    }

    /**
     * The id of the season that follows the one containing [current], for season
     * rollover. [seasons] is expected in display order (the Shows/Seasons order).
     * Returns null when the current season is the last, or can't be located.
     *
     * The Swift code rolls over to the next season and plays its first episode;
     * the caller loads that season's episodes and takes `.first`.
     */
    fun nextSeasonId(
        currentSeasonId: String?,
        seasons: List<BaseItemDto>,
    ): String? {
        if (currentSeasonId == null) return null
        val index = seasons.indexOfFirst { it.id == currentSeasonId }
        if (index < 0 || index + 1 >= seasons.size) return null
        return seasons[index + 1].id
    }
}

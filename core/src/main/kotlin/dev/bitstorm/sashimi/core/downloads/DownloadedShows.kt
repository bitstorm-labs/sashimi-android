package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.model.ItemType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Finished episodes that belong together, under a row that folds them away. */
sealed interface DownloadedGroup {
    /** Tells it from every other group, on every server. What is folded is saved under it: never changed. */
    val key: String
    val title: String
    val episodes: List<DownloadedItemEntity>

    /** "8 episodes · 5.2 GB". */
    val summary: String
        get() {
            val noun = if (episodes.size == 1) "episode" else "episodes"
            return "${episodes.size} $noun · ${DownloadProgress.formatBytes(episodes.sumOf { it.totalBytes })}"
        }
}

data class DownloadedSeason(
    override val key: String,
    override val title: String,
    override val episodes: List<DownloadedItemEntity>,
) : DownloadedGroup

data class DownloadedShow(
    override val key: String,
    override val title: String,
    val serverId: String,
    /** In the order they are watched: by season, then episode. */
    override val episodes: List<DownloadedItemEntity>,
    /** Empty while every episode is of one season: the show's own row is enough then. */
    val seasons: List<DownloadedSeason>,
) : DownloadedGroup

/** One row of the list of finished downloads. */
sealed interface DownloadedLine {
    /** A film, or anything else that belongs to no show. */
    data class Single(
        val item: DownloadedItemEntity,
    ) : DownloadedLine

    data class Show(
        val show: DownloadedShow,
        val isFolded: Boolean,
        /** The list has a show of the same title from another server, so this one's has to be named. */
        val isAmbiguous: Boolean,
    ) : DownloadedLine

    data class Season(
        val season: DownloadedSeason,
        val isFolded: Boolean,
    ) : DownloadedLine

    data class Episode(
        val item: DownloadedItemEntity,
        val isInSeason: Boolean,
    ) : DownloadedLine {
        /** "S2 E3 · Shooter Ready": the show's name is on the row above. */
        val title: String get() = EpisodeDownloadPlanner.menuTitle(OfflineReconstruction.asBaseItemDto(item))
    }
}

object DownloadedShows {
    /** The rows for [completed], which keeps its order: a show stands where the first of its episodes stood. */
    fun lines(
        completed: List<DownloadedItemEntity>,
        folded: Set<String>,
    ): List<DownloadedLine> {
        val shows = OfflineReconstruction.seriesGroups(completed.filter { it.hasShow }).map(::showOf)
        val showOf = shows.flatMap { show -> show.episodes.map { it.key to show } }.toMap()
        val servers = shows.groupBy({ it.title }, { it.serverId }).mapValues { (_, ids) -> ids.distinct().size }
        val placed = mutableSetOf<String>()
        return completed.flatMap { item ->
            val show = showOf[item.key]
            when {
                show == null -> listOf(DownloadedLine.Single(item))
                placed.add(show.key) -> linesOf(show, folded, isAmbiguous = servers.getValue(show.title) > 1)
                else -> emptyList()
            }
        }
    }

    private fun linesOf(
        show: DownloadedShow,
        folded: Set<String>,
        isAmbiguous: Boolean,
    ): List<DownloadedLine> {
        val isFolded = show.key in folded
        val header = DownloadedLine.Show(show, isFolded, isAmbiguous)
        return when {
            isFolded -> listOf(header)
            // A season folded earlier has no row to unfold it with once it is the only one left.
            show.seasons.isEmpty() -> listOf(header) + show.episodes.map { DownloadedLine.Episode(it, isInSeason = false) }
            else -> listOf(header) + show.seasons.flatMap { linesOf(it, isFolded = it.key in folded) }
        }
    }

    private fun linesOf(
        season: DownloadedSeason,
        isFolded: Boolean,
    ): List<DownloadedLine> {
        val header = DownloadedLine.Season(season, isFolded)
        return if (isFolded) listOf(header) else listOf(header) + season.episodes.map { DownloadedLine.Episode(it, isInSeason = true) }
    }

    /** Specials come after the numbered seasons, and episodes without a season number last. */
    private fun showOf(group: OfflineSeriesGroup): DownloadedShow {
        val key = "${group.serverId}/${group.representative.seriesId ?: "name:${group.seriesName}"}"
        val seasons =
            group.episodes
                .groupBy { it.seasonNumber }
                .toSortedMap(compareBy({ it == null }, { it == 0 }, { it }))
                .map { (number, episodes) ->
                    val label = EpisodeDownloadPlanner.seasonLabel(OfflineReconstruction.asBaseItemDto(episodes.first()))
                    DownloadedSeason("$key/season-${number ?: "none"}", label ?: "Other Episodes", episodes)
                }
        return DownloadedShow(
            key = key,
            title = group.seriesName,
            serverId = group.serverId,
            episodes = seasons.flatMap { it.episodes },
            seasons = seasons.takeIf { it.size > 1 }.orEmpty(),
        )
    }

    private val DownloadedItemEntity.hasShow: Boolean
        get() = downloadItemType == ItemType.EPISODE && (seriesId != null || seriesName != null)
}

/** Where [DownloadFolds] keeps its keys (SharedPreferences in the app). */
interface DownloadFoldStore {
    fun load(): Set<String>

    fun save(folded: Set<String>)
}

/**
 * The shows and seasons folded in Downloads, on this device only; all others are unfolded. A saved server
 * is one user on one server and its id is part of every [DownloadedGroup.key], so each keeps its own.
 * Nothing but a tap changes it: not an episode that finishes, nor one that is deleted.
 */
class DownloadFolds(
    private val store: DownloadFoldStore,
) {
    private val _folded = MutableStateFlow(store.load())
    val folded: StateFlow<Set<String>> = _folded.asStateFlow()

    fun toggle(group: DownloadedGroup) {
        val now = _folded.value
        _folded.value = if (group.key in now) now - group.key else now + group.key
        store.save(_folded.value)
    }
}

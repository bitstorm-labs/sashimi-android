package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import dev.bitstorm.sashimi.core.playback.EpisodeStep

/**
 * A downloaded series grouped for the offline Home / detail views (Swift
 * `seriesGroups`): a representative episode plus the full episode list.
 */
data class OfflineSeriesGroup(
    /** The saved server the episodes were downloaded from. */
    val serverId: String,
    val seriesId: String,
    val seriesName: String,
    val representative: DownloadedItemEntity,
    val episodes: List<DownloadedItemEntity>,
)

/**
 * Rebuilds browsable structure from the local download store when offline,
 * ported from the Swift `loadOfflineSeriesContent` / `OfflineHomeView.seriesGroups`.
 * Pure so the synthetic-season logic is unit-testable.
 */
object OfflineReconstruction {
    /** Synthetic season ids ("offline-season-2") for a series rebuilt from downloads. */
    const val SEASON_ID_PREFIX = "offline-season-"

    /** Only completed downloads are browsable offline. */
    fun completed(items: List<DownloadedItemEntity>): List<DownloadedItemEntity> = items.filter { it.isComplete }

    fun movies(items: List<DownloadedItemEntity>): List<DownloadedItemEntity> =
        completed(items).filter { it.downloadItemType == ItemType.MOVIE }

    /** Downloaded episodes with local resume progress, for offline Continue Watching. */
    fun continueWatching(items: List<DownloadedItemEntity>): List<DownloadedItemEntity> =
        completed(items).filter { it.localPositionTicks > 0 }

    /**
     * Groups downloaded episodes by series, episodes sorted by (season, episode),
     * groups by name. A series is its server plus its id: grouping by name merged
     * two shows with the same title, or one show downloaded from two servers,
     * into one poster that opened only one of them. The name is the fallback
     * only for episodes stored without a series id.
     */
    fun seriesGroups(items: List<DownloadedItemEntity>): List<OfflineSeriesGroup> =
        completed(items)
            .filter { it.downloadItemType == ItemType.EPISODE }
            .groupBy { it.serverId to (it.seriesId ?: "name:${it.seriesName ?: "Unknown"}") }
            .map { (_, eps) ->
                val sorted = eps.sortedWith(compareBy({ it.seasonNumber ?: 0 }, { it.episodeNumber ?: 0 }))
                val rep = sorted.first()
                OfflineSeriesGroup(
                    serverId = rep.serverId,
                    seriesId = rep.seriesId ?: rep.itemId,
                    seriesName = rep.seriesName ?: "Unknown",
                    representative = rep,
                    episodes = sorted,
                )
            }.sortedWith(compareBy({ it.seriesName }, { it.serverId }))

    /**
     * Downloaded episodes for a given series: matching id, or matching name for
     * an episode stored without a series id. A same-titled show with its own id
     * is a different show. Callers pass one server's rows.
     */
    fun episodesForSeries(
        items: List<DownloadedItemEntity>,
        seriesId: String,
        seriesName: String?,
    ): List<DownloadedItemEntity> =
        completed(items)
            .filter { it.downloadItemType == ItemType.EPISODE }
            .filter { it.seriesId == seriesId || (it.seriesId == null && seriesName != null && it.seriesName == seriesName) }
            .sortedWith(compareBy({ it.seasonNumber ?: 0 }, { it.episodeNumber ?: 0 }))

    /**
     * The downloaded episode [step] away from [current] in its series. One without its season's and its own number has no
     * place in the order: it is never the neighbour, and has none.
     */
    fun neighbour(
        items: List<DownloadedItemEntity>,
        current: BaseItemDto,
        step: EpisodeStep,
    ): BaseItemDto? {
        val seriesId = current.seriesId ?: return null
        val episodes =
            episodesForSeries(items, seriesId, current.seriesName).filter { it.seasonNumber != null && it.episodeNumber != null }
        val index = episodes.indexOfFirst { it.itemId == current.id }
        return if (index < 0) null else episodes.getOrNull(index + step.by)?.let(::asBaseItemDto)
    }

    /**
     * Synthetic season items (`offline-season-{n}`) covering the distinct season
     * numbers among the given downloaded episodes, ordered ascending. Mirrors the
     * Swift synthetic-season DTOs used to render the offline season tabs.
     */
    fun syntheticSeasons(
        episodes: List<DownloadedItemEntity>,
        seriesId: String,
    ): List<BaseItemDto> =
        episodes
            .mapNotNull { it.seasonNumber }
            .distinct()
            .sorted()
            .map { num ->
                BaseItemDto(
                    id = "$SEASON_ID_PREFIX$num",
                    name = "Season $num",
                    type = ItemType.SEASON,
                    seriesId = seriesId,
                    indexNumber = num,
                )
            }

    /** Reconstructs a playable [BaseItemDto] from a downloaded row (Swift asBaseItemDto). */
    fun asBaseItemDto(entity: DownloadedItemEntity): BaseItemDto =
        BaseItemDto(
            id = entity.itemId,
            name = entity.name,
            type = entity.downloadItemType,
            seriesName = entity.seriesName,
            seriesId = entity.seriesId,
            seasonId = entity.seasonId,
            indexNumber = entity.episodeNumber,
            parentIndexNumber = entity.seasonNumber,
            overview = entity.overview,
            runTimeTicks = entity.runTimeTicks,
            productionYear = entity.productionYear,
            chapters = entity.chapters,
            userData =
                if (entity.localPositionTicks > 0) {
                    UserItemDataDto(playbackPositionTicks = entity.localPositionTicks)
                } else {
                    null
                },
        )
}

/** The item's Jellyfin [ItemType] parsed from its stored wire name. */
val DownloadedItemEntity.downloadItemType: ItemType
    get() = itemType?.let { ItemType.fromWire(it) } ?: ItemType.UNKNOWN

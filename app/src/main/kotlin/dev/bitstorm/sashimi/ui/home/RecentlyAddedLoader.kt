package dev.bitstorm.sashimi.ui.home

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.util.mapBounded
import dev.bitstorm.sashimi.core.util.runCatchingCancellable

/**
 * Loads a library's Recently Added items: fetch latest (incl. watched), dedupe
 * by series, cap at 20, and — for TV libraries — resolve per-series unplayed
 * counts for the "X new" badge. Port of MobileRecentlyAddedRow.loadItems, shared
 * by the Home row and its See All grid.
 *
 * Throws when the server does not answer for the latest items: an empty
 * answer hides the row, and a failure must not look like one.
 */
object RecentlyAddedLoader {
    suspend fun load(
        client: MediaServerClient,
        libraryId: String,
        libraryName: String,
        collectionType: String?,
    ): RecentlyAddedData {
        val isYouTube = YouTubeLibrary.matches(libraryName)
        val latest =
            client.getLatestMedia(
                parentId = libraryId,
                limit = 30,
                includeWatched = true,
                collectionType = collectionType,
                isYouTubeLibrary = isYouTube,
            )

        val deduped = deduplicateBySeries(latest)
        val badgeCounts =
            if (collectionType?.lowercase() == "tvshows") loadUnplayedCounts(client, deduped) else emptyMap()
        return RecentlyAddedData(items = deduped, badgeCounts = badgeCounts)
    }

    private suspend fun loadUnplayedCounts(
        client: MediaServerClient,
        items: List<BaseItemDto>,
    ): Map<String, Int> {
        val seriesIds =
            items
                .mapNotNull { item ->
                    when (item.type) {
                        ItemType.EPISODE, ItemType.VIDEO -> item.seriesId
                        ItemType.SERIES -> item.id
                        else -> null
                    }
                }.toSet()
        // A few at a time, not one by one: up to 20 sequential round trips held
        // the row's badges for seconds on a slow server (#316).
        return seriesIds
            .mapBounded { seriesId ->
                val unplayed = runCatchingCancellable { client.getItem(seriesId).userData?.unplayedItemCount }.getOrNull()
                unplayed?.takeIf { it >= 1 }?.let { seriesId to it }
            }.filterNotNull()
            .toMap()
    }

    private fun deduplicateBySeries(items: List<BaseItemDto>): List<BaseItemDto> {
        val seen = mutableSetOf<String>()
        val result = mutableListOf<BaseItemDto>()
        for (item in items) {
            val key =
                if (item.type == ItemType.EPISODE || item.type == ItemType.VIDEO) {
                    item.seriesId ?: item.id
                } else {
                    item.id
                }
            if (seen.add(key)) result.add(item)
        }
        return result.take(20)
    }
}

package dev.bitstorm.sashimi.core.detail

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable

/**
 * The detail page's "More Like This" row (#253): Jellyfin's similar items for
 * a movie or series. The row is optional extra, so it is hidden (an empty
 * list) when the server has nothing or the call fails; it must never turn
 * into an error on a page that otherwise loaded. Episodes and seasons get no
 * row: the series page carries it.
 */
object SimilarTitles {
    const val TITLE = "More Like This"
    const val LIMIT = 12

    fun appliesTo(item: BaseItemDto): Boolean = item.type == ItemType.MOVIE || item.type == ItemType.SERIES

    suspend fun load(
        client: MediaServerClient,
        item: BaseItemDto,
        limit: Int = LIMIT,
    ): List<BaseItemDto> {
        if (!appliesTo(item)) return emptyList()
        val similar = runCatchingCancellable { client.getSimilarItems(item.id, limit) }.getOrNull() ?: return emptyList()
        // Only what opens as a detail page: trailers and box sets can ride along
        // when the server includes external content in suggestions.
        return similar.filter { it.id != item.id && appliesTo(it) }
    }
}

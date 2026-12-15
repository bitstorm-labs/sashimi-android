package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** What a library browse asks the server for. [genre] null means any genre. */
data class LibraryQuery(
    val parentId: String,
    val includeTypes: List<ItemType>?,
    val sort: LibrarySort,
    val direction: SortDirection,
    val filter: LibraryFilter,
    val genre: String? = null,
)

/** Everything loaded so far, and how many the library holds in total. */
data class LibraryPage(
    val items: List<BaseItemDto>,
    val totalCount: Int,
)

/**
 * Loads a whole library page by page, emitting the accumulated list after each
 * page so the grid fills in while the rest arrives (client-side search needs
 * all of it).
 *
 * Random needs care: Jellyfin's Random is `ORDER BY RANDOM()` evaluated again
 * on every request, and it takes no seed, so paging it with StartIndex repeats
 * some items and never shows others. Instead the order is drawn once, as ids
 * only, in a single request; then the full items are fetched by id a page at a
 * time and put back in that order. A new draw only happens on a new [load].
 */
class LibraryItemPager(
    private val client: JellyfinClient,
    private val pageSize: Int = 100,
) {
    fun load(query: LibraryQuery): Flow<LibraryPage> = if (query.sort == LibrarySort.RANDOM) loadRandom(query) else loadSorted(query)

    private val LibraryQuery.genres: List<String>?
        get() = genre?.let { listOf(it) }

    private fun loadSorted(query: LibraryQuery): Flow<LibraryPage> =
        flow {
            var accumulated = emptyList<BaseItemDto>()
            var total: Int
            do {
                val page =
                    client.getItems(
                        parentId = query.parentId,
                        includeTypes = query.includeTypes,
                        sortBy = query.sort.wire,
                        sortOrder = query.direction.wire,
                        limit = pageSize,
                        startIndex = accumulated.size,
                        isPlayed = query.filter.isPlayed,
                        isFavorite = query.filter.isFavorite,
                        genres = query.genres,
                    )
                total = page.totalRecordCount
                accumulated = accumulated + page.items
                emit(LibraryPage(accumulated, total))
            } while (page.items.isNotEmpty() && accumulated.size < total)
        }

    private fun loadRandom(query: LibraryQuery): Flow<LibraryPage> =
        flow {
            val order =
                client
                    .getItemIds(
                        parentId = query.parentId,
                        includeTypes = query.includeTypes,
                        sortBy = LibrarySort.RANDOM.wire,
                        isPlayed = query.filter.isPlayed,
                        isFavorite = query.filter.isFavorite,
                        genres = query.genres,
                    ).distinct()
            if (order.isEmpty()) {
                emit(LibraryPage(emptyList(), 0))
                return@flow
            }
            var accumulated = emptyList<BaseItemDto>()
            var missing = 0
            for (chunk in order.chunked(pageSize)) {
                val byId =
                    client
                        .getItems(ids = chunk, limit = chunk.size, startIndex = 0)
                        .items
                        .associateBy { it.id }
                // An item deleted since the draw is skipped, and the total shrinks with it.
                val ordered = chunk.mapNotNull { byId[it] }
                missing += chunk.size - ordered.size
                accumulated = accumulated + ordered
                emit(LibraryPage(accumulated, order.size - missing))
            }
        }
}

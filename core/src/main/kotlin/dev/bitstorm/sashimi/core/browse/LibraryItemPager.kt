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
 *
 * A sorted load can be pulled ahead: before each request it reads [load]'s
 * `reach`, the index someone wants loaded (the alphabet index jumping into a
 * part of the library not fetched yet), and stretches that one request to
 * cover it plus a page. The jump and the background fill are the same loop,
 * so nothing is fetched twice or skipped. Random ignores it: the alphabet
 * index is only offered for a Name sort.
 */
class LibraryItemPager(
    private val client: JellyfinClient,
    private val pageSize: Int = 100,
) {
    fun load(
        query: LibraryQuery,
        reach: () -> Int = { 0 },
    ): Flow<LibraryPage> = if (query.sort == LibrarySort.RANDOM) loadRandom(query) else loadSorted(query, reach)

    private val LibraryQuery.genres: List<String>?
        get() = genre?.let { listOf(it) }

    private fun loadSorted(
        query: LibraryQuery,
        reach: () -> Int,
    ): Flow<LibraryPage> =
        flow {
            var accumulated = emptyList<BaseItemDto>()
            val seen = HashSet<String>()
            // The server's offset: items received, duplicates included.
            var received = 0
            var total: Int
            do {
                val page =
                    client.getItems(
                        parentId = query.parentId,
                        includeTypes = query.includeTypes,
                        sortBy = query.sort.wire,
                        sortOrder = query.direction.wire,
                        limit = pageLimit(loaded = received, reach = reach(), pageSize = pageSize),
                        startIndex = received,
                        isPlayed = query.filter.isPlayed,
                        isFavorite = query.filter.isFavorite,
                        genres = query.genres,
                    )
                total = page.totalRecordCount
                received += page.items.size
                // A title added or removed between two page requests shifts the
                // offsets, so one item can end a page and start the next. The
                // grid keys by id, and a repeated key crashes it.
                accumulated = accumulated + page.items.filter { seen.add(it.id) }
                emit(LibraryPage(accumulated, total))
            } while (page.items.isNotEmpty() && received < total)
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

    companion object {
        /**
         * The next request's size: a page, or when [reach] is at or past what is
         * [loaded], everything up to it plus a page so the target is not the
         * last item fetched.
         */
        fun pageLimit(
            loaded: Int,
            reach: Int,
            pageSize: Int,
        ): Int = if (reach < loaded) pageSize else reach - loaded + pageSize
    }
}

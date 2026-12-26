package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.server.MediaServerClient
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
    /** Where the server's list goes on, to take a load up again from here. */
    val nextIndex: Int = items.size,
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
 * A sorted list gets shorter while it loads, as titles are deleted or, in a
 * filtered one, marked, and the next page would then skip as many. So each page
 * starts a little before the last one ended, and must join it; when it doesn't,
 * too much has changed, and the list is read again from the top in one request.
 *
 * A sorted load can be pulled ahead: before each request it reads [load]'s
 * `reach`, the index someone wants loaded (the alphabet index jumping into a
 * part of the library not fetched yet), and stretches that one request to
 * cover it plus a page. The jump and the background fill are the same loop,
 * so nothing is skipped. Random ignores it: the alphabet
 * index is only offered for a Name sort.
 */
class LibraryItemPager(
    private val client: MediaServerClient,
    private val pageSize: Int = 100,
) {
    fun load(
        query: LibraryQuery,
        /** Goes on from this page of an earlier load. Not for Random, whose order is gone. */
        from: LibraryPage? = null,
        reach: () -> Int = { 0 },
    ): Flow<LibraryPage> = if (query.sort == LibrarySort.RANDOM) loadRandom(query) else loadSorted(query, reach, from)

    private val LibraryQuery.genres: List<String>?
        get() = genre?.let { listOf(it) }

    private fun loadSorted(
        query: LibraryQuery,
        reach: () -> Int,
        from: LibraryPage?,
    ): Flow<LibraryPage> =
        flow {
            var accumulated = from?.items.orEmpty()
            val seen = accumulated.mapTo(HashSet()) { it.id }
            // The server's offset: items received, duplicates included.
            var next = from?.nextIndex ?: 0
            var rereads = 0
            // While reading again from the top: how many it must bring, so the grid doesn't shrink meanwhile.
            var had = 0
            while (true) {
                val start = (next - PAGE_OVERLAP).coerceAtLeast(0)
                val page =
                    client.getItems(
                        parentId = query.parentId,
                        includeTypes = query.includeTypes,
                        sortBy = query.sort.wire,
                        sortOrder = query.direction.wire,
                        limit = pageLimit(loaded = next, reach = maxOf(reach(), had), pageSize = pageSize) + next - start,
                        startIndex = start,
                        isPlayed = query.filter.isPlayed,
                        isFavorite = query.filter.isFavorite,
                        genres = query.genres,
                    )
                val joins = start == 0 || page.items.any { it.id in seen }
                if (!joins && rereads < MAX_REREADS) {
                    rereads++
                    had = accumulated.size
                    accumulated = emptyList()
                    seen.clear()
                    next = 0
                    continue
                }
                had = 0
                val end = start + page.items.size
                val movesOn = end > next
                next = end
                // A title added or removed between two page requests shifts the
                // offsets, so one item can end a page and start the next. The
                // grid keys by id, and a repeated key crashes it.
                val new = page.items.filter { seen.add(it.id) }
                accumulated = accumulated + new
                emit(LibraryPage(accumulated, page.totalRecordCount, next))
                // The total can be higher than what the server hands out, and the
                // overlap would then bring the same last titles for ever.
                val isOver = new.isEmpty() && !movesOn
                if (isOver || next >= page.totalRecordCount) break
            }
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
        /** How many titles can be marked or deleted between two pages before the list is read again. */
        private const val PAGE_OVERLAP = 20

        /** Someone marking titles faster than pages arrive must not keep it reading for ever. */
        private const val MAX_REREADS = 3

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

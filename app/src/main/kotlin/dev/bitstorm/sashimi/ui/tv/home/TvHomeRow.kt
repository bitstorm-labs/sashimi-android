package dev.bitstorm.sashimi.ui.tv.home

import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.ui.home.HomeUiState
import dev.bitstorm.sashimi.ui.home.ListRowData
import dev.bitstorm.sashimi.ui.home.RecentlyAddedData
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem

/** A row on the TV Home. [cards] is null while it loads. */
data class TvHomeRow(
    val key: String,
    val title: String,
    val cards: List<TvCardItem>?,
    val isContinueWatching: Boolean = false,
    /** A YouTube library, whose cards are round. */
    val isCircular: Boolean = false,
    /** Why there is nothing in it, with Try Again: only Continue Watching says so. */
    val notice: String? = null,
    /** What was requested, in place of [cards]. */
    val requests: List<TvHomeRequest> = emptyList(),
) {
    /** Has something to focus. */
    val isUsable: Boolean get() = notice != null || !cards.isNullOrEmpty() || requests.isNotEmpty()
}

/**
 * The viewer's rows in their own order, as the phone shows them. A loaded row
 * with nothing in it is left out. Wrapped gets its TV row later (#441).
 */
fun tvHomeRows(
    rows: List<HomeRowConfig>,
    state: HomeUiState,
    recentlyAdded: Map<String, RecentlyAddedData>,
    lists: Map<String, ListRowData>,
    requests: TvHomeRequests? = null,
): List<TvHomeRow> =
    rows
        .filter { it.isEnabled }
        .mapNotNull { row ->
            when (row.kind) {
                HomeRowConfig.Kind.CONTINUE_WATCHING -> {
                    // With no libraries either, the server is gone and the whole page says so.
                    val failed = state.error.takeIf { state.continueWatching.isEmpty() && state.libraries.isNotEmpty() }
                    TvHomeRow(
                        key = row.id,
                        title = "Continue Watching",
                        cards = state.continueWatching.map { TvCardItem(it, state.continueWatchingLibraryNames[it.id]) },
                        isContinueWatching = true,
                        notice = failed,
                    )
                }
                HomeRowConfig.Kind.LIBRARY -> libraryRow(row, recentlyAdded[row.libraryId])
                HomeRowConfig.Kind.LIST -> listRow(row, lists[row.listId])
                // Comes when there is something to show: no placeholder for what many don't have. Not before the
                // server has answered: Requests can be up while it is down, and the page has to say so.
                HomeRowConfig.Kind.REQUESTS ->
                    requests
                        ?.takeIf {
                            state.libraries.isNotEmpty()
                        }?.let { TvHomeRow(key = row.id, title = it.title, cards = emptyList(), requests = it.requests) }
                HomeRowConfig.Kind.LISTS,
                HomeRowConfig.Kind.DASHBOARD,
                HomeRowConfig.Kind.WATCHLIST,
                HomeRowConfig.Kind.SEARCH,
                HomeRowConfig.Kind.DOWNLOADS,
                -> null
            }
        }.filter { it.isUsable || it.cards == null }

private fun libraryRow(
    row: HomeRowConfig,
    data: RecentlyAddedData?,
): TvHomeRow {
    val name = row.libraryName.orEmpty()
    val isYouTube = YouTubeLibrary.matches(name)
    return TvHomeRow(
        key = row.id,
        title = "Recently Added $name".removeSuffix(" - Videos"),
        cards =
            data?.items?.map { item ->
                TvCardItem(item, name, newCount = data.badgeCounts[item.seriesId ?: item.id], isCircular = isYouTube)
            },
        isCircular = isYouTube,
    )
}

/** A list still loading, or gone, has no row, as on the phone. */
private fun listRow(
    row: HomeRowConfig,
    data: ListRowData?,
): TvHomeRow? =
    data?.let {
        TvHomeRow(
            key = row.id,
            title = it.list.rowTitle,
            cards = it.list.items.map { card -> TvCardItem(card.item, isNew = card.display.id in it.newIds) },
        )
    }

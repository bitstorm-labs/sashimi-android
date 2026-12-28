package dev.bitstorm.sashimi.ui.tv.home

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.ui.home.HomeUiState
import dev.bitstorm.sashimi.ui.home.ListRowData
import dev.bitstorm.sashimi.ui.home.RecentlyAddedData
import dev.bitstorm.sashimi.ui.home.displayName
import dev.bitstorm.sashimi.ui.home.recentlyAddedTitle
import dev.bitstorm.sashimi.ui.lists.listRowTitle
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText
import dev.bitstorm.sashimi.ui.wrapped.WRAPPED_ROW_TITLE

/** A row on the TV Home. [cards] is null while it loads. */
data class TvHomeRow(
    val key: String,
    val title: UiText,
    val cards: List<TvCardItem>?,
    val isContinueWatching: Boolean = false,
    /** A YouTube library, whose cards are round. */
    val isCircular: Boolean = false,
    /** Why there is nothing in it, with Try Again: only Continue Watching says so. */
    val notice: UiText? = null,
    /** What was requested, in place of [cards]. */
    val requests: List<TvHomeRequest> = emptyList(),
    /** The years of Wrapped, in place of [cards]. */
    val wrappedYears: List<Int> = emptyList(),
    /** The server's channels, in place of [cards]. */
    val channels: List<ChannelCard> = emptyList(),
) {
    /** Has 16:9 cards instead of posters. */
    val isWide: Boolean get() = isContinueWatching || wrappedYears.isNotEmpty() || channels.isNotEmpty()

    /** Has something to focus. */
    val isUsable: Boolean
        get() =
            notice != null || !cards.isNullOrEmpty() || requests.isNotEmpty() || wrappedYears.isNotEmpty() || channels.isNotEmpty()
}

/**
 * The viewer's rows in their own order, as the phone shows them, under Wrapped while
 * there is one. A loaded row with nothing in it is left out.
 */
fun tvHomeRows(
    rows: List<HomeRowConfig>,
    state: HomeUiState,
    recentlyAdded: Map<String, RecentlyAddedData>,
    lists: Map<String, ListRowData>,
    requests: TvHomeRequests? = null,
    /** Empty while it isn't shown: no add-on on the server, outside its weeks, or hidden. */
    wrappedYears: List<Int> = emptyList(),
    channels: List<ChannelCard> = emptyList(),
): List<TvHomeRow> =
    wrappedRow(wrappedYears, state) +
        rows
            .filter { it.isEnabled }
            .mapNotNull { row ->
                when (row.kind) {
                    HomeRowConfig.Kind.CONTINUE_WATCHING -> {
                        // With no libraries either, the server is gone and the whole page says so.
                        val failed = state.error.takeIf { state.continueWatching.isEmpty() && state.libraries.isNotEmpty() }
                        TvHomeRow(
                            key = row.id,
                            title = uiText(R.string.home_continue_watching),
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
                            }?.let { TvHomeRow(key = row.id, title = UiText.Raw(it.title), cards = emptyList(), requests = it.requests) }
                    HomeRowConfig.Kind.CHANNELS ->
                        TvHomeRow(key = row.id, title = row.displayName, cards = emptyList(), channels = channels)
                            .takeIf { state.libraries.isNotEmpty() }
                    HomeRowConfig.Kind.LISTS,
                    HomeRowConfig.Kind.DASHBOARD,
                    HomeRowConfig.Kind.WATCHLIST,
                    HomeRowConfig.Kind.SEARCH,
                    HomeRowConfig.Kind.DOWNLOADS,
                    -> null
                }
            }.filter { it.isUsable || it.cards == null }

/** Not before the server has answered, like Requests below: the page has to say when it is down. */
private fun wrappedRow(
    years: List<Int>,
    state: HomeUiState,
): List<TvHomeRow> =
    if (years.isEmpty() || state.libraries.isEmpty()) {
        emptyList()
    } else {
        listOf(TvHomeRow(key = "wrapped", title = UiText.Raw(WRAPPED_ROW_TITLE), cards = emptyList(), wrappedYears = years))
    }

private fun libraryRow(
    row: HomeRowConfig,
    data: RecentlyAddedData?,
): TvHomeRow {
    val name = row.libraryName.orEmpty()
    val isYouTube = YouTubeLibrary.matches(name)
    return TvHomeRow(
        key = row.id,
        title = recentlyAddedTitle(name),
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
            title = listRowTitle(it.list.rowTitle),
            cards = it.list.items.map { card -> TvCardItem(card.item, isNew = card.display.id in it.newIds) },
        )
    }

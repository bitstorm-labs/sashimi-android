package dev.bitstorm.sashimi.ui.home

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.CHANNELS_TITLE
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.ui.lists.listRowTitle
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

/** What a Home row is called, in Settings and above the row. */
internal val HomeRowConfig.displayName: UiText
    get() =
        when (kind) {
            HomeRowConfig.Kind.CONTINUE_WATCHING -> uiText(R.string.home_continue_watching)
            HomeRowConfig.Kind.LIBRARY -> uiText(R.string.home_recently_added, libraryName.orEmpty())
            // "List" is what earlier versions saved for a list whose title never loaded.
            HomeRowConfig.Kind.LIST ->
                listTitle?.takeUnless { it.isEmpty() || it == "List" }?.let(::listRowTitle) ?: uiText(R.string.home_list)
            HomeRowConfig.Kind.REQUESTS -> uiText(R.string.home_requests)
            HomeRowConfig.Kind.LISTS -> uiText(R.string.home_lists)
            HomeRowConfig.Kind.DASHBOARD -> uiText(R.string.home_dashboard)
            HomeRowConfig.Kind.WATCHLIST -> uiText(R.string.home_watchlist)
            HomeRowConfig.Kind.SEARCH -> uiText(R.string.common_search)
            HomeRowConfig.Kind.DOWNLOADS -> uiText(R.string.home_downloads)
            HomeRowConfig.Kind.CHANNELS -> UiText.Raw(CHANNELS_TITLE)
        }

/** The title over a library's newest. A server's " - Videos" ending is left off. */
internal fun recentlyAddedTitle(libraryName: String): UiText = uiText(R.string.home_recently_added, libraryName.removeSuffix(" - Videos"))

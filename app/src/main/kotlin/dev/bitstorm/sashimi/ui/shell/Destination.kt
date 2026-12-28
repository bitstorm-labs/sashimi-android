package dev.bitstorm.sashimi.ui.shell

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.home.PrimaryTab
import dev.bitstorm.sashimi.ui.nav.DownloadsRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.LibrariesRoute
import dev.bitstorm.sashimi.ui.nav.ListsRoute
import dev.bitstorm.sashimi.ui.nav.SearchRoute
import dev.bitstorm.sashimi.ui.nav.SettingsRoute
import dev.bitstorm.sashimi.ui.nav.WatchlistRoute

/**
 * The top-level destinations (iPhone parity: Home/Libraries/Search/Downloads/Settings,
 * plus Lists for shared lists and the Watchlist, both of which can be hidden
 * from Home & Side Menu). The phone bar's order and filtering are
 * [PrimaryTab.phoneTabs]; each entry here is the look of one [PrimaryTab].
 */
enum class Destination(
    @param:StringRes val labelRes: Int,
    val icon: ImageVector,
    val route: Any,
) {
    HOME(R.string.home_tab, Icons.Filled.Home, HomeRoute),
    LIBRARIES(R.string.home_libraries, Icons.AutoMirrored.Filled.List, LibrariesRoute),
    LISTS(R.string.home_lists, Icons.AutoMirrored.Filled.PlaylistPlay, ListsRoute),
    SEARCH(R.string.common_search, Icons.Filled.Search, SearchRoute),
    WATCHLIST(R.string.home_watchlist, Icons.Filled.Bookmark, WatchlistRoute),
    DOWNLOADS(R.string.home_downloads, Icons.Filled.Download, DownloadsRoute),
    SETTINGS(R.string.common_settings, Icons.Filled.Settings, SettingsRoute),
    ;

    companion object {
        fun of(tab: PrimaryTab): Destination = valueOf(tab.name)
    }
}

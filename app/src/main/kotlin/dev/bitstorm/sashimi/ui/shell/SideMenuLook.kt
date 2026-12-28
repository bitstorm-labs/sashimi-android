package dev.bitstorm.sashimi.ui.shell

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MoveToInbox
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.ui.graphics.vector.ImageVector
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.CHANNELS_TITLE
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

/** The fixed destination a side-menu item opens; null for the ones that are not tabs on a phone. */
internal val SideMenuItem.destination: Destination?
    get() =
        when (this) {
            SideMenuItem.Home -> Destination.HOME
            SideMenuItem.Search -> Destination.SEARCH
            SideMenuItem.Downloads -> Destination.DOWNLOADS
            SideMenuItem.Settings -> Destination.SETTINGS
            SideMenuItem.Lists -> Destination.LISTS
            SideMenuItem.Watchlist -> Destination.WATCHLIST
            is SideMenuItem.Library, SideMenuItem.Requests, SideMenuItem.Dashboard, SideMenuItem.Channels -> null
        }

internal val SideMenuItem.label: UiText
    get() =
        when (this) {
            is SideMenuItem.Library -> UiText.Raw(name)
            SideMenuItem.Requests -> uiText(R.string.home_requests)
            SideMenuItem.Dashboard -> uiText(R.string.home_dashboard)
            SideMenuItem.Channels -> UiText.Raw(CHANNELS_TITLE)
            else -> destination?.let { uiText(it.labelRes) } ?: UiText.Raw("")
        }

internal val SideMenuItem.icon: ImageVector
    get() =
        when (this) {
            is SideMenuItem.Library -> libraryIcon(this)
            SideMenuItem.Requests -> Icons.Filled.MoveToInbox
            SideMenuItem.Dashboard -> Icons.Filled.Speed
            SideMenuItem.Channels -> Icons.Filled.LiveTv
            else -> destination?.icon ?: Icons.Filled.VideoLibrary
        }

/** A library's side-menu icon. YouTube libraries report "tvshows", so they match by name (Apple parity). */
private fun libraryIcon(item: SideMenuItem.Library): ImageVector =
    when {
        YouTubeLibrary.matches(item.name) -> Icons.Filled.SmartDisplay
        item.collectionType == "movies" -> Icons.Filled.Movie
        item.collectionType == "tvshows" -> Icons.Filled.Tv
        item.collectionType == "music" -> Icons.Filled.MusicNote
        item.collectionType == "homevideos" -> Icons.Filled.PhotoLibrary
        else -> Icons.Filled.VideoLibrary
    }

package dev.bitstorm.sashimi.ui.nav

import androidx.navigation.NavController
import dev.bitstorm.sashimi.core.seerr.SeerrMediaKind
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import kotlinx.serialization.Serializable

/**
 * Type-safe navigation routes (navigation-compose 2.8 @Serializable routes). The
 * five tab roots plus the two pushed destinations (library browse + detail).
 * Detail is reachable from every surface and via the sashimi:// deep links.
 */
@Serializable
object HomeRoute

@Serializable
object LibrariesRoute

@Serializable
object SearchRoute

@Serializable
object DownloadsRoute

@Serializable
object SettingsRoute

/** Shared lists: yours and everyone's public ones. */
@Serializable
object ListsRoute

/** The signed-in user's Watchlist (Sashimi Lists plugin 0.2.0+). */
@Serializable
object WatchlistRoute

/** ＋ Add on the Watchlist: search the library and the server's metadata providers (plugin 0.3.0). */
@Serializable
object WatchlistAddRoute

/** A title the server doesn't have: its details from the server's metadata providers (plugin 0.3.0). */
@Serializable
data class WatchlistTitleRoute(
    val type: String,
    val title: String,
    val year: Int? = null,
    val posterUrl: String? = null,
    val tmdbId: String? = null,
    val tvdbId: String? = null,
    val imdbId: String? = null,
) {
    fun ref() =
        dev.bitstorm.sashimi.core.lists
            .WatchlistTitleRef(type, title, year, posterUrl, tmdbId, tvdbId, imdbId)

    companion object {
        fun of(ref: dev.bitstorm.sashimi.core.lists.WatchlistTitleRef) =
            WatchlistTitleRoute(ref.type, ref.title, ref.year, ref.posterUrl, ref.tmdbId, ref.tvdbId, ref.imdbId)
    }
}

/** One shared list (subscriber or owner view). */
@Serializable
data class ListDetailRoute(
    val listId: String,
)

/** Admin: the server's channels, to change them. */
@Serializable
data object ManageChannelsRoute

/** Admin: which channels a title is on. */
@Serializable
data class AddToChannelRoute(
    val itemId: String,
    val name: String,
)

/** Admin: a title's metadata, to change it. */
@Serializable
data class EditMetadataRoute(
    val itemId: String,
)

/** Admin: a title's pictures. */
@Serializable
data class EditArtworkRoute(
    val itemId: String,
    /** The ItemType's name: which kinds of picture it can have. */
    val type: String,
)

/** The channels' guide for the week. */
@Serializable
object ChannelGuideRoute

/** Admin-only server dashboard (phone layout), pushed from Settings. */
@Serializable
object ServerDashboardRoute

/** The dashboard's full activity log. */
@Serializable
object AdminActivityRoute

/** The dashboard's health page: tasks, library scan, storage, hardware transcoding. */
@Serializable
object AdminHealthRoute

/** Settings › Server Plugins: what the server has of the plugins Sashimi can use. */
@Serializable
object ServerPluginsRoute

/** Home row order + visibility editor, pushed from Settings. */
@Serializable
object HomeRowOrderRoute

@Serializable
data class LibraryBrowseRoute(
    val libraryId: String,
    val libraryName: String,
    val collectionType: String? = null,
)

/** "See All" grid for a Home Recently Added row (shown when a row has >6 items). */
@Serializable
data class RecentlyAddedRoute(
    val libraryId: String,
    val libraryName: String,
    val collectionType: String? = null,
)

/**
 * Item detail. Carries only the id + optional library name; the screen fetches
 * the full item on entry (the Swift cast-lesson refresh). The
 * `sashimi://item/{itemId}` deep link resolves here; `sashimi://play/{itemId}`
 * resolves straight to [PlayerRoute].
 */
@Serializable
data class DetailRoute(
    val itemId: String,
    val libraryName: String? = null,
    /**
     * Set when the item belongs to a specific saved server rather than whatever
     * server is active (a title opened from a cross-server filmography). The
     * screen then reads through that server's own client and never switches the
     * active server. Null means "the active server", as before.
     */
    val serverId: String? = null,
)

/**
 * A cast or crew member's page: name, image and filmography across every saved
 * server. [originServerId] is the server the tapped cast row came from, the only
 * server on which [personId] is meaningful. [excludeItemId] and
 * [excludeTitleKey] identify the title the user came from, so it is not listed
 * as "something else they're in".
 */
@Serializable
data class PersonRoute(
    val personId: String,
    val name: String,
    val role: String? = null,
    val type: String? = null,
    val primaryImageTag: String? = null,
    val originServerId: String? = null,
    val excludeItemId: String? = null,
    val excludeTitleKey: String? = null,
)

/**
 * Full-screen Media3 player. [startFromBeginning] forces a Start Over (ignore
 * the saved resume position). [trailerItemId], when set, plays that item from 0
 * instead of [itemId] (the local-first Trailer button). The `sashimi://play/{id}`
 * deep link resolves straight here.
 */
@Serializable
data class PlayerRoute(
    val itemId: String,
    val startFromBeginning: Boolean = false,
    val trailerItemId: String? = null,
    /**
     * The saved server the item belongs to, when it was opened from a server
     * other than the active one ([DetailRoute.serverId]). The player then
     * negotiates, streams and reports progress against that server without
     * switching the active one. Null means the active server.
     */
    val serverId: String? = null,
    /**
     * Whose local download to play, when one exists (downloads are keyed by
     * server + item, #86). Kept apart from [serverId] because playing a file
     * needs no server: the offline library sets this without pinning the
     * player to a server that may be signed out. Null: no server context, see
     * [dev.bitstorm.sashimi.core.downloads.DownloadLookup.playable].
     */
    val downloadServerId: String? = null,
    /** Watches this channel, whatever it has on: [itemId] is then empty. */
    val channelId: String? = null,
) {
    companion object {
        fun channel(id: String) = PlayerRoute(itemId = "", channelId = id)
    }
}

/** The controls of what plays on a TV. */
@Serializable
object CastRoute

/** Opens them instead of a player, which has nothing left to play. */
internal fun NavController.openCast() =
    navigate(CastRoute) {
        popUpTo<PlayerRoute> { inclusive = true }
        launchSingleTop = true
    }

/** Opens the player instead of the one that is open: under the new one, that would go on playing. */
internal fun NavController.play(route: PlayerRoute) = navigate(route) { popUpTo<PlayerRoute> { inclusive = true } }

/** Seerr requests: Discover and the request list (a rail entry, or Libraries on phones). */
@Serializable
object RequestsRoute

/** Settings › Requests: the Seerr server and sign-in. */
@Serializable
object RequestsSettingsRoute

/** A Seerr title's request page ([kind] is Seerr's "movie" or "tv"). */
@Serializable
data class SeerrTitleRoute(
    val kind: String,
    val tmdbId: Int,
    val title: String,
    val posterPath: String? = null,
    val isForMissingSeasons: Boolean = false,
) {
    constructor(target: SeerrTarget) :
        this(target.kind.wire, target.tmdbId, target.title, target.posterPath, target.isForMissingSeasons)

    fun target() = SeerrTarget(SeerrMediaKind.from(kind) ?: SeerrMediaKind.MOVIE, tmdbId, title, posterPath, isForMissingSeasons)
}

/**
 * The full-screen Wrapped story (Sashimi Lists plugin 0.4.0+). [year] is a past year from the Home
 * row, already loaded into WrappedService's memory; null is the current year.
 */
@Serializable
data class WrappedRoute(
    val year: Int? = null,
)

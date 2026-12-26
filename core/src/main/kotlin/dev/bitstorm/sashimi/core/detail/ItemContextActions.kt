package dev.bitstorm.sashimi.core.detail

import dev.bitstorm.sashimi.core.home.NextUpSelector
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.plex.PlexError
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.core.server.requireJellyfin
import dev.bitstorm.sashimi.core.util.runCatchingCancellable

/** An entry in a poster's long-press menu (port of the Swift `ItemContextAction`, #261). */
enum class ItemContextAction(
    val group: Group,
) {
    PLAY(Group.PLAYBACK),
    MARK_WATCHED(Group.STATE),
    MARK_UNWATCHED(Group.STATE),
    RESET_PROGRESS(Group.STATE),
    ADD_FAVORITE(Group.STATE),
    REMOVE_FAVORITE(Group.STATE),
    DOWNLOAD(Group.DOWNLOAD),
    EDIT_METADATA(Group.ADMIN),
    EDIT_ARTWORK(Group.ADMIN),
    REFRESH_METADATA(Group.ADMIN),
    ;

    /** Menu sections, in order; a divider goes between two of them. */
    enum class Group { PLAYBACK, STATE, DOWNLOAD, ADMIN }
}

/**
 * What a poster's long-press menu offers and the server calls behind it. Pure
 * and Compose-free so the rules are unit-tested and a TV layout can reuse them.
 */
object ItemContextActions {
    private val PLAYABLE = setOf(ItemType.MOVIE, ItemType.EPISODE, ItemType.VIDEO, ItemType.SERIES, ItemType.SEASON)

    /** Same types the detail page's Download button covers. */
    private val DOWNLOADABLE = setOf(ItemType.MOVIE, ItemType.EPISODE)

    /**
     * The menu, grouped: Play | watched, reset progress, favorite | Download |
     * admin. Play needs the server or a download of the item; reset progress
     * only shows with a resume position; Download only for a movie or episode
     * not downloaded yet; Refresh Metadata only for an administrator. Watched
     * and favorite are always offered, as before #261.
     */
    fun available(
        item: BaseItemDto,
        online: Boolean,
        isAdmin: Boolean,
        hasDownload: Boolean,
        /** The page can open the editor. */
        hasEditor: Boolean = false,
        /** Of the item's server. */
        capabilities: ServerCapabilities = ServerCapabilities.JELLYFIN,
    ): List<ItemContextAction> =
        buildList {
            if (item.type in PLAYABLE && (online || hasDownload)) add(ItemContextAction.PLAY)
            add(if (item.userData?.played == true) ItemContextAction.MARK_UNWATCHED else ItemContextAction.MARK_WATCHED)
            if (online && (item.userData?.playbackPositionTicks ?: 0) > 0) add(ItemContextAction.RESET_PROGRESS)
            if (capabilities.favorites) {
                add(if (item.userData?.isFavorite == true) ItemContextAction.REMOVE_FAVORITE else ItemContextAction.ADD_FAVORITE)
            }
            if (online && capabilities.downloads && !hasDownload && item.type in DOWNLOADABLE) add(ItemContextAction.DOWNLOAD)
            if (online && isAdmin && hasEditor && capabilities.editItem && item.type in DetailActions.EDITABLE) {
                add(ItemContextAction.EDIT_METADATA)
                add(ItemContextAction.EDIT_ARTWORK)
            }
            if (online && isAdmin && capabilities.refreshMetadata) add(ItemContextAction.REFRESH_METADATA)
        }

    /** The episode (or item) Play hands the player; [fromBeginning] skips the resume point. */
    data class PlayTarget(
        val itemId: String,
        val fromBeginning: Boolean,
    )

    /**
     * Resolves Play: a movie or episode plays itself (resuming as the detail
     * page's Play does), a series its Next Up episode or else its first
     * unwatched regular episode, a season [SeasonPage.playTarget]. A fully
     * watched series or season starts its first episode over. Null when there
     * is nothing to play or the server can't say; [say] then gets the reason.
     */
    suspend fun playTarget(
        client: MediaServerClient,
        item: BaseItemDto,
        say: (String) -> Unit,
    ): PlayTarget? =
        runCatchingCancellable { findPlayTarget(client, item) }
            .onSuccess { if (it == null) say("Couldn't find an episode to play.") }
            .onFailure { say(ServerFailure.of(it).after("Couldn't start playing.")) }
            .getOrNull()

    private suspend fun findPlayTarget(
        client: MediaServerClient,
        item: BaseItemDto,
    ): PlayTarget? =
        when (item.type) {
            ItemType.SERIES -> {
                val answer = runCatchingCancellable { client.getNextUp(limit = 1, seriesId = item.id) }
                // Out of reach: asking for the episodes would only take as long again.
                answer.exceptionOrNull()?.let { if (it is JellyfinError.NetworkError || it is PlexError.Network) throw it }
                val nextUp = answer.getOrNull().orEmpty()
                NextUpSelector.fromNextUp(nextUp, item.id)?.let { PlayTarget(it.id, fromBeginning = false) }
                    ?: NextUpSelector.firstRegular(client.getEpisodes(item.id))?.let { episode ->
                        PlayTarget(episode.id, fromBeginning = episode.userData?.played == true)
                    }
            }
            ItemType.SEASON -> {
                val seriesId = item.seriesId
                val episodes = seriesId?.let { client.getEpisodes(it, seasonId = item.id) }
                episodes?.let(SeasonPage::playTarget)?.let { PlayTarget(it.episode.id, it.fromBeginning) }
            }
            else -> PlayTarget(item.id, fromBeginning = false)
        }

    /**
     * Runs one of the menu's server entries (watched, unwatched, reset,
     * favorite, refresh) and returns null on success, or the sentence to show
     * when the server refused or could not be reached. The menu used to drop
     * the failure, and the item looked changed until the next reload.
     */
    suspend fun perform(
        client: MediaServerClient,
        action: ItemContextAction,
        item: BaseItemDto,
    ): String? {
        val result =
            runCatchingCancellable {
                when (action) {
                    ItemContextAction.MARK_WATCHED -> client.markPlayed(item.id)
                    ItemContextAction.MARK_UNWATCHED -> client.markUnplayed(item.id)
                    ItemContextAction.RESET_PROGRESS -> resetProgress(client, item)
                    ItemContextAction.ADD_FAVORITE -> client.requireJellyfin().markFavorite(item.id)
                    ItemContextAction.REMOVE_FAVORITE -> client.requireJellyfin().removeFavorite(item.id)
                    ItemContextAction.REFRESH_METADATA -> refreshMetadata(client, item)
                    ItemContextAction.PLAY, ItemContextAction.DOWNLOAD,
                    ItemContextAction.EDIT_METADATA, ItemContextAction.EDIT_ARTWORK,
                    -> Unit
                }
            }
        if (result.isSuccess) return null
        val what =
            when (action) {
                ItemContextAction.MARK_WATCHED -> "mark ${item.name} as watched"
                ItemContextAction.MARK_UNWATCHED -> "mark ${item.name} as unwatched"
                ItemContextAction.RESET_PROGRESS -> "reset progress on ${item.name}"
                ItemContextAction.ADD_FAVORITE -> "add ${item.name} to Favorites"
                ItemContextAction.REMOVE_FAVORITE -> "remove ${item.name} from Favorites"
                ItemContextAction.REFRESH_METADATA -> "refresh ${item.name}"
                ItemContextAction.PLAY, ItemContextAction.DOWNLOAD,
                ItemContextAction.EDIT_METADATA, ItemContextAction.EDIT_ARTWORK,
                -> "do that"
            }
        return ServerFailure.of(result.exceptionOrNull()).after("Couldn't $what.")
    }

    /** Clears the resume position only; played state and favorite stay as they are. */
    suspend fun resetProgress(
        client: MediaServerClient,
        item: BaseItemDto,
    ) = client.setPlaybackPosition(item.id, 0)

    /**
     * How long to wait after [refreshMetadata] before reading the item again:
     * the server answers at once and refreshes in the background, with no sign
     * of when it is done.
     */
    const val METADATA_REFRESH_WAIT_MS = 2_000L

    /** Admin: a full metadata and image refresh, keeping existing images (as Apple's default). */
    suspend fun refreshMetadata(
        client: MediaServerClient,
        item: BaseItemDto,
    ) = client.requireJellyfin().refreshMetadata(item.id)
}

package dev.bitstorm.sashimi.core.detail

import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.server.ServerCapabilities

/** A button in a detail page's main action row. */
enum class DetailRowButton { PLAY, START_OVER, SHUFFLE, TRAILER, WATCHED, DOWNLOAD, ADD_TO_LIST, MORE }

/** An entry in a detail page's "More" menu. */
enum class DetailMenuItem {
    GO_TO_SERIES,
    GO_TO_SEASON,
    ADD_TO_CHANNEL,
    FAVORITE,
    FILE_INFO,
    EDIT_METADATA,
    EDIT_ARTWORK,
    REFRESH_METADATA,
    DELETE,
    ;

    /** Favorite through Delete: server calls, listed after a divider. */
    val isItemManagement: Boolean get() = ordinal >= FAVORITE.ordinal
}

/**
 * Which actions a movie, series or episode detail page offers, and in what
 * order. Pure and Compose-free so the rules are unit-tested and a TV layout
 * can reuse them.
 */
object DetailActions {
    /** What Jellyfin's metadata editor is for: not people, channels or the libraries themselves. */
    val EDITABLE = setOf(ItemType.MOVIE, ItemType.SERIES, ItemType.SEASON, ItemType.EPISODE, ItemType.VIDEO, ItemType.BOX_SET)

    /** What can go on a list: not seasons, people, channels or music. */
    private val LISTABLE = setOf(ItemType.MOVIE, ItemType.SERIES, ItemType.EPISODE)

    /**
     * The main row, in Apple's order (DetailRowAction.mainRow, #198): Play,
     * Start Over (when [hasStartOver]: there is progress to start over from),
     * Shuffle (series), Trailer (a movie or series with a local trailer),
     * Watched, Download (movies and episodes), Add to List, More. Watched and
     * Shuffle are server calls, so online-only.
     *
     * Add to List (shared lists, 2026-10-27) sits right before More, never in
     * the More menu, on movies, series and episodes. [listsAvailable] is false
     * for a title opened from a server other than the active one: lists come
     * from the active server only.
     */
    fun mainRow(
        item: BaseItemDto,
        online: Boolean,
        hasStartOver: Boolean = false,
        listsAvailable: Boolean = false,
        /** Of the item's server. */
        capabilities: ServerCapabilities = ServerCapabilities.JELLYFIN,
        /** The item, on this device: it can be watched and deleted here whatever its server can do. */
        hasDownload: Boolean = false,
    ): List<DetailRowButton> =
        buildList {
            add(DetailRowButton.PLAY)
            if (hasStartOver) add(DetailRowButton.START_OVER)
            if (online && item.type == ItemType.SERIES) add(DetailRowButton.SHUFFLE)
            if ((item.localTrailerCount ?: 0) > 0 && item.type != ItemType.EPISODE) add(DetailRowButton.TRAILER)
            if (online) add(DetailRowButton.WATCHED)
            if ((capabilities.downloads || hasDownload) && (item.type == ItemType.MOVIE || item.type == ItemType.EPISODE)) {
                add(DetailRowButton.DOWNLOAD)
            }
            if (online && listsAvailable && capabilities.lists && item.type in LISTABLE) add(DetailRowButton.ADD_TO_LIST)
            add(DetailRowButton.MORE)
        }

    /**
     * The More menu: Go to Series / Go to Season for an episode, Add to Channel
     * for who may do that ([managesChannels], of the item's server), then the
     * item management block. Everything in it is a server call, so it is
     * empty (and the More button hidden) offline.
     *
     * As on Roku: Refresh Metadata only for an administrator of the item's
     * server ([isAdmin]), and Delete only when the server says this user may
     * delete this item (`CanDelete`). Offering them to everyone ended in a
     * refusal, and for Delete only after a destructive confirmation.
     */
    fun moreMenu(
        item: BaseItemDto,
        online: Boolean,
        isAdmin: Boolean = false,
        /** The page can open the editor. */
        hasEditor: Boolean = false,
        /** Of the item's server. */
        capabilities: ServerCapabilities = ServerCapabilities.JELLYFIN,
        managesChannels: Boolean = false,
    ): List<DetailMenuItem> =
        buildList {
            if (!online) return@buildList
            if (item.type == ItemType.EPISODE && item.seriesId != null) add(DetailMenuItem.GO_TO_SERIES)
            if (item.type == ItemType.EPISODE && item.seasonId != null) add(DetailMenuItem.GO_TO_SEASON)
            if (managesChannels && online && capabilities.channels && ChannelTitle.of(item) != null) add(DetailMenuItem.ADD_TO_CHANNEL)
            if (capabilities.favorites) add(DetailMenuItem.FAVORITE)
            add(DetailMenuItem.FILE_INFO)
            if (isAdmin && hasEditor && capabilities.editItem && item.type in EDITABLE) {
                add(DetailMenuItem.EDIT_METADATA)
                add(DetailMenuItem.EDIT_ARTWORK)
            }
            if (isAdmin && capabilities.refreshMetadata) add(DetailMenuItem.REFRESH_METADATA)
            if (item.canDelete == true && capabilities.deleteItem) add(DetailMenuItem.DELETE)
        }

    /**
     * The item id Play hands the player: a series plays its resolved next-up
     * [nextEpisode], a season its [SeasonPage.playTarget] among
     * [seasonEpisodes], anything else plays itself.
     */
    fun playTargetId(
        item: BaseItemDto?,
        nextEpisode: BaseItemDto?,
        seasonEpisodes: List<BaseItemDto>,
    ): String? =
        when (item?.type) {
            ItemType.SERIES -> nextEpisode?.id
            ItemType.SEASON -> SeasonPage.playTarget(seasonEpisodes)?.episode?.id
            else -> item?.id
        }
}

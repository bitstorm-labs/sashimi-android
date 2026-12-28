package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.server.ServerCapabilities

/**
 * Sort field for library browsing. `wire` is the Jellyfin SortBy value and
 * must be a member of Jellyfin's `ItemSortBy` enum (Jellyfin.Data/Enums/
 * ItemSortBy.cs): an unknown name fails the whole Items request with 400.
 * Started as a port of
 * MobileLibraryBrowseView.LibrarySort; Year, Date Played, Critics Rating,
 * Quality and Random were added for sashimi-android#258.
 *
 * The persisted form is [wire], so renaming a case here never loses a saved choice.
 */
enum class LibrarySort(
    val wire: String,
) {
    NAME("SortName"),
    DATE_ADDED("DateCreated"),
    RELEASE_DATE("PremiereDate"),
    YEAR("ProductionYear"),
    DATE_PLAYED("DatePlayed"),
    COMMUNITY_RATING("CommunityRating"),
    CRITICS_RATING("CriticRating"),
    RUNTIME("Runtime"),

    /**
     * Jellyfin has no "quality" sort. VideoBitRate orders by the item's total
     * bitrate, the closest real measure; the menu title says so. Series carry no
     * bitrate, so TV libraries leave it out ([optionsFor]).
     */
    QUALITY("VideoBitRate"),

    /** Server-side ORDER BY RANDOM(); [LibraryItemPager] keeps one draw stable across pages. */
    RANDOM("Random"),
    ;

    /** Whether Ascending/Descending means anything for this sort. */
    val isDirectional: Boolean
        get() = this != RANDOM

    companion object {
        /**
         * The sorts offered for a library. A TV library lists Series, which have
         * no bitrate and whose own played date is not updated by watching
         * episodes, so Quality and Date Played would sort nothing there.
         */
        fun optionsFor(collectionType: String?): List<LibrarySort> =
            if (collectionType == "tvshows") {
                entries.filter { it != QUALITY && it != DATE_PLAYED }
            } else {
                entries
            }

        /** The sort for a stored wire value; anything unknown (an older or newer build) is [NAME]. */
        fun fromWire(raw: String?): LibrarySort = entries.firstOrNull { it.wire == raw } ?: NAME
    }
}

/**
 * Watched / favorites filter. [isPlayed] / [isFavorite] map to the getItems
 * query params (null = don't constrain). Port of the Swift LibraryFilter.
 */
enum class LibraryFilter {
    ALL,
    UNWATCHED,
    WATCHED,
    FAVORITES,
    ;

    val isPlayed: Boolean?
        get() =
            when (this) {
                UNWATCHED -> false
                WATCHED -> true
                else -> null
            }

    val isFavorite: Boolean?
        get() = if (this == FAVORITES) true else null

    companion object {
        /** Those a server has something for. */
        fun optionsFor(capabilities: ServerCapabilities): List<LibraryFilter> = entries.filter { it != FAVORITES || capabilities.favorites }
    }
}

/** Sort direction, mapped to the Jellyfin SortOrder value. */
enum class SortDirection(
    val wire: String,
) {
    ASCENDING("Ascending"),
    DESCENDING("Descending"),
    ;

    fun toggled(): SortDirection = if (this == ASCENDING) DESCENDING else ASCENDING

    companion object {
        /** The direction for a stored wire value; anything unknown is [ASCENDING]. */
        fun fromWire(raw: String?): SortDirection = entries.firstOrNull { it.wire == raw } ?: ASCENDING
    }
}

package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.server.ServerCapabilities

/**
 * Sort field for library browsing. `wire` is the Jellyfin SortBy value and
 * must be a member of Jellyfin's `ItemSortBy` enum (Jellyfin.Data/Enums/
 * ItemSortBy.cs): an unknown name fails the whole Items request with 400.
 * `label` is the menu title. Started as a port of
 * MobileLibraryBrowseView.LibrarySort; Year, Date Played, Critics Rating,
 * Quality and Random were added for sashimi-android#258.
 *
 * The persisted form is [wire], so renaming a case here never loses a saved choice.
 */
enum class LibrarySort(
    val wire: String,
    val label: String,
) {
    NAME("SortName", "Name"),
    DATE_ADDED("DateCreated", "Date Added"),
    RELEASE_DATE("PremiereDate", "Release Date"),
    YEAR("ProductionYear", "Year"),
    DATE_PLAYED("DatePlayed", "Date Played"),
    COMMUNITY_RATING("CommunityRating", "Community Rating"),
    CRITICS_RATING("CriticRating", "Critics Rating"),
    RUNTIME("Runtime", "Runtime"),

    /**
     * Jellyfin has no "quality" sort. VideoBitRate orders by the item's total
     * bitrate, the closest real measure; the label says so. Series carry no
     * bitrate, so TV libraries leave it out ([optionsFor]).
     */
    QUALITY("VideoBitRate", "Quality (Bitrate)"),

    /** Server-side ORDER BY RANDOM(); [LibraryItemPager] keeps one draw stable across pages. */
    RANDOM("Random", "Random"),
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
enum class LibraryFilter(
    val label: String,
) {
    ALL("All"),
    UNWATCHED("Unwatched"),
    WATCHED("Watched"),
    FAVORITES("Favorites"),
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

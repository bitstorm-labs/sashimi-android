package dev.bitstorm.sashimi.ui.library

import androidx.annotation.StringRes
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibraryGroup
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibraryScroll
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.browse.SortDirection
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText

internal val LibrarySort.labelRes: Int
    @StringRes get() =
        when (this) {
            LibrarySort.NAME -> R.string.library_sort_name
            LibrarySort.DATE_ADDED -> R.string.library_sort_date_added
            LibrarySort.RELEASE_DATE -> R.string.library_sort_release_date
            LibrarySort.YEAR -> R.string.library_sort_year
            LibrarySort.DATE_PLAYED -> R.string.library_sort_date_played
            LibrarySort.COMMUNITY_RATING -> R.string.library_sort_community_rating
            LibrarySort.CRITICS_RATING -> R.string.library_sort_critics_rating
            LibrarySort.RUNTIME -> R.string.library_sort_runtime
            LibrarySort.QUALITY -> R.string.library_sort_quality
            LibrarySort.RANDOM -> R.string.library_sort_random
        }

internal val LibraryFilter.labelRes: Int
    @StringRes get() =
        when (this) {
            LibraryFilter.ALL -> R.string.library_filter_all
            LibraryFilter.UNWATCHED -> R.string.library_filter_unwatched
            LibraryFilter.WATCHED -> R.string.library_filter_watched
            LibraryFilter.FAVORITES -> R.string.library_filter_favorites
        }

internal val SortDirection.labelRes: Int
    @StringRes get() =
        when (this) {
            SortDirection.ASCENDING -> R.string.library_ascending
            SortDirection.DESCENDING -> R.string.library_descending
        }

internal val LibraryGrouping.labelRes: Int
    @StringRes get() =
        when (this) {
            LibraryGrouping.NONE -> R.string.library_group_none
            LibraryGrouping.DECADE -> R.string.library_group_decade
            LibraryGrouping.GENRE -> R.string.library_genre
            LibraryGrouping.PARENTAL_RATING -> R.string.library_group_parental_rating
            LibraryGrouping.STUDIO -> R.string.library_group_studio
        }

internal val LibraryViewMode.labelRes: Int
    @StringRes get() =
        when (this) {
            LibraryViewMode.POSTER -> R.string.library_view_poster
            LibraryViewMode.THUMBNAILS -> R.string.library_view_thumbnails
            LibraryViewMode.INFO_LIST -> R.string.library_view_info_list
            LibraryViewMode.LIST -> R.string.library_view_list
        }

internal val LibraryPictureSize.labelRes: Int
    @StringRes get() =
        when (this) {
            LibraryPictureSize.SMALL -> R.string.library_size_small
            LibraryPictureSize.MEDIUM -> R.string.library_size_medium
            LibraryPictureSize.LARGE -> R.string.library_size_large
        }

internal val LibraryScroll.labelRes: Int
    @StringRes get() =
        when (this) {
            LibraryScroll.DOWN -> R.string.library_scroll_down
            LibraryScroll.SIDEWAYS -> R.string.library_scroll_sideways
        }

/** A group's name as it is read: [name] is what the titles say, or empty for those that don't. */
internal fun groupName(
    name: String,
    grouping: LibraryGrouping,
): UiText =
    when {
        name.isEmpty() ->
            when (grouping) {
                LibraryGrouping.DECADE -> uiText(R.string.library_group_no_year)
                LibraryGrouping.GENRE -> uiText(R.string.library_group_no_genre)
                LibraryGrouping.PARENTAL_RATING -> uiText(R.string.library_group_not_rated)
                LibraryGrouping.STUDIO -> uiText(R.string.library_group_no_studio)
                LibraryGrouping.NONE -> UiText.Raw(name)
            }
        grouping == LibraryGrouping.DECADE -> uiText(R.string.library_group_decade_name, name)
        else -> UiText.Raw(name)
    }

internal val LibraryGroup.title: UiText get() = groupName(name, grouping)

/** Why a filtered library shows nothing: null when nothing is filtered. */
internal fun nothingMatches(
    filter: LibraryFilter,
    genre: String?,
): UiText? =
    when (filter) {
        LibraryFilter.ALL -> genre?.let { uiText(R.string.library_nothing_genre, it) }
        LibraryFilter.UNWATCHED ->
            genre?.let { uiText(R.string.library_nothing_unwatched_genre, it) } ?: uiText(R.string.library_nothing_unwatched)
        LibraryFilter.WATCHED ->
            genre?.let { uiText(R.string.library_nothing_watched_genre, it) } ?: uiText(R.string.library_nothing_watched)
        LibraryFilter.FAVORITES ->
            genre?.let { uiText(R.string.library_nothing_favorites_genre, it) } ?: uiText(R.string.library_nothing_favorites)
    }

/** "All", "Unwatched", "Drama", "Unwatched · Drama". */
internal fun filterLabel(
    filter: LibraryFilter,
    genre: String?,
): UiText =
    when {
        genre == null -> uiText(filter.labelRes)
        filter == LibraryFilter.ALL -> UiText.Raw(genre)
        else -> uiText(R.string.home_dot_join, uiText(filter.labelRes), genre)
    }

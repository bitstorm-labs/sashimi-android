package dev.bitstorm.sashimi.ui.tv.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.AlphabetIndex
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.ui.library.LibraryBrowseUiState
import dev.bitstorm.sashimi.ui.library.LibraryGroupArt
import dev.bitstorm.sashimi.ui.library.columnsAt
import dev.bitstorm.sashimi.ui.library.groupName
import dev.bitstorm.sashimi.ui.library.labelRes
import dev.bitstorm.sashimi.ui.library.nothingMatches
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.components.TvCannotLoad
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.tv.components.TvCardMenu
import dev.bitstorm.sashimi.ui.tv.components.TvPage
import dev.bitstorm.sashimi.ui.tv.components.TvPosterCard
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvGrid
import dev.bitstorm.sashimi.ui.tv.focus.TvMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.TvNextFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvPageFocus
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.rememberTvGridState
import dev.bitstorm.sashimi.ui.util.asString
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val POSTERS = 6
private const val THUMBNAILS = 4
private val ColumnSpacing = 21.dp

/** Two rows and the top of a third. */
private const val ROWS_ON_SCREEN = 3
private const val INFO_ROWS_ON_SCREEN = 6
private const val LINES_ON_SCREEN = 13
private val PageStart = 20.dp

/** The posters' right edge; the letters stand in the margin beyond it. */
private val GridWidth = 765.dp
private val GridTop = 57.dp

private fun columnsFor(look: LibraryLook): Int =
    when (look.mode) {
        LibraryViewMode.POSTER -> columnsAt(look.size, POSTERS, atLeast = 1)
        LibraryViewMode.THUMBNAILS -> columnsAt(look.size, THUMBNAILS, atLeast = 1)
        LibraryViewMode.INFO_LIST, LibraryViewMode.LIST -> 1
    }

/** About how many titles fit a page. */
private fun onScreen(look: LibraryLook): Int =
    when (look.mode) {
        LibraryViewMode.POSTER, LibraryViewMode.THUMBNAILS -> ROWS_ON_SCREEN * columnsFor(look)
        LibraryViewMode.INFO_LIST -> INFO_ROWS_ON_SCREEN
        LibraryViewMode.LIST -> LINES_ON_SCREEN
    }

private class HeldCard(
    val item: BaseItemDto,
    val near: Rect,
)

/** A library's pills, posters and letters, over plain state. */
@Composable
internal fun TvLibrary(
    state: LibraryBrowseUiState,
    libraryName: String,
    actions: TvLibraryActions,
) {
    val groupGrid = rememberTvGridState(state.sort, state.direction, state.filter, state.genre, state.look.grouping)
    val titleGrid = rememberTvGridState(state.sort, state.direction, state.filter, state.genre, state.openGroup)
    val grid = if (state.showsGroups) groupGrid else titleGrid
    val pills = remember { TvPillsFocus() }
    val scope = rememberCoroutineScope()
    // The button the viewer is using: coming back from a title, or in from the side menu,
    // returns to it. Null while focus is only waiting there for the titles to load.
    var lastPill by rememberSaveable { mutableStateOf<TvLibraryPill?>(null) }
    var openPill by remember { mutableStateOf<TvLibraryPill?>(null) }
    var held by remember { mutableStateOf<HeldCard?>(null) }
    val hasItems = state.items.isNotEmpty() && !state.awaitsGroups

    TvFirstFocus(
        first = lastPill?.let(pills::of) ?: grid.focusRequester,
        ready = hasItems,
        // An open menu keeps the focus, and gives it to its button as it closes.
        unless = { openPill != null || (pills.hasFocus && lastPill != null) },
    )

    // In and out of a group, whose grid takes the place of the one that had focus.
    BackHandler(enabled = state.openGroup != null) { actions.onOpenGroup(null) }
    TvNextFocus(state.openGroup, grid.focusRequester, unless = { pills.hasFocus && lastPill != null })

    // The only title went, deleted on its page: there is no neighbour to take the focus.
    var gridHasFocus by remember { mutableStateOf(false) }
    val lostTheGrid = remember(hasItems) { gridHasFocus && !hasItems }
    LaunchedEffect(hasItems) { if (lostTheGrid) pills.of(TvLibraryPill.FILTER).requestFocus() }

    /** From the middle of the page: focus waits above, and ends on the posters. */
    fun reloadFromPage(load: () -> Unit) {
        lastPill = null
        pills.of(TvLibraryPill.FILTER).requestFocus()
        load()
    }

    // Kept while it is asked again: the button that did it has the focus.
    var retried by remember { mutableStateOf<ServerFailure?>(null) }
    LaunchedEffect(state.isLoading) { if (!state.isLoading) retried = null }
    val failure = (state.failure ?: retried?.takeIf { state.isLoading })?.takeIf { state.items.isEmpty() }
    val failurePage = remember { FocusRequester() }

    // It answered, but there are no titles to take the focus: none at all, or not yet.
    var failureHasFocus by remember { mutableStateOf(false) }
    val lostTheFailure = remember(failure == null) { failureHasFocus && failure == null }
    LaunchedEffect(failure == null) { if (lostTheFailure && !hasItems) pills.of(TvLibraryPill.FILTER).requestFocus() }

    Box(
        Modifier
            .fillMaxSize()
            .background(SashimiBackground)
            .focusProperties {
                onEnter = {
                    val pill = lastPill
                    when {
                        failure != null -> failurePage.requestFocus()
                        pill != null -> pills.of(pill).requestFocus()
                        hasItems -> grid.requestFocus()
                        else -> pills.of(TvLibraryPill.SORT).requestFocus()
                    }
                }
            }.focusGroup(),
    ) {
        val showsLetters =
            state.look.grouping == LibraryGrouping.NONE &&
                AlphabetIndex.isAvailable(state.sort, state.searchText, state.totalCount, onScreen(state.look))
        val mode = state.look.mode
        val columns = columnsFor(state.look)
        val cardWidth = (GridWidth - ColumnSpacing * (columns - 1)) / columns

        @Composable
        fun <T> Cards(
            items: List<T>,
            key: (T) -> String,
            card: @Composable (T, Modifier) -> Unit,
        ) = TvGrid(
            items = items,
            key = key,
            columns = columns,
            state = grid,
            modifier =
                Modifier
                    .padding(top = GridTop)
                    .width(PageStart + GridWidth + 12.dp)
                    .onFocusChanged {
                        gridHasFocus = it.hasFocus
                        if (it.hasFocus) lastPill = null
                    },
            contentPadding = PaddingValues(start = PageStart, end = 12.dp, top = 14.dp, bottom = 27.dp),
            columnSpacing = ColumnSpacing,
            rowSpacing = if (mode.isRows) 6.dp else 20.dp,
            layout = state.look,
            footer =
                state.incompleteNotice?.let { notice ->
                    // It goes on from here, so focus stays among the posters: the button is about to go.
                    val onRetry = {
                        grid.requestFocus()
                        actions.onRetry()
                    }
                    ({ Notice(notice.asString(), stringResource(R.string.common_try_again), onRetry, Modifier.fillMaxWidth()) })
                },
            card = card,
        )
        when {
            hasItems && state.showsGroups ->
                Cards(state.groups, key = { it.name }) { group, modifier ->
                    val onClick = { actions.onOpenGroup(group.name) }
                    if (mode.isRows) {
                        TvLibraryGroupRow(group, isDetailed = mode == LibraryViewMode.INFO_LIST, onClick, modifier)
                    } else {
                        val isWide = mode == LibraryViewMode.THUMBNAILS
                        TvCard(
                            onClick,
                            DpSize(cardWidth, if (isWide) cardWidth * 9 / 16 else cardWidth * 3 / 2),
                            modifier,
                            art = { LibraryGroupArt(group, cardWidth, isWide) },
                        )
                    }
                }
            hasItems ->
                Cards(state.displayedItems, key = { it.id }) { item, modifier ->
                    val place = remember { arrayOf(Rect.Zero) }
                    val isChannel = YouTubeLibrary.gridCardMatches(libraryName, item.path)
                    val placed = modifier.onGloballyPositioned { place[0] = it.boundsInRoot() }
                    val onClick = { actions.onOpen(item) }
                    val onLongClick = { held = HeldCard(item, place[0]) }
                    val isHeld = held?.item?.id == item.id
                    if (mode.isRows) {
                        TvLibraryRow(
                            item,
                            isDetailed = mode == LibraryViewMode.INFO_LIST,
                            isCircular = isChannel,
                            onClick,
                            onLongClick,
                            isHeld,
                            placed,
                        )
                    } else {
                        val isWide = mode == LibraryViewMode.THUMBNAILS
                        TvPosterCard(
                            card = TvCardItem(item, libraryName, isCircular = isChannel && !isWide),
                            onClick = onClick,
                            modifier = placed,
                            onLongClick = onLongClick,
                            isHeld = isHeld,
                            width = cardWidth,
                            isWide = isWide,
                        )
                    }
                }
            failure != null ->
                Box(
                    Modifier
                        // Below the buttons: over them, Down would not find it.
                        .padding(top = GridTop)
                        .fillMaxSize()
                        .focusRequester(failurePage)
                        .onFocusChanged {
                            failureHasFocus = it.hasFocus
                            if (it.hasFocus) lastPill = null
                        }.focusGroup(),
                ) {
                    TvPageFocus(isElsewhere = { openPill != null }) {
                        TvCannotLoad(failure, TvPage.LIBRARY, isTrying = state.isLoading, onRetry = {
                            retried = failure
                            actions.onRetry()
                        }, onBack = null)
                    }
                }
            state.isLoading || state.awaitsGroups -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = SashimiAccent)
            else -> Empty(state, actions, ::reloadFromPage, Modifier.align(Alignment.Center))
        }
        Row(Modifier.padding(start = PageStart, top = 27.dp).width(GridWidth), verticalAlignment = Alignment.CenterVertically) {
            TvLibraryPills(
                state = state,
                focus = pills,
                open = openPill,
                hasShuffle = actions.onShuffle != null,
                onFocus = { if (lastPill != null) lastPill = it },
                onUse = { lastPill = it },
                onPress = { pill ->
                    when (pill) {
                        TvLibraryPill.SORT, TvLibraryPill.FILTER, TvLibraryPill.VIEW -> openPill = pill
                        TvLibraryPill.DIRECTION -> actions.onToggleDirection()
                        TvLibraryPill.SHUFFLE -> actions.onShuffle?.invoke()
                    }
                },
                modifier = Modifier,
            )
            if (hasItems) {
                val count = state.group?.items?.size ?: state.totalCount
                // What the buttons leave: with long choices, not all of it.
                Column(Modifier.weight(1f).padding(start = 12.dp), horizontalAlignment = Alignment.End) {
                    val group = state.openGroup?.let { groupName(it, state.look.grouping).asString() }
                    val lines = listOfNotNull(group, pluralStringResource(R.plurals.library_items, count, count))
                    for (line in lines) {
                        Text(
                            line,
                            // The focus goes on to a title in the group, which doesn't say which group that is.
                            if (line == group) Modifier.announced() else Modifier,
                            color = SashimiTextSecondary,
                            fontSize = 12.5.sp,
                            lineHeight = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (showsLetters && hasItems) {
            var jump by remember { mutableStateOf<Job?>(null) }
            TvLetters(
                letters = AlphabetIndex.letters(state.direction),
                current = { state.items.getOrNull(grid.lastIndex)?.let(AlphabetIndex::letterOf) },
                onLetter = { letter ->
                    jump?.cancel()
                    jump = scope.launch { actions.indexForLetter(letter)?.let { grid.moveTo(it) } }
                },
                onLeave = {
                    jump?.cancel()
                    grid.requestFocus()
                },
                modifier = Modifier.padding(start = 802.dp, top = 27.dp, bottom = 27.dp),
            )
        }
        openPill?.let { pill ->
            val close: () -> Unit = {
                openPill = null
                pills.of(pill).requestFocus()
            }
            TvMenu(
                title = null,
                rows =
                    pillMenu(pill, state, actions) { if (it == LibrarySort.RANDOM) scope.launch { grid.reset() } }.map { row ->
                        row.copy(onClick = {
                            close()
                            row.onClick()
                        })
                    },
                onDismiss = close,
                modifier =
                    Modifier
                        .offset {
                            IntOffset((PageStart.toPx() + pills.startOf(pill) - 4.dp.toPx()).roundToInt(), 60.dp.roundToPx())
                        }.width(200.dp),
                maxHeight = 380.dp,
            )
        }
        held?.let { card ->
            TvCardMenu(card.item.name, actions.menuRows(card.item), card.near, onClose = {
                held = null
                grid.requestFocus()
            })
        }
    }
}

@Composable
private fun pillMenu(
    pill: TvLibraryPill,
    state: LibraryBrowseUiState,
    actions: TvLibraryActions,
    onSorted: (LibrarySort) -> Unit,
): List<TvMenuRow> {
    if (pill == TvLibraryPill.SORT) {
        return state.sortOptions.map { sort ->
            TvMenuRow(stringResource(sort.labelRes), isCurrent = sort == state.sort) {
                actions.onSort(sort)
                onSorted(sort)
            }
        }
    }
    if (pill == TvLibraryPill.VIEW) {
        val look = state.look
        val modes =
            LibraryViewMode.entries.map {
                TvMenuRow(
                    stringResource(it.labelRes),
                    isCurrent = it == look.mode,
                ) { actions.onLook(look.copy(mode = it)) }
            }
        val groupBy = stringResource(R.string.library_group_by)
        val groupings =
            LibraryGrouping.entries.map {
                TvMenuRow(
                    stringResource(it.labelRes),
                    isCurrent = it == look.grouping,
                    startsGroup = it == LibraryGrouping.NONE,
                    groupTitle = groupBy.takeIf { _ -> it == LibraryGrouping.NONE },
                ) { actions.onLook(look.copy(grouping = it)) }
            }
        if (look.mode.isRows) return modes + groupings
        val sizeTitle = stringResource(R.string.library_size)
        return modes +
            LibraryPictureSize.entries.map {
                TvMenuRow(
                    stringResource(it.labelRes),
                    isCurrent = it == look.size,
                    startsGroup = it == LibraryPictureSize.SMALL,
                    groupTitle = sizeTitle.takeIf { _ -> it == LibraryPictureSize.SMALL },
                ) { actions.onLook(look.copy(size = it)) }
            } + groupings
    }
    val filters =
        state.filterOptions.map {
            TvMenuRow(
                stringResource(it.labelRes),
                isCurrent = it == state.filter,
            ) { actions.onFilter(it) }
        }
    if (state.genres.isEmpty()) return filters
    val allGenres = stringResource(R.string.library_all_genres)
    val genreTitle = stringResource(R.string.library_genre)
    val genres =
        (listOf<String?>(null) + state.genres).map { genre ->
            TvMenuRow(
                genre ?: allGenres,
                isCurrent = genre == state.genre,
                startsGroup = genre == null,
                groupTitle = genreTitle.takeIf { genre == null },
            ) { actions.onGenre(genre) }
        }
    return filters + genres
}

@Composable
private fun Empty(
    state: LibraryBrowseUiState,
    actions: TvLibraryActions,
    reload: (() -> Unit) -> Unit,
    modifier: Modifier,
) {
    val nothing = nothingMatches(state.filter, state.genre)
    if (nothing != null) {
        Notice(
            nothing.asString(),
            stringResource(R.string.library_clear_filter),
            {
                reload {
                    actions.onFilter(LibraryFilter.ALL)
                    actions.onGenre(null)
                }
            },
            modifier,
        )
    } else {
        Text(stringResource(R.string.library_empty), modifier.announced(), color = SashimiTextSecondary, fontSize = 16.sp)
    }
}

@Composable
private fun Notice(
    text: String,
    button: String,
    onClick: () -> Unit,
    modifier: Modifier,
) = Column(modifier.padding(vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
    Text(text, Modifier.announced(), color = SashimiTextSecondary, fontSize = 16.sp)
    Row { TvButton(button, onClick, style = TvButtonStyle.Large) }
}

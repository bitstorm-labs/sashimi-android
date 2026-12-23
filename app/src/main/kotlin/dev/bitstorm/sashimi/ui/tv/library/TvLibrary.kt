package dev.bitstorm.sashimi.ui.tv.library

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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.browse.AlphabetIndex
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.ui.library.LibraryBrowseUiState
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.tv.components.TvCardMenu
import dev.bitstorm.sashimi.ui.tv.components.TvPosterCard
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvGrid
import dev.bitstorm.sashimi.ui.tv.focus.TvMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.rememberTvGridState
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val COLUMNS = 6

/** Two rows and the top of a third. */
private const val ON_SCREEN = 3 * COLUMNS
private val PageStart = 20.dp

/** The posters' right edge; the letters stand in the margin beyond it. */
private val GridWidth = 765.dp
private val GridTop = 57.dp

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
    val grid = rememberTvGridState(state.sort, state.direction, state.filter, state.genre)
    val pills = remember { TvPillsFocus() }
    val scope = rememberCoroutineScope()
    // The button the viewer is using: coming back from a title, or in from the side menu,
    // returns to it. Null while focus is only waiting there for the titles to load.
    var lastPill by rememberSaveable { mutableStateOf<TvLibraryPill?>(null) }
    var openPill by remember { mutableStateOf<TvLibraryPill?>(null) }
    var held by remember { mutableStateOf<HeldCard?>(null) }
    val hasItems = state.items.isNotEmpty()

    TvFirstFocus(
        first = lastPill?.let(pills::of) ?: grid.focusRequester,
        ready = hasItems,
        unless = { pills.hasFocus && lastPill != null },
    )

    // The only title went, deleted on its page: there is no neighbour to take the focus.
    var gridHasFocus by remember { mutableStateOf(false) }
    val lostTheGrid = remember(hasItems) { gridHasFocus && !hasItems }
    LaunchedEffect(hasItems) { if (lostTheGrid) pills.of(TvLibraryPill.FILTER).requestFocus() }

    /** From the middle of the page (Try Again, Clear Filter): focus waits above, and ends on the posters. */
    fun reloadFromPage(load: () -> Unit) {
        lastPill = null
        pills.of(TvLibraryPill.FILTER).requestFocus()
        load()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(SashimiBackground)
            .focusProperties {
                onEnter = {
                    val pill = lastPill
                    if (pill != null || !hasItems) pills.of(pill ?: TvLibraryPill.SORT).requestFocus() else grid.requestFocus()
                }
            }.focusGroup(),
    ) {
        val showsLetters = AlphabetIndex.isAvailable(state.sort, state.searchText, state.totalCount, ON_SCREEN)
        when {
            hasItems ->
                TvGrid(
                    items = state.items,
                    key = { it.id },
                    columns = COLUMNS,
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
                    columnSpacing = 21.dp,
                    rowSpacing = 20.dp,
                    footer =
                        state.incompleteNotice?.let { notice ->
                            // It goes on from here, so focus stays among the posters: the button is about to go.
                            val onRetry = {
                                grid.requestFocus()
                                actions.onRetry()
                            }
                            ({ Notice(notice, "Try Again", onRetry, Modifier.fillMaxWidth()) })
                        },
                ) { item, modifier ->
                    val place = remember { arrayOf(Rect.Zero) }
                    TvPosterCard(
                        card =
                            TvCardItem(
                                item,
                                libraryName,
                                isCircular = YouTubeLibrary.gridCardMatches(libraryName, item.path),
                            ),
                        onClick = { actions.onOpen(item) },
                        modifier = modifier.onGloballyPositioned { place[0] = it.boundsInRoot() },
                        onLongClick = { held = HeldCard(item, place[0]) },
                        isHeld = held?.item?.id == item.id,
                    )
                }
            state.isLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = SashimiAccent)
            else -> Empty(state, actions, ::reloadFromPage, Modifier.align(Alignment.Center))
        }
        TvLibraryPills(
            state = state,
            focus = pills,
            open = openPill,
            hasShuffle = actions.onShuffle != null,
            onFocus = { if (lastPill != null) lastPill = it },
            onUse = { lastPill = it },
            onPress = { pill ->
                when (pill) {
                    TvLibraryPill.SORT, TvLibraryPill.FILTER -> openPill = pill
                    TvLibraryPill.DIRECTION -> actions.onToggleDirection()
                    TvLibraryPill.SHUFFLE -> actions.onShuffle?.invoke()
                }
            },
            modifier = Modifier.padding(start = PageStart, top = 27.dp),
        )
        if (hasItems) {
            val count = state.totalCount
            Text(
                "$count item${if (count == 1) "" else "s"}",
                Modifier.padding(start = PageStart, top = 32.dp).width(GridWidth).align(Alignment.TopStart),
                color = SashimiTextSecondary,
                fontSize = 12.5.sp,
                textAlign = TextAlign.End,
            )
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

private fun pillMenu(
    pill: TvLibraryPill,
    state: LibraryBrowseUiState,
    actions: TvLibraryActions,
    onSorted: (LibrarySort) -> Unit,
): List<TvMenuRow> {
    if (pill == TvLibraryPill.SORT) {
        return state.sortOptions.map { sort ->
            TvMenuRow(sort.label, isCurrent = sort == state.sort) {
                actions.onSort(sort)
                onSorted(sort)
            }
        }
    }
    val filters = LibraryFilter.entries.map { TvMenuRow(it.label, isCurrent = it == state.filter) { actions.onFilter(it) } }
    if (state.genres.isEmpty()) return filters
    val genres =
        (listOf<String?>(null) + state.genres).map { genre ->
            TvMenuRow(
                genre ?: "All Genres",
                isCurrent = genre == state.genre,
                startsGroup = genre == null,
                groupTitle = "Genre".takeIf { genre == null },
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
    val filters = listOfNotNull(state.filter.takeIf { it != LibraryFilter.ALL }?.label, state.genre)
    val error = state.error
    when {
        error != null -> Notice(error, "Try Again", { reload(actions.onRetry) }, modifier)
        filters.isNotEmpty() ->
            Notice(
                "Nothing matches the ${filters.joinToString(" + ")} filter.",
                "Clear Filter",
                {
                    reload {
                        actions.onFilter(LibraryFilter.ALL)
                        actions.onGenre(null)
                    }
                },
                modifier,
            )
        else -> Text("This library is empty.", modifier, color = SashimiTextSecondary, fontSize = 16.sp)
    }
}

@Composable
private fun Notice(
    text: String,
    button: String,
    onClick: () -> Unit,
    modifier: Modifier,
) = Column(modifier.padding(vertical = 14.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
    Text(text, color = SashimiTextSecondary, fontSize = 16.sp)
    Row { TvButton(button, onClick, style = TvButtonStyle.Large) }
}

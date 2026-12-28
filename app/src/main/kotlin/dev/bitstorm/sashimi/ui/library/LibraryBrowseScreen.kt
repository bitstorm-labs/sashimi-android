package dev.bitstorm.sashimi.ui.library

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.AlphabetIndex
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibraryScroll
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.browse.SortDirection
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.components.LibraryGroupGrid
import dev.bitstorm.sashimi.ui.components.PosterGrid
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Library browse: adaptive poster grid with sort/filter/shuffle/in-library
 * search + count line and empty states. Port of MobileLibraryBrowseView.
 */
@Composable
fun LibraryBrowseScreen(
    libraryId: String,
    libraryName: String,
    collectionType: String?,
    isCompact: Boolean,
    onBack: () -> Unit,
    onOpenDetail: (itemId: String, libraryName: String?) -> Unit,
    vm: LibraryBrowseViewModel =
        viewModel(
            key = "library-$libraryId",
            factory = LibraryBrowseViewModel.Factory(libraryId, collectionType),
        ),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(vm) {
        vm.onScreenResumed()
        onPauseOrDispose {}
    }
    val open: (String, String?) -> Unit = { itemId, name ->
        vm.onOpened(itemId)
        onOpenDetail(itemId, name)
    }
    val isYouTube = YouTubeLibrary.matches(libraryName)
    val context = LocalContext.current.applicationContext
    val say: (UiText) -> Unit = { Toast.makeText(context, it.resolve(context.resources), Toast.LENGTH_LONG).show() }

    // Without the search field: what a grid has.
    var page by remember { mutableStateOf(DpSize.Zero) }
    val density = LocalDensity.current
    BackHandler(enabled = state.openGroup != null) { vm.openGroup(null) }
    // Kept while one of them is open.
    val groupsState =
        rememberSaveable(state.sort, state.direction, state.filter, state.genre, state.look.grouping, saver = LazyGridState.Saver) {
            LazyGridState()
        }

    Scaffold(
        topBar = {
            BackTopBar(title = state.openGroup?.let { groupName(it, state.look.grouping).asString() } ?: libraryName, onBack = {
                if (state.openGroup !=
                    null
                ) {
                    vm.openGroup(null)
                } else {
                    onBack()
                }
            }) {
                if (!isYouTube) {
                    IconButton(onClick = {
                        scope.launch { vm.shuffleItem(say)?.let { open(it.id, libraryName) } }
                    }) {
                        Icon(Icons.Filled.Shuffle, contentDescription = stringResource(R.string.common_shuffle))
                    }
                }
                val lines = rememberLineHeights()
                ViewMenu(
                    look = state.look,
                    sizes =
                        sizesFor { size ->
                            val look = state.look.copy(size = size)
                            when {
                                !look.isSideways -> libraryColumns(look, page.width, isCompact)
                                state.showsGroups -> sidewaysRows(look, page, isCompact, count = null, title = null)
                                else -> sidewaysRows(look, page, isCompact, lines.count, lines.title, isYouTube)
                            }.columns
                        },
                    onLook = vm::setLook,
                )
                SortMenu(
                    options = state.sortOptions,
                    sort = state.sort,
                    direction = state.direction,
                    onSort = vm::setSort,
                    onToggleDirection = vm::toggleDirection,
                )
                FilterMenu(
                    options = state.filterOptions,
                    filter = state.filter,
                    onFilter = vm::setFilter,
                    genres = state.genres,
                    genre = state.genre,
                    onGenre = vm::setGenre,
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            OutlinedTextField(
                value = state.searchText,
                onValueChange = vm::setSearchText,
                placeholder = {
                    Text(stringResource(if (state.openGroup == null) R.string.library_search else R.string.library_search_titles))
                },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )

            val displayed = state.displayedItems
            val footer: (@Composable () -> Unit)? =
                state.incompleteNotice?.let { notice ->
                    {
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(notice.asString(), color = SashimiTextTertiary)
                            TextButton(onClick = vm::retry) { Text(stringResource(R.string.common_try_again), color = SashimiAccent) }
                        }
                    }
                }
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { page = with(density) { DpSize(it.width.toDp(), it.height.toDp()) } }) {
                when {
                    state.isLoading && state.items.isEmpty() || state.awaitsGroups ->
                        Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    state.error != null && state.items.isEmpty() ->
                        CannotLoad(state.error?.asString().orEmpty(), vm::retry)
                    displayed.isEmpty() ->
                        EmptyState(
                            searchText = state.searchText,
                            filter = state.filter,
                            genre = state.genre,
                            onClearFilter = {
                                vm.setFilter(LibraryFilter.ALL)
                                vm.setGenre(null)
                            },
                        )
                    state.showsGroups ->
                        LibraryGroupGrid(state.groups, state.look, isCompact, groupsState, onOpen = { vm.openGroup(it.name) }, footer)
                    else ->
                        Box {
                            // Remembered here, not above: a reload shows the spinner and
                            // brings the grid back at the top, as before.
                            val gridState = rememberLazyGridState()
                            PosterGrid(
                                items = displayed,
                                isCompact = isCompact,
                                state = gridState,
                                libraryName = libraryName,
                                headerText = countText(displayed.size, state.group?.items?.size ?: state.totalCount, state.searchText),
                                onOpenDetail = open,
                                footer = footer,
                                onItemAction = vm::refreshAfterAction,
                                look = state.look,
                            )
                            val itemsPerScreen by remember {
                                derivedStateOf { gridState.layoutInfo.visibleItemsInfo.size }
                            }
                            if (state.openGroup == null &&
                                AlphabetIndex.isAvailable(state.sort, state.searchText, state.totalCount, itemsPerScreen)
                            ) {
                                var jump by remember { mutableStateOf<Job?>(null) }
                                // The count line is the first item of a grid that scrolls down.
                                val before by rememberUpdatedState(if (state.look.isSideways) 0 else 1)
                                AlphabetFastScroller(
                                    gridState = gridState,
                                    letters = AlphabetIndex.letters(state.direction),
                                    currentLetter = {
                                        displayed.getOrNull(gridState.firstVisibleItemIndex - before)?.let(AlphabetIndex::letterOf)
                                    },
                                    onLetter = { letter ->
                                        jump?.cancel()
                                        jump =
                                            scope.launch {
                                                vm.indexForLetter(letter, say)?.let {
                                                    // A touch that stopped a fling may still hold the grid.
                                                    gridState.stopScroll(MutatePriority.UserInput)
                                                    gridState.scrollToLoaded(it + before)
                                                }
                                            }
                                    },
                                    modifier = Modifier.align(Alignment.CenterEnd).padding(top = 8.dp, bottom = 8.dp, end = 2.dp),
                                    isSideways = state.look.isSideways,
                                )
                            }
                        }
                }
            }
        }
    }
}

@Composable
private fun countText(
    shown: Int,
    total: Int,
    searchText: String,
): String =
    if (searchText.isNotBlank()) {
        pluralStringResource(R.plurals.library_items_shown, total, shown, total)
    } else {
        pluralStringResource(R.plurals.library_items, total, total)
    }

/** The layout, for a grid how large its pictures are, and what the titles are gathered by. */
@Composable
internal fun ViewMenu(
    look: LibraryLook,
    sizes: List<LibraryPictureSize>,
    onLook: (LibraryLook) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(look.mode.icon, contentDescription = stringResource(R.string.library_view))
    }

    @Composable
    fun Choice(
        label: String,
        isCurrent: Boolean,
        choice: LibraryLook,
    ) = DropdownMenuItem(
        text = { Text(label) },
        modifier = Modifier.semantics { selected = isCurrent },
        leadingIcon = { if (isCurrent) Icon(Icons.Filled.Check, contentDescription = null) },
        onClick = {
            open = false
            onLook(choice)
        },
    )
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        LibraryViewMode.entries.forEach { Choice(stringResource(it.labelRes), it == look.mode, look.copy(mode = it)) }
        if (!look.mode.isRows && sizes.size > 1) {
            HorizontalDivider()
            MenuHeading(stringResource(R.string.library_size))
            val current = look.size.takeIf { it in sizes } ?: LibraryPictureSize.MEDIUM
            sizes.forEach { Choice(stringResource(it.labelRes), it == current, look.copy(size = it)) }
        }
        if (!look.mode.isRows) {
            HorizontalDivider()
            MenuHeading(stringResource(R.string.library_scroll))
            LibraryScroll.entries.forEach { Choice(stringResource(it.labelRes), it == look.scroll, look.copy(scroll = it)) }
        }
        HorizontalDivider()
        MenuHeading(stringResource(R.string.library_group_by))
        LibraryGrouping.entries.forEach { Choice(stringResource(it.labelRes), it == look.grouping, look.copy(grouping = it)) }
    }
}

@Composable
private fun MenuHeading(text: String) =
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = SashimiTextSecondary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )

@Composable
private fun SortMenu(
    options: List<LibrarySort>,
    sort: LibrarySort,
    direction: SortDirection,
    onSort: (LibrarySort) -> Unit,
    onToggleDirection: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Filled.SwapVert, contentDescription = stringResource(R.string.library_sort))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        options.forEach { option ->
            DropdownMenuItem(
                text = { Text(stringResource(option.labelRes)) },
                leadingIcon = { if (option == sort) Icon(Icons.Filled.Check, contentDescription = null) },
                onClick = {
                    open = false
                    onSort(option)
                },
            )
        }
        // Random has no direction; picking Random again reshuffles instead.
        if (sort.isDirectional) {
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(direction.labelRes)) },
                onClick = {
                    open = false
                    onToggleDirection()
                },
            )
        }
    }
}

@Composable
private fun FilterMenu(
    options: List<LibraryFilter>,
    filter: LibraryFilter,
    onFilter: (LibraryFilter) -> Unit,
    genres: List<String>,
    genre: String?,
    onGenre: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Filled.FilterList, contentDescription = stringResource(R.string.library_filter))
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        options.forEach { option ->
            DropdownMenuItem(
                text = { Text(stringResource(option.labelRes)) },
                leadingIcon = { if (option == filter) Icon(Icons.Filled.Check, contentDescription = null) },
                onClick = {
                    open = false
                    onFilter(option)
                },
            )
        }
        if (genres.isNotEmpty()) {
            HorizontalDivider()
            MenuHeading(stringResource(R.string.library_genre))
            (listOf<String?>(null) + genres).forEach { option ->
                DropdownMenuItem(
                    text = { Text(option ?: stringResource(R.string.library_all_genres)) },
                    leadingIcon = { if (option == genre) Icon(Icons.Filled.Check, contentDescription = null) },
                    onClick = {
                        open = false
                        onGenre(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun EmptyState(
    searchText: String,
    filter: LibraryFilter,
    genre: String?,
    onClearFilter: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            when {
                searchText.isNotBlank() ->
                    Text(stringResource(R.string.library_no_results, searchText), color = SashimiTextSecondary)
                filter != LibraryFilter.ALL || genre != null -> {
                    Text(nothingMatches(filter, genre)?.asString().orEmpty(), color = SashimiTextSecondary)
                    TextButton(onClick = onClearFilter) { Text(stringResource(R.string.library_clear_filter)) }
                }
                else -> Text(stringResource(R.string.library_empty), color = SashimiTextTertiary)
            }
        }
    }
}

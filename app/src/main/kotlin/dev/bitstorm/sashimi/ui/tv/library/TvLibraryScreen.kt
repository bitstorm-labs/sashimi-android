package dev.bitstorm.sashimi.ui.tv.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.ui.library.LibraryBrowseViewModel
import dev.bitstorm.sashimi.ui.nav.LibraryBrowseRoute
import dev.bitstorm.sashimi.ui.tv.components.rememberTvItemMenu
import dev.bitstorm.sashimi.ui.tv.components.rememberTvSlowOpen
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow

/** One library on a TV: the phone's view model behind a grid for a remote. */
@Composable
fun TvLibraryScreen(
    route: LibraryBrowseRoute,
    onOpenDetail: (itemId: String, libraryName: String?) -> Unit,
    onPlay: (itemId: String, fromBeginning: Boolean) -> Unit,
) {
    val vm: LibraryBrowseViewModel = viewModel(factory = LibraryBrowseViewModel.Factory(route.libraryId, route.collectionType))
    val state by vm.state.collectAsStateWithLifecycle()
    val open = rememberTvSlowOpen()
    val menu = rememberTvItemMenu(onPlay = onPlay, onChanged = vm::refreshAfterAction)
    TvLibrary(
        state = state,
        libraryName = route.libraryName,
        actions =
            TvLibraryActions(
                onSort = vm::setSort,
                onToggleDirection = vm::toggleDirection,
                onFilter = vm::setFilter,
                onGenre = vm::setGenre,
                // The phone's rule: a channel list has nothing to pick a title from.
                onShuffle =
                    if (YouTubeLibrary.matches(route.libraryName)) {
                        null
                    } else {
                        { open { vm.shuffleItem()?.let { { onOpenDetail(it.id, route.libraryName) } } } }
                    },
                onRetry = vm::retry,
                onOpen = { onOpenDetail(it.id, route.libraryName) },
                indexForLetter = vm::indexForLetter,
                menuRows = { menu(it, null) },
            ),
    )
}

/** What the page can do, so it can be tested without a server. */
class TvLibraryActions(
    val onSort: (LibrarySort) -> Unit = {},
    val onToggleDirection: () -> Unit = {},
    val onFilter: (LibraryFilter) -> Unit = {},
    val onGenre: (String?) -> Unit = {},
    /** Null leaves the button out. */
    val onShuffle: (() -> Unit)? = {},
    val onRetry: () -> Unit = {},
    val onOpen: (BaseItemDto) -> Unit = {},
    val indexForLetter: suspend (Char) -> Int? = { null },
    val menuRows: (BaseItemDto) -> List<TvMenuRow> = { emptyList() },
)

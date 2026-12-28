package dev.bitstorm.sashimi.ui.tv.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.ui.library.LibraryBrowseViewModel
import dev.bitstorm.sashimi.ui.nav.LibraryBrowseRoute
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import dev.bitstorm.sashimi.ui.tv.components.rememberTvItemMenu
import dev.bitstorm.sashimi.ui.tv.components.rememberTvSlowOpen
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.util.UiText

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
    LifecycleResumeEffect(vm) {
        vm.onScreenResumed()
        onPauseOrDispose {}
    }

    fun openDetail(itemId: String) {
        vm.onOpened(itemId)
        onOpenDetail(itemId, route.libraryName)
    }
    val context = LocalContext.current
    val say: (UiText) -> Unit = { TvToast.show(context, it.resolve(context.resources), isFailure = true) }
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
                onLook = vm::setLook,
                onOpenGroup = vm::openGroup,
                // The phone's rule: a channel list has nothing to pick a title from.
                onShuffle =
                    if (YouTubeLibrary.matches(route.libraryName)) {
                        null
                    } else {
                        { open { vm.shuffleItem(say)?.let { { openDetail(it.id) } } } }
                    },
                onRetry = vm::retry,
                onOpen = { openDetail(it.id) },
                indexForLetter = { vm.indexForLetter(it, say) },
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
    val onLook: (LibraryLook) -> Unit = {},
    /** Null goes back to all of them. */
    val onOpenGroup: (String?) -> Unit = {},
    /** Null leaves the button out. */
    val onShuffle: (() -> Unit)? = {},
    val onRetry: () -> Unit = {},
    val onOpen: (BaseItemDto) -> Unit = {},
    val indexForLetter: suspend (Char) -> Int? = { null },
    val menuRows: (BaseItemDto) -> List<TvMenuRow> = { emptyList() },
)

package dev.bitstorm.sashimi.ui.tv.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.ui.search.SearchViewModel
import dev.bitstorm.sashimi.ui.tv.components.rememberTvItemMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow

/** Search on a TV: the phone's view model behind a keyboard of its own. */
@Composable
fun TvSearchScreen(
    onOpenDetail: (itemId: String, libraryName: String?) -> Unit,
    onPlay: (itemId: String, fromBeginning: Boolean) -> Unit,
) {
    val vm: SearchViewModel = viewModel(factory = SearchViewModel.Factory())
    val state by vm.state.collectAsStateWithLifecycle()
    val recent by vm.recentSearches.collectAsStateWithLifecycle()
    val menu = rememberTvItemMenu(onPlay = onPlay, onChanged = { vm.retry() })
    TvSearch(
        state = state,
        recent = recent,
        actions =
            TvSearchActions(
                onTextChange = vm::onSearchTextChange,
                onClearRecent = vm::clearRecentSearches,
                onRetry = vm::retry,
                onOpen = { onOpenDetail(it.id, null) },
                menuRows = { menu(it, null) },
            ),
    )
}

/** What the page can do, so it can be tested without a server. */
class TvSearchActions(
    val onTextChange: (String) -> Unit = {},
    val onClearRecent: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpen: (BaseItemDto) -> Unit = {},
    val menuRows: (BaseItemDto) -> List<TvMenuRow> = { emptyList() },
)

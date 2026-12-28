package dev.bitstorm.sashimi.ui.tv.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.person.ServerMediaResult
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.search.SearchViewModel
import dev.bitstorm.sashimi.ui.tv.components.rememberTvItemMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.util.rememberServerImages

/** Search on a TV: the phone's view model behind a keyboard of its own. */
@Composable
fun TvSearchScreen(
    /** The server is null for the active one. */
    onOpenDetail: (itemId: String, serverId: String?) -> Unit,
    onPlay: (itemId: String, fromBeginning: Boolean) -> Unit,
    onOpenSeerrTarget: (SeerrTarget) -> Unit,
) {
    val vm: SearchViewModel = viewModel(factory = SearchViewModel.Factory())
    val state by vm.state.collectAsStateWithLifecycle()
    val recent by vm.recentSearches.collectAsStateWithLifecycle()
    val servers by ServiceLocator.session.servers.collectAsStateWithLifecycle()
    val seerrItems by vm.seerr.items.collectAsStateWithLifecycle()
    val seerrAnswer by vm.seerr.answer.collectAsStateWithLifecycle()
    val menu = rememberTvItemMenu(onPlay = onPlay, onChanged = { vm.retry() })
    TvSearch(
        state = state,
        recent = recent,
        servers = servers,
        images = rememberServerImages(),
        elsewhere = tvElsewhereRow(stringResource(R.string.requests_not_in_library_from, vm.seerr.applicationTitle), seerrItems),
        hasSearchedElsewhere = vm.seerr.hasSearched(state.answeredQuery, seerrAnswer),
        actions =
            TvSearchActions(
                onEdit = vm::editSearchText,
                onClearRecent = vm::clearRecentSearches,
                onRetry = vm::retry,
                onOpen = { onOpenDetail(it.item.id, it.serverId.takeIf { id -> id != state.activeServerId }) },
                onOpenElsewhere = onOpenSeerrTarget,
                menuRows = { menu(it, null) },
            ),
    )
}

/** What the page can do, so it can be tested without a server. */
class TvSearchActions(
    /** Changes what has been typed, starting from what it is by then: two keys can come before the screen is drawn again. */
    val onEdit: ((String) -> String) -> Unit = {},
    val onClearRecent: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpen: (ServerMediaResult) -> Unit = {},
    val onOpenElsewhere: (SeerrTarget) -> Unit = {},
    val menuRows: (BaseItemDto) -> List<TvMenuRow> = { emptyList() },
)

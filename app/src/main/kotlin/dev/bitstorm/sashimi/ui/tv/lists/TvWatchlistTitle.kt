package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.bitstorm.sashimi.core.lists.SpotlightInfo
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.core.lists.WatchlistV2
import dev.bitstorm.sashimi.ui.lists.SpotlightContent
import dev.bitstorm.sashimi.ui.lists.TitleDetailsState
import dev.bitstorm.sashimi.ui.lists.WatchlistTitleUiState
import dev.bitstorm.sashimi.ui.lists.WatchlistTitleViewModel
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.detail.TvButtonRow
import dev.bitstorm.sashimi.ui.tv.detail.TvDetailButton
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus

private const val WATCHLIST_KEY = "WATCHLIST"

/** A title the server doesn't have. Requesting it joins with the TV's Requests page (#164). */
@Composable
fun TvWatchlistTitleScreen(
    ref: WatchlistTitleRef,
    /** It is in the library after all: that page takes over. */
    onOpenLibraryItem: (itemId: String) -> Unit,
) {
    val vm: WatchlistTitleViewModel = viewModel(factory = viewModelFactory { initializer { WatchlistTitleViewModel(ref) } })
    val state by vm.state.collectAsStateWithLifecycle()
    TvToasts(vm.messages)
    LaunchedEffect(state.libraryItemId) { state.libraryItemId?.let(onOpenLibraryItem) }
    TvWatchlistTitle(ref, state, onToggle = vm::toggleWatchlist, onRetry = vm::load)
}

@Composable
internal fun TvWatchlistTitle(
    ref: WatchlistTitleRef,
    state: WatchlistTitleUiState,
    onToggle: () -> Unit,
    onRetry: () -> Unit,
) = Box(Modifier.fillMaxSize().background(SashimiBackground)) {
    val details = (state.details as? TitleDetailsState.Ready)?.details
    val content =
        SpotlightContent(
            info =
                SpotlightInfo(
                    title = details?.title ?: ref.title,
                    facts = details?.let(WatchlistV2::facts) ?: listOfNotNull(ref.year?.toString()),
                    overview = details?.overview,
                ),
            backdrop = details?.backdropUrl,
            poster = details?.posterUrl ?: ref.posterUrl,
            // A poster standing in for a backdrop.
            dimmed = details?.backdropUrl == null,
        )
    TvSpotlightBackdrop(content)
    val buttons = remember { FocusRequester() }
    TvFirstFocus(buttons)
    Column(Modifier.padding(top = 60.dp)) {
        val words = Modifier.padding(start = 70.dp).width(480.dp)
        Column(words) { TvSpotlightText(null, content, overviewLines = 8) }
        val note =
            when (val found = state.details) {
                TitleDetailsState.Loading -> null
                TitleDetailsState.Unavailable -> "Details aren't available."
                is TitleDetailsState.Failed -> found.message
                is TitleDetailsState.Ready -> found.details.source?.let { "Details from $it" }
            }
        Text(
            listOfNotNull(
                "Not on your server",
                note,
                "Couldn't check your Watchlist.".takeIf { state.watchlistFailed },
            ).joinToString(" · "),
            words.padding(top = 9.dp),
            color = SashimiTextTertiary,
            fontSize = 13.sp,
        )
        TvButtonRow(
            listOfNotNull(
                // Always there, so focus has a place, and says what OK does: nothing while it checks or saves.
                when {
                    state.saving -> TvDetailButton(WATCHLIST_KEY, "Saving…", Icons.Filled.Bookmark) {}
                    state.watchlistKnown && state.entryId != null ->
                        TvDetailButton(WATCHLIST_KEY, "On Watchlist", Icons.Filled.Check, isOn = true, onClick = onToggle)
                    state.watchlistKnown -> TvDetailButton(WATCHLIST_KEY, "Add to Watchlist", Icons.Filled.Add, onClick = onToggle)
                    state.watchlistFailed -> TvDetailButton(WATCHLIST_KEY, "Try Again", Icons.Filled.Refresh, onClick = onRetry)
                    else -> TvDetailButton(WATCHLIST_KEY, "Checking…", Icons.Filled.Bookmark) {}
                },
                TvDetailButton(
                    "RETRY",
                    "Try Again",
                    Icons.Filled.Refresh,
                    onClick = onRetry,
                ).takeIf { state.details is TitleDetailsState.Failed && state.watchlistKnown },
            ),
            buttons,
        )
    }
}

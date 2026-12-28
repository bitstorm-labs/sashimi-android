package dev.bitstorm.sashimi.ui.tv.requests

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.detail.CouldNotLoad
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvGrid
import dev.bitstorm.sashimi.ui.tv.focus.rememberTvGridState
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.search.TvKeyboard
import dev.bitstorm.sashimi.ui.tv.search.TvSearchField
import dev.bitstorm.sashimi.ui.tv.search.typeInto

/** Room left of the results for the first card's glow, which the grid would otherwise cut off. */
private val CardInset = 20.dp

/** Finds any title Seerr knows: Search's keyboard, with what it found beside it. */
@Composable
internal fun TvRequestSearch(
    state: TvRequestsState,
    actions: TvRequestsActions,
    onLeave: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val edit: ((String) -> String) -> Unit = {
        text = it(text)
        actions.onSearch(text)
    }
    BackHandler {
        actions.onSearch("")
        onLeave()
    }
    // Again when a title that was opened from here closes: it may have been requested. What was found stays meanwhile.
    LaunchedEffect(Unit) { if (text.isNotBlank()) actions.onSearch(text) }

    val keyboard = remember { FocusRequester() }
    val results = remember { FocusRequester() }
    var wasInResults by rememberSaveable { mutableStateOf(false) }
    var resultsHaveFocus by remember { mutableStateOf(false) }
    val query = state.answer?.query
    val hasFailed = state.answer?.failed == true
    val canEnterResults = text.isNotBlank() && (hasFailed || state.found.isNotEmpty())
    val start = if (wasInResults && canEnterResults) results else keyboard
    TvFirstFocus(start, unless = { resultsHaveFocus })
    // Another answer takes the place of what had the focus.
    val lostFocus = remember(query, hasFailed) { resultsHaveFocus }
    LaunchedEffect(query, hasFailed) { if (lostFocus) keyboard.requestFocusWhenPlaced() }

    Row(
        Modifier
            .fillMaxSize()
            .background(SashimiBackground)
            .onPreviewKeyEvent { event ->
                val typed = event.typeInto(edit)
                if (typed && resultsHaveFocus) keyboard.requestFocus()
                typed
            }.focusProperties { onEnter = { start.requestFocus() } }
            .focusGroup(),
    ) {
        Column(
            Modifier
                .padding(start = PageStart, top = TvMargins.Vertical)
                .width(260.dp)
                .onFocusChanged { if (it.hasFocus) wasInResults = false },
        ) {
            Text(
                stringResource(R.string.requests_search_app, state.appTitle),
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))
            TvSearchField(text)
            Spacer(Modifier.height(13.dp))
            TvKeyboard(edit, keyboard)
        }
        Box(
            Modifier
                .padding(start = 14.dp)
                .fillMaxSize()
                .onFocusChanged {
                    resultsHaveFocus = it.hasFocus
                    if (it.hasFocus) wasInResults = true
                },
        ) {
            when {
                text.isBlank() -> Note(stringResource(R.string.requests_find_to_request))
                hasFailed ->
                    CouldNotLoad(
                        stringResource(R.string.requests_unreachable_app, state.appTitle),
                        // The button goes at once, and Compose would pick a key of its own.
                        onRetry = {
                            keyboard.requestFocus()
                            actions.onSearch(text)
                        },
                        Modifier.align(Alignment.Center),
                        results,
                    )
                state.found.isNotEmpty() -> {
                    val grid = rememberTvGridState(query)
                    TvGrid(
                        items = state.found,
                        key = { it.id },
                        columns = 4,
                        state = grid,
                        modifier = Modifier.focusRequester(results),
                        contentPadding =
                            PaddingValues(start = CardInset, end = CardInset, top = TvMargins.Vertical, bottom = TvMargins.Vertical),
                        columnSpacing = 18.dp,
                        rowSpacing = 16.dp,
                    ) { item, modifier -> TvSeerrCard(item, onClick = { actions.onOpen(item.target) }, modifier) }
                }
                // Of what was answered: a search for something else is on its way.
                query == text.trim() ->
                    Note(
                        stringResource(R.string.requests_no_results_quoted, text.trim().uppercase(LocalConfiguration.current.locales[0])),
                    )
                else -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = SashimiAccent)
            }
        }
    }
}

@Composable
private fun BoxScope.Note(text: String) = Text(text, Modifier.align(Alignment.Center), color = SashimiTextSecondary, fontSize = 16.sp)

package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.WatchlistSearchHit
import dev.bitstorm.sashimi.core.lists.WatchlistSearchResult
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.core.lists.WatchlistV2
import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.ui.lists.WatchlistAddUiState
import dev.bitstorm.sashimi.ui.lists.WatchlistAddViewModel
import dev.bitstorm.sashimi.ui.lists.words
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.detail.CouldNotLoad
import dev.bitstorm.sashimi.ui.tv.focus.TvBringIntoViewSpec
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import dev.bitstorm.sashimi.ui.tv.search.TvKeyboard
import dev.bitstorm.sashimi.ui.tv.search.TvSearchField
import dev.bitstorm.sashimi.ui.tv.search.typeInto
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

/** Finds titles to add to the Watchlist: the phone's view model behind Search's keyboard. */
@Composable
fun TvWatchlistAddScreen(
    onOpenDetail: (itemId: String) -> Unit,
    onOpenTitle: (WatchlistTitleRef) -> Unit,
) {
    val vm: WatchlistAddViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    TvToasts(vm.messages)
    LifecycleResumeEffect(vm) {
        vm.onScreenResumed()
        onPauseOrDispose {}
    }
    TvWatchlistAdd(
        state = state,
        // From what it is by then: two keys can come before the screen is drawn again.
        onEdit = { edit -> vm.onTextChange(edit(vm.state.value.text)) },
        onAdd = vm::add,
        onOpen = { hit -> hit.itemId?.let(onOpenDetail) ?: onOpenTitle(WatchlistTitleRef.of(hit)) },
        onRetry = vm::retry,
    )
}

private val ResultsWidth = 540.dp

/** The keyboard on the left; on the right what it found, each with its own Add button. */
@Composable
internal fun TvWatchlistAdd(
    state: WatchlistAddUiState,
    onEdit: ((String) -> String) -> Unit,
    onAdd: (WatchlistSearchHit) -> Unit,
    onOpen: (WatchlistSearchHit) -> Unit,
    onRetry: () -> Unit,
) {
    val keyboard = remember { FocusRequester() }
    val results = remember { FocusRequester() }
    var wasInResults by rememberSaveable { mutableStateOf(false) }
    var resultsHaveFocus by remember { mutableStateOf(false) }
    val result = state.result
    val hasHits = result != null && (result.onServer.isNotEmpty() || result.notOnServer.isNotEmpty())
    val canEnterResults = state.error != null || hasHits
    TvFirstFocus(if (wasInResults && canEnterResults) results else keyboard)
    // Another answer takes the place of what had focus.
    val lostFocus = remember(result?.query, state.error) { resultsHaveFocus }
    LaunchedEffect(result?.query, state.error) { if (lostFocus) keyboard.requestFocusWhenPlaced() }

    Row(
        Modifier
            .fillMaxSize()
            .background(SashimiBackground)
            .onPreviewKeyEvent { event ->
                val typed = event.typeInto(onEdit)
                if (typed && resultsHaveFocus) keyboard.requestFocus()
                typed
            },
    ) {
        Column(
            Modifier
                .padding(start = TvMargins.Side, top = TvMargins.Vertical)
                .width(260.dp)
                .onFocusChanged { if (it.hasFocus) wasInResults = false },
        ) {
            Text(stringResource(R.string.lists_add_to_watchlist), fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            TvSearchField(state.text)
            Spacer(Modifier.height(13.dp))
            TvKeyboard(onEdit, keyboard)
        }
        Box(
            Modifier
                .padding(start = 24.dp)
                .fillMaxSize()
                .onFocusChanged {
                    resultsHaveFocus = it.hasFocus
                    if (it.hasFocus) wasInResults = true
                },
        ) {
            when {
                state.unavailable -> Note(stringResource(R.string.lists_cannot_search))
                state.error != null ->
                    CouldNotLoad(
                        state.error.asString(),
                        // The button goes at once, and Compose would pick a key of its own.
                        onRetry = {
                            keyboard.requestFocus()
                            onRetry()
                        },
                        Modifier.align(Alignment.Center),
                        results,
                    )
                // Another search starts at the top.
                result != null -> key(result.query) { Hits(result, state, onAdd, onOpen, results) }
                state.isSearching -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = SashimiAccent)
                else -> Note(stringResource(R.string.lists_find_to_add))
            }
        }
    }
}

@Composable
private fun BoxScope.Note(text: String) = Text(text, Modifier.align(Alignment.Center), color = SashimiTextSecondary, fontSize = 16.sp)

@Composable
private fun Hits(
    result: WatchlistSearchResult,
    state: WatchlistAddUiState,
    onAdd: (WatchlistSearchHit) -> Unit,
    onOpen: (WatchlistSearchHit) -> Unit,
    focusRequester: FocusRequester,
) {
    val hits = result.onServer + result.notOnServer
    // Kept while a title opened from here is on screen.
    var lastKey by rememberSaveable { mutableStateOf("") }
    var wasOnAdd by rememberSaveable { mutableStateOf(false) }
    val target = remember { FocusRequester() }
    val targetKey = (hits.firstOrNull { WatchlistV2.key(it) == lastKey } ?: hits.firstOrNull())?.let(WatchlistV2::key)

    fun LazyListScope.group(
        title: String,
        found: List<WatchlistSearchHit>,
    ) {
        item(key = title) {
            Text(
                title.uppercase(LocalConfiguration.current.locales[0]),
                Modifier.padding(top = 14.dp, bottom = 3.dp),
                color = SashimiTextTertiary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
            )
        }
        if (found.isEmpty()) {
            item(key = "no $title") {
                Text(stringResource(R.string.lists_no_results), color = SashimiTextSecondary, fontSize = 14.sp)
            }
        }
        items(found, key = { "$title ${WatchlistV2.key(it)}" }) { hit ->
            val key = WatchlistV2.key(hit)
            val isTarget = key == targetKey

            fun Modifier.remembered(isAdd: Boolean) =
                this
                    .then(if (isTarget && wasOnAdd == isAdd) Modifier.focusRequester(target) else Modifier)
                    .onFocusChanged {
                        if (it.isFocused) {
                            lastKey = key
                            wasOnAdd = isAdd
                        }
                    }
            Row(Modifier.width(ResultsWidth), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Hit(hit, { onOpen(hit) }, Modifier.weight(1f).remembered(isAdd = false))
                val isAdded = state.isAdded(hit)
                TvButton(
                    text =
                        when {
                            isAdded -> stringResource(R.string.lists_added)
                            key in state.adding -> stringResource(R.string.lists_adding)
                            else -> stringResource(R.string.common_add)
                        },
                    // Stays where it is once pressed, or the remote would be left with nothing.
                    onClick = { if (!isAdded) onAdd(hit) },
                    modifier =
                        Modifier
                            .width(100.dp)
                            .remembered(isAdd = true),
                    icon = if (isAdded) Icons.Filled.Check else Icons.Filled.Add,
                    iconTint = if (isAdded) AddedGreen else TvButtonStyle.Normal.content,
                    description = stringResource(if (isAdded) R.string.lists_named_added else R.string.lists_add_named, hit.title),
                )
            }
        }
    }
    val onServerTitle = stringResource(R.string.lists_on_your_server)
    val notOnServerTitle = stringResource(R.string.lists_not_on_server)
    CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusProperties { onEnter = { target.requestFocus() } }
                .focusGroup(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 13.dp, bottom = TvMargins.Vertical),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            group(onServerTitle, result.onServer)
            group(notOnServerTitle, result.notOnServer)
        }
    }
}

private val AddedGreen = Color(0xFF9FDCB2)

@Composable
private fun Hit(
    hit: WatchlistSearchHit,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    Row(
        modifier
            .tvRowHighlight(interaction.isHighlighted())
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .padding(6.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        val width = 38.dp
        // On the server: its own picture, which the search doesn't always name.
        val poster = hit.itemId?.let { LocalImageUrls.current.url(ImageRef(it, "Primary", null), rememberImageWidth(width)) }
        AsyncImage(
            model = poster ?: hit.posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(width, 57.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.3f)),
        )
        Column {
            Text(
                hit.title,
                fontSize = 15.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                WatchlistV2.hitFacts(hit).map { it.words().asString() }.joinToString(" · "),
                color = SashimiTextSecondary,
                fontSize = 13.sp,
            )
        }
    }
}

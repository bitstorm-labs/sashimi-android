package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.SharedList
import dev.bitstorm.sashimi.ui.lists.ListsUiState
import dev.bitstorm.sashimi.ui.lists.ListsViewModel
import dev.bitstorm.sashimi.ui.lists.PosterStackCover
import dev.bitstorm.sashimi.ui.lists.StackPoster
import dev.bitstorm.sashimi.ui.lists.WatchlistSlot
import dev.bitstorm.sashimi.ui.lists.listMeta
import dev.bitstorm.sashimi.ui.lists.listStackPosters
import dev.bitstorm.sashimi.ui.lists.onlyWhileShown
import dev.bitstorm.sashimi.ui.lists.stackPosterWidth
import dev.bitstorm.sashimi.ui.lists.watchlistMeta
import dev.bitstorm.sashimi.ui.lists.watchlistStackPosters
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.detail.CouldNotLoad
import dev.bitstorm.sashimi.ui.tv.focus.TvBringIntoViewSpec
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvLostFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvNoBringIntoView
import dev.bitstorm.sashimi.ui.tv.focus.TvRow
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusRing
import dev.bitstorm.sashimi.ui.util.asString

/** The Lists page on a TV: the phone's view model, with a layout for a remote. */
@Composable
fun TvListsScreen(
    onOpenList: (listId: String) -> Unit,
    onOpenWatchlist: () -> Unit,
) {
    val vm: ListsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    TvToasts(vm.messages)
    LifecycleResumeEffect(vm) {
        vm.onScreenResumed()
        onPauseOrDispose { vm.onScreenPaused() }
    }
    val openNew = onlyWhileShown(onOpenList)
    TvLists(state, onOpenList, onOpenWatchlist, onCreate = { name, isPublic -> vm.create(name, isPublic, openNew) }, onRetry = vm::load)
}

private enum class Shelf { MINE, OTHERS }

/** A card in "Your lists". */
private sealed interface Tile {
    val key: String

    class Titles(
        val slot: WatchlistSlot,
    ) : Tile {
        override val key = "watchlist"
    }

    class Shared(
        val list: SharedList,
    ) : Tile {
        override val key get() = "list ${list.id}"
    }

    data object New : Tile {
        override val key = "new"
    }
}

/** Your lists in one row, everyone's public ones in another, over plain state. */
@Composable
internal fun TvLists(
    state: ListsUiState,
    onOpenList: (listId: String) -> Unit,
    onOpenWatchlist: () -> Unit,
    onCreate: (name: String, isPublic: Boolean) -> Unit,
    onRetry: () -> Unit,
) = Box(Modifier.fillMaxSize().background(SashimiBackground)) {
    val error = state.error?.asString()
    // A refresh that fails keeps what is already on the page.
    val hasLists = state.watchlist != null || state.mine.isNotEmpty() || state.others.isNotEmpty()
    if (state.isLoading || (error != null && !hasLists)) {
        val middle = Modifier.align(Alignment.Center)
        if (error != null) CouldNotLoad(error, onRetry, middle) else CircularProgressIndicator(middle, color = SashimiAccent)
        return@Box
    }
    var isNaming by rememberSaveable { mutableStateOf(false) }
    var inUse by rememberSaveable { mutableStateOf(Shelf.MINE) }
    var hasFocus by remember { mutableStateOf(false) }
    val mine = remember { FocusRequester() }
    val others = remember { FocusRequester() }
    val page = if (inUse == Shelf.OTHERS && state.others.isNotEmpty()) others else mine
    TvFirstFocus(page)
    TvLostFocus(page, { hasFocus }, isPaused = isNaming)

    val scroll = rememberScrollState()
    LaunchedEffect(page, scroll.maxValue) { scroll.animateScrollTo(if (page == others) scroll.maxValue else 0) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides TvNoBringIntoView) {
        Column(
            Modifier
                .fillMaxSize()
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties { onEnter = { page.requestFocus() } }
                .focusGroup()
                .verticalScroll(scroll)
                .padding(top = 33.dp, bottom = TvMargins.Vertical),
        ) {
            Text(
                stringResource(R.string.lists_page_title),
                Modifier.padding(start = PageStart),
                fontSize = 26.sp,
                lineHeight = 31.sp,
                fontWeight = FontWeight.Bold,
            )
            ShelfTitle(stringResource(R.string.lists_yours))
            val tiles = listOfNotNull(state.watchlist?.let(Tile::Titles)) + state.mine.map(Tile::Shared) + Tile.New
            TvShelf(tiles, { it.key }, mine, Modifier.onFocusChanged { if (it.hasFocus) inUse = Shelf.MINE }) { tile, modifier ->
                when (tile) {
                    is Tile.Titles -> {
                        val posters = watchlistStackPosters(tile.slot, stackPosterWidth(CoverWidth))
                        TvListCard(
                            stringResource(R.string.lists_watchlist),
                            watchlistMeta(tile.slot),
                            posters,
                            Icons.Filled.Bookmark,
                            onOpenWatchlist,
                            modifier,
                        )
                    }
                    is Tile.Shared -> TvListCard(tile.list, tile.list.id in state.subscribed, onOpenList, modifier)
                    Tile.New -> NewCard({ isNaming = true }, modifier)
                }
            }
            ShelfTitle(stringResource(R.string.lists_from_others))
            if (state.others.isEmpty()) {
                Text(
                    stringResource(R.string.lists_none_shared),
                    Modifier.padding(start = PageStart, top = 6.dp),
                    color = SashimiTextTertiary,
                    fontSize = 14.sp,
                )
            } else {
                TvShelf(
                    state.others,
                    { it.id },
                    others,
                    Modifier.onFocusChanged { if (it.hasFocus) inUse = Shelf.OTHERS },
                ) { list, modifier ->
                    TvListCard(list, list.id in state.subscribed, onOpenList, modifier)
                }
            }
        }
    }
    if (isNaming) {
        TvListNamePanel(
            title = stringResource(R.string.lists_new_list),
            confirmLabel = stringResource(R.string.lists_create),
            onDismiss = { isNaming = false },
            onDone = { name, isPublic ->
                isNaming = false
                onCreate(name, isPublic)
            },
        )
    }
}

private val CoverWidth = 150.dp
private val CardPadding = 8.dp

@Composable
private fun ShelfTitle(text: String) =
    Text(text, Modifier.padding(start = PageStart, top = 14.dp), fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)

/** A row of cards whose own padding is outside the page's margin, so the covers line up with the titles. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun <T> TvShelf(
    items: List<T>,
    key: (T) -> String,
    focusRequester: FocusRequester,
    modifier: Modifier,
    card: @Composable (item: T, modifier: Modifier) -> Unit,
) = CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
    TvRow(
        items = items,
        key = key,
        modifier = modifier,
        focusRequester = focusRequester,
        contentPadding = PaddingValues(start = PageStart - CardPadding, end = TvMargins.Side, top = 6.dp, bottom = 4.dp),
        spacing = 6.dp,
        card = card,
    )
}

@Composable
private fun TvListCard(
    list: SharedList,
    isSubscribed: Boolean,
    onOpen: (listId: String) -> Unit,
    modifier: Modifier,
) = TvListCard(
    name = list.name,
    meta = if (isSubscribed) stringResource(R.string.lists_meta_subscribed, listMeta(list)) else listMeta(list),
    posters = listStackPosters(list, stackPosterWidth(CoverWidth)),
    placeholder = Icons.AutoMirrored.Filled.PlaylistPlay,
    onClick = { onOpen(list.id) },
    modifier = modifier,
)

/** The phone's cover, a stack of posters that fans out under focus, with a ring round the whole card. */
@Composable
private fun TvListCard(
    name: String,
    meta: String,
    posters: List<StackPoster>,
    placeholder: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier,
) = CardFrame(onClick, modifier) { isHighlighted ->
    PosterStackCover(posters, CoverWidth, fanned = isHighlighted, placeholder = placeholder)
    Text(
        name,
        Modifier.padding(top = 6.dp),
        fontSize = 14.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Text(meta, color = SashimiTextSecondary, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun NewCard(
    onClick: () -> Unit,
    modifier: Modifier,
) = CardFrame(onClick, modifier) {
    Column(
        Modifier.size(stackPosterWidth(CoverWidth), stackPosterWidth(CoverWidth) * 1.5f).background(SashimiCard, RoundedCornerShape(6.dp)),
        Arrangement.Center,
        Alignment.CenterHorizontally,
    ) { Icon(Icons.Filled.Add, contentDescription = null, Modifier.size(28.dp), tint = SashimiTextSecondary) }
    Text(
        stringResource(R.string.lists_new_list),
        // Level with the names beside it.
        Modifier.padding(top = 6.dp + stackPosterWidth(CoverWidth) * 1.5f * 0.12f),
        fontSize = 14.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun CardFrame(
    onClick: () -> Unit,
    modifier: Modifier,
    content: @Composable ColumnScope.(isHighlighted: Boolean) -> Unit,
) {
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    Column(
        modifier
            .tvFocusRing(highlighted, RoundedCornerShape(10.dp))
            .background(if (highlighted) SashimiAccent.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(10.dp))
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .padding(CardPadding)
            .width(CoverWidth),
    ) { content(highlighted) }
}

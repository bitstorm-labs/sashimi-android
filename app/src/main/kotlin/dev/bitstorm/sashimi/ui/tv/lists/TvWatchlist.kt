package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.SharedLists
import dev.bitstorm.sashimi.core.lists.Watchlist
import dev.bitstorm.sashimi.core.lists.WatchlistEntry
import dev.bitstorm.sashimi.core.lists.WatchlistTap
import dev.bitstorm.sashimi.core.lists.WatchlistTitleDetails
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.ui.lists.NotOnServerFilter
import dev.bitstorm.sashimi.ui.lists.WatchlistUiState
import dev.bitstorm.sashimi.ui.lists.WatchlistViewModel
import dev.bitstorm.sashimi.ui.lists.labelRes
import dev.bitstorm.sashimi.ui.lists.titleCount
import dev.bitstorm.sashimi.ui.lists.watchlistSpotlight
import dev.bitstorm.sashimi.ui.requests.labelRes
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.components.PosterSize
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.tv.components.TvPosterCard
import dev.bitstorm.sashimi.ui.tv.components.TvPosterTitle
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import dev.bitstorm.sashimi.ui.tv.components.rememberTvItemMenu
import dev.bitstorm.sashimi.ui.tv.detail.CouldNotLoad
import dev.bitstorm.sashimi.ui.tv.detail.MORE_KEY
import dev.bitstorm.sashimi.ui.tv.detail.PLAY_KEY
import dev.bitstorm.sashimi.ui.tv.detail.TvDetailButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth
import kotlinx.coroutines.flow.Flow

/** The Watchlist on a TV: the phone's view model, with a layout for a remote. */
@Composable
fun TvWatchlistScreen(
    onOpenDetail: (itemId: String) -> Unit,
    onOpenTitle: (WatchlistTitleRef) -> Unit,
    onPlay: (itemId: String, fromBeginning: Boolean) -> Unit,
    onAdd: () -> Unit,
) {
    val vm: WatchlistViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val selected by vm.spotlight.selected.collectAsStateWithLifecycle()
    val loaded by vm.spotlight.loaded.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val canAdd by vm.canAdd.collectAsStateWithLifecycle()
    val itemMenu = rememberTvItemMenu(onPlay = onPlay, onChanged = { vm.load() })
    TvToasts(vm.messages)
    LifecycleResumeEffect(vm) {
        vm.onScreenResumed()
        onPauseOrDispose { vm.onScreenPaused() }
    }
    TvWatchlist(
        state = state,
        spotlit = TvSpotlit(selected, loaded, missing),
        canAdd = canAdd,
        actions =
            TvWatchlistActions(
                onSelect = { vm.select(it, afterMillis = STAYED_MILLIS) },
                onOpen = { entry ->
                    when (val tap = Watchlist.tapAction(entry)) {
                        is WatchlistTap.Open -> onOpenDetail(tap.itemId)
                        is WatchlistTap.Details -> onOpenTitle(tap.ref)
                    }
                },
                onPlay = { item -> vm.play(item) { onPlay(it, false) } },
                onAdd = onAdd,
                onAvailableOnly = vm::setAvailableOnly,
                onShuffle = { vm.shuffleTarget()?.let(onOpenDetail) },
                onRemove = vm::remove,
                onRetry = vm::load,
                onDismissCard = vm::dismissCard,
                onDisconnect = vm::disconnect,
                itemRows = { itemMenu(it, null) },
            ),
    )
}

private const val AVAILABLE_KEY = "AVAILABLE"

/** A held arrow passes a poster well within this; somebody who stops to look waits no longer than it. */
internal const val STAYED_MILLIS = 250L

/** What a view model has to say, in passing: what went wrong, nearly always. */
@Composable
internal fun TvToasts(messages: Flow<UiText>) {
    val context = LocalContext.current
    LaunchedEffect(messages) { messages.collect { TvToast.show(context, it.resolve(context.resources), isFailure = true) } }
}

/** The title in the spotlight, and what has been found out about the ones looked at. */
internal data class TvSpotlit(
    val key: String? = null,
    /** By library id. */
    val items: Map<String, BaseItemDto> = emptyMap(),
    /** Of titles the server doesn't have, by entry id. */
    val missing: Map<String, WatchlistTitleDetails> = emptyMap(),
)

/** What the page can do, so it can be tested without a server. */
internal class TvWatchlistActions(
    val onSelect: (WatchlistEntry) -> Unit = {},
    val onOpen: (WatchlistEntry) -> Unit = {},
    val onPlay: (BaseItemDto) -> Unit = {},
    val onAdd: () -> Unit = {},
    val onAvailableOnly: (Boolean) -> Unit = {},
    val onShuffle: () -> Unit = {},
    val onRemove: (WatchlistEntry) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onDismissCard: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val itemRows: (BaseItemDto) -> List<TvMenuRow> = { emptyList() },
)

@Composable
internal fun TvWatchlist(
    state: WatchlistUiState,
    spotlit: TvSpotlit,
    canAdd: Boolean,
    actions: TvWatchlistActions,
    plexCode: @Composable (onDone: () -> Unit) -> Unit = { TvPlexCode(it) },
) = Box(Modifier.fillMaxSize().background(SashimiBackground)) {
    val view = state.view
    if (view == null) {
        when {
            state.gone ->
                Text(
                    stringResource(R.string.lists_watchlist_gone),
                    Modifier.align(Alignment.Center),
                    SashimiTextSecondary,
                    fontSize = 16.sp,
                )
            state.isLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = SashimiAccent)
            else ->
                CouldNotLoad(
                    state.error?.asString() ?: stringResource(R.string.lists_watchlist_load_failed),
                    actions.onRetry,
                    Modifier.align(Alignment.Center),
                )
        }
        return@Box
    }
    // Saved: the code is still good if Android recreates the app behind it.
    var isConnecting by rememberSaveable { mutableStateOf(false) }
    val availableFocus = remember { FocusRequester() }
    var asksToDisconnect by remember { mutableStateOf(false) }

    fun item(entry: WatchlistEntry): BaseItemDto? = entry.itemId?.let { id -> state.items[SharedLists.normalizeId(id)] }

    val filter = state.filter
    val selected = filter.shown.firstOrNull { it.id == spotlit.key }
    val selectedItem = selected?.let { entry -> spotlit.items[entry.itemId] ?: item(entry) }
    val images = LocalImageUrls.current
    val imageWidth = rememberImageWidth(LocalConfiguration.current.screenWidthDp.dp)
    // Resolved here: the menu's rows are built by a plain function, at the press.
    val resources = LocalContext.current.resources

    fun tag(entry: WatchlistEntry): String? = Watchlist.tag(entry, state.badges[entry.id])?.let { resources.getString(it.labelRes) }

    fun moreRows(): List<TvMenuRow> =
        listOfNotNull(
            TvMenuRow(resources.getString(R.string.lists_connect_plex), Icons.Filled.Link) { isConnecting = true }.takeIf {
                view.plex ==
                    null
            },
            TvMenuRow(resources.getString(R.string.lists_reconnect_plex), Icons.Filled.Link) { isConnecting = true }.takeIf {
                view.plex?.needsReconnect ==
                    true
            },
            TvMenuRow(resources.getString(R.string.lists_disconnect_plex), Icons.Filled.LinkOff) { asksToDisconnect = true }.takeIf {
                view.plex !=
                    null
            },
            selected?.let {
                TvMenuRow(
                    resources.getString(R.string.lists_remove_named, it.title),
                    Icons.Filled.Delete,
                    startsGroup = true,
                ) { actions.onRemove(it) }
            },
        )
    TvSpotlight(
        overline = stringResource(R.string.lists_two_facts, stringResource(R.string.lists_watchlist), titleCount(filter)),
        note =
            when {
                view.plex == null -> stringResource(R.string.lists_private_explained)
                view.plex?.needsReconnect == true -> stringResource(R.string.lists_plex_stopped)
                else -> stringResource(R.string.lists_private_synced)
            },
        entries = filter.shown,
        choice = state.availableOnly,
        key = { it.id },
        title = { it.title },
        selectedKey = spotlit.key,
        spotlight =
            selected?.let { watchlistSpotlight(it, selectedItem, spotlit.missing[it.id], tag(it), images, imageWidth) },
        emptyText =
            stringResource(
                when {
                    filter.hidesAll -> R.string.lists_nothing_available
                    canAdd -> R.string.lists_nothing_here_add
                    else -> R.string.lists_nothing_here
                },
            ),
        buttons =
            listOfNotNull(
                selectedItem?.let {
                    TvDetailButton(
                        PLAY_KEY,
                        stringResource(R.string.common_play),
                        Icons.Filled.PlayArrow,
                    ) { actions.onPlay(it) }
                },
                selected?.let {
                    TvDetailButton(
                        "DETAILS",
                        stringResource(R.string.lists_details),
                        Icons.Outlined.Info,
                    ) { actions.onOpen(it) }
                },
                TvDetailButton(
                    AVAILABLE_KEY,
                    stringResource(if (state.availableOnly) R.string.lists_show_all else R.string.lists_available_only),
                    Icons.Filled.FilterList,
                    isOn = state.availableOnly,
                    whenEmpty = availableFocus,
                ) { actions.onAvailableOnly(!state.availableOnly) }.takeIf { filter.isOffered },
                TvDetailButton("ADD", stringResource(R.string.common_add), Icons.Filled.Add, onClick = actions.onAdd).takeIf { canAdd },
                TvDetailButton("SHUFFLE", stringResource(R.string.common_shuffle), Icons.Filled.Shuffle, onClick = actions.onShuffle)
                    .takeIf { filter.shown.any { it.itemId != null } },
                TvDetailButton(MORE_KEY, stringResource(R.string.common_more), Icons.Filled.MoreVert) {},
            ),
        actions =
            TvSpotlightActions(
                onSelect = actions.onSelect,
                onOpen = actions.onOpen,
                moreRows = ::moreRows,
                menuRows = { entry ->
                    val rows = item(entry)?.let(actions.itemRows).orEmpty()
                    rows +
                        TvMenuRow(
                            resources.getString(R.string.lists_remove_from_watchlist),
                            Icons.Filled.Delete,
                            startsGroup = rows.isNotEmpty(),
                        ) {
                            actions.onRemove(entry)
                        }
                },
            ),
        card =
            if (Watchlist.showsCard(view)) {
                { focus -> PlexCard(focus, onConnect = { isConnecting = true }, onNotNow = actions.onDismissCard) }
            } else {
                null
            },
        isCovered = isConnecting || asksToDisconnect,
    ) { entry, isHeld, onClick, onLongClick, modifier ->
        val item = item(entry)
        if (item != null) {
            TvPosterCard(TvCardItem(item), onClick, modifier, onLongClick, isHeld)
        } else {
            TvEntryCard(entry, tag(entry), onClick, modifier, onLongClick, isHeld)
        }
    }
    if (isConnecting) plexCode { isConnecting = false }
    if (asksToDisconnect) {
        TvDialog(
            title = stringResource(R.string.lists_disconnect_question),
            text = stringResource(R.string.lists_disconnect_explained),
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = { asksToDisconnect = false },
            confirmLabel = stringResource(R.string.lists_disconnect),
            onConfirm = {
                asksToDisconnect = false
                actions.onDisconnect()
            },
        )
    }
}

/** "Use Plex too?", until it is linked or turned down. */
@Composable
private fun PlexCard(
    focusRequester: FocusRequester,
    onConnect: () -> Unit,
    onNotNow: () -> Unit,
) = Column(
    Modifier
        .background(SashimiCard.copy(alpha = 0.92f), RoundedCornerShape(10.dp))
        .padding(14.dp),
    Arrangement.spacedBy(6.dp),
) {
    Text(stringResource(R.string.lists_use_plex_too), fontSize = 16.sp, fontWeight = FontWeight.Bold)
    Text(
        stringResource(R.string.lists_use_plex_explained),
        color = SashimiTextSecondary,
        fontSize = 13.sp,
        lineHeight = 17.sp,
    )
    Row(Modifier.padding(top = 5.dp), Arrangement.spacedBy(10.dp)) {
        TvButton(
            stringResource(R.string.lists_connect_plex),
            onConnect,
            Modifier.focusRequester(focusRequester),
            style = TvButtonStyle.Prominent,
        )
        TvButton(stringResource(R.string.lists_not_now_title), onNotNow, style = TvButtonStyle.OnCard)
    }
}

/** A title without its library item: the server doesn't have it, or hasn't answered yet. */
@Composable
internal fun TvEntryCard(
    entry: WatchlistEntry,
    tag: String?,
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: () -> Unit,
    isHeld: Boolean,
) = TvCard(
    onClick = onClick,
    artSize = PosterSize,
    modifier = modifier,
    onLongClick = onLongClick,
    onLongClickLabel = stringResource(R.string.lists_more_options),
    isHeld = isHeld,
    art = {
        if (entry.posterUrl != null) {
            AsyncImage(
                model = entry.posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                colorFilter = if (entry.itemId == null) NotOnServerFilter else null,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                if (entry.isSeries) Icons.Filled.Tv else Icons.Filled.Movie,
                contentDescription = null,
                Modifier.align(Alignment.Center).size(32.dp),
                tint = SashimiTextTertiary,
            )
        }
        if (tag != null) {
            Text(
                tag,
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.5.dp)
                    .background(Color(0xD9121118), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.5.dp),
                fontSize = 11.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    },
    caption = { TvPosterTitle(entry.title) },
)

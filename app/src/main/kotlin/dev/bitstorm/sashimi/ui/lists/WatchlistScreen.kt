package dev.bitstorm.sashimi.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.ListSpotlight
import dev.bitstorm.sashimi.core.lists.SharedLists
import dev.bitstorm.sashimi.core.lists.Watchlist
import dev.bitstorm.sashimi.core.lists.WatchlistEntry
import dev.bitstorm.sashimi.core.lists.WatchlistFilter
import dev.bitstorm.sashimi.core.lists.WatchlistRequest
import dev.bitstorm.sashimi.core.lists.WatchlistTap
import dev.bitstorm.sashimi.core.lists.WatchlistTitleDetails
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.core.lists.WatchlistView
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.components.PosterCard
import dev.bitstorm.sashimi.ui.requests.color
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.ImageUrls
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

/**
 * The Watchlist (watchlist design, 2026-11-09): laid out like a list's page.
 * On-server titles are ordinary posters; missing ones are dimmed and tagged
 * Not on server / Requested, and open their title page (v2 §3). ＋ Add
 * searches for titles to add (plugin 0.3.0). It can't be renamed,
 * deleted or shared. Plex: a "Use Plex too?" card until linked or dismissed,
 * then a synced line, with Connect / Disconnect / Reconnect in the ⋯ menu.
 */
@Composable
fun WatchlistScreen(
    isCompact: Boolean,
    /** Null when it is a primary destination (side menu, phone bar): no Back arrow. */
    onBack: (() -> Unit)?,
    onOpenDetail: (String) -> Unit,
    onPlay: (String) -> Unit,
    onOpenSeerrTarget: (SeerrTarget) -> Unit,
    onOpenRequestsSettings: () -> Unit,
    onOpenTitle: (WatchlistTitleRef) -> Unit,
    onAdd: () -> Unit,
    vm: WatchlistViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var removing by remember { mutableStateOf(false) }
    // Saved: Connect Plex comes back if Android kills the app behind Plex's page.
    var connecting by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        vm.onScreenResumed()
        onPauseOrDispose { vm.onScreenPaused() }
    }
    val context = LocalContext.current
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it.resolve(context.resources)) } }

    val onTap: (WatchlistEntry) -> Unit = { entry ->
        when (val tap = Watchlist.tapAction(entry)) {
            is WatchlistTap.Open -> onOpenDetail(tap.itemId)
            is WatchlistTap.Details -> onOpenTitle(tap.ref)
        }
    }

    Scaffold(
        topBar = { BackTopBar(title = "", onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val view = state.view
            when {
                state.gone -> CenteredMessage(stringResource(R.string.lists_watchlist_gone))
                view == null && state.isLoading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                view == null ->
                    CannotLoad(state.error?.asString() ?: stringResource(R.string.lists_watchlist_load_failed), vm::load)
                removing -> RemoveTitles(state, isCompact, vm, onDone = { removing = false })
                else ->
                    WatchlistGrid(
                        view = view,
                        state = state,
                        isCompact = isCompact,
                        vm = vm,
                        onTap = onTap,
                        onOpenDetail = onOpenDetail,
                        onPlay = onPlay,
                        onOpenSeerrTarget = onOpenSeerrTarget,
                        onOpenRequestsSettings = onOpenRequestsSettings,
                        onOpenTitle = onOpenTitle,
                        onAdd = onAdd,
                        onConnect = { connecting = true },
                        onRemove = { removing = true },
                    )
            }
        }
    }

    if (connecting) {
        ConnectPlexDialog(
            onDismiss = { connecting = false },
            // The linker's change signal reloads the Watchlist.
            onLinked = { connecting = false },
        )
    }
}

@Composable
private fun CenteredMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(text, color = SashimiTextTertiary, textAlign = TextAlign.Center) }
}

@Composable
private fun WatchlistGrid(
    view: WatchlistView,
    state: WatchlistUiState,
    isCompact: Boolean,
    vm: WatchlistViewModel,
    onTap: (WatchlistEntry) -> Unit,
    onOpenDetail: (String) -> Unit,
    onPlay: (String) -> Unit,
    onOpenSeerrTarget: (SeerrTarget) -> Unit,
    onOpenRequestsSettings: () -> Unit,
    onOpenTitle: (WatchlistTitleRef) -> Unit,
    onAdd: () -> Unit,
    onConnect: () -> Unit,
    onRemove: () -> Unit,
) {
    val canAdd by vm.canAdd.collectAsStateWithLifecycle()
    val selectedKey by vm.spotlight.selected.collectAsStateWithLifecycle()
    val loaded by vm.spotlight.loaded.collectAsStateWithLifecycle()
    val missing by vm.missing.collectAsStateWithLifecycle()
    val images = LocalImageUrls.current
    val filter = state.filter
    val selected = filter.shown.firstOrNull { it.id == selectedKey }
    // The full item once it arrives, else the outline the page already has.
    val selectedItem = selected?.itemId?.let { loaded[it] ?: state.items[SharedLists.normalizeId(it)] }
    val imageWidth = rememberImageWidth(LocalConfiguration.current.screenWidthDp.dp)
    SpotlightPage(
        isCompact = isCompact,
        overline = stringResource(R.string.lists_two_facts, stringResource(R.string.lists_watchlist), titleCount(filter)),
        entries = filter.shown,
        key = { it.id },
        selectedKey = selectedKey,
        spotlight =
            selected?.let { entry ->
                val tag = Watchlist.tag(entry, state.badges[entry.id])?.let { stringResource(it.labelRes) }
                watchlistSpotlight(entry, selectedItem, missing[entry.id], tag, images, imageWidth)
            },
        onSelect = { key -> filter.shown.firstOrNull { it.id == key }?.let { vm.select(it) } },
        onOpen = onTap,
        emptyText =
            stringResource(
                when {
                    filter.hidesAll -> R.string.lists_nothing_available
                    canAdd -> R.string.lists_watchlist_empty_can_add
                    else -> R.string.lists_empty_own
                },
            ),
        actions = {
            selected?.let { entry ->
                SpotlightActions(entry, selectedItem, vm, onOpenDetail, onPlay, onOpenSeerrTarget, onOpenRequestsSettings, onOpenTitle)
            }
        },
        listControls = { Header(view, filter, vm, canAdd, onOpenDetail, onAdd, onConnect, onRemove) },
        extras = {
            if (Watchlist.showsCard(view)) PlexCard(onConnect = onConnect, onNotNow = vm::dismissCard)
        },
        picker = { if (filter.isOffered) AvailablePicker(state.availableOnly, vm::setAvailableOnly) },
    ) { entry, width ->
        val item = entry.itemId?.let { state.items[SharedLists.normalizeId(it)] }
        if (item != null) {
            PosterCard(item = item, width = width)
        } else {
            MissingTile(entry, Watchlist.tag(entry, state.badges[entry.id]), width)
        }
    }
}

/** What the spotlight says about [entry]: its library item, or for a title the server doesn't have, the provider's [details]. */
internal fun watchlistSpotlight(
    entry: WatchlistEntry,
    item: BaseItemDto?,
    details: WatchlistTitleDetails?,
    tag: String?,
    images: ImageUrlBuilder,
    imageWidth: Int,
): SpotlightContent {
    if (item != null) return itemSpotlight(item, images, imageWidth)
    if (entry.itemId != null) return SpotlightContent(ListSpotlight.info(entry), backdrop = null, poster = entry.posterUrl, tag = tag)
    // Not on the server: the provider's backdrop once Details answers, else the poster, dimmed.
    val spot = ListSpotlight.missing(entry, details)
    return SpotlightContent(spot.info, spot.backdrop, spot.poster, spot.dimmed, tag)
}

internal fun itemSpotlight(
    item: BaseItemDto,
    images: ImageUrlBuilder,
    imageWidth: Int,
) = SpotlightContent(
    info = ListSpotlight.info(item),
    backdrop = images.detailBackdrop(item, isYouTubeSeries = false, widthPx = imageWidth),
    poster = images.cardPoster(item, imageWidth),
)

/** Play and Details for a title on the server; Request or Sign in to Requests for one that isn't. */
@Composable
private fun SpotlightActions(
    entry: WatchlistEntry,
    item: BaseItemDto?,
    vm: WatchlistViewModel,
    onOpenDetail: (String) -> Unit,
    onPlay: (String) -> Unit,
    onOpenSeerrTarget: (SeerrTarget) -> Unit,
    onOpenRequestsSettings: () -> Unit,
    onOpenTitle: (WatchlistTitleRef) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (item != null) {
            Button(onClick = { vm.play(item, onPlay) }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.common_play), modifier = Modifier.padding(start = 4.dp))
            }
            FilledTonalButton(onClick = { onOpenDetail(item.id) }) {
                Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.lists_details), modifier = Modifier.padding(start = 4.dp))
            }
            return@FlowRow
        }
        val ref = WatchlistTitleRef.of(entry)
        when (val request = Watchlist.requestAction(ref, ServiceLocator.seerr.isActive)) {
            is WatchlistRequest.Seerr ->
                Button(
                    onClick = { onOpenSeerrTarget(request.target) },
                ) { Text(stringResource(R.string.requests_request)) }
            WatchlistRequest.SignIn ->
                Button(
                    onClick = onOpenRequestsSettings,
                ) { Text(stringResource(R.string.requests_sign_in_to_requests)) }
            WatchlistRequest.Unavailable -> Unit
        }
        FilledTonalButton(onClick = { onOpenTitle(ref) }) {
            Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.lists_details), modifier = Modifier.padding(start = 4.dp))
        }
    }
}

/** The Watchlist's own line and buttons, under the spotlight: private, the Plex line, Shuffle, ⋯. */
@Composable
private fun Header(
    view: WatchlistView,
    filter: WatchlistFilter,
    vm: WatchlistViewModel,
    canAdd: Boolean,
    onOpenDetail: (String) -> Unit,
    onAdd: () -> Unit,
    onConnect: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.lists_watchlist_private_yours), color = SashimiTextTertiary, fontSize = 13.sp)
        view.plex?.let { link ->
            if (link.needsReconnect) {
                Text(stringResource(R.string.lists_plex_stopped), color = SeerrBadge.PENDING.color(), fontSize = 14.sp)
            } else {
                Text(stringResource(R.string.lists_plex_synced), color = SashimiTextSecondary, fontSize = 14.sp)
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (canAdd) {
                OutlinedButton(onClick = onAdd) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.common_add), modifier = Modifier.padding(start = 4.dp))
                }
            }
            if (filter.shown.any { it.itemId != null }) {
                OutlinedButton(onClick = { vm.shuffleTarget()?.let(onOpenDetail) }) {
                    Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.common_shuffle), modifier = Modifier.padding(start = 4.dp))
                }
            }
            WatchlistMenu(view, filter, vm, onConnect, onRemove)
        }
    }
}

/** All the titles, or only those on the server. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AvailablePicker(
    availableOnly: Boolean,
    onChange: (Boolean) -> Unit,
) = SingleChoiceSegmentedButtonRow {
    val choices = listOf(false to R.string.lists_filter_all, true to R.string.lists_filter_available)
    choices.forEachIndexed { index, (value, label) ->
        SegmentedButton(
            selected = value == availableOnly,
            onClick = { onChange(value) },
            shape = SegmentedButtonDefaults.itemShape(index, choices.size),
        ) { Text(stringResource(label)) }
    }
}

@Composable
private fun WatchlistMenu(
    view: WatchlistView,
    filter: WatchlistFilter,
    vm: WatchlistViewModel,
    onConnect: () -> Unit,
    onRemove: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.common_more)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val link = view.plex
            if (link == null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.lists_connect_plex)) }, onClick = {
                    open = false
                    onConnect()
                })
            } else {
                if (link.needsReconnect) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.lists_reconnect_plex)) }, onClick = {
                        open = false
                        onConnect()
                    })
                }
                DropdownMenuItem(text = { Text(stringResource(R.string.lists_disconnect_plex)) }, onClick = {
                    open = false
                    confirmDisconnect = true
                })
            }
            if (filter.shown.isNotEmpty()) {
                DropdownMenuItem(text = { Text(stringResource(R.string.lists_remove_a_title)) }, onClick = {
                    open = false
                    onRemove()
                })
            }
        }
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(stringResource(R.string.lists_disconnect_question)) },
            text = { Text(stringResource(R.string.lists_disconnect_explained)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    vm.disconnect()
                }) { Text(stringResource(R.string.lists_disconnect)) }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/** "Use Plex too?" (the mockup's card). */
@Composable
private fun PlexCard(
    onConnect: () -> Unit,
    onNotNow: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SashimiCard)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.lists_use_plex_too), color = SashimiTextPrimary, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text(stringResource(R.string.lists_use_plex_explained), color = SashimiTextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onConnect) { Text(stringResource(R.string.lists_connect_plex)) }
            TextButton(onClick = onNotNow) { Text(stringResource(R.string.common_not_now)) }
        }
    }
}

/** A title the server doesn't have: its poster dimmed (or its name), with the tag bottom-left. */
@Composable
private fun MissingTile(
    entry: WatchlistEntry,
    tag: dev.bitstorm.sashimi.core.lists.WatchlistTag?,
    width: Dp,
) {
    Column(Modifier.width(width)) {
        Box(Modifier.width(width).aspectRatio(2f / 3f)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SashimiCard),
                Alignment.Center,
            ) {
                if (entry.posterUrl != null) {
                    AsyncImage(
                        model = entry.posterUrl,
                        contentDescription = entry.title,
                        contentScale = ContentScale.Crop,
                        colorFilter = if (entry.itemId == null) NotOnServerFilter else null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        entry.title,
                        color = SashimiTextPrimary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            tag?.let {
                Text(
                    stringResource(it.labelRes),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier =
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xD9121118))
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                )
            }
        }
        Text(
            entry.title,
            color = SashimiTextTertiary,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Remove a Title, as rows (the lists' REMOVE layout): the titles the page shows. */
@Composable
private fun RemoveTitles(
    state: WatchlistUiState,
    isCompact: Boolean,
    vm: WatchlistViewModel,
    onDone: () -> Unit,
) {
    val sidePadding = if (isCompact) 16.dp else 48.dp
    LazyColumn(
        contentPadding = PaddingValues(horizontal = sidePadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.lists_remove_a_title),
                    color = SashimiTextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = onDone) { Text(stringResource(R.string.common_done)) }
            }
        }
        items(state.filter.shown, key = { it.id }) { entry ->
            val item = entry.itemId?.let { state.items[SharedLists.normalizeId(it)] }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SashimiCard)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = item?.let { ImageUrls.cardPoster(it, rememberImageWidth(40.dp)) } ?: entry.posterUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .width(40.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(4.dp))
                            .background(SashimiBackgroundTile),
                )
                Text(
                    entry.title,
                    color = SashimiTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { vm.remove(entry) }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_remove), tint = SashimiAccent)
                }
            }
        }
    }
}

private val SashimiBackgroundTile = Color(0xFF2A2833)

package dev.bitstorm.sashimi.ui.home

import android.content.res.Configuration
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.model.YouTubeLibrary
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.shuffle.HomeShuffle
import dev.bitstorm.sashimi.core.wrapped.rowYears
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.channels.ChannelsHomeRow
import dev.bitstorm.sashimi.ui.channels.KeepChannelsCurrent
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.components.ContextMenuBox
import dev.bitstorm.sashimi.ui.components.ContinueWatchingCard
import dev.bitstorm.sashimi.ui.components.PosterCard
import dev.bitstorm.sashimi.ui.components.ServerAddress
import dev.bitstorm.sashimi.ui.components.rememberServerAddresses
import dev.bitstorm.sashimi.ui.library.libraryIcon
import dev.bitstorm.sashimi.ui.lists.rowTitleWords
import dev.bitstorm.sashimi.ui.settings.originAmong
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.wrapped.WrappedHomeRow
import dev.bitstorm.sashimi.ui.wrapped.routeTo
import kotlinx.coroutines.launch

/**
 * Home tab. Configurable rows (Continue Watching + per-library Recently Added),
 * pull-to-refresh, and a title bar whose logo opens the server switcher. Port of
 * PhoneHomeView.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    session: SessionManager,
    onOpenDetail: (itemId: String, libraryName: String?) -> Unit,
    onOpenList: (listId: String) -> Unit,
    onSeeAll: (libraryId: String, libraryName: String, collectionType: String?) -> Unit,
    onAddServer: () -> Unit,
    onOpenSeerrTarget: (dev.bitstorm.sashimi.core.seerr.SeerrTarget) -> Unit,
    /** Opens the Wrapped story: null for the current year, else a past year already in memory. */
    onOpenWrapped: (year: Int?) -> Unit,
    onOpenChannel: (channelId: String) -> Unit,
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory())
    val requestsVm: dev.bitstorm.sashimi.ui.requests.HomeRequestsViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val rows by vm.shownRows.collectAsStateWithLifecycle()

    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (state.continueWatching.isEmpty()) vm.loadContent()
    }

    // Refresh Continue Watching when returning to Home (e.g. after playback
    // exit). The ViewModel skips the first resume, which coincides with the
    // initial load above (#186: a remembered flag reset on every return).
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        vm.onScreenResumed()
        requestsVm.load()
        onPauseOrDispose {}
    }

    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    val wrappedHomeRow = ServiceLocator.wrappedHomeRow
    val wrapped by ServiceLocator.wrapped.current.collectAsStateWithLifecycle()
    // Collected so "Hide Wrapped" recomposes. showsHomeRow is a pure read (the stored years load once
    // when the memory is built), so calling it here never writes state during composition.
    val dismissedWrappedYears by wrappedHomeRow.dismissedYears.collectAsStateWithLifecycle()
    val shownWrapped =
        remember(wrapped, dismissedWrappedYears) {
            wrapped?.takeIf { wrappedHomeRow.showsHomeRow(it) }
        }
    val context = LocalContext.current
    val resources = LocalResources.current
    // A past year's story is fetched before it opens, so a failure stays on Home as a toast.
    val openWrappedYear: (Int) -> Unit = { year ->
        scope.launch {
            ServiceLocator.wrapped
                .routeTo(year, shownWrapped?.year) {
                    Toast.makeText(context, resources.getString(R.string.home_wrapped_failed, year), Toast.LENGTH_SHORT).show()
                }?.let { onOpenWrapped(it.year) }
        }
    }

    KeepChannelsCurrent(rows)
    val channels by ServiceLocator.channels.cards.collectAsStateWithLifecycle()
    val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    androidx.compose.runtime.LaunchedEffect(vm) {
        vm.removals.collect { notice ->
            // A newer removal replaces the previous snackbar rather than queueing behind it.
            snackbar.currentSnackbarData?.dismiss()
            launch {
                when (notice) {
                    is RemovalNotice.Removed -> {
                        val result =
                            snackbar.showSnackbar(
                                message = resources.getString(R.string.home_removed_from_continue),
                                actionLabel = resources.getString(R.string.home_undo),
                                // Long: an Undo that vanishes in 4 s is easy to miss.
                                duration = SnackbarDuration.Long,
                            )
                        if (result == SnackbarResult.ActionPerformed) vm.undoRemoval(notice.receipt)
                    }
                    RemovalNotice.Failed -> snackbar.showSnackbar(resources.getString(R.string.home_remove_continue_failed))
                    RemovalNotice.UndoFailed -> snackbar.showSnackbar(resources.getString(R.string.home_restore_continue_failed))
                }
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            scope.launch {
                isRefreshing = true
                launch { ServiceLocator.wrapped.refresh(force = true) }
                launch { ServiceLocator.channels.load() }
                vm.refresh()
                isRefreshing = false
            }
        },
        modifier = modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(vertical = 12.dp),
        ) {
            item {
                HomeTopBar(session = session, onAddServer = onAddServer) {
                    val shuffleButton by ServiceLocator.appSettings.homeShuffleButton.collectAsStateWithLifecycle()
                    val shuffleLibraries by ServiceLocator.appSettings.homeShuffleLibraries.collectAsStateWithLifecycle()
                    if (shuffleButton.isShown(LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT)) {
                        val serverId by session.activeServerId.collectAsStateWithLifecycle()
                        HomeShuffleMenu(HomeShuffle.offered(state.libraries), HomeShuffle.chosen(shuffleLibraries, serverId)) { library ->
                            val say: (UiText) -> Unit = { Toast.makeText(context, it.resolve(resources), Toast.LENGTH_LONG).show() }
                            scope.launch {
                                vm
                                    .shuffleItem(library, ServiceLocator.appSettings.tvShuffleMode.value, say)
                                    ?.let { onOpenDetail(it.id, library.name) }
                            }
                        }
                    }
                }
            }

            // Pinned above every configurable row, Continue Watching included.
            shownWrapped?.let { shown ->
                item(key = "wrapped") {
                    WrappedHomeRow(
                        years = shown.rowYears,
                        onOpen = openWrappedYear,
                        // Keyed by the current year, as before: hides the whole row.
                        onHide = { wrappedHomeRow.dismiss(shown.year) },
                    )
                }
            }

            if (state.isLoading && state.continueWatching.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().height(300.dp), Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else {
                items(rows, key = { it.id }) { row ->
                    when (row.kind) {
                        HomeRowConfig.Kind.CONTINUE_WATCHING ->
                            if (state.continueWatching.isNotEmpty()) {
                                ContinueWatchingRow(
                                    items = state.continueWatching,
                                    libraryNames = state.continueWatchingLibraryNames,
                                    onOpenDetail = onOpenDetail,
                                    onRefresh = { vm.loadContent() },
                                    onRemove = vm::removeFromContinueWatching,
                                )
                            }
                        // Draws nothing without a Seerr account or anything waiting.
                        HomeRowConfig.Kind.REQUESTS ->
                            dev.bitstorm.sashimi.ui.requests
                                .SeerrHomeRow(vm = requestsVm, onOpenTarget = onOpenSeerrTarget)
                        HomeRowConfig.Kind.CHANNELS -> ChannelsHomeRow(channels, use24Hour, onOpenChannel, onOpenGuide)
                        HomeRowConfig.Kind.LISTS,
                        HomeRowConfig.Kind.DASHBOARD,
                        HomeRowConfig.Kind.WATCHLIST,
                        HomeRowConfig.Kind.SEARCH,
                        HomeRowConfig.Kind.DOWNLOADS,
                        -> Unit
                        HomeRowConfig.Kind.LIST ->
                            ListRow(vm = vm, listId = row.listId ?: return@items, onOpenList = onOpenList, onOpenDetail = onOpenDetail)
                        HomeRowConfig.Kind.LIBRARY ->
                            RecentlyAddedRow(
                                vm = vm,
                                libraryId = row.libraryId ?: return@items,
                                libraryName = row.libraryName ?: "",
                                collectionType = state.libraries.firstOrNull { it.id == row.libraryId }?.collectionType,
                                onOpenDetail = onOpenDetail,
                                onSeeAll = onSeeAll,
                            )
                    }
                }

                // A failure and an empty account look identical once every call
                // has degraded to an empty list, so say which one it is. Offer a
                // retry: pull-to-refresh works, but nothing told the user that.
                val homeError = state.error
                if (homeError != null && !state.isLoading) {
                    item {
                        CannotLoad(homeError.asString(), { vm.loadContent() }, Modifier.fillMaxWidth().height(300.dp))
                    }
                } else if (state.continueWatching.isEmpty() && state.libraries.isEmpty() && !state.isLoading) {
                    item {
                        Box(Modifier.fillMaxWidth().height(300.dp), Alignment.Center) {
                            Text(stringResource(R.string.home_nothing_started), color = SashimiTextTertiary)
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
internal fun HomeTopBar(
    session: SessionManager,
    onAddServer: () -> Unit,
    end: @Composable () -> Unit = {},
) {
    val servers by session.servers.collectAsStateWithLifecycle()
    val activeId by session.activeServerId.collectAsStateWithLifecycle()
    var menuOpen by remember { mutableStateOf(false) }

    Row(
        // Nothing above the tabs, where the shell has made room already. Beside the rail nobody has.
        modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            // Logo + wordmark; tapping the whole thing opens the server switcher
            // (port of PhoneHomeView's safeAreaInset header Menu).
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { menuOpen = true }
                        .padding(4.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.sashimi_logo),
                    contentDescription = "Sashimi",
                    modifier = Modifier.size(32.dp).clip(RoundedCornerShape(7.dp)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Sashimi",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = SashimiTextPrimary,
                )
                Icon(
                    Icons.Filled.ExpandMore,
                    contentDescription = stringResource(R.string.home_switch_server),
                    tint = SashimiTextTertiary,
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                val addresses = rememberServerAddresses(servers, AddressStyle, AddressRoom)
                servers.forEach { server ->
                    DropdownMenuItem(
                        text = {
                            val address = addresses[server.id]
                            val origin = server.originAmong(servers)?.asString()
                            if (address == null && origin == null) {
                                ServerLabel(server)
                            } else {
                                Column(Modifier.padding(vertical = 8.dp)) {
                                    ServerLabel(server)
                                    origin?.let {
                                        Text(
                                            it,
                                            color = SashimiTextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = AddressStyle,
                                        )
                                    }
                                    address?.let { shown -> ServerAddress(shown, AddressStyle) }
                                }
                            }
                        },
                        leadingIcon = {
                            if (server.id == activeId) Icon(Icons.Filled.Check, contentDescription = null)
                        },
                        onClick = {
                            menuOpen = false
                            session.switchServer(server.id)
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.home_add_server_more)) },
                    leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onAddServer()
                    },
                )
            }
        }
        Spacer(Modifier.weight(1f))
        end()
    }
}

/** Opens a random title of a library: of the one chosen in Settings, or of one picked here. */
@Composable
internal fun HomeShuffleMenu(
    libraries: List<JellyfinLibrary>,
    chosen: String?,
    onShuffle: (JellyfinLibrary) -> Unit,
) {
    if (libraries.isEmpty()) return
    val direct = HomeShuffle.direct(libraries, chosen)
    var isOpen by remember { mutableStateOf(false) }
    Box {
        IconButton({ if (direct != null) onShuffle(direct) else isOpen = true }) {
            Icon(
                Icons.Filled.Shuffle,
                contentDescription =
                    if (direct != null) {
                        stringResource(R.string.home_shuffle_library, direct.name)
                    } else {
                        stringResource(R.string.common_shuffle)
                    },
                tint = SashimiTextPrimary,
            )
        }
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }) {
            libraries.forEach { library ->
                DropdownMenuItem(
                    text = { Text(library.name) },
                    leadingIcon = { Icon(libraryIcon(library.collectionType), contentDescription = null) },
                    onClick = {
                        isOpen = false
                        onShuffle(library)
                    },
                )
            }
        }
    }
}

private val AddressStyle = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp)

/** What a menu's widest line, 280 dp, leaves beside the tick. */
private val AddressRoom = 220.dp

/** The username's share of the row when both are too long. */
private const val USERNAME_SHARE = 0.6f

/**
 * "Server · username" on one line. When it doesn't fit, the server name is cut
 * short first; a long username (an email address, say) takes what the name
 * leaves over, or else no more than [USERNAME_SHARE].
 */
@Composable
private fun ServerLabel(server: ServerConfig) {
    if (server.username.isBlank()) {
        Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    Layout(
        content = {
            Text(server.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(" · ${server.username}", maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
    ) { (name, username), constraints ->
        val room = constraints.maxWidth
        // The menu first asks how wide the row would like to be, with no limit.
        val bounded = constraints.hasBoundedWidth
        val left = if (bounded) room - name.maxIntrinsicWidth(constraints.maxHeight) else room
        val share = if (bounded) maxOf(left, (room * USERNAME_SHARE).toInt()) else room
        val user = username.measure(Constraints(maxWidth = share))
        val title = name.measure(Constraints(maxWidth = if (bounded) room - user.width else room))
        layout(title.width + user.width, maxOf(title.height, user.height)) {
            title.placeRelative(0, 0)
            user.placeRelative(title.width, 0)
        }
    }
}

@Composable
private fun ContinueWatchingRow(
    items: List<BaseItemDto>,
    libraryNames: Map<String, String>,
    onOpenDetail: (String, String?) -> Unit,
    onRefresh: () -> Unit,
    onRemove: (BaseItemDto) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(title = stringResource(R.string.home_continue_watching))
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(horizontal = 16.dp),
        ) {
            items(items, key = { it.id }) { item ->
                val libraryName = libraryNames[item.id]
                // animateItem: the neighbours slide over a removed card instead of jumping.
                ContextMenuBox(
                    item = item,
                    onClick = { onOpenDetail(item.id, libraryName) },
                    modifier = Modifier.animateItem(),
                    onAction = onRefresh,
                    onRemoveFromContinueWatching = { onRemove(item) },
                ) {
                    ContinueWatchingCard(item = item, width = 260.dp, libraryName = libraryName)
                }
            }
        }
    }
}

@Composable
private fun RecentlyAddedRow(
    vm: HomeViewModel,
    libraryId: String,
    libraryName: String,
    collectionType: String?,
    onOpenDetail: (String, String?) -> Unit,
    onSeeAll: (String, String, String?) -> Unit,
) {
    val recentlyAdded by vm.recentlyAdded.collectAsStateWithLifecycle()
    val data = recentlyAdded[libraryId]

    // Fallback for rows the up-front prefetch didn't cover (e.g. a newly added
    // library). Idempotent in the ViewModel, so this never refetches a cached row.
    androidx.compose.runtime.LaunchedEffect(libraryId, collectionType) {
        vm.ensureRecentlyAdded(libraryId, libraryName, collectionType)
    }

    // Loaded and empty → hide the row entirely. Null == still loading (placeholders).
    if (data != null && data.items.isEmpty()) return

    val isYouTube = YouTubeLibrary.matches(libraryName)
    val title = recentlyAddedTitle(libraryName).asString()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = SashimiTextPrimary, modifier = Modifier.weight(1f))
            if (data != null && data.items.size > 6) {
                TextButton(onClick = { onSeeAll(libraryId, libraryName, collectionType) }) {
                    Text(stringResource(R.string.home_see_all), color = SashimiLink)
                }
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(horizontal = 16.dp),
        ) {
            if (data == null) {
                items(PLACEHOLDER_CARD_COUNT) { PlaceholderPosterCard(isCircular = isYouTube) }
            } else {
                items(data.items, key = { it.id }) { item ->
                    val key = item.seriesId ?: item.id
                    ContextMenuBox(item = item, onClick = { onOpenDetail(item.id, libraryName) }) {
                        PosterCard(
                            item = item,
                            width = 110.dp,
                            libraryName = libraryName,
                            isCircular = isYouTube,
                            badgeCount = data.badgeCounts[key],
                        )
                    }
                }
            }
        }
    }
}

/**
 * A subscribed list ("From Marge: Christmas Movies") with its "N new" pill;
 * new titles carry a NEW mark. Hidden while loading, when the list is gone,
 * and when it is empty. The title opens the list (which marks it seen).
 */
@Composable
private fun ListRow(
    vm: HomeViewModel,
    listId: String,
    onOpenList: (String) -> Unit,
    onOpenDetail: (String, String?) -> Unit,
) {
    val listRows by vm.listRows.collectAsStateWithLifecycle()
    val data = listRows[listId] ?: return
    if (data.list.items.isEmpty()) return

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable { onOpenList(listId) }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The title takes what it needs; the pill follows it and See All stays at the end.
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    data.list.rowTitleWords().asString(),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = SashimiTextPrimary,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (data.newIds.isNotEmpty()) {
                    dev.bitstorm.sashimi.ui.lists
                        .NewPill(data.newIds.size)
                }
            }
            TextButton(onClick = { onOpenList(listId) }) { Text(stringResource(R.string.home_see_all), color = SashimiLink) }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(horizontal = 16.dp),
        ) {
            items(data.list.items, key = { it.display.id }) { card ->
                ContextMenuBox(item = card.item, onClick = { onOpenDetail(card.item.id, null) }) {
                    PosterCard(item = card.item, width = 110.dp, isNew = card.display.id in data.newIds)
                }
            }
        }
    }
}

private const val PLACEHOLDER_CARD_COUNT = 6

/**
 * Stable-height stand-in for a [PosterCard] while a Recently Added row loads —
 * theme-colored rounded (or circular for YouTube) rects so row heights don't jump
 * and no spinner churns as rows scroll in.
 */
@Composable
private fun PlaceholderPosterCard(isCircular: Boolean) {
    val width = 110.dp
    Column(modifier = Modifier.width(width)) {
        Box(
            modifier =
                Modifier
                    .width(width)
                    .then(if (isCircular) Modifier.aspectRatio(1f) else Modifier.aspectRatio(2f / 3f))
                    .clip(if (isCircular) CircleShape else RoundedCornerShape(8.dp))
                    .background(SashimiCard),
        )
        Box(
            modifier =
                Modifier
                    .padding(top = 6.dp)
                    .height(12.dp)
                    .fillMaxWidth(0.8f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(SashimiCard),
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        title,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        color = SashimiTextPrimary,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

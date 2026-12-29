package dev.bitstorm.sashimi.ui.shell

import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.bitstorm.sashimi.MainActivity
import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.deeplink.DeepLinkResolver
import dev.bitstorm.sashimi.core.deeplink.DeepLinkTarget
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.settled
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.DetailAmbience
import dev.bitstorm.sashimi.ui.admin.AdminActivityScreen
import dev.bitstorm.sashimi.ui.admin.AdminHealthScreen
import dev.bitstorm.sashimi.ui.admin.AdminPage
import dev.bitstorm.sashimi.ui.admin.ServerDashboardScreen
import dev.bitstorm.sashimi.ui.auth.AddServerSheet
import dev.bitstorm.sashimi.ui.auth.PlexLeftOutDialog
import dev.bitstorm.sashimi.ui.auth.SignInAgainSheet
import dev.bitstorm.sashimi.ui.auth.SignedOut
import dev.bitstorm.sashimi.ui.auth.UnsharedServerDialog
import dev.bitstorm.sashimi.ui.cast.CastEndMessages
import dev.bitstorm.sashimi.ui.cast.CastRouteBar
import dev.bitstorm.sashimi.ui.cast.CastRouteScreen
import dev.bitstorm.sashimi.ui.cast.OpenCastControls
import dev.bitstorm.sashimi.ui.cast.PlayHereOrOnTv
import dev.bitstorm.sashimi.ui.cast.rememberIsCasting
import dev.bitstorm.sashimi.ui.channels.AddToChannelScreen
import dev.bitstorm.sashimi.ui.channels.GuideScreen
import dev.bitstorm.sashimi.ui.channels.ManageChannelsScreen
import dev.bitstorm.sashimi.ui.channels.ReminderBanner
import dev.bitstorm.sashimi.ui.components.ItemEditors
import dev.bitstorm.sashimi.ui.components.LocalItemEditors
import dev.bitstorm.sashimi.ui.components.LocalItemPlayer
import dev.bitstorm.sashimi.ui.components.LocalShowQualityBadges
import dev.bitstorm.sashimi.ui.components.LocalShowReviewRatings
import dev.bitstorm.sashimi.ui.components.LocalUseEpisodeRatings
import dev.bitstorm.sashimi.ui.detail.DetailScreen
import dev.bitstorm.sashimi.ui.downloads.DownloadsDestinationIcon
import dev.bitstorm.sashimi.ui.downloads.DownloadsScreen
import dev.bitstorm.sashimi.ui.downloads.OfflineHomeScreen
import dev.bitstorm.sashimi.ui.downloads.deletedAfterWatching
import dev.bitstorm.sashimi.ui.edit.EditArtworkScreen
import dev.bitstorm.sashimi.ui.edit.EditMetadataScreen
import dev.bitstorm.sashimi.ui.home.HomeScreen
import dev.bitstorm.sashimi.ui.home.RecentlyAddedGridScreen
import dev.bitstorm.sashimi.ui.library.LibrariesScreen
import dev.bitstorm.sashimi.ui.library.LibraryBrowseScreen
import dev.bitstorm.sashimi.ui.lists.ListDetailScreen
import dev.bitstorm.sashimi.ui.lists.ListsScreen
import dev.bitstorm.sashimi.ui.lists.WatchlistAddScreen
import dev.bitstorm.sashimi.ui.lists.WatchlistScreen
import dev.bitstorm.sashimi.ui.lists.WatchlistTitleScreen
import dev.bitstorm.sashimi.ui.nav.AddToChannelRoute
import dev.bitstorm.sashimi.ui.nav.AdminActivityRoute
import dev.bitstorm.sashimi.ui.nav.AdminHealthRoute
import dev.bitstorm.sashimi.ui.nav.CastRoute
import dev.bitstorm.sashimi.ui.nav.ChannelGuideRoute
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.DownloadsRoute
import dev.bitstorm.sashimi.ui.nav.EditArtworkRoute
import dev.bitstorm.sashimi.ui.nav.EditMetadataRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.HomeRowOrderRoute
import dev.bitstorm.sashimi.ui.nav.LibrariesRoute
import dev.bitstorm.sashimi.ui.nav.LibraryBrowseRoute
import dev.bitstorm.sashimi.ui.nav.ListDetailRoute
import dev.bitstorm.sashimi.ui.nav.ListsRoute
import dev.bitstorm.sashimi.ui.nav.ManageChannelsRoute
import dev.bitstorm.sashimi.ui.nav.PersonRoute
import dev.bitstorm.sashimi.ui.nav.PlayerRoute
import dev.bitstorm.sashimi.ui.nav.RecentlyAddedRoute
import dev.bitstorm.sashimi.ui.nav.RequestsRoute
import dev.bitstorm.sashimi.ui.nav.RequestsSettingsRoute
import dev.bitstorm.sashimi.ui.nav.SearchRoute
import dev.bitstorm.sashimi.ui.nav.SeerrTitleRoute
import dev.bitstorm.sashimi.ui.nav.ServerDashboardRoute
import dev.bitstorm.sashimi.ui.nav.ServerPluginsRoute
import dev.bitstorm.sashimi.ui.nav.SettingsRoute
import dev.bitstorm.sashimi.ui.nav.WatchlistAddRoute
import dev.bitstorm.sashimi.ui.nav.WatchlistRoute
import dev.bitstorm.sashimi.ui.nav.WatchlistTitleRoute
import dev.bitstorm.sashimi.ui.nav.WrappedRoute
import dev.bitstorm.sashimi.ui.nav.openCast
import dev.bitstorm.sashimi.ui.nav.play
import dev.bitstorm.sashimi.ui.person.PersonScreen
import dev.bitstorm.sashimi.ui.player.PlayerScreen
import dev.bitstorm.sashimi.ui.plugins.ServerPluginsScreen
import dev.bitstorm.sashimi.ui.plugins.serverPluginsUi
import dev.bitstorm.sashimi.ui.remote.HomeOnServerChange
import dev.bitstorm.sashimi.ui.remote.RemoteMessageBanner
import dev.bitstorm.sashimi.ui.remote.rememberServerMoved
import dev.bitstorm.sashimi.ui.requests.RequestsScreen
import dev.bitstorm.sashimi.ui.requests.RequestsSettingsScreen
import dev.bitstorm.sashimi.ui.requests.SeerrTitleScreen
import dev.bitstorm.sashimi.ui.search.SearchScreen
import dev.bitstorm.sashimi.ui.settings.SettingsScreen
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.wrapped.WrappedStoryRoute

/**
 * Root of the authenticated/unauthenticated app. Unauthenticated shows the
 * connect flow; authenticated shows the adaptive tabbed shell. A prefilled
 * re-auth sheet is presented whenever [SessionManager.reauthServer] is set.
 */
@Composable
fun MainScreen(
    session: SessionManager,
    widthSizeClass: WindowWidthSizeClass,
    modifier: Modifier = Modifier,
) {
    val isAuthenticated by session.isAuthenticated.collectAsStateWithLifecycle()
    val isRestoring by session.isRestoring.collectAsStateWithLifecycle()
    val reauthServer by session.reauthServer.collectAsStateWithLifecycle()
    val showQualityBadges by ServiceLocator.appSettings.showQualityBadges.collectAsStateWithLifecycle()
    val showReviewRatings by ServiceLocator.appSettings.showReviewRatings.collectAsStateWithLifecycle()
    val useEpisodeRatings by ServiceLocator.appSettings.useEpisodeRatings.collectAsStateWithLifecycle()

    CompositionLocalProvider(
        LocalShowQualityBadges provides showQualityBadges,
        LocalShowReviewRatings provides showReviewRatings,
        LocalUseEpisodeRatings provides useEpisodeRatings,
    ) {
        Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (isRestoring) {
                // A signed-in user must not be shown Connect to Server while the
                // saved session is still being read off disk.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SashimiAccent)
                }
            } else if (!isAuthenticated && reauthServer == null) {
                SignedOut(session)
            } else {
                // Above the shell, so a server message also shows over the player.
                val account by session.activeServerId.collectAsStateWithLifecycle()
                var isFullScreen by remember { mutableStateOf(false) }
                Box(Modifier.fillMaxSize()) {
                    AppShell(session = session, widthSizeClass = widthSizeClass, onFullScreen = { isFullScreen = it })
                    val activity = LocalActivity.current as? MainActivity
                    val isInPip = activity?.isInPip?.collectAsStateWithLifecycle()?.value == true
                    ReminderBanner(ServiceLocator.reminders, ::openChannel, Modifier.align(Alignment.TopCenter), isInPip)
                    RemoteMessageBanner(ServiceLocator.remoteMessages, Modifier.align(Alignment.TopCenter))
                    dev.bitstorm.sashimi.ui.lists.WatchlistLinkPrompts(
                        isFullScreen,
                        account,
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
                    )
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) { RemoteMessageBanner(rememberServerMoved(session), Modifier.align(Alignment.TopCenter)) }
    reauthServer?.let { server -> SignInAgainSheet(server, onClose = { session.clearReauthServer() }) }
    UnsharedServerDialog(session)
    PlexLeftOutDialog(session)
}

/** The way a notification goes there too. */
internal fun openChannel(id: String) = ServiceLocator.setPendingDeepLink(DeepLinkResolver.channelLink(id))

@Composable
private fun AppShell(
    session: SessionManager,
    widthSizeClass: WindowWidthSizeClass,
    onFullScreen: (Boolean) -> Unit,
) {
    val navController = rememberNavController()
    val activeServerId by session.activeServerId.collectAsStateWithLifecycle()
    // Settings is where servers are switched: whoever does that stays there.
    HomeOnServerChange(activeServerId, navController) { navController.currentDestination?.hasRoute<SettingsRoute>() == true }
    var showAddServer by rememberSaveable { mutableStateOf(false) }
    val expanded = widthSizeClass != WindowWidthSizeClass.Compact
    val isCompact = widthSizeClass == WindowWidthSizeClass.Compact

    // Resolve any stashed sashimi:// deep link now that we're authenticated
    // (AppShell only renders when signed in) — the port of iOS pendingDeepLink.
    val pendingDeepLink by ServiceLocator.pendingDeepLink.collectAsStateWithLifecycle()
    LaunchedEffect(pendingDeepLink) {
        if (pendingDeepLink == null) return@LaunchedEffect
        // Taken first, resolvable or not: an unresolvable one used to stay
        // stashed and could open later for another account (#318).
        when (val target = ServiceLocator.takePendingDeepLink()) {
            is DeepLinkTarget.Play -> {
                DetailAmbience.stopForPlayback()
                navController.play(PlayerRoute(itemId = target.itemId))
            }
            is DeepLinkTarget.Detail -> navController.navigate(DetailRoute(itemId = target.itemId))
            is DeepLinkTarget.Channel -> {
                DetailAmbience.stopForPlayback()
                navController.play(PlayerRoute.channel(target.itemId))
            }
            null -> Unit
        }
    }

    // Offline mode: hide Libraries + Search (iPhone PhoneTabView parity) and swap
    // Home for the local-only offline variant.
    val isOnline by ServiceLocator.networkMonitor.isOnline.collectAsStateWithLifecycle()

    // Home's online/offline swap waits for the connection to settle: each swap
    // destroys one Home and builds the other, so a flapping link lost the
    // scroll position every few seconds (#316).
    val homeOnline by remember { ServiceLocator.networkMonitor.isOnline.settled() }
        .collectAsStateWithLifecycle(initialValue = isOnline)
    val showLists by ServiceLocator.appSettings.showLists.collectAsStateWithLifecycle()
    val homeRows by ServiceLocator.homeRowSettings.rows.collectAsStateWithLifecycle()
    val capabilities by session.capabilities.collectAsStateWithLifecycle()
    val downloads by ServiceLocator.downloadManager.downloads.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        ServiceLocator.downloadManager.deletedAfterWatching.collect {
            Toast.makeText(context, deletedAfterWatching(it).resolve(context.resources), Toast.LENGTH_SHORT).show()
        }
    }
    val destinations =
        dev.bitstorm.sashimi.core.home.PrimaryTab
            .phoneTabs(
                isOnline,
                showLists = showLists && capabilities.lists,
                showWatchlist = SideMenu.showsWatchlist(homeRows) && capabilities.watchlist,
                showDownloads = capabilities.downloads || downloads.isNotEmpty(),
            ).map(Destination::of)

    val currentEntry by navController.currentBackStackEntryAsState()
    val currentDestination = currentEntry?.destination

    // The player and the Wrapped story are full-screen destinations: hide the tab
    // bar / nav rail while one is on top.
    val isFullScreenRoute = currentDestination?.isFullScreen() == true
    LaunchedEffect(isFullScreenRoute) { onFullScreen(isFullScreenRoute) }
    val hasNavigation = currentDestination?.isWithoutNavigation() != true

    val navigateToTab: (Destination) -> Unit = { dest ->
        // This is a flat NavHost: the tab roots and the pushed destinations
        // (Detail/LibraryBrowse/…) are all top-level siblings on one shared back
        // stack, so the "canonical" navigate(tabRoot){ popUpTo(start){ saveState }
        // …; restoreState } pattern is broken here — restoreState immediately
        // restores the detail that popUpTo(saveState) just saved, so tapping the
        // current tab (e.g. Home while viewing a detail) does nothing.
        //
        // Correct single-stack behavior: pop back to the tab's root if it's
        // already on the stack (clears any pushed detail, and pops to root on a
        // re-tap); otherwise navigate to it, clearing down to the start
        // destination. Selecting any destination therefore lands on its root.
        val poppedToTabRoot = navController.popBackStack(dest.route, inclusive = false)
        if (!poppedToTabRoot) {
            navController.navigate(dest.route) {
                popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                launchSingleTop = true
            }
        }
    }

    val openSeerrTarget: (dev.bitstorm.sashimi.core.seerr.SeerrTarget) -> Unit = { target ->
        navController.navigate(SeerrTitleRoute(target))
    }

    // A poster's long-press Play (#261): the active server's item, and its
    // download of it when online, exactly as the detail page's Play.
    val playFromMenu: (String, Boolean) -> Unit =
        remember(navController) {
            { itemId, fromBeginning ->
                DetailAmbience.stopForPlayback()
                val downloadServerId = session.activeServerId.value.takeIf { ServiceLocator.networkMonitor.isOnline.value }
                navController.navigate(
                    PlayerRoute(itemId = itemId, startFromBeginning = fromBeginning, downloadServerId = downloadServerId),
                )
            }
        }

    // No serverId: these are local files, which need no server to play. The download's own server says WHICH copy
    // plays, and is the one that hears how far it got.
    val playDownload: (DownloadKey) -> Unit =
        remember(navController) {
            { key ->
                DetailAmbience.stopForPlayback()
                navController.navigate(PlayerRoute(itemId = key.itemId, downloadServerId = key.serverId))
            }
        }

    val navHost: @Composable (Modifier) -> Unit = { hostModifier ->
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            modifier = hostModifier,
        ) {
            composable<HomeRoute> {
                if (homeOnline) {
                    HomeScreen(
                        session = session,
                        onOpenDetail = { id, ln -> navController.navigate(DetailRoute(id, ln)) },
                        onOpenList = { id -> navController.navigate(ListDetailRoute(id)) },
                        onSeeAll = { id, name, ct -> navController.navigate(RecentlyAddedRoute(id, name, ct)) },
                        onAddServer = { showAddServer = true },
                        onOpenSeerrTarget = openSeerrTarget,
                        onOpenWrapped = { year -> navController.navigate(WrappedRoute(year)) },
                        onOpenChannel = {
                            DetailAmbience.stopForPlayback()
                            navController.navigate(PlayerRoute.channel(it))
                        },
                        onOpenGuide = { navController.navigate(ChannelGuideRoute) },
                    )
                } else {
                    OfflineHomeScreen(
                        onPlay = playDownload,
                        // A series from another server is pinned to it, so its page
                        // lists that server's episodes and not the active server's
                        // (none, or a same-id show). A server that is gone has no
                        // client to pin: that page falls back as before.
                        onOpenSeries = { id, serverId ->
                            val pinned =
                                serverId.takeIf { it != session.activeServerId.value && ServiceLocator.clientForServer(it) != null }
                            navController.navigate(DetailRoute(id, serverId = pinned))
                        },
                    )
                }
            }
            composable<LibrariesRoute> {
                LibrariesScreen(
                    onOpenLibrary = { id, name, ct -> navController.navigate(LibraryBrowseRoute(id, name, ct)) },
                    onOpenRequests = { navController.navigate(RequestsRoute) },
                    onOpenGuide = { navController.navigate(ChannelGuideRoute) },
                )
            }
            composable<EditMetadataRoute> { entry ->
                EditMetadataScreen(entry.toRoute<EditMetadataRoute>().itemId, onClose = { navController.popBackStack() })
            }
            composable<EditArtworkRoute> { entry ->
                val route = entry.toRoute<EditArtworkRoute>()
                EditArtworkScreen(route.itemId, ItemType.valueOf(route.type), onBack = { navController.popBackStack() })
            }
            composable<ManageChannelsRoute> { ManageChannelsScreen(onClose = { navController.popBackStack() }) }
            composable<AddToChannelRoute> { entry ->
                val route = entry.toRoute<AddToChannelRoute>()
                AddToChannelScreen(ChannelTitle(route.itemId, route.name), onClose = { navController.popBackStack() })
            }
            composable<ChannelGuideRoute> {
                GuideScreen(
                    onWatch = {
                        DetailAmbience.stopForPlayback()
                        navController.navigate(PlayerRoute.channel(it))
                    },
                    // The side menu's own page on wide layouts.
                    onBack = if (isCompact) ({ navController.popBackStack() }) else null,
                    onManage = { navController.navigate(ManageChannelsRoute) },
                )
            }
            composable<RequestsRoute> {
                RequestsScreen(
                    onOpenTarget = openSeerrTarget,
                    onOpenSettings = { navController.navigate(RequestsSettingsRoute) },
                    // A rail root on wide layouts; pushed from Libraries on phones.
                    onBack = if (isCompact) ({ navController.popBackStack() }) else null,
                )
            }
            composable<WrappedRoute> { entry ->
                // X, a drag and Next on the summary can all close in one gesture: pop only once.
                WrappedStoryRoute(year = entry.toRoute<WrappedRoute>().year, onClose = {
                    if (navController.currentDestination?.hasRoute(WrappedRoute::class) == true) navController.popBackStack()
                })
            }
            composable<RequestsSettingsRoute> {
                RequestsSettingsScreen(onBack = { navController.popBackStack() })
            }
            composable<SeerrTitleRoute> { entry ->
                SeerrTitleScreen(
                    target = entry.toRoute<SeerrTitleRoute>().target(),
                    onBack = { navController.popBackStack() },
                    onOpenLibraryItem = { id -> navController.navigate(DetailRoute(id)) },
                )
            }
            composable<ListsRoute> {
                ListsScreen(
                    isCompact = isCompact,
                    onOpenList = { id -> navController.navigate(ListDetailRoute(id)) },
                    onOpenWatchlist = { navController.navigate(WatchlistRoute) },
                )
            }
            composable<WatchlistRoute> {
                // A primary destination (side menu, phone bar) with no Back;
                // opened from the Lists page, it goes back there.
                val fromLists =
                    navController.previousBackStackEntry?.destination?.hasRoute(ListsRoute::class) == true
                WatchlistScreen(
                    isCompact = isCompact,
                    onBack = if (fromLists) ({ navController.popBackStack() }) else null,
                    onOpenDetail = { id -> navController.navigate(DetailRoute(id)) },
                    onPlay = { id ->
                        DetailAmbience.stopForPlayback()
                        navController.navigate(PlayerRoute(itemId = id))
                    },
                    onOpenSeerrTarget = openSeerrTarget,
                    onOpenRequestsSettings = { navController.navigate(RequestsSettingsRoute) },
                    onOpenTitle = { ref -> navController.navigate(WatchlistTitleRoute.of(ref)) },
                    onAdd = { navController.navigate(WatchlistAddRoute) },
                )
            }
            composable<WatchlistAddRoute> {
                WatchlistAddScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDetail = { id -> navController.navigate(DetailRoute(id)) },
                    onOpenTitle = { ref -> navController.navigate(WatchlistTitleRoute.of(ref)) },
                )
            }
            composable<WatchlistTitleRoute> { entry ->
                WatchlistTitleScreen(
                    ref = entry.toRoute<WatchlistTitleRoute>().ref(),
                    isCompact = isCompact,
                    onBack = { navController.popBackStack() },
                    // On the server after all: the library page replaces this one.
                    onOpenLibraryItem = { id ->
                        navController.navigate(DetailRoute(id)) {
                            popUpTo<WatchlistTitleRoute> { inclusive = true }
                        }
                    },
                    onOpenRequestsSettings = { navController.navigate(RequestsSettingsRoute) },
                )
            }
            composable<ListDetailRoute> { entry ->
                ListDetailScreen(
                    listId = entry.toRoute<ListDetailRoute>().listId,
                    isCompact = isCompact,
                    onBack = { navController.popBackStack() },
                    onOpenDetail = { id -> navController.navigate(DetailRoute(id)) },
                    onPlay = { id ->
                        DetailAmbience.stopForPlayback()
                        navController.navigate(PlayerRoute(itemId = id))
                    },
                )
            }
            composable<SearchRoute> {
                SearchScreen(
                    isCompact = isCompact,
                    onOpenDetail = { id, serverId -> navController.navigate(DetailRoute(id, serverId = serverId)) },
                    onOpenSeerrTarget = openSeerrTarget,
                )
            }
            composable<DownloadsRoute> {
                DownloadsScreen(onPlay = playDownload)
            }
            composable<SettingsRoute> {
                SettingsScreen(
                    session = session,
                    onAddServer = { showAddServer = true },
                    onOpenRowOrder = { navController.navigate(HomeRowOrderRoute) },
                    onOpenServerDashboard = { navController.navigate(ServerDashboardRoute) },
                    onOpenManageChannels = { navController.navigate(ManageChannelsRoute) },
                    onOpenServerPlugins = { navController.navigate(ServerPluginsRoute) },
                    onOpenRequestsSettings = { navController.navigate(RequestsSettingsRoute) },
                    onOpenWrapped = { navController.navigate(WrappedRoute()) },
                    isCompact = isCompact,
                )
            }
            composable<ServerDashboardRoute> {
                AdminPage { vm ->
                    ServerDashboardScreen(
                        onBack = { navController.popBackStack() },
                        onOpenActivity = { navController.navigate(AdminActivityRoute) },
                        onOpenHealth = { navController.navigate(AdminHealthRoute) },
                        vm = vm,
                    )
                }
            }
            composable<AdminActivityRoute> {
                AdminPage { AdminActivityScreen(onBack = { navController.popBackStack() }, vm = it) }
            }
            composable<AdminHealthRoute> {
                AdminPage { AdminHealthScreen(onBack = { navController.popBackStack() }, vm = it) }
            }
            composable<ServerPluginsRoute> {
                ServerPluginsScreen(serverPluginsUi(session), onBack = { navController.popBackStack() })
            }
            composable<HomeRowOrderRoute> {
                dev.bitstorm.sashimi.ui.settings
                    .HomeRowOrderScreen(settings = ServiceLocator.homeRowSettings)
            }
            composable<LibraryBrowseRoute> { entry ->
                val route = entry.toRoute<LibraryBrowseRoute>()
                LibraryBrowseScreen(
                    libraryId = route.libraryId,
                    libraryName = route.libraryName,
                    collectionType = route.collectionType,
                    isCompact = isCompact,
                    onBack = { navController.popBackStack() },
                    onOpenDetail = { id, ln -> navController.navigate(DetailRoute(id, ln)) },
                )
            }
            composable<RecentlyAddedRoute> { entry ->
                val route = entry.toRoute<RecentlyAddedRoute>()
                RecentlyAddedGridScreen(
                    libraryId = route.libraryId,
                    libraryName = route.libraryName,
                    collectionType = route.collectionType,
                    isCompact = isCompact,
                    onBack = { navController.popBackStack() },
                    onOpenDetail = { id, ln -> navController.navigate(DetailRoute(id, ln)) },
                )
            }
            composable<DetailRoute> { entry ->
                val route = entry.toRoute<DetailRoute>()
                DetailScreen(
                    itemId = route.itemId,
                    libraryName = route.libraryName,
                    serverId = route.serverId,
                    isCompact = isCompact,
                    onBack = { navController.popBackStack() },
                    // Episodes, seasons and "Go to Series" stay on the same server.
                    onOpenDetail = { id, ln -> navController.navigate(DetailRoute(id, ln, route.serverId)) },
                    onOpenPerson = { navController.navigate(it) },
                    onOpenSeerrTarget = openSeerrTarget,
                    // Playback stays on the title's server too, without switching servers.
                    onPlay = { playId, fromBeginning ->
                        DetailAmbience.stopForPlayback()
                        // Online, a detail belongs to a server, so only that
                        // server's download of the item plays. Offline, the
                        // detail was rebuilt from the download store with no
                        // server, and any copy of the item will do.
                        val downloadServerId = route.serverId ?: session.activeServerId.value.takeIf { isOnline }
                        navController.navigate(
                            PlayerRoute(
                                itemId = playId,
                                startFromBeginning = fromBeginning,
                                serverId = route.serverId,
                                downloadServerId = downloadServerId,
                            ),
                        )
                    },
                    onPlayTrailer = { trailerId ->
                        DetailAmbience.stopForPlayback()
                        navController.navigate(PlayerRoute(itemId = trailerId, trailerItemId = trailerId, serverId = route.serverId))
                    },
                )
            }
            composable<PersonRoute> { entry ->
                PersonScreen(
                    route = entry.toRoute<PersonRoute>(),
                    onBack = { navController.popBackStack() },
                    // Always pinned to the source's server, even the active one, so
                    // the detail keeps reading the right server if the user switches.
                    onOpenSource = { source ->
                        navController.navigate(DetailRoute(source.item.id, serverId = source.serverId))
                    },
                )
            }
            composable<PlayerRoute> { entry ->
                val route = entry.toRoute<PlayerRoute>()
                // Backstop for every navigate(PlayerRoute) call site above (deep link, offline Home, Watchlist, lists, Detail, ...):
                // every route into video, including any added later, is composed
                // here, and the theme and hero trailer must be silent before the player's audio
                // starts. Cheap and idempotent when both are already gone.
                LaunchedEffect(Unit) { DetailAmbience.stopForPlayback() }
                PlayHereOrOnTv(route, onTv = navController::openCast) {
                    PlayerScreen(
                        itemId = route.itemId,
                        startFromBeginning = route.startFromBeginning,
                        trailerItemId = route.trailerItemId,
                        serverId = route.serverId,
                        downloadServerId = route.downloadServerId,
                        channelId = route.channelId,
                        onExit = { navController.popBackStack() },
                    )
                }
            }
            composable<CastRoute> {
                CastRouteScreen(
                    onClose = {
                        if (navController.currentDestination?.hasRoute(CastRoute::class) == true) navController.popBackStack()
                    },
                    onBackHere = { route -> navController.navigate(route) { popUpTo<CastRoute> { inclusive = true } } },
                )
            }
        }
    }

    val editors =
        remember(navController) {
            ItemEditors(
                metadata = { navController.navigate(EditMetadataRoute(it.id)) },
                artwork = { item -> item.type?.let { navController.navigate(EditArtworkRoute(item.id, it.name)) } },
                channel = { navController.navigate(AddToChannelRoute(it.id, it.name)) },
            )
        }
    val host: @Composable (Modifier) -> Unit = { hostModifier ->
        CompositionLocalProvider(
            LocalItemPlayer provides playFromMenu,
            LocalItemEditors provides editors,
        ) { navHost(hostModifier) }
    }

    // One NavHost call site for every layout. It used to be called from three
    // branches (full-screen route, side rail, bottom bar), so it left
    // composition whenever the branch changed: opening or closing the player
    // or Wrapped, a fold, a rotation. That dropped the saved state of every
    // screen on the back stack, and after an episode Back landed on a detail
    // page, library or search back at the top with its tab reset (#316). Only
    // the chrome around it varies now.
    val showRail = expanded && hasNavigation
    val showBottomBar = !expanded && hasNavigation
    val isCasting = rememberIsCasting()
    OpenCastControls(isCasting, navController::openCast)
    CastEndMessages(isAtControls = { navController.currentDestination?.hasRoute(CastRoute::class) == true })
    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                Column {
                    if (isCasting) CastRouteBar(navController::openCast)
                    NavigationBar {
                        destinations.forEach { dest ->
                            NavigationBarItem(
                                selected = currentDestination.isOnTab(dest),
                                onClick = { navigateToTab(dest) },
                                icon = { DestinationIcon(dest) },
                                // Six or seven tabs with Lists and the Watchlist: smaller, shorter labels keep them whole on a phone.
                                label = {
                                    val small = destinations.size > 5
                                    NavLabel(stringResource(if (small) dest.shortLabelRes else dest.labelRes), small)
                                },
                            )
                        }
                    }
                }
            } else if (isCasting && !isFullScreenRoute) {
                Surface(color = SashimiCard) {
                    CastRouteBar(
                        navController::openCast,
                        Modifier.windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                        ),
                    )
                }
            }
        },
        // Only the bottom-bar layout pads its content, as before: the player
        // route stays full-bleed and applies its own insets.
        contentWindowInsets = if (showBottomBar) ScaffoldDefaults.contentWindowInsets else WindowInsets(0),
    ) { innerPadding ->
        Row(modifier = Modifier.fillMaxSize()) {
            if (showRail) {
                // The side menu (#187): Home, every destination in Home & Side Menu
                // order (Search and Downloads included), then Settings. No separate
                // Libraries entry here; the phone bottom bar below keeps it.
                val sideMenu: SideMenuViewModel = viewModel()
                val items by sideMenu.items.collectAsStateWithLifecycle()
                val openLibraryId =
                    currentEntry
                        ?.takeIf {
                            it.destination.hasRoute(
                                LibraryBrowseRoute::class,
                            )
                        }?.toRoute<LibraryBrowseRoute>()
                        ?.libraryId
                NavigationRail {
                    Column(
                        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        items.forEach { item ->
                            val dest = item.destination
                            NavigationRailItem(
                                selected =
                                    when (item) {
                                        is SideMenuItem.Library -> item.id == openLibraryId
                                        SideMenuItem.Requests ->
                                            currentDestination?.hierarchy?.any { it.hasRoute(RequestsRoute::class) } ==
                                                true
                                        SideMenuItem.Channels ->
                                            currentDestination?.hierarchy?.any { it.hasRoute(ChannelGuideRoute::class) } ==
                                                true
                                        SideMenuItem.Dashboard ->
                                            currentDestination?.hierarchy?.any { it.hasRoute(ServerDashboardRoute::class) } ==
                                                true
                                        else -> dest != null && currentDestination.isOnTab(dest)
                                    },
                                onClick = {
                                    when (item) {
                                        is SideMenuItem.Library ->
                                            navController.navigate(LibraryBrowseRoute(item.id, item.name, item.collectionType)) {
                                                // A side-menu library is a root, like a tab.
                                                popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                                            }
                                        // Menu entries that are not tabs are roots too.
                                        SideMenuItem.Requests ->
                                            navController.navigate(RequestsRoute) {
                                                popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                                                launchSingleTop = true
                                            }
                                        SideMenuItem.Channels ->
                                            navController.navigate(ChannelGuideRoute) {
                                                popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                                                launchSingleTop = true
                                            }
                                        SideMenuItem.Dashboard ->
                                            navController.navigate(ServerDashboardRoute) {
                                                popUpTo(navController.graph.findStartDestination().id) { saveState = false }
                                                launchSingleTop = true
                                            }
                                        else -> dest?.let(navigateToTab)
                                    }
                                },
                                icon = {
                                    if (dest != null) DestinationIcon(dest) else Icon(item.icon, contentDescription = item.label.asString())
                                },
                                label = { NavLabel(item.label.asString()) },
                            )
                        }
                    }
                }
            }
            host(
                if (showBottomBar) {
                    // Consume what innerPadding already covers, or every pushed screen's
                    // own top bar adds the status bar height a second time.
                    Modifier.fillMaxSize().padding(innerPadding).consumeWindowInsets(innerPadding)
                } else {
                    // Only the bar of what plays on the TV has a height here, and it is above the system's own.
                    val below = PaddingValues(bottom = innerPadding.calculateBottomPadding())
                    Modifier.fillMaxSize().padding(below).consumeWindowInsets(below)
                },
            )
        }
    }

    if (showAddServer) AddServerSheet(onClose = { showAddServer = false })
}

/** A destination's icon; Downloads doubles as the global download indicator. */
@Composable
private fun DestinationIcon(dest: Destination) {
    if (dest == Destination.DOWNLOADS) {
        DownloadsDestinationIcon(dest.icon, stringResource(dest.labelRes))
    } else {
        Icon(dest.icon, contentDescription = stringResource(dest.labelRes))
    }
}

private fun NavDestination.isFullScreen() =
    hierarchy.any { it.hasRoute(PlayerRoute::class) || it.hasRoute(CastRoute::class) || it.hasRoute(WrappedRoute::class) }

/** Also a page with something to lose: Back asks first or waits for the server, and a tap on a tab would not. */
internal fun NavDestination.isWithoutNavigation() =
    isFullScreen() || hierarchy.any { it.hasRoute(EditMetadataRoute::class) || it.hasRoute(EditArtworkRoute::class) }

/** True when the current destination belongs to [dest]'s tab (incl. pushed children). */
private fun NavDestination?.isOnTab(dest: Destination): Boolean =
    this?.hierarchy?.any { navDest ->
        when (dest) {
            Destination.HOME -> navDest.hasRoute(HomeRoute::class)
            Destination.LIBRARIES -> navDest.hasRoute(LibrariesRoute::class)
            Destination.LISTS -> navDest.hasRoute(ListsRoute::class)
            Destination.SEARCH -> navDest.hasRoute(SearchRoute::class)
            Destination.WATCHLIST -> navDest.hasRoute(WatchlistRoute::class)
            Destination.DOWNLOADS -> navDest.hasRoute(DownloadsRoute::class)
            Destination.SETTINGS -> navDest.hasRoute(SettingsRoute::class)
        }
    } == true

/**
 * Tab label that stays on one line. A system font scale above 1.2 is capped here
 * (the tab icon carries the meaning), otherwise at 2.0 "Libraries"/"Downloads"
 * broke mid-word. A word too wide for its item shrinks, down to [MIN_NAV_LABEL_SIZE]
 * whatever the font scale; ellipsis is the last resort.
 */
@Composable
internal fun NavLabel(
    text: String,
    small: Boolean = false,
) {
    val density = LocalDensity.current
    val fontScale = density.fontScale.coerceAtMost(MAX_NAV_LABEL_FONT_SCALE)
    CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
        Text(
            text,
            // The last tab ends where the screen does: a long word shrinks rather than touch it.
            modifier = Modifier.padding(horizontal = NAV_LABEL_MARGIN),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            autoSize =
                TextAutoSize.StepBased(
                    minFontSize = MIN_NAV_LABEL_SIZE / fontScale.coerceAtLeast(1f),
                    maxFontSize = if (small) 11.sp else LocalTextStyle.current.fontSize,
                    stepSize = 0.5.sp,
                ),
            letterSpacing = if (small) 0.sp else TextUnit.Unspecified,
        )
    }
}

private const val MAX_NAV_LABEL_FONT_SCALE = 1.2f
private val NAV_LABEL_MARGIN = 2.dp
private val MIN_NAV_LABEL_SIZE = 8.sp

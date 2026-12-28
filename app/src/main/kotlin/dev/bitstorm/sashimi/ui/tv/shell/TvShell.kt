package dev.bitstorm.sashimi.ui.tv.shell

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.rememberLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dev.bitstorm.sashimi.BuildConfig
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.deeplink.DeepLinkTarget
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.DetailAmbience
import dev.bitstorm.sashimi.ui.admin.AdminPage
import dev.bitstorm.sashimi.ui.components.LocalShowQualityBadges
import dev.bitstorm.sashimi.ui.components.LocalShowReviewRatings
import dev.bitstorm.sashimi.ui.components.LocalUseEpisodeRatings
import dev.bitstorm.sashimi.ui.components.rememberServerAddresses
import dev.bitstorm.sashimi.ui.nav.ChannelGuideRoute
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.LibraryBrowseRoute
import dev.bitstorm.sashimi.ui.nav.ListDetailRoute
import dev.bitstorm.sashimi.ui.nav.ListsRoute
import dev.bitstorm.sashimi.ui.nav.PersonRoute
import dev.bitstorm.sashimi.ui.nav.PlayerRoute
import dev.bitstorm.sashimi.ui.nav.RequestsRoute
import dev.bitstorm.sashimi.ui.nav.RequestsSettingsRoute
import dev.bitstorm.sashimi.ui.nav.SearchRoute
import dev.bitstorm.sashimi.ui.nav.SeerrTitleRoute
import dev.bitstorm.sashimi.ui.nav.ServerDashboardRoute
import dev.bitstorm.sashimi.ui.nav.SettingsRoute
import dev.bitstorm.sashimi.ui.nav.WatchlistAddRoute
import dev.bitstorm.sashimi.ui.nav.WatchlistRoute
import dev.bitstorm.sashimi.ui.nav.WatchlistTitleRoute
import dev.bitstorm.sashimi.ui.nav.WrappedRoute
import dev.bitstorm.sashimi.ui.nav.play
import dev.bitstorm.sashimi.ui.remote.HomeOnServerChange
import dev.bitstorm.sashimi.ui.settings.originAmong
import dev.bitstorm.sashimi.ui.shell.SideMenuViewModel
import dev.bitstorm.sashimi.ui.shell.icon
import dev.bitstorm.sashimi.ui.shell.label
import dev.bitstorm.sashimi.ui.shell.openChannel
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.admin.TvDashboardScreen
import dev.bitstorm.sashimi.ui.tv.auth.TvAddServer
import dev.bitstorm.sashimi.ui.tv.channels.TvGuideScreen
import dev.bitstorm.sashimi.ui.tv.channels.WithTvReminders
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import dev.bitstorm.sashimi.ui.tv.components.WithServerMessages
import dev.bitstorm.sashimi.ui.tv.detail.TvDetailScreen
import dev.bitstorm.sashimi.ui.tv.focus.TvArrows
import dev.bitstorm.sashimi.ui.tv.focus.TvMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuAddressStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.TvPageFocus
import dev.bitstorm.sashimi.ui.tv.focus.tvMenuAddressRoom
import dev.bitstorm.sashimi.ui.tv.home.TvHomeScreen
import dev.bitstorm.sashimi.ui.tv.library.TvLibraryScreen
import dev.bitstorm.sashimi.ui.tv.lists.TvListDetailScreen
import dev.bitstorm.sashimi.ui.tv.lists.TvListsScreen
import dev.bitstorm.sashimi.ui.tv.lists.TvToasts
import dev.bitstorm.sashimi.ui.tv.lists.TvWatchlistAddScreen
import dev.bitstorm.sashimi.ui.tv.lists.TvWatchlistPrompts
import dev.bitstorm.sashimi.ui.tv.lists.TvWatchlistScreen
import dev.bitstorm.sashimi.ui.tv.lists.TvWatchlistTitleScreen
import dev.bitstorm.sashimi.ui.tv.person.TvPersonScreen
import dev.bitstorm.sashimi.ui.tv.player.TvPlayerScreen
import dev.bitstorm.sashimi.ui.tv.requests.TvRequestTitleScreen
import dev.bitstorm.sashimi.ui.tv.requests.TvRequestsScreen
import dev.bitstorm.sashimi.ui.tv.search.TvSearchScreen
import dev.bitstorm.sashimi.ui.tv.settings.TvSettingsScreen
import dev.bitstorm.sashimi.ui.tv.settings.TvSettingsSection
import dev.bitstorm.sashimi.ui.tv.wrapped.TvWrappedRoute
import dev.bitstorm.sashimi.ui.util.asString
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The signed-in TV app: the side menu beside whichever section it opened. */
@Composable
fun TvShell(
    session: SessionManager,
    /** Signing in again to a saved server, over the shell while it is up. */
    signInAgain: (@Composable () -> Unit)? = null,
) {
    val sideMenu: SideMenuViewModel = viewModel()
    val items by sideMenu.items.collectAsStateWithLifecycle()
    val user by session.currentUser.collectAsStateWithLifecycle()
    val servers by session.servers.collectAsStateWithLifecycle()
    val activeServerId by session.activeServerId.collectAsStateWithLifecycle()
    val person = servers.firstOrNull { it.id == activeServerId }?.account?.key
    var addsServer by rememberSaveable { mutableStateOf(false) }
    val addServer: @Composable () -> Unit = { TvAddServer(onDone = { addsServer = false }) }
    val showQualityBadges by ServiceLocator.appSettings.showQualityBadges.collectAsStateWithLifecycle()
    val showReviewRatings by ServiceLocator.appSettings.showReviewRatings.collectAsStateWithLifecycle()
    val useEpisodeRatings by ServiceLocator.appSettings.useEpisodeRatings.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalShowQualityBadges provides showQualityBadges,
        LocalShowReviewRatings provides showReviewRatings,
        LocalUseEpisodeRatings provides useEpisodeRatings,
    ) {
        val cover = signInAgain ?: addServer.takeIf { addsServer }
        var isPlaying by remember { mutableStateOf(false) }
        WithServerMessages(ServiceLocator.remoteMessages) {
            // Signing in has the remote's keyboard: a reminder leaves it that, as it does a film.
            WithTvReminders(ServiceLocator.reminders, isPlaying || cover != null, ::openChannel) {
                TvSections(
                    items = SideMenu.onTelevision(items),
                    account =
                        TvAccount(
                            userName = user?.name ?: stringResource(R.string.home_account),
                            servers = servers,
                            activeServerId = activeServerId,
                            onSwitch = session::switchServer,
                            onAdd = { addsServer = true },
                        ),
                    cover = cover,
                ) { navController ->
                    val link by ServiceLocator.pendingDeepLink.collectAsStateWithLifecycle()
                    TvLinks(link, ServiceLocator::takePendingDeepLink, navController, navController::startPlaying)
                    val linker = ServiceLocator.watchlistLinker
                    val prompt by linker.prompt.collectAsStateWithLifecycle()
                    TvToasts(remember(linker, navController) { linker.notices(isBusy = navController.isPlaying()) })
                    TvToastsWaitForPlayback(navController, person)
                    LaunchedEffect(navController) { navController.isPlaying().collect { isPlaying = it } }
                    // One asked of somebody else, signed out or switched since, is dropped.
                    TvWatchlistPrompts(prompt?.takeIf { linker.promptStillValid() }, linker::answer) {
                        TvNavHost(navController, session, onAddServer = { addsServer = true })
                    }
                }
            }
        }
    }
}

/** Nothing in passing is said over a film, or over the story of a year. */
internal fun NavHostController.isPlaying(): Flow<Boolean> =
    currentBackStackEntryFlow.map { it.destination.hasRoute<PlayerRoute>() || it.destination.hasRoute<WrappedRoute>() }

/** Tells [TvToast] when a film starts and ends, and who is signed in. */
@Composable
internal fun TvToastsWaitForPlayback(
    navController: NavHostController,
    person: String?,
) {
    SideEffect { TvToast.person = person }
    LaunchedEffect(navController) { navController.isPlaying().collect(TvToast::setPlaying) }
    DisposableEffect(navController) { onDispose(TvToast::forget) }
}

/** Opens a `sashimi://` link over whatever is open, once somebody is signed in. */
@Composable
internal fun TvLinks(
    link: String?,
    take: () -> DeepLinkTarget?,
    navController: NavHostController,
    play: (PlayerRoute) -> Unit,
) = LaunchedEffect(link) {
    if (link == null) return@LaunchedEffect
    // Taken also when it leads nowhere: left there, it could open later for another account.
    when (val target = take()) {
        is DeepLinkTarget.Play -> play(PlayerRoute(itemId = target.itemId))
        is DeepLinkTarget.Detail -> navController.navigate(DetailRoute(target.itemId))
        is DeepLinkTarget.Channel -> play(PlayerRoute.channel(target.itemId))
        null -> Unit
    }
}

/** Who is signed in where, for the foot of the side menu. */
class TvAccount(
    val userName: String,
    val servers: List<ServerConfig>,
    val activeServerId: String?,
    val onSwitch: (serverId: String) -> Unit,
    val onAdd: () -> Unit,
)

@Composable
internal fun TvSections(
    items: List<SideMenuItem>,
    account: TvAccount,
    /** Something with the whole screen for now: signing in to another server. */
    cover: (@Composable () -> Unit)? = null,
    host: @Composable (NavHostController) -> Unit,
) {
    val navController = rememberNavController()
    val entry by navController.currentBackStackEntryAsState()
    // By the page's own type: a library can drop out of the menu while it is open, when
    // the server stops answering, and its page still needs the menu beside it.
    val section = entry?.section()
    val sections = rememberSectionsWith(section, items)
    val selectedKey = (section ?: SideMenuItem.Home).key
    val page = remember { FocusRequester() }
    val selectedLine = remember { FocusRequester() }
    val accountLine = remember { FocusRequester() }
    var menuHasFocus by remember { mutableStateOf(false) }
    var choosesServer by remember { mutableStateOf(false) }
    var entersAtAccount by remember { mutableStateOf(false) }
    val viewer = remember { ViewerInMenu() }
    // A page opened from a section (a title, the player) has the whole screen.
    val showsMenu = entry == null || section != null

    HomeOnServerChange(account.activeServerId, navController)
    // Back changes the section under a viewer who is in the menu. Moving through the menu
    // changes it too, but there focus is ahead: only follow what is still open.
    LaunchedEffect(selectedKey) {
        val current = navController.currentBackStackEntry?.section()?.key
        if (menuHasFocus && current == selectedKey) selectedLine.requestFocus()
    }

    // Back from something opened at the foot of the menu. The menu's own rule sends whoever
    // enters it to the open section, so it has to know that this is not that.
    fun focusAccountLine() {
        entersAtAccount = true
        accountLine.requestFocus()
        entersAtAccount = false
        viewer.isThere = true
    }
    // Focus returns to whatever covered the app: the server list at the foot of the menu, or Settings.
    val isCovered = cover != null
    var wasCovered by remember { mutableStateOf(false) }
    // Noted while composing, before the cover takes the focus.
    val cameFromMenu = remember { booleanArrayOf(false) }
    if (isCovered && !wasCovered) cameFromMenu[0] = cameFromMenu[0] || menuHasFocus
    LaunchedEffect(isCovered) {
        if (wasCovered && !isCovered) {
            if (cameFromMenu[0]) focusAccountLine() else page.requestFocus()
            cameFromMenu[0] = false
        }
        wasCovered = isCovered
    }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent {
                viewer.onKey(it, menuHasFocus)
                false
            }
            // Under a cover a screen reader must not wander through the app.
            .then(if (isCovered) Modifier.clearAndSetSemantics {} else Modifier),
    ) {
        TvPageFocus(isElsewhere = { isCovered || choosesServer || (menuHasFocus && viewer.isThere) }) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = if (showsMenu) TvMenuClosedWidth else 0.dp)
                    .focusRequester(page)
                    .focusGroup(),
            ) {
                // Not resumed under a cover: Home would go on refreshing and turning its hero.
                val owner = rememberLifecycleOwner(if (isCovered) Lifecycle.State.STARTED else Lifecycle.State.RESUMED)
                CompositionLocalProvider(LocalLifecycleOwner provides owner) { host(navController) }
            }
        }
        if (showsMenu) {
            TvSideMenu(
                entries = sections.map { TvMenuEntry(it.key, it.label.asString(), it.icon) },
                selectedKey = selectedKey,
                userName = account.userName,
                version = BuildConfig.VERSION_NAME,
                isOpen = menuHasFocus || choosesServer,
                selected = selectedLine,
                accountLine = accountLine,
                entersAtAccount = { entersAtAccount },
                onOpenChange = {
                    menuHasFocus = it
                    viewer.onMenuFocus(it)
                },
                onSelect = { chosen -> sections.firstOrNull { it.key == chosen.key }?.let(navController::openSection) },
                onLeave = { page.requestFocus() },
                onOpenAccount = { choosesServer = true },
            )
        }
        if (choosesServer) {
            ServerMenu(
                account = account,
                onClose = {
                    choosesServer = false
                    focusAccountLine()
                },
                Modifier.align(Alignment.BottomStart).offset(x = TvMargins.Side + 170.dp, y = -TvMargins.Vertical).width(ServerMenuWidth),
            )
        }
    }
    if (cover != null) {
        Box(
            Modifier
                .fillMaxSize()
                .background(SashimiBackground)
                // Takes a pointer's clicks between its buttons, which would reach the app underneath.
                .pointerInput(Unit) { detectTapGestures {} }
                .focusProperties { onExit = { if (requestedFocusDirection in TvArrows) cancelFocusChange() } }
                .focusGroup(),
        ) { cover() }
    }
}

private val LeavingKeys = setOf(Key.DirectionRight, Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/**
 * Whether the viewer went to the side menu. When nothing on a page has focus, at
 * launch or while one loads again after Back, Android focuses the first thing it
 * can, which is the menu: having focus there says nothing by itself.
 */
private class ViewerInMenu {
    var isThere = false
    private var isPressingLeft = false

    fun onKey(
        event: KeyEvent,
        menuHasFocus: Boolean,
    ) {
        val isDown = event.type == KeyEventType.KeyDown
        isPressingLeft = isDown && event.key == Key.DirectionLeft
        // Right and OK go on to the page: if it is still loading, focus follows once it can.
        if (isDown && menuHasFocus) isThere = event.key !in LeavingKeys
    }

    /** Left is the only way in by remote, and focus moves while the key is being handled. */
    fun onMenuFocus(hasFocus: Boolean) {
        isThere = hasFocus && isPressingLeft
    }
}

private val ServerMenuWidth = 280.dp

@Composable
private fun ServerMenu(
    account: TvAccount,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val addresses = rememberServerAddresses(account.servers, TvMenuAddressStyle, tvMenuAddressRoom(ServerMenuWidth))
    val saved =
        account.servers.map { server ->
            TvMenuRow(
                label = server.label,
                isCurrent = server.id == account.activeServerId,
                address = addresses[server.id],
                detail = server.originAmong(account.servers)?.asString(),
                onClick = {
                    onClose()
                    account.onSwitch(server.id)
                },
            )
        }
    val addServer = stringResource(R.string.home_add_server)
    TvMenu(
        stringResource(R.string.home_switch_server_title),
        saved +
            TvMenuRow(addServer, Icons.Filled.Add, startsGroup = true) {
                onClose()
                account.onAdd()
            },
        onClose,
        modifier,
    )
}

/** The sections and the pages they open. */
@Composable
private fun TvNavHost(
    navController: NavHostController,
    session: SessionManager,
    onAddServer: () -> Unit,
) = NavHost(
    navController = navController,
    startDestination = HomeRoute,
    modifier = Modifier.fillMaxSize(),
    // Sections change as focus moves down the menu: a fade would trail behind it.
    enterTransition = { EnterTransition.None },
    exitTransition = { ExitTransition.None },
) {
    composable<HomeRoute> {
        TvHomeScreen(
            onOpenDetail = { id, libraryName -> navController.navigate(DetailRoute(id, libraryName)) },
            onPlay = { id, fromBeginning ->
                navController.startPlaying(PlayerRoute(itemId = id, startFromBeginning = fromBeginning))
            },
            onOpenSeerrTarget = { navController.navigate(SeerrTitleRoute(it)) },
            onOpenWrapped = { navController.navigate(WrappedRoute(it)) },
            onOpenChannel = { navController.startPlaying(PlayerRoute.channel(it)) },
        )
    }
    composable<WrappedRoute> { entry ->
        TvWrappedRoute(entry.toRoute<WrappedRoute>().year, onClose = { navController.popBackStack<WrappedRoute>(inclusive = true) })
    }
    composable<DetailRoute> { entry ->
        TvDetailScreen(
            route = entry.toRoute<DetailRoute>(),
            onBack = { navController.popBackStack() },
            onOpen = { navController.navigate(it) },
            onOpenPerson = { navController.navigate(it) },
            onPlay = navController::play,
            onOpenSeerrTarget = { navController.navigate(SeerrTitleRoute(it)) },
        )
    }
    composable<PersonRoute> { entry ->
        // The source's own server even when it is the active one, so the page stays right after a switch.
        TvPersonScreen(entry.toRoute<PersonRoute>()) { navController.navigate(DetailRoute(it.item.id, serverId = it.serverId)) }
    }
    composable<PlayerRoute> { TvPlayerScreen(it.toRoute<PlayerRoute>(), onExit = { navController.popBackStack() }) }
    composable<SearchRoute> {
        TvSearchScreen(
            onOpenDetail = { id, serverId -> navController.navigate(DetailRoute(id, serverId = serverId)) },
            onPlay = { id, fromBeginning ->
                navController.startPlaying(PlayerRoute(itemId = id, startFromBeginning = fromBeginning))
            },
            onOpenSeerrTarget = { navController.navigate(SeerrTitleRoute(it)) },
        )
    }
    composable<LibraryBrowseRoute> { entry ->
        TvLibraryScreen(
            route = entry.toRoute<LibraryBrowseRoute>(),
            onOpenDetail = { id, libraryName -> navController.navigate(DetailRoute(id, libraryName)) },
            onPlay = { id, fromBeginning ->
                navController.startPlaying(PlayerRoute(itemId = id, startFromBeginning = fromBeginning))
            },
        )
    }
    composable<WatchlistRoute> {
        TvWatchlistScreen(
            onOpenDetail = { navController.navigate(DetailRoute(it)) },
            onOpenTitle = { navController.navigate(WatchlistTitleRoute.of(it)) },
            onPlay = { id, fromBeginning -> navController.startPlaying(PlayerRoute(itemId = id, startFromBeginning = fromBeginning)) },
            onAdd = { navController.navigate(WatchlistAddRoute) },
        )
    }
    composable<ListsRoute> {
        TvListsScreen(
            onOpenList = { navController.navigate(ListDetailRoute(it)) },
            onOpenWatchlist = { navController.navigate(WatchlistRoute) },
        )
    }
    composable<ListDetailRoute> { entry ->
        TvListDetailScreen(
            listId = entry.toRoute<ListDetailRoute>().listId,
            onBack = { navController.popBackStack() },
            onOpenDetail = { navController.navigate(DetailRoute(it)) },
            onPlay = { id, fromBeginning -> navController.startPlaying(PlayerRoute(itemId = id, startFromBeginning = fromBeginning)) },
        )
    }
    composable<WatchlistAddRoute> {
        TvWatchlistAddScreen(
            onOpenDetail = { navController.navigate(DetailRoute(it)) },
            onOpenTitle = { navController.navigate(WatchlistTitleRoute.of(it)) },
        )
    }
    composable<WatchlistTitleRoute> { entry ->
        TvWatchlistTitleScreen(
            ref = entry.toRoute<WatchlistTitleRoute>().ref(),
            onOpenRequestsSettings = { navController.navigate(RequestsSettingsRoute) },
            onOpenLibraryItem = { id ->
                navController.navigate(DetailRoute(id)) { popUpTo<WatchlistTitleRoute> { inclusive = true } }
            },
        )
    }
    composable<RequestsRoute> {
        TvRequestsScreen(
            onOpen = { navController.navigate(SeerrTitleRoute(it)) },
            onSignIn = { navController.navigate(RequestsSettingsRoute) },
        )
    }
    composable<SeerrTitleRoute> { entry ->
        TvRequestTitleScreen(
            target = entry.toRoute<SeerrTitleRoute>().target(),
            onOpenLibraryItem = { navController.navigate(DetailRoute(it)) },
        )
    }
    composable<ChannelGuideRoute> {
        val use24Hour by ServiceLocator.appSettings.use24HourTime.collectAsStateWithLifecycle()
        TvGuideScreen(use24Hour, onWatch = { navController.startPlaying(PlayerRoute.channel(it.id)) })
    }
    composable<ServerDashboardRoute> {
        AdminPage { vm -> TvDashboardScreen(onClose = { navController.popBackStack(HomeRoute, inclusive = false) }, vm) }
    }
    val openWrapped = { navController.navigate(WrappedRoute()) }
    composable<SettingsRoute> { TvSettingsScreen(session, onAddServer, openWrapped) }
    composable<RequestsSettingsRoute> { TvSettingsScreen(session, onAddServer, openWrapped, start = TvSettingsSection.REQUESTS) }
}

/**
 * Opens a section on top of Home alone. Home stays underneath, so it keeps its
 * place, and Back from any section goes there first and then leaves the app.
 */
internal fun NavHostController.openSection(item: SideMenuItem) {
    if (item == SideMenuItem.Home) {
        popBackStack(HomeRoute, inclusive = false)
        return
    }
    val route = item.route ?: return
    navigate(route) {
        popUpTo(graph.findStartDestination().id)
        launchSingleTop = true
    }
}

/** Two players must never decode at once: the theme song and trailer stop first. */
private fun NavHostController.startPlaying(route: PlayerRoute) {
    DetailAmbience.stopForPlayback()
    play(route)
}

private val SideMenuItem.route: Any?
    get() =
        when (this) {
            SideMenuItem.Home -> HomeRoute
            SideMenuItem.Search -> SearchRoute
            SideMenuItem.Watchlist -> WatchlistRoute
            is SideMenuItem.Library -> LibraryBrowseRoute(id, name, collectionType)
            SideMenuItem.Lists -> ListsRoute
            SideMenuItem.Requests -> RequestsRoute
            SideMenuItem.Dashboard -> ServerDashboardRoute
            SideMenuItem.Channels -> ChannelGuideRoute
            SideMenuItem.Settings -> SettingsRoute
            SideMenuItem.Downloads -> null
        }

private val PlainSections =
    listOf(
        SideMenuItem.Home,
        SideMenuItem.Search,
        SideMenuItem.Watchlist,
        SideMenuItem.Lists,
        SideMenuItem.Requests,
        SideMenuItem.Dashboard,
        SideMenuItem.Channels,
        SideMenuItem.Settings,
    )

/** The section this back stack entry shows, or null for a page opened from one: a title, the player. */
private fun NavBackStackEntry.section(): SideMenuItem? {
    if (destination.hasRoute<LibraryBrowseRoute>()) {
        val library = toRoute<LibraryBrowseRoute>()
        return SideMenuItem.Library(library.libraryId, library.libraryName, library.collectionType)
    }
    if (destination.hasRoute<RequestsSettingsRoute>()) return SideMenuItem.Settings
    return PlainSections.firstOrNull { item -> item.route?.let { destination.hasRoute(it::class) } == true }
}

/** The menu's [items], with the open [section] in its old place when it has just dropped out of them. */
@Composable
private fun rememberSectionsWith(
    section: SideMenuItem?,
    items: List<SideMenuItem>,
): List<SideMenuItem> {
    val lastPlace = remember { intArrayOf(items.size) }
    val place = items.indexOfFirst { it.key == section?.key }
    if (section == null || place >= 0) {
        SideEffect { if (place >= 0) lastPlace[0] = place }
        return items
    }
    return items.toMutableList().apply { add(lastPlace[0].coerceAtMost(size), section) }
}

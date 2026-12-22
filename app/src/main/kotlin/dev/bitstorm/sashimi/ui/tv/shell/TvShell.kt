package dev.bitstorm.sashimi.ui.tv.shell

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.herotrailer.DetailAmbience
import dev.bitstorm.sashimi.ui.components.LocalShowQualityBadges
import dev.bitstorm.sashimi.ui.components.LocalShowReviewRatings
import dev.bitstorm.sashimi.ui.components.LocalUseEpisodeRatings
import dev.bitstorm.sashimi.ui.nav.DetailRoute
import dev.bitstorm.sashimi.ui.nav.HomeRoute
import dev.bitstorm.sashimi.ui.nav.LibraryBrowseRoute
import dev.bitstorm.sashimi.ui.nav.ListsRoute
import dev.bitstorm.sashimi.ui.nav.PersonRoute
import dev.bitstorm.sashimi.ui.nav.PlayerRoute
import dev.bitstorm.sashimi.ui.nav.RequestsRoute
import dev.bitstorm.sashimi.ui.nav.SearchRoute
import dev.bitstorm.sashimi.ui.nav.ServerDashboardRoute
import dev.bitstorm.sashimi.ui.nav.SettingsRoute
import dev.bitstorm.sashimi.ui.nav.WatchlistRoute
import dev.bitstorm.sashimi.ui.shell.SideMenuViewModel
import dev.bitstorm.sashimi.ui.shell.icon
import dev.bitstorm.sashimi.ui.shell.label
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.auth.TvAddServer
import dev.bitstorm.sashimi.ui.tv.detail.TvDetailScreen
import dev.bitstorm.sashimi.ui.tv.focus.TvMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.TvPageFocus
import dev.bitstorm.sashimi.ui.tv.home.TvHomeScreen
import dev.bitstorm.sashimi.ui.tv.player.TvPlayerScreen

/** The signed-in TV app: the side menu beside whichever section it opened. */
@Composable
fun TvShell(session: SessionManager) {
    val sideMenu: SideMenuViewModel = viewModel()
    val items by sideMenu.items.collectAsStateWithLifecycle()
    val user by session.currentUser.collectAsStateWithLifecycle()
    val servers by session.servers.collectAsStateWithLifecycle()
    val activeServerId by session.activeServerId.collectAsStateWithLifecycle()
    var addsServer by rememberSaveable { mutableStateOf(false) }
    if (addsServer) {
        TvAddServer(onDone = { addsServer = false })
        return
    }
    val showQualityBadges by ServiceLocator.appSettings.showQualityBadges.collectAsStateWithLifecycle()
    val showReviewRatings by ServiceLocator.appSettings.showReviewRatings.collectAsStateWithLifecycle()
    val useEpisodeRatings by ServiceLocator.appSettings.useEpisodeRatings.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalShowQualityBadges provides showQualityBadges,
        LocalShowReviewRatings provides showReviewRatings,
        LocalUseEpisodeRatings provides useEpisodeRatings,
    ) {
        TvSections(
            items = SideMenu.onTelevision(items),
            account =
                TvAccount(
                    userName = user?.name ?: "Account",
                    servers = servers,
                    activeServerId = activeServerId,
                    onSwitch = session::switchServer,
                    onAdd = { addsServer = true },
                ),
        ) { navController -> TvNavHost(navController) }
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
    navController: NavHostController = rememberNavController(),
    host: @Composable (NavHostController) -> Unit,
) {
    val entry by navController.currentBackStackEntryAsState()
    val selectedKey = entry?.let { e -> items.firstOrNull { e.shows(it) }?.key }
    val page = remember { FocusRequester() }
    val menu = remember { FocusRequester() }
    var menuHasFocus by remember { mutableStateOf(false) }
    var choosesServer by remember { mutableStateOf(false) }
    var entersAtAccount by remember { mutableStateOf(false) }
    // A page opened from a section (a title, the player) has the whole screen.
    val showsMenu = entry == null || selectedKey != null

    // Android focuses the first thing it can at launch, which is the menu. Only a viewer
    // who has pressed something is there on purpose.
    val hasPressed = remember { booleanArrayOf(false) }
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent {
            hasPressed[0] = true
            false
        },
    ) {
        TvPageFocus(isElsewhere = { choosesServer || (menuHasFocus && hasPressed[0]) }) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = if (showsMenu) TvMenuClosedWidth else 0.dp)
                    .focusRequester(page)
                    .focusGroup(),
            ) { host(navController) }
        }
        if (showsMenu) {
            TvSideMenu(
                entries = items.map { TvMenuEntry(it.key, it.label, it.icon) },
                selectedKey = selectedKey ?: SideMenuItem.Home.key,
                userName = account.userName,
                version = BuildConfig.VERSION_NAME,
                isOpen = menuHasFocus || choosesServer,
                focusRequester = menu,
                entersAtAccount = entersAtAccount,
                onOpenChange = {
                    menuHasFocus = it
                    if (it) entersAtAccount = false
                },
                onSelect = { chosen -> items.firstOrNull { it.key == chosen.key }?.let(navController::openSection) },
                onLeave = { page.requestFocus() },
                onOpenAccount = {
                    choosesServer = true
                    entersAtAccount = true
                },
            )
        }
        if (choosesServer) {
            ServerMenu(
                account = account,
                onClose = {
                    choosesServer = false
                    menu.requestFocus()
                },
                Modifier.align(Alignment.BottomStart).offset(x = TvMargins.Side + 170.dp, y = -TvMargins.Vertical).width(280.dp),
            )
        }
    }
}

@Composable
private fun ServerMenu(
    account: TvAccount,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val saved =
        account.servers.map { server ->
            TvMenuRow(
                label = "${server.name} (${server.username})",
                isCurrent = server.id == account.activeServerId,
                onClick = {
                    onClose()
                    account.onSwitch(server.id)
                },
            )
        }
    TvMenu(
        "Switch Server",
        saved + TvMenuRow("Add Server", Icons.Filled.Add, startsGroup = true, onClick = account.onAdd),
        onClose,
        modifier,
    )
}

/** The sections, and later the pages they open. Until its PR lands, a section shows only its name. */
@Composable
private fun TvNavHost(navController: NavHostController) =
    NavHost(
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
                    navController.play(PlayerRoute(itemId = id, startFromBeginning = fromBeginning))
                },
            )
        }
        composable<DetailRoute> { entry ->
            TvDetailScreen(
                route = entry.toRoute<DetailRoute>(),
                onBack = { navController.popBackStack() },
                onOpen = { navController.navigate(it) },
                onOpenPerson = { navController.navigate(it) },
                onPlay = navController::play,
            )
        }
        composable<PersonRoute> { TvComingSoon(it.toRoute<PersonRoute>().name) }
        composable<PlayerRoute> { TvPlayerScreen(it.toRoute<PlayerRoute>(), onExit = { navController.popBackStack() }) }
        composable<SearchRoute> { TvComingSoon("Search") }
        composable<WatchlistRoute> { TvComingSoon("Watchlist") }
        composable<LibraryBrowseRoute> { TvComingSoon(it.toRoute<LibraryBrowseRoute>().libraryName) }
        composable<ListsRoute> { TvComingSoon("Lists") }
        composable<RequestsRoute> { TvComingSoon("Requests") }
        composable<ServerDashboardRoute> { TvComingSoon("Dashboard") }
        composable<SettingsRoute> { TvComingSoon("Settings") }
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
private fun NavHostController.play(route: PlayerRoute) {
    DetailAmbience.stopForPlayback()
    navigate(route)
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
            SideMenuItem.Settings -> SettingsRoute
            SideMenuItem.Downloads -> null
        }

/** Whether this back stack entry is [item]'s own page. */
private fun NavBackStackEntry.shows(item: SideMenuItem): Boolean {
    val route = item.route ?: return false
    if (!destination.hasRoute(route::class)) return false
    return item !is SideMenuItem.Library || toRoute<LibraryBrowseRoute>().libraryId == item.id
}

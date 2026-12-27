package dev.bitstorm.sashimi.ui.remote

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavHostController
import dev.bitstorm.sashimi.core.remote.RemoteCommand
import dev.bitstorm.sashimi.core.remote.RemoteMessageBoard
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.ui.nav.HomeRoute

/** Names the server the app went on to by itself, for as long as it takes to read. */
@Composable
internal fun rememberServerMoved(session: SessionManager): RemoteMessageBoard {
    val scope = rememberCoroutineScope()
    val board = remember(session) { RemoteMessageBoard(scope) }
    LaunchedEffect(session) {
        session.movedTo.collect { board.show(RemoteCommand.DisplayMessage(null, "Switched to “${it.name}”", MOVED_MS)) }
    }
    return board
}

/** Nothing of the old server may stay open, above Home or under it: the new one numbers its titles too. */
@Composable
internal fun HomeOnServerChange(
    activeServerId: String?,
    navController: NavHostController,
    /** Whether the page that is open has nothing of a server's, and may stay. */
    stays: () -> Boolean = { false },
) {
    var shownServer by rememberSaveable { mutableStateOf(activeServerId) }
    LaunchedEffect(activeServerId) {
        if (activeServerId == shownServer) return@LaunchedEffect
        shownServer = activeServerId
        if (!stays()) navController.popBackStack(HomeRoute, inclusive = false)
    }
}

private const val MOVED_MS = 6_000L

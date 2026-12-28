package dev.bitstorm.sashimi.ui.tv.auth

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.auth.AuthUiState
import dev.bitstorm.sashimi.ui.auth.AuthViewModel
import dev.bitstorm.sashimi.ui.auth.AuthViewModelFactory
import dev.bitstorm.sashimi.ui.plex.PLEX_EXPIRED
import dev.bitstorm.sashimi.ui.plex.PlexConnectMaker
import dev.bitstorm.sashimi.ui.plex.noLongerSharedText
import dev.bitstorm.sashimi.ui.plex.plexLeftOutText
import dev.bitstorm.sashimi.ui.plex.unsharedText
import dev.bitstorm.sashimi.ui.plex.unsharedTitle
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.util.asString

/** Add Server: the sign-in steps over a live session, which stays as it was unless one succeeds. */
@Composable
fun TvAddServer(onDone: () -> Unit) = TvAddServer(onDone, ServiceLocator.offersPlex)

@Composable
internal fun TvAddServer(
    onDone: () -> Unit,
    offersPlex: Boolean,
    signInFactory: ViewModelProvider.Factory = AuthViewModelFactory(forTelevision = true),
    plexConnect: PlexConnectMaker = ServiceLocator::plexConnect,
) {
    var picked by rememberSaveable { mutableStateOf(if (offersPlex) null else ServerKind.JELLYFIN) }
    val toChoice = { picked = null }
    when (picked) {
        null -> {
            BackHandler(onBack = onDone)
            TvConnectChoice(onChoose = { picked = it })
        }
        ServerKind.JELLYFIN ->
            TvSignInScreen(rememberSignIn(signInFactory), onLeave = if (offersPlex) toChoice else onDone, onComplete = onDone)
        ServerKind.PLEX -> TvPlexConnect(target = null, onCancel = toChoice, onDone = onDone, make = plexConnect)
    }
}

/**
 * The app while nobody is signed in. An expired session goes back to its own server's sign-in;
 * otherwise it asks what kind of server, where there is more than one to choose from.
 */
@Composable
internal fun TvSignedOut(
    session: SessionManager,
    offersPlex: Boolean,
    signInFactory: ViewModelProvider.Factory,
    plexConnect: PlexConnectMaker,
) {
    val logoutReason by session.logoutReason.collectAsStateWithLifecycle()
    var picked by rememberSaveable { mutableStateOf<ServerKind?>(null) }
    val toChoice = {
        picked = null
        session.consumeLogoutReason()
    }
    val leave = toChoice.takeIf { offersPlex }
    val server = session.activeServer
    when {
        logoutReason == LogoutReason.SESSION_EXPIRED ->
            if (server?.kind == ServerKind.PLEX) {
                TvPlexConnect(server, onCancel = toChoice, onDone = toChoice, message = PLEX_EXPIRED.asString(), make = plexConnect)
            } else {
                JellyfinAgain(server, signInFactory, onLeave = leave, onComplete = session::consumeLogoutReason)
            }
        !offersPlex || picked == ServerKind.JELLYFIN -> TvSignInScreen(rememberSignIn(signInFactory), onLeave = leave)
        picked == ServerKind.PLEX -> TvPlexConnect(target = null, onCancel = toChoice, onDone = toChoice, make = plexConnect)
        else -> {
            val gone = server.takeIf { logoutReason == LogoutReason.NO_LONGER_SHARED }
            TvConnectChoice(noLongerSharedText(gone)?.asString()) { picked = it }
        }
    }
}

/** Signing in again to a saved server whose session had expired. */
@Composable
internal fun TvSignInAgain(
    server: ServerConfig,
    signInFactory: ViewModelProvider.Factory,
    plexConnect: PlexConnectMaker,
    onDone: () -> Unit,
) {
    if (server.kind == ServerKind.PLEX) {
        TvPlexConnect(server, onCancel = onDone, onDone = onDone, message = PLEX_EXPIRED.asString(), make = plexConnect)
    } else {
        JellyfinAgain(server, signInFactory, onLeave = onDone, onComplete = onDone)
    }
}

/** The same [server] again, with its address and name already filled in. */
@Composable
private fun JellyfinAgain(
    server: ServerConfig?,
    factory: ViewModelProvider.Factory,
    onLeave: (() -> Unit)?,
    onComplete: () -> Unit,
) {
    val auth = rememberSignIn(factory)
    LaunchedEffect(auth) {
        // Only a form nobody has used yet: a recreated activity finds this one as it was left.
        if (server != null && auth.state.value == AuthUiState()) auth.signInAgain(server.url, server.username)
    }
    TvSignInScreen(auth, message = stringResource(R.string.auth_session_expired), onLeave = onLeave, onComplete = onComplete)
}

/** Lives only while a sign-in screen shows, so the next one never finds this one's password or finished code. */
@Composable
private fun rememberSignIn(factory: ViewModelProvider.Factory): AuthViewModel = viewModel(rememberViewModelStoreOwner(), factory = factory)

/** Asks whether to remove a Plex server its account can't use any more. */
@Composable
internal fun TvUnsharedServer(
    server: ServerConfig,
    onAnswer: (removes: Boolean) -> Unit,
) = TvDialog(
    unsharedTitle(server).asString(),
    unsharedText(server).asString(),
    dismissLabel = stringResource(R.string.common_not_now),
    onDismiss = { onAnswer(false) },
    confirmLabel = stringResource(R.string.common_remove),
    onConfirm = { onAnswer(true) },
)

/** The servers that were picked and not added. */
@Composable
internal fun TvPlexLeftOut(
    names: List<String>,
    onDismiss: () -> Unit,
) = TvDialog(
    stringResource(R.string.plex_left_out_title),
    plexLeftOutText(names).asString(),
    dismissLabel = stringResource(R.string.common_ok),
    onDismiss = onDismiss,
)

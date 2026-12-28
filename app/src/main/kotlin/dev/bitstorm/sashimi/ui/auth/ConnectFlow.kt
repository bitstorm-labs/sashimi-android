package dev.bitstorm.sashimi.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.plex.PLEX_EXPIRED
import dev.bitstorm.sashimi.ui.plex.PlexConnectMaker
import dev.bitstorm.sashimi.ui.plex.noLongerSharedText
import dev.bitstorm.sashimi.ui.plex.plexLeftOutText
import dev.bitstorm.sashimi.ui.plex.unsharedText
import dev.bitstorm.sashimi.ui.plex.unsharedTitle
import dev.bitstorm.sashimi.ui.util.asString

/**
 * The app while nobody is signed in. An expired session goes back to its own server's sign-in;
 * otherwise it asks what kind of server, where there is more than one to choose from.
 */
@Composable
internal fun SignedOut(
    session: SessionManager,
    offersPlex: Boolean = ServiceLocator.offersPlex,
    signInFactory: ViewModelProvider.Factory = AuthViewModelFactory(),
    plexConnect: PlexConnectMaker = ServiceLocator::plexConnect,
) {
    val logoutReason by session.logoutReason.collectAsStateWithLifecycle()
    val hasExpired = logoutReason == LogoutReason.SESSION_EXPIRED
    val expiredPlex = session.activeServer?.takeIf { hasExpired && it.kind == ServerKind.PLEX }
    var picked by rememberSaveable { mutableStateOf<ServerKind?>(null) }
    val toChoice = {
        picked = null
        session.consumeLogoutReason()
    }
    when {
        expiredPlex != null ->
            Box(Modifier.safeDrawingPadding()) {
                PlexConnectScreen(expiredPlex, onCancel = toChoice, onDone = toChoice, banner = PLEX_EXPIRED.asString(), make = plexConnect)
            }
        offersPlex && picked == null && !hasExpired -> {
            val gone = session.activeServer.takeIf { logoutReason == LogoutReason.NO_LONGER_SHARED }
            ConnectChoice(onChoose = { picked = it }, Modifier.safeDrawingPadding(), message = noLongerSharedText(gone)?.asString())
        }
        offersPlex && picked == ServerKind.PLEX && !hasExpired ->
            Box(Modifier.safeDrawingPadding()) {
                PlexConnectScreen(target = null, onCancel = toChoice, onDone = toChoice, make = plexConnect)
            }
        else -> {
            val vm: AuthViewModel = viewModel(key = "root-auth", factory = signInFactory)
            val leave = {
                vm.reset()
                toChoice()
            }
            // Outside the form's own Back, which first undoes a step there.
            BackHandler(enabled = offersPlex, onBack = leave)
            LaunchedEffect(logoutReason) { vm.prefillExpired() }
            AuthScreen(
                viewModel = vm,
                banner = if (hasExpired) stringResource(R.string.auth_session_expired) else null,
                onCancel = if (offersPlex) leave else null,
                onComplete = { session.consumeLogoutReason() },
            )
        }
    }
}

/** Add Server, over the signed-in app. */
@Composable
internal fun AddServerSheet(
    onClose: () -> Unit,
    offersPlex: Boolean = ServiceLocator.offersPlex,
    signInFactory: ViewModelProvider.Factory = AuthViewModelFactory(),
    plexConnect: PlexConnectMaker = ServiceLocator::plexConnect,
) {
    var picked by rememberSaveable { mutableStateOf(if (offersPlex) null else ServerKind.JELLYFIN) }
    val toChoice = { picked = null }
    when (picked) {
        null -> FullScreenDialog(onClose) { ConnectChoice(onChoose = { picked = it }, onCancel = onClose) }
        ServerKind.JELLYFIN -> {
            val vm: AuthViewModel = viewModel(key = "add-server", factory = signInFactory)
            AuthSheet(vm, onCancel = if (offersPlex) toChoice else onClose, onComplete = onClose)
        }
        ServerKind.PLEX -> PlexConnectSheet(target = null, onCancel = toChoice, onDone = onClose, plexConnect)
    }
}

/** Signing in again to [server], which somebody switched to, over the app as it is. */
@Composable
internal fun SignInAgainSheet(
    server: ServerConfig,
    onClose: () -> Unit,
    signInFactory: ViewModelProvider.Factory = AuthViewModelFactory(),
    plexConnect: PlexConnectMaker = ServiceLocator::plexConnect,
) {
    if (server.kind == ServerKind.PLEX) {
        PlexConnectSheet(server, onCancel = onClose, onDone = onClose, plexConnect)
        return
    }
    val vm: AuthViewModel = viewModel(key = "reauth-${server.id}", factory = signInFactory)
    LaunchedEffect(server.id) { vm.prefill(serverUrl = server.url, username = server.username) }
    AuthSheet(vm, onCancel = onClose, onComplete = onClose)
}

@Composable
private fun PlexConnectSheet(
    target: ServerConfig?,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    make: PlexConnectMaker,
) = FullScreenDialog(onCancel) {
    PlexConnectScreen(target, onCancel, onDone, banner = if (target != null) PLEX_EXPIRED.asString() else null, make = make)
}

@Composable
private fun FullScreenDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) = Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
}

/** Asks whether to remove a Plex server its account can't use any more. */
@Composable
internal fun UnsharedServerDialog(session: SessionManager) {
    val server by session.unsharedServer.collectAsStateWithLifecycle()
    val shown = server ?: return
    AlertDialog(
        onDismissRequest = { session.answerUnshared(removes = false) },
        title = { Text(unsharedTitle(shown).asString()) },
        text = { Text(unsharedText(shown).asString()) },
        confirmButton = {
            TextButton(
                onClick = { session.answerUnshared(removes = true) },
            ) { Text(stringResource(R.string.common_remove)) }
        },
        dismissButton = {
            TextButton(
                onClick = { session.answerUnshared(removes = false) },
            ) { Text(stringResource(R.string.common_not_now)) }
        },
    )
}

/** Names the servers that were picked and not added. */
@Composable
internal fun PlexLeftOutDialog(session: SessionManager) {
    val names by session.plexLeftOut.collectAsStateWithLifecycle()
    if (names.isEmpty()) return
    val close = { session.reportPlexLeftOut(emptyList()) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.plex_left_out_title)) },
        text = { Text(plexLeftOutText(names).asString()) },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.common_ok)) } },
    )
}

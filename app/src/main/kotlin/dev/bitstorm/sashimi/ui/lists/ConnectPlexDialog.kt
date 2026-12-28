package dev.bitstorm.sashimi.ui.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.ConnectPlexOutcome
import dev.bitstorm.sashimi.core.seerr.PlexPin
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.requests.openPlexSignIn
import dev.bitstorm.sashimi.ui.requests.returnToApp
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** A PlexPin survives the activity (and the process) being killed behind Plex's page. */
internal val PinSaver =
    listSaver<PlexPin?, Any>(
        save = { pin -> if (pin == null) emptyList() else listOf(pin.id, pin.code) },
        restore = { saved -> if (saved.size == 2) PlexPin(saved[0] as Int, saved[1] as String) else null },
    )

/**
 * Connect (or Reconnect) Plex for the Watchlist, from the Watchlist or
 * Settings › Plex: Plex's sign-in page in a Custom Tab, then the PIN is polled
 * and its token handed to the plugin. The flow runs on the app scope, so it
 * outlives this dialog while the Custom Tab covers it. The PIN and any error
 * are saved state: if Android kills the app behind Plex's page, the dialog
 * comes back with it and polls the same PIN (#235). The token is never kept.
 */
@Composable
fun ConnectPlexDialog(
    onDismiss: () -> Unit,
    onLinked: () -> Unit,
) {
    val context = LocalContext.current
    var error by rememberSaveable { mutableStateOf<UiText?>(null) }
    var pin by rememberSaveable(stateSaver = PinSaver) { mutableStateOf<PlexPin?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val open = remember { AtomicBoolean(true) }
    val currentOnLinked by rememberUpdatedState(onLinked)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    DisposableEffect(Unit) { onDispose { open.set(false) } }

    LaunchedEffect(attempt) {
        // An error shown before the app was recreated stays until Try Again.
        if (error != null) return@LaunchedEffect
        ServiceLocator.appScope.launch(Dispatchers.Main) {
            val app = context.applicationContext
            val outcome =
                ServiceLocator.watchlistConnectPlex.run(
                    resume = pin,
                    onPin = { new ->
                        pin = new
                        openPlexSignIn(context, ServiceLocator.plexSignIn.webSignInUrl(new))
                    },
                    onToken = { returnToApp(app) },
                    stillWaiting = { open.get() },
                )
            // This dialog is gone (closed, or recreated and polling again). Leave its state be.
            if (!open.get()) return@launch
            pin = null
            when (outcome) {
                ConnectPlexOutcome.Linked -> currentOnLinked()
                // The app-wide prompt asks whether to switch accounts.
                // Abandoned with the dialog still open: somebody else is signed in now.
                ConnectPlexOutcome.Conflict, ConnectPlexOutcome.Abandoned -> currentOnDismiss()
                else -> error = connectPlexMessage(outcome)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.lists_connect_plex)) },
        text = {
            val message = error
            if (message != null) {
                Text(message.asString())
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = SashimiAccent)
                    Text(stringResource(R.string.lists_waiting_plex))
                }
            }
        },
        confirmButton = {
            if (error != null) {
                TextButton(onClick = {
                    error = null
                    pin = null
                    attempt++
                }) { Text(stringResource(R.string.common_try_again)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** What a failed Connect Plex tells the person. */
internal fun connectPlexMessage(outcome: ConnectPlexOutcome): UiText =
    when (outcome) {
        ConnectPlexOutcome.CouldNotStart -> uiText(R.string.plex_sign_in_start_failed)
        ConnectPlexOutcome.Expired -> uiText(R.string.plex_code_expired)
        ConnectPlexOutcome.Rejected -> uiText(R.string.plex_sign_in_rejected)
        ConnectPlexOutcome.PlexUnreachable -> uiText(R.string.plex_unreachable)
        is ConnectPlexOutcome.Failed -> watchlistErrorMessage(outcome.error)
        ConnectPlexOutcome.Linked, ConnectPlexOutcome.Conflict, ConnectPlexOutcome.Abandoned -> UiText.Raw("")
    }

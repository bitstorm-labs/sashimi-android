package dev.bitstorm.sashimi.ui.lists

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.LinkPrompt
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.UiText

/**
 * The Watchlist's Plex questions and notices, hosted once over the whole app:
 * Requests sign-in can link the Watchlist from Settings, so they can't live on
 * the Watchlist screen. "Also sync your Watchlist with this Plex account?"
 * after a Plex sign-in to Requests; "Sync your Watchlist with Plex account X instead?"
 * when another account is linked; "Your Watchlist now syncs with Plex" after a
 * first automatic link.
 */
@Composable
internal fun WatchlistLinkPrompts(
    /** Something has the whole screen: the player, or Wrapped. A notice waits for it to close. */
    isBusy: Boolean,
    /** Who is signed in: what was said to one is taken off the screen for the next. */
    account: String?,
    modifier: Modifier = Modifier,
    linker: WatchlistPlexLinker<UiText> = ServiceLocator.watchlistLinker,
) {
    val context = LocalContext.current
    val prompt by linker.prompt.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val busy by rememberUpdatedState(isBusy)
    LaunchedEffect(
        linker,
        account,
    ) { linker.notices(snapshotFlow { busy }).collect { snackbar.showSnackbar(it.resolve(context.resources)) } }

    // One that is up already goes, rather than staying over the film.
    LaunchedEffect(isBusy) { if (isBusy) snackbar.currentSnackbarData?.dismiss() }

    SnackbarHost(snackbar, modifier)

    // A question asked for another person (signed out or switched since) is dropped, never shown.
    when (val p = prompt?.takeIf { linker.promptStillValid() }) {
        // The Jellyfin server keeps the token, so this is asked, never assumed. "Not now" is the safe default.
        LinkPrompt.Offer ->
            AlertDialog(
                onDismissRequest = { linker.answer(false) },
                text = {
                    Text(
                        stringResource(R.string.lists_sync_explained),
                    )
                },
                confirmButton = { TextButton(onClick = { linker.answer(true) }) { Text(stringResource(R.string.lists_sync)) } },
                dismissButton = { TextButton(onClick = { linker.answer(false) }) { Text(stringResource(R.string.common_not_now)) } },
            )
        is LinkPrompt.Replace ->
            AlertDialog(
                onDismissRequest = { linker.answer(false) },
                text = { Text(stringResource(R.string.lists_sync_instead, p.username)) },
                confirmButton = { TextButton(onClick = { linker.answer(true) }) { Text(stringResource(R.string.lists_switch)) } },
                dismissButton = { TextButton(onClick = { linker.answer(false) }) { Text(stringResource(R.string.lists_keep)) } },
            )
        null -> Unit
    }
}

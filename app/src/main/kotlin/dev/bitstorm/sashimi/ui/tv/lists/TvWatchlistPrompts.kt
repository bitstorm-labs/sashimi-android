package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.LinkPrompt
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvPageFocus

/**
 * The Watchlist's questions about Plex, over whichever page is open: signing in
 * to Requests can ask one too. The page leaves the focus alone until it is
 * answered, and gets it back then.
 */
@Composable
internal fun TvWatchlistPrompts(
    prompt: LinkPrompt?,
    onAnswer: (yes: Boolean) -> Unit,
    page: @Composable () -> Unit,
) {
    val pageFocus = remember { FocusRequester() }
    val isAsking by rememberUpdatedState(prompt != null)
    Box(Modifier.focusRequester(pageFocus).focusGroup()) { TvPageFocus({ isAsking }, page) }
    val answer = { yes: Boolean ->
        onAnswer(yes)
        pageFocus.requestFocus()
        Unit
    }
    when (prompt) {
        // The server keeps the sign-in, so this is asked, never assumed.
        LinkPrompt.Offer ->
            TvDialog(
                title = stringResource(R.string.lists_sync_title),
                text = stringResource(R.string.lists_sync_explained),
                dismissLabel = stringResource(R.string.lists_not_now_title),
                onDismiss = { answer(false) },
                confirmLabel = stringResource(R.string.lists_sync),
                onConfirm = { answer(true) },
            )
        is LinkPrompt.Replace ->
            TvDialog(
                title = stringResource(R.string.lists_switch_title),
                text = stringResource(R.string.lists_sync_instead, prompt.username),
                dismissLabel = stringResource(R.string.lists_keep),
                onDismiss = { answer(false) },
                confirmLabel = stringResource(R.string.lists_switch),
                onConfirm = { answer(true) },
            )
        null -> Unit
    }
}

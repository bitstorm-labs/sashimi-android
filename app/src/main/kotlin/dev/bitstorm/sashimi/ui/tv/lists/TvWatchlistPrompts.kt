package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.runtime.Composable
import dev.bitstorm.sashimi.core.lists.LinkPrompt
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog

/**
 * The Watchlist's questions about Plex, over whichever page is open: signing in
 * to Requests can ask one too. [onAnswered] moves focus back to the page.
 */
@Composable
internal fun TvWatchlistPrompts(
    prompt: LinkPrompt?,
    onAnswer: (yes: Boolean) -> Unit,
    onAnswered: () -> Unit,
) {
    val answer = { yes: Boolean ->
        onAnswer(yes)
        onAnswered()
    }
    when (prompt) {
        // The server keeps the sign-in, so this is asked, never assumed.
        LinkPrompt.Offer ->
            TvDialog(
                title = "Sync your Watchlist?",
                text = "Also sync your Watchlist with this Plex account? Your Jellyfin server will keep a Plex sign-in to do it.",
                dismissLabel = "Not Now",
                onDismiss = { answer(false) },
                confirmLabel = "Sync",
                onConfirm = { answer(true) },
            )
        is LinkPrompt.Replace ->
            TvDialog(
                title = "Switch Plex account?",
                text = "Sync your Watchlist with Plex account ${prompt.username} instead?",
                dismissLabel = "Keep",
                onDismiss = { answer(false) },
                confirmLabel = "Switch",
                onConfirm = { answer(true) },
            )
        null -> Unit
    }
}

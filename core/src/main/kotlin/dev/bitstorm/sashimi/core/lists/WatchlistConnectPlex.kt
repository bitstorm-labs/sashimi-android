package dev.bitstorm.sashimi.core.lists

import dev.bitstorm.sashimi.core.plex.PlexAccountCheck
import dev.bitstorm.sashimi.core.plex.PlexAccountStore
import dev.bitstorm.sashimi.core.seerr.PlexPin
import dev.bitstorm.sashimi.core.seerr.PlexPinSignIn
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** What the Watchlist's Connect Plex came to. */
sealed interface ConnectPlexOutcome {
    data object Linked : ConnectPlexOutcome

    /** Another Plex account is linked: the app-wide prompt asks whether to switch. */
    data object Conflict : ConnectPlexOutcome

    /** The dialog went away before Plex answered, or somebody else has signed in. Nothing to show. */
    data object Abandoned : ConnectPlexOutcome

    data object CouldNotStart : ConnectPlexOutcome

    data object Expired : ConnectPlexOutcome

    data object Rejected : ConnectPlexOutcome

    data object PlexUnreachable : ConnectPlexOutcome

    data class Failed(
        val error: Throwable,
    ) : ConnectPlexOutcome
}

/**
 * Connect (or Reconnect) Plex for the Watchlist: a PIN, then it is polled and
 * its token handed to the plugin. A strong PIN goes with Plex's own sign-in
 * page; a TV shows a short one to enter at plex.tv/link.
 * Needs nothing from Requests: no Seerr address and no Seerr session.
 */
class WatchlistConnectPlex(
    private val signIn: PlexPinSignIn,
    private val linker: WatchlistPlexLinker<*>,
    /** The Plex account the whole app shares: linking uses it, and a sign-in made here becomes it. Null keeps the two apart. */
    private val accounts: PlexAccountStore? = null,
) {
    /**
     * [resume] is a PIN kept from an earlier run (the activity or process died
     * behind Plex's page): it is polled again, and no new PIN is made.
     * [onPin] gets a new PIN to keep and open Plex's page for ([PlexPinSignIn.webSignInUrl]).
     * [onToken] runs once Plex answered, before the link (the app comes back to the front).
     */
    suspend fun run(
        resume: PlexPin?,
        onPin: (PlexPin) -> Unit,
        onToken: () -> Unit,
        stillWaiting: () -> Boolean,
        strong: Boolean = true,
    ): ConnectPlexOutcome {
        val isSamePerson = linker.whileSamePerson()
        return try {
            linker.inThisSession { connect(resume, onPin, onToken, { isSamePerson() && stillWaiting() }, strong) }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            // Not this work itself, but the session it was for: there is nobody to link any more.
            ConnectPlexOutcome.Abandoned
        }
    }

    private suspend fun connect(
        resume: PlexPin?,
        onPin: (PlexPin) -> Unit,
        onToken: () -> Unit,
        stillWaiting: () -> Boolean,
        strong: Boolean,
    ): ConnectPlexOutcome {
        // First: they may sign out of Plex while its token is read, or Plex asked.
        val turn = linker.plexTurn
        if (resume == null) {
            accounts?.token()?.let { shared ->
                val outcome = link(shared, turn)
                // Refused by plex.tv too: it had ended, and only a new sign-in helps.
                if (outcome != ConnectPlexOutcome.Rejected || accounts.revalidate() != PlexAccountCheck.REJECTED) return outcome
            }
            if (!stillWaiting() || turn != linker.plexTurn) return ConnectPlexOutcome.Abandoned
        }
        // A PIN kept from before the app was killed behind Plex's page: the person
        // may already have signed in there, so poll it rather than starting over.
        val pin =
            resume ?: runCatchingCancellable { signIn.begin(strong) }
                .getOrElse { return ConnectPlexOutcome.CouldNotStart }
                .also(onPin)
        val token = signIn.awaitToken(pin, stillWaiting)
        if (!stillWaiting()) return ConnectPlexOutcome.Abandoned
        if (token == null) return ConnectPlexOutcome.Expired
        onToken()
        // Whatever comes of it, the link has its own answer.
        accounts?.adopt(token, stillWaiting)
        return link(token, turn)
    }

    private suspend fun link(
        token: String,
        turn: Int,
    ): ConnectPlexOutcome {
        val result = runCatchingCancellable { linker.connect(token, turn) }.getOrElse { return ConnectPlexOutcome.Failed(it) }
        return when (result) {
            is PlexLinkResult.Linked -> ConnectPlexOutcome.Linked
            PlexLinkResult.Rejected -> ConnectPlexOutcome.Rejected
            PlexLinkResult.PlexUnreachable -> ConnectPlexOutcome.PlexUnreachable
            is PlexLinkResult.ConflictsWith -> ConnectPlexOutcome.Conflict
            null -> ConnectPlexOutcome.Abandoned
        }
    }
}

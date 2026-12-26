package dev.bitstorm.sashimi.core.plex

import kotlinx.coroutines.withTimeoutOrNull

/** How a saved Plex server can be reached now. */
sealed interface PlexAccess {
    /** At [connection]. [choice] is what plex.tv says of the server, or null when plex.tv didn't answer: then the token and addresses there are stay. */
    class Reached(
        val connection: PlexConnectionInfo,
        val choice: PlexServerChoice?,
    ) : PlexAccess

    /** The account still has the server, and it answers nowhere. [choice] as in [Reached]. */
    class Unreachable(
        val choice: PlexServerChoice?,
    ) : PlexAccess

    /** plex.tv no longer lists the server for this account. Signing in again won't bring it back. */
    data object NoLongerShared : PlexAccess

    /** Nobody is signed in with Plex, somebody else is, or plex.tv refused the account; and the server doesn't answer. */
    data object SignInNeeded : PlexAccess
}

/**
 * Finds a saved server again: after launch, when its address stopped answering, and when it
 * refused its token. A refused token alone doesn't say whether to sign in again or that the
 * owner ended the sharing. plex.tv's list does.
 */
class PlexServerAccess(
    private val accounts: PlexAccountStore,
    private val picker: (machineIdentifier: String) -> PlexConnectionPicker,
    /** With the internet down and the server at home up, plex.tv mustn't hold up reaching it. */
    private val plexTvWaitMillis: Long = 5_000,
) {
    /**
     * For a server that stopped answering, or at launch. It is given up as no longer shared
     * only when it isn't listed and answers at none of its [saved] addresses either.
     */
    suspend fun find(
        machineIdentifier: String,
        saved: List<PlexConnectionInfo>,
        accountUuid: String,
    ): PlexAccess = look(machineIdentifier, saved, accountUuid, mayUseSaved = true)

    /** For a server that refused its token: only what plex.tv says now counts. */
    suspend fun renew(
        machineIdentifier: String,
        accountUuid: String,
    ): PlexAccess = look(machineIdentifier, emptyList(), accountUuid, mayUseSaved = false)

    private suspend fun look(
        machineIdentifier: String,
        saved: List<PlexConnectionInfo>,
        accountUuid: String,
        mayUseSaved: Boolean,
    ): PlexAccess {
        val listing = list(accountUuid)
        if (listing == Listing.SignInNeeded && !mayUseSaved) return PlexAccess.SignInNeeded
        val servers = (listing as? Listing.Servers)?.servers
        val choice = servers?.firstOrNull { it.id == machineIdentifier }
        val isListed = servers == null || choice != null
        if (!isListed && !mayUseSaved) return PlexAccess.NoLongerShared
        val reached = picker(machineIdentifier).pick(choice?.connections?.ifEmpty { null } ?: saved)
        return when {
            reached != null -> PlexAccess.Reached(reached, choice)
            listing == Listing.SignInNeeded -> PlexAccess.SignInNeeded
            isListed -> PlexAccess.Unreachable(choice)
            else -> PlexAccess.NoLongerShared
        }
    }

    private suspend fun list(accountUuid: String): Listing {
        // Another account's servers say nothing about this one's, and its token must not end up here.
        val signedIn = accounts.saved()
        if (signedIn != null && signedIn.account.uuid != accountUuid) return Listing.SignInNeeded
        return try {
            withTimeoutOrNull(plexTvWaitMillis) { Listing.Servers(signedIn?.let { accounts.servers(it) } ?: throw PlexError.NotSignedIn) }
                ?: Listing.NoAnswer
        } catch (_: PlexError.Unauthorized) {
            Listing.SignInNeeded
        } catch (_: PlexError.NotSignedIn) {
            // Unless the store just couldn't be read.
            if (accounts.isSignedOut()) Listing.SignInNeeded else Listing.NoAnswer
        } catch (_: PlexError) {
            Listing.NoAnswer
        }
    }

    private sealed interface Listing {
        class Servers(
            val servers: List<PlexServerChoice>,
        ) : Listing

        data object NoAnswer : Listing

        data object SignInNeeded : Listing
    }
}

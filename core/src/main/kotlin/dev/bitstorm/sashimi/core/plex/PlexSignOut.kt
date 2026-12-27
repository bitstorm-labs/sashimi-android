package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.server.SessionOver
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What Sign Out of Plex takes with it, and what it leaves. */
data class PlexSignOutImpact(
    val servers: Int,
    val disconnectsWatchlist: Boolean,
    val signsOutOfRequests: Boolean,
    /** Servers added for another Plex account. */
    val otherServers: Int = 0,
    /** Signed in to Requests, and not with Plex as far as is known. */
    val staysInRequests: Boolean = false,
    /** The other account the Watchlist is linked to. */
    val watchlistStaysAs: String? = null,
    /** There are Jellyfin servers that can't be asked about their Watchlist now: only the active one can. */
    val hasOtherWatchlists: Boolean = false,
    /** The Watchlist's server didn't say whether it is linked. */
    val isWatchlistUnknown: Boolean = false,
    /** The entries that go. */
    val serverIds: Set<String> = emptySet(),
)

enum class PlexSignOutResult {
    SIGNED_OUT,

    /** The Watchlist's server keeps a sign-in of its own, and couldn't be told to drop it. Nothing changed. */
    WATCHLIST_STILL_LINKED,

    /** This device couldn't forget the account. */
    STILL_SIGNED_IN,
}

/** Signs out of the one Plex account everywhere it is used here. Servers added for another account stay. */
class PlexSignOut(
    private val accounts: PlexAccountStore,
    private val session: SessionManager,
    private val seerr: SeerrSession,
    private val watchlist: WatchlistPlexLinker,
) {
    /** [linkedAs]: whom the Watchlist is linked to, as far as is known. */
    fun impact(
        linkedAs: String?,
        isWatchlistUnknown: Boolean = false,
    ): PlexSignOutImpact =
        PlexSignOutImpact(
            servers = servers().size,
            disconnectsWatchlist = isThisAccount(linkedAs),
            signsOutOfRequests = seerr.isSignedInWithPlex,
            otherServers = session.servers.value.count { it.kind == ServerKind.PLEX } - servers().size,
            staysInRequests = seerr.isActive && !seerr.isSignedInWithPlex,
            watchlistStaysAs = linkedAs?.takeUnless(::isThisAccount),
            hasOtherWatchlists =
                session.servers.value.any { it.kind == ServerKind.JELLYFIN && it.id != session.activeServerId.value },
            isWatchlistUnknown = isWatchlistUnknown,
            serverIds = servers().map { it.id }.toSet(),
        )

    private fun servers(): List<ServerConfig> = serversOf(accounts.account.value)

    private fun serversOf(account: PlexAccount?): List<ServerConfig> {
        if (account == null) return emptyList()
        return session.servers.value.filter { it.kind == ServerKind.PLEX && it.userId == account.uuid }
    }

    private fun isThisAccount(linkedAs: String?): Boolean {
        val name = accounts.account.value?.username ?: return false
        return linkedAs != null && (linkedAs.isBlank() || linkedAs.equals(name, ignoreCase = true))
    }

    private val _isUnderWay = MutableStateFlow(false)

    /** While [run] hasn't finished: it can wait for a server that is slow to answer. */
    val isUnderWay: StateFlow<Boolean> = _isUnderWay.asStateFlow()

    suspend fun run(linkedAs: String?): PlexSignOutResult {
        _isUnderWay.value = true
        try {
            return signOutEverywhere(linkedAs)
        } finally {
            _isUnderWay.value = false
        }
    }

    private suspend fun signOutEverywhere(linkedAs: String?): PlexSignOutResult {
        var account: PlexAccount? = null
        val result =
            try {
                watchlist.signingOut { person ->
                    account = accounts.saved()?.account
                    signOut(linkedAs, person)
                }
            } catch (_: SessionOver) {
                // Somebody else uses Jellyfin by now, and only the one who left could disconnect their Watchlist.
                PlexSignOutResult.WATCHLIST_STILL_LINKED
            }
        if (result != PlexSignOutResult.SIGNED_OUT) return result
        if (seerr.isSignedInWithPlex) seerr.signOut()
        // The active one last, or each one removed would hand over to the next.
        val active = session.activeServerId.value
        for (server in serversOf(account).sortedBy { it.id == active }) session.removeServer(server.id)
        return result
    }

    /** The step that can fail for want of a network comes first: signed out half-way is no use to anybody. */
    private suspend fun signOut(
        linkedAs: String?,
        person: String,
    ): PlexSignOutResult {
        val isUnlinked =
            runCatchingCancellable { if (isThisAccount(watchlist.linkedAs(linkedAs, person))) watchlist.disconnect() }.isSuccess
        if (!isUnlinked) return PlexSignOutResult.WATCHLIST_STILL_LINKED
        if (!accounts.signOut()) return PlexSignOutResult.STILL_SIGNED_IN
        // A sign-in to Requests on its way with the token ends too.
        seerr.endPlexSignIn()
        return PlexSignOutResult.SIGNED_OUT
    }
}

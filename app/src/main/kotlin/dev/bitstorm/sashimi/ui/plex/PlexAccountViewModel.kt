package dev.bitstorm.sashimi.ui.plex

import androidx.lifecycle.ViewModel
import dev.bitstorm.sashimi.core.plex.PlexAccount
import dev.bitstorm.sashimi.core.plex.PlexSignOut
import dev.bitstorm.sashimi.core.plex.PlexSignOutImpact
import dev.bitstorm.sashimi.core.plex.PlexSignOutResult
import dev.bitstorm.sashimi.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Settings: the app's one Plex account. */
class PlexAccountViewModel(
    val account: StateFlow<PlexAccount?> = ServiceLocator.plexAccount.account,
    private val plex: PlexSignOut = ServiceLocator.plexSignOut,
    /** The app's: signing out goes on when the last server goes, and Settings with it. */
    private val scope: CoroutineScope = ServiceLocator.appScope,
) : ViewModel() {
    private val _message = MutableStateFlow<String?>(null)

    /** Why it is still signed in. */
    val message: StateFlow<String?> = _message.asStateFlow()

    fun impact(linkedAs: String?): PlexSignOutImpact = plex.impact(linkedAs)

    fun signOut(linkedAs: String?) {
        _message.value = null
        scope.launch(Dispatchers.Main) {
            _message.value =
                when (plex.run(linkedAs)) {
                    PlexSignOutResult.SIGNED_OUT -> null
                    PlexSignOutResult.WATCHLIST_STILL_LINKED ->
                        "Couldn't disconnect your Watchlist from Plex, so you're still signed in. Try again."
                    PlexSignOutResult.STILL_SIGNED_IN -> "Couldn't sign out of Plex on this device. Try again."
                }
        }
    }
}

/** What the account is for. */
internal fun plexAccountText(hasWatchlist: Boolean): String =
    if (hasWatchlist) {
        "Signs you in to your Plex servers and Requests, and keeps your Watchlist in sync with your Plex watchlist."
    } else {
        "Signs you in to your Plex servers and Requests."
    }

/** What goes with the account and what doesn't, a line each. */
internal fun plexSignOutText(impact: PlexSignOutImpact): String =
    listOfNotNull(
        when (impact.servers) {
            0 -> null
            1 -> "Removes 1 Plex server."
            else -> "Removes ${impact.servers} Plex servers."
        },
        "Disconnects your Watchlist from Plex.".takeIf { impact.disconnectsWatchlist },
        "Signs you out of Requests.".takeIf { impact.signsOutOfRequests },
    ).ifEmpty { listOf("Signs you out of Plex on this device.") }.joinToString("\n") + stays(impact)

private fun stays(impact: PlexSignOutImpact): String {
    val lines =
        listOfNotNull(
            when (impact.otherServers) {
                0 -> null
                1 -> "1 Plex server of another account."
                else -> "${impact.otherServers} Plex servers of another account."
            },
            impact.watchlistStaysAs?.let { "Your Watchlist's link to Plex, as $it." },
            "Any Watchlist linked to Plex on a Jellyfin server you aren't using now.".takeIf { impact.hasOtherWatchlists },
            "Your sign-in to Requests.".takeIf { impact.staysInRequests },
        )
    return if (lines.isEmpty()) "" else lines.joinToString("\n", prefix = "\n\nThese stay as they are:\n")
}

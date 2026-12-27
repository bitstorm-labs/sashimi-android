package dev.bitstorm.sashimi.ui.plex

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.core.lists.PlexSetting
import dev.bitstorm.sashimi.core.plex.PlexAccount
import dev.bitstorm.sashimi.core.plex.PlexSignOut
import dev.bitstorm.sashimi.core.plex.PlexSignOutImpact
import dev.bitstorm.sashimi.core.plex.PlexSignOutResult
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.settings.UNFINISHED_DOWNLOADS_GO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Settings: the app's one Plex account. */
class PlexAccountViewModel(
    val account: StateFlow<PlexAccount?> = ServiceLocator.plexAccount.account,
    private val plex: PlexSignOut = ServiceLocator.plexSignOut,
    /** The app's: signing out goes on when the last server goes, and Settings with it. */
    private val scope: CoroutineScope = ServiceLocator.appScope,
    /** Reads the account from the device. Where Plex isn't offered there is none to read. */
    private val load: suspend () -> Unit = { if (ServiceLocator.offersPlex) ServiceLocator.plexAccount.saved() },
    /** Says it on whichever page is open, once Settings has been left. */
    private val sayElsewhere: (String) -> Unit = { ServiceLocator.watchlistLinker.notice(it) },
) : ViewModel() {
    init {
        viewModelScope.launch { load() }
    }

    private val _message = MutableStateFlow<String?>(null)

    /** Why it is still signed in. */
    val message: StateFlow<String?> = _message.asStateFlow()

    /** It can take a while: a Watchlist's server may be slow to answer. */
    val isSigningOut: StateFlow<Boolean> = plex.isUnderWay

    /** [watchlist]: the Watchlist's link to Plex, as far as it is known; null without a Watchlist. */
    fun impact(watchlist: PlexSetting?): PlexSignOutImpact =
        plex.impact(
            linkedAs = (watchlist as? PlexSetting.Connected)?.username,
            isWatchlistUnknown = watchlist == PlexSetting.Unknown || watchlist == PlexSetting.Loading,
        )

    /** Nothing while it is under way already. */
    fun signOut(linkedAs: String?) {
        if (isSigningOut.value) return
        _message.value = null
        // At once, so that the next press finds it under way.
        scope.launch(Dispatchers.Main.immediate) {
            val problem =
                when (plex.run(linkedAs)) {
                    PlexSignOutResult.SIGNED_OUT -> null
                    PlexSignOutResult.WATCHLIST_STILL_LINKED ->
                        "Couldn't disconnect your Watchlist from Plex, so nothing has changed: your servers and Requests " +
                            "are still signed in too. Try again."
                    // Whoever reads this may not be the one who began it.
                    PlexSignOutResult.STOPPED -> PLEX_SIGN_OUT_STOPPED
                    PlexSignOutResult.STILL_SIGNED_IN -> "Couldn't sign out of Plex on this device. Try again."
                }
            if (viewModelScope.isActive) _message.value = problem else problem?.let(sayElsewhere)
        }
    }
}

internal const val SIGNING_OUT_OF_PLEX = "Signing out of Plex…"
internal const val PLEX_SIGN_OUT_STOPPED =
    "Signing out of Plex stopped because the server or user was changed. You're still signed in to Plex."

/** What the account is for. */
internal fun plexAccountText(hasWatchlist: Boolean): String =
    if (hasWatchlist) {
        "Signs you in to your Plex servers and Requests, and keeps your Watchlist in sync with your Plex watchlist."
    } else {
        "Signs you in to your Plex servers and Requests."
    }

/**
 * What goes with the account and what doesn't, a line each. [hasUnfinished]: whether downloads from its
 * servers go too; null where there are no downloads.
 */
internal fun plexSignOutText(
    impact: PlexSignOutImpact,
    hasUnfinished: Boolean? = null,
): String =
    listOfNotNull(
        when (impact.servers) {
            0 -> null
            1 -> "Removes 1 Plex server."
            else -> "Removes ${impact.servers} Plex servers."
        },
        when {
            hasUnfinished == null || impact.servers == 0 -> null
            hasUnfinished -> UNFINISHED_DOWNLOADS_GO
            impact.servers == 1 -> "Downloads from it stay on your device."
            else -> "Downloads from them stay on your device."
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
            "Your Watchlist's link to Plex, if it has one: its server didn't answer.".takeIf { impact.isWatchlistUnknown },
            "Any Watchlist linked to Plex on a Jellyfin server you aren't using now.".takeIf { impact.hasOtherWatchlists },
            "Your sign-in to Requests.".takeIf { impact.staysInRequests },
        )
    return if (lines.isEmpty()) "" else lines.joinToString("\n", prefix = "\n\nThese stay as they are:\n")
}

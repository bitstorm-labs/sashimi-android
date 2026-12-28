package dev.bitstorm.sashimi.ui.plex

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.PlexSetting
import dev.bitstorm.sashimi.core.plex.PlexAccount
import dev.bitstorm.sashimi.core.plex.PlexSignOut
import dev.bitstorm.sashimi.core.plex.PlexSignOutImpact
import dev.bitstorm.sashimi.core.plex.PlexSignOutResult
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText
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
    private val sayElsewhere: (UiText) -> Unit = { ServiceLocator.watchlistLinker.notice(it) },
) : ViewModel() {
    init {
        viewModelScope.launch { load() }
    }

    private val _message = MutableStateFlow<UiText?>(null)

    /** Why it is still signed in. */
    val message: StateFlow<UiText?> = _message.asStateFlow()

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
                    PlexSignOutResult.WATCHLIST_STILL_LINKED -> uiText(R.string.plex_sign_out_watchlist_still_linked)
                    // Whoever reads this may not be the one who began it.
                    PlexSignOutResult.STOPPED -> PLEX_SIGN_OUT_STOPPED
                    PlexSignOutResult.STILL_SIGNED_IN -> uiText(R.string.plex_sign_out_failed)
                }
            if (viewModelScope.isActive) _message.value = problem else problem?.let(sayElsewhere)
        }
    }
}

internal val PLEX_SIGN_OUT_STOPPED = uiText(R.string.plex_sign_out_stopped)

/** What the account is for. */
internal fun plexAccountText(hasWatchlist: Boolean): UiText =
    uiText(if (hasWatchlist) R.string.plex_account_text_watchlist else R.string.plex_account_text)

/**
 * What goes with the account and what doesn't, a line each. [hasUnfinished]: whether downloads from its
 * servers go too; null where there are no downloads.
 */
internal fun plexSignOutText(
    impact: PlexSignOutImpact,
    hasUnfinished: Boolean? = null,
): UiText {
    val goes =
        listOfNotNull(
            impact.servers.takeIf { it > 0 }?.let { uiPlural(R.plurals.plex_removes_servers, it) },
            when {
                hasUnfinished == null || impact.servers == 0 -> null
                hasUnfinished -> uiText(R.string.settings_unfinished_downloads_go)
                impact.servers == 1 -> uiText(R.string.plex_downloads_stay_one)
                else -> uiText(R.string.plex_downloads_stay_many)
            },
            uiText(R.string.plex_disconnects_watchlist).takeIf { impact.disconnectsWatchlist },
            uiText(R.string.plex_signs_out_of_requests).takeIf { impact.signsOutOfRequests },
        ).ifEmpty { listOf(uiText(R.string.plex_signs_out_only)) }.asLines()
    val stays = stays(impact)
    return if (stays.isEmpty()) goes else uiText(R.string.plex_goes_and_stays, goes, stays.asLines())
}

private fun List<UiText>.asLines(): UiText = reduce { above, below -> uiText(R.string.settings_two_lines, above, below) }

private fun stays(impact: PlexSignOutImpact): List<UiText> =
    listOfNotNull(
        impact.otherServers.takeIf { it > 0 }?.let { uiPlural(R.plurals.plex_stays_servers, it) },
        impact.watchlistStaysAs?.let { uiText(R.string.plex_stays_watchlist, it) },
        uiText(R.string.plex_stays_watchlist_unknown).takeIf { impact.isWatchlistUnknown },
        uiText(R.string.plex_stays_other_watchlists).takeIf { impact.hasOtherWatchlists },
        uiText(R.string.plex_stays_requests).takeIf { impact.staysInRequests },
    )

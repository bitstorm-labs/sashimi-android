package dev.bitstorm.sashimi.ui.plex

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.bitstorm.sashimi.core.plex.PlexConnect
import dev.bitstorm.sashimi.core.plex.PlexConnectProblem
import dev.bitstorm.sashimi.core.plex.PlexServerOffer
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.di.ServiceLocator
import kotlinx.coroutines.CoroutineScope

/** Makes a [PlexConnect] that ends with the scope; a test gives its own. */
internal typealias PlexConnectMaker = (scope: CoroutineScope, strongPin: Boolean, target: ServerConfig?) -> PlexConnect

/** Keeps a sign-in going while the screen turns. */
internal class PlexConnectViewModel(
    strongPin: Boolean,
    target: ServerConfig?,
    make: PlexConnectMaker,
) : ViewModel() {
    val connect = make(viewModelScope, strongPin, target)
}

/** Lives only while its screen shows: closing that ends the sign-in, and the next one starts afresh. */
@Composable
internal fun rememberPlexConnect(
    strongPin: Boolean,
    target: ServerConfig?,
    make: PlexConnectMaker = ServiceLocator::plexConnect,
): PlexConnect {
    val factory = viewModelFactory { initializer { PlexConnectViewModel(strongPin, target, make) } }
    return viewModel<PlexConnectViewModel>(rememberViewModelStoreOwner(), key = target?.id, factory = factory).connect
}

/** What went wrong, and what to do about it. */
internal fun plexProblemText(problem: PlexConnectProblem): String =
    when (problem) {
        PlexConnectProblem.CouldNotStart, PlexConnectProblem.PlexUnreachable ->
            "Couldn't reach Plex. Check your connection and try again."
        PlexConnectProblem.CodeExpired -> "That code expired. Try again for a new one."
        PlexConnectProblem.Rejected -> "Plex didn't accept that sign-in. Try again."
        PlexConnectProblem.NotSaved -> "Sashimi couldn't save your Plex sign-in. Try again."
        is PlexConnectProblem.NoServers ->
            "You're signed in as ${problem.accountName}, but this Plex account has no servers you can use. " +
                "Ask the owner of a server to share it with you, or use another account."
        is PlexConnectProblem.ServersUnreachable ->
            problem.name?.let { "Couldn't reach $it. Check that it's on and try again." }
                ?: "Couldn't reach those Plex servers. Check that they're on and try again."
        is PlexConnectProblem.AccountChanged ->
            "Sashimi is signed in to Plex as ${problem.accountName} now, so these are that account's servers. Nothing was added."
        PlexConnectProblem.SignedOut -> "You've been signed out of Plex, so nothing was added. Sign in again."
        is PlexConnectProblem.Refused ->
            "Plex signed you in, but “${problem.name}” turned that down. Try again later, or ask the owner of the server to check it."
    }

internal fun plexProblemTitle(problem: PlexConnectProblem): String =
    when (problem) {
        is PlexConnectProblem.NoServers -> "No Plex Servers"
        is PlexConnectProblem.Refused -> "Couldn't Open the Server"
        PlexConnectProblem.SignedOut -> "Signed Out of Plex"
        else -> "Couldn't Sign In to Plex"
    }

/** Where the browser can't leave its own sign-in out of it. */
internal const val USE_ANOTHER_IN_BROWSER =
    "Your browser may still be signed in to Plex, and would sign you in with the same account again. " +
        "On Plex's page, sign out first, then sign in with the other account."

/** "Movie Night (offline)". */
internal val PlexServerOffer.title: String get() = if (isOnline) name else "$name (offline)"

/** Whose it is, and whether it is there already. */
internal fun PlexServerOffer.detail(opensAdded: Boolean = false): String {
    val whose =
        when {
            isOwned -> "Your server"
            sharedBy != null -> "Shared by $sharedBy"
            else -> "Shared with you"
        }
    return when {
        !isAdded -> whose
        opensAdded -> "$whose · Added, select to open"
        else -> "$whose · Added"
    }
}

internal fun allPlexServersAddedText(opensAdded: Boolean): String =
    "Every server on this Plex account is already added." + if (opensAdded) " Select one to open it." else ""

internal const val PLEX_LEFT_OUT_TITLE = "Not Every Server Was Added"

/** After the others were. */
internal fun plexLeftOutText(names: List<String>): String {
    val all = if (names.size < 2) names.joinToString() else names.dropLast(1).joinToString() + " and " + names.last()
    val they = if (names.size == 1) "it's" else "they're"
    return "Couldn't reach $all. Check that $they on, then add ${if (names.size == 1) "it" else "them"} with Add Server in Settings."
}

/** Above the choice of server, when the one that was open can't be. */
internal fun noLongerSharedText(server: ServerConfig?): String? = server?.let { unsharedTitle(it) + "." }

internal fun addPlexServersLabel(count: Int): String =
    when (count) {
        0 -> "Add"
        1 -> "Add 1 server"
        else -> "Add $count servers"
    }

internal fun otherPlexAccountText(
    accountName: String,
    server: ServerConfig,
): String = "You signed in to Plex as $accountName, but “${server.name}” uses the account ${server.username}."

internal fun unsharedTitle(server: ServerConfig): String =
    if (server.plex?.isOwned == true) {
        "“${server.name}” is no longer on your Plex account"
    } else {
        "“${server.name}” is no longer shared with you"
    }

internal fun unsharedText(server: ServerConfig): String =
    if (server.plex?.isOwned == true) {
        "Signing in again won't bring it back. Remove it from Sashimi?"
    } else {
        "Ask ${server.plex?.sharedBy ?: "its owner"} to share it again, or remove it from Sashimi."
    }

internal const val PLEX_EXPIRED = "Your Plex session has expired. Please sign in again."

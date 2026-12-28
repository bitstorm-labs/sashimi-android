package dev.bitstorm.sashimi.ui.plex

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.plex.PlexConnect
import dev.bitstorm.sashimi.core.plex.PlexConnectProblem
import dev.bitstorm.sashimi.core.plex.PlexServerOffer
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText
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
internal fun plexProblemText(problem: PlexConnectProblem): UiText =
    when (problem) {
        PlexConnectProblem.CouldNotStart, PlexConnectProblem.PlexUnreachable -> uiText(R.string.plex_problem_unreachable)
        PlexConnectProblem.CodeExpired -> uiText(R.string.plex_problem_code_expired)
        PlexConnectProblem.Rejected -> uiText(R.string.plex_sign_in_rejected)
        PlexConnectProblem.NotSaved -> uiText(R.string.plex_problem_not_saved)
        is PlexConnectProblem.NoServers -> uiText(R.string.plex_problem_no_servers, problem.accountName)
        is PlexConnectProblem.ServersUnreachable ->
            problem.name?.let { uiText(R.string.plex_problem_server_unreachable, it) }
                ?: uiText(R.string.plex_problem_servers_unreachable)
        is PlexConnectProblem.AccountChanged -> uiText(R.string.plex_problem_account_changed, problem.accountName)
        PlexConnectProblem.SignedOut -> uiText(R.string.plex_problem_signed_out)
        is PlexConnectProblem.Refused -> uiText(R.string.plex_problem_refused, problem.name)
    }

internal fun plexProblemTitle(problem: PlexConnectProblem): UiText =
    uiText(
        when (problem) {
            is PlexConnectProblem.NoServers -> R.string.plex_title_no_servers
            is PlexConnectProblem.Refused -> R.string.plex_title_refused
            PlexConnectProblem.SignedOut -> R.string.plex_title_signed_out
            else -> R.string.plex_title_sign_in_failed
        },
    )

/** "Movie Night (offline)". */
internal val PlexServerOffer.title: UiText
    get() = if (isOnline) UiText.Raw(name) else uiText(R.string.plex_server_offline, name)

/** Whose it is, and whether it is there already. */
internal fun PlexServerOffer.detail(opensAdded: Boolean = false): UiText {
    val whose =
        when {
            isOwned -> uiText(R.string.plex_your_server)
            else -> sharedBy?.let { uiText(R.string.plex_shared_by, it) } ?: uiText(R.string.plex_shared_with_you)
        }
    return when {
        !isAdded -> whose
        opensAdded -> uiText(R.string.plex_offer_added_open, whose)
        else -> uiText(R.string.plex_offer_added, whose)
    }
}

internal fun allPlexServersAddedText(opensAdded: Boolean): UiText =
    uiText(if (opensAdded) R.string.plex_all_added_open else R.string.plex_all_added)

/** After the others were. */
internal fun plexLeftOutText(names: List<String>): UiText {
    if (names.size < 2) return uiText(R.string.plex_left_out_one, names.joinToString())
    val first =
        names
            .dropLast(1)
            .map<String, UiText> { UiText.Raw(it) }
            .reduce { before, next -> uiText(R.string.plex_names_comma, before, next) }
    return uiText(R.string.plex_left_out_many, uiText(R.string.plex_names_and, first, names.last()))
}

/** Above the choice of server, when the one that was open can't be. */
internal fun noLongerSharedText(server: ServerConfig?): UiText? =
    server?.let {
        uiText(if (it.plex?.isOwned == true) R.string.plex_no_longer_owned else R.string.plex_no_longer_shared, it.name)
    }

internal fun addPlexServersLabel(count: Int): UiText =
    if (count == 0) uiText(R.string.common_add) else uiPlural(R.plurals.plex_add_servers, count)

internal fun otherPlexAccountText(
    accountName: String,
    server: ServerConfig,
): UiText = uiText(R.string.plex_other_account, accountName, server.name, server.username)

internal fun unsharedTitle(server: ServerConfig): UiText {
    val id = if (server.plex?.isOwned == true) R.string.plex_unshared_title_owned else R.string.plex_unshared_title_shared
    return uiText(id, server.name)
}

internal fun unsharedText(server: ServerConfig): UiText =
    if (server.plex?.isOwned == true) {
        uiText(R.string.plex_unshared_text_owned)
    } else {
        server.plex?.sharedBy?.let { uiText(R.string.plex_unshared_text_shared_by, it) }
            ?: uiText(R.string.plex_unshared_text_shared)
    }

internal val PLEX_EXPIRED = uiText(R.string.plex_session_expired)

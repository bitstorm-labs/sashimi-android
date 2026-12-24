package dev.bitstorm.sashimi.ui.requests

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.core.seerr.SeerrTitle
import dev.bitstorm.sashimi.di.ServiceLocator

/**
 * "Request Missing Seasons" (Apple SeerrMissingSeasonsOffer): what to open for
 * [show], or null while that isn't known and when there is nothing to request.
 * Asks Seerr once per show on the active server, and only with a Seerr account.
 */
@Composable
internal fun rememberMissingSeasons(
    show: BaseItemDto?,
    /** Null: the active server, the one that Seerr fills. */
    serverId: String?,
    session: SeerrSession = ServiceLocator.seerr,
): SeerrTarget? {
    val account by session.state.collectAsStateWithLifecycle()
    val target by produceState<SeerrTarget?>(null, show?.id, account.user?.id, serverId) {
        // Not the last show's, or the last person's, while this is looked up.
        value = null
        if (show != null && serverId == null) value = SeerrTitle.missingSeasonsTarget(show, session)
    }
    return target
}

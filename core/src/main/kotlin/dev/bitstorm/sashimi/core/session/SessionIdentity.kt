package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.model.UserDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull

/** Which server and account the app is showing. */
data class SessionIdentity(
    val serverId: String,
    val userId: String,
) {
    companion object {
        /**
         * Fires each time the signed-in server or account changes to another
         * one: a server switch from the logo menu, a sign-out of one of two
         * servers, a new sign-in. Not for the first identity (the screen loads
         * that itself), and not for signing out (nothing to show).
         * Screens that cache server content reload on it, or the previous
         * server's items stay on screen and open as ids that mean nothing here.
         */
        fun changes(
            activeServerId: Flow<String?>,
            currentUser: Flow<UserDto?>,
        ): Flow<SessionIdentity> =
            combine(activeServerId, currentUser) { server, user ->
                if (server == null || user == null) null else SessionIdentity(server, user.id)
            }.filterNotNull()
                .distinctUntilChanged()
                .drop(1)
    }
}

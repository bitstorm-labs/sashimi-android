package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.model.UserDto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Who is signed in where, the signed-out state included. What app-level work
 * tied to an account restarts on; [SessionIdentity.changes] is the narrower
 * stream for screens, which have nothing to show signed out.
 */
data class SessionSnapshot(
    val isAuthenticated: Boolean,
    val serverId: String?,
    val userId: String?,
) {
    companion object {
        /** The current snapshot, then a new one for each sign-in, sign-out, server or user switch. */
        fun of(
            isAuthenticated: Flow<Boolean>,
            activeServerId: Flow<String?>,
            currentUser: Flow<UserDto?>,
        ): Flow<SessionSnapshot> =
            combine(isAuthenticated, activeServerId, currentUser) { auth, server, user ->
                SessionSnapshot(auth, server, user?.id)
            }.distinctUntilChanged()
    }
}

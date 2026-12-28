package dev.bitstorm.sashimi.core.quickconnect

import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.SignInFailure
import dev.bitstorm.sashimi.core.session.SessionError

/**
 * Why a Quick Connect sign-in or approval failed, for the app to put into words. Never an unknown
 * exception's own text, which could name the request URL and the secret in it.
 */
sealed interface QuickConnectFailure {
    data class SignIn(
        val reason: SignInFailure,
    ) : QuickConnectFailure

    data class Server(
        val error: JellyfinError,
    ) : QuickConnectFailure

    data class Session(
        val error: SessionError,
    ) : QuickConnectFailure

    data object CodeExpired : QuickConnectFailure

    data object TurnedOff : QuickConnectFailure

    /** The server refused the Quick Connect sign-in. */
    data object SignInRefused : QuickConnectFailure

    /** Approving another device: no request has that code. */
    data object CodeNotFound : QuickConnectFailure

    /** Approving another device: the server refused. */
    data object ApprovalRefused : QuickConnectFailure

    data object Unknown : QuickConnectFailure
}

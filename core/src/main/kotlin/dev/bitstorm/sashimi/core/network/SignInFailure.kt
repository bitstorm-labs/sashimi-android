package dev.bitstorm.sashimi.core.network

import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Budget for each sign-in network step (address probe, authenticate). Someone
 * is watching the screen and has probably just mistyped an address, so this is
 * far shorter than the browsing client's 120s call timeout (#59). Shared with
 * the Apple and Roku clients.
 */
const val SIGN_IN_TIMEOUT_SECONDS = 12L

/**
 * Why a sign-in step failed, or null when the failure is not
 * one of the cases below (the caller then keeps its existing message).
 *
 * Unreachable host, connection refused, TLS rejected, reachable-but-silent, bad
 * credentials and an account that isn't let in are different problems with different fixes, so
 * each is its own value. The app's words for them match sashimi-apple and sashimi-roku.
 *
 * Walks the cause chain outermost-first, because OkHttp wraps the interesting
 * exception: a refused connect arrives as `ConnectException("Failed to connect
 * to …")` caused by the one carrying ECONNREFUSED, and a call timeout arrives as
 * `InterruptedIOException("timeout")` caused by whatever the cancelled socket
 * threw (which can itself be an SSLException, so the timeout must win).
 *
 * Pure: no Android dependencies, so a TV client can reuse it.
 */
fun signInFailure(error: Throwable): SignInFailure? {
    if (error is JellyfinError.InvalidCredentials) return SignInFailure.WRONG_CREDENTIALS
    if (error is JellyfinError.SignInRefused) return SignInFailure.NOT_ALLOWED
    if (error is JellyfinError.HttpError && error.statusCode == 401) return SignInFailure.WRONG_CREDENTIALS

    for (e in causeChain(error)) {
        when {
            e is SocketTimeoutException -> return SignInFailure.TIMED_OUT
            e is InterruptedIOException && e.message == "timeout" -> return SignInFailure.TIMED_OUT
            e is SSLException -> return SignInFailure.CERTIFICATE_REJECTED
            e is UnknownHostException -> return SignInFailure.UNREACHABLE
            e is NoRouteToHostException -> return SignInFailure.UNREACHABLE
            e is ConnectException ->
                return if (causeChain(e).any { it is ConnectException && it.isRefused() }) {
                    SignInFailure.REFUSED
                } else {
                    SignInFailure.UNREACHABLE
                }
        }
    }
    return null
}

/** The kinds of failed sign-in that have different fixes. */
enum class SignInFailure {
    UNREACHABLE,
    REFUSED,
    CERTIFICATE_REJECTED,

    /** No answer within [SIGN_IN_TIMEOUT_SECONDS]. */
    TIMED_OUT,
    WRONG_CREDENTIALS,

    /** The name and password were taken and nobody is let in: see [JellyfinError.SignInRefused]. */
    NOT_ALLOWED,
}

// Android: "... isConnected failed: ECONNREFUSED (Connection refused)"; JVM: "Connection refused".
private fun ConnectException.isRefused(): Boolean {
    val text = message ?: return false
    return text.contains("ECONNREFUSED") || text.contains("Connection refused", ignoreCase = true)
}

/** [error] and its causes, outermost first. [JellyfinError.NetworkError] keeps its cause in `underlying`. */
private fun causeChain(error: Throwable): List<Throwable> {
    val chain = mutableListOf<Throwable>()
    var current: Throwable? = error
    while (current != null && current !in chain) {
        chain += current
        current = (current as? JellyfinError.NetworkError)?.underlying ?: current.cause
    }
    return chain
}

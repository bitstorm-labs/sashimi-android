package dev.bitstorm.sashimi.core.quickconnect

import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.signInFailureMessage
import dev.bitstorm.sashimi.core.session.SessionError
import dev.bitstorm.sashimi.core.session.SessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.coroutines.coroutineContext

/**
 * A pending request (`POST /QuickConnect/Initiate`, `GET /QuickConnect/Connect`).
 * [code] is what the user types on the device that approves. [secret] trades for
 * a session, so it stays in memory and out of [toString].
 */
@Serializable
class QuickConnectRequest(
    @SerialName("Secret") val secret: String,
    @SerialName("Code") val code: String,
    @SerialName("Authenticated") val authenticated: Boolean = false,
) {
    override fun toString(): String = "QuickConnectRequest(authenticated=$authenticated)"
}

/**
 * A request this app made, and the device id it was made with: the server gives the
 * session to that id, so everything after goes with it too. In memory only.
 */
class PendingQuickConnect(
    val deviceId: String,
    val request: QuickConnectRequest,
) {
    override fun toString(): String = "PendingQuickConnect($request)"
}

/** Why a Quick Connect request can't go on. Any other failure may be a blip. */
sealed class QuickConnectError(
    message: String,
) : Exception(message) {
    /** The server no longer knows the request: it drops them after 10 minutes. */
    object Expired : QuickConnectError("Code expired")

    /** Quick Connect is off, or the server is too old to have it. */
    object Disabled : QuickConnectError("Quick Connect is turned off on this server.")
}

/** The server calls a sign-in makes, as an interface so the polling is testable without a server. */
interface QuickConnectSignInService {
    /** Whether the server accepts Quick Connect. Any failure reads as false. */
    suspend fun isEnabled(serverUrl: String): Boolean

    suspend fun initiate(serverUrl: String): PendingQuickConnect

    /** Whether another device has approved the request. Throws [QuickConnectError.Expired] once it is gone. */
    suspend fun isApproved(
        serverUrl: String,
        pending: PendingQuickConnect,
    ): Boolean

    /** The page with the code opens, or closes. The app going to the background is neither. */
    fun onCodeShown(isShown: Boolean) = Unit

    /** Trades an approved request for a session, saved as a password sign-in saves it. */
    suspend fun signIn(
        serverUrl: String,
        pending: PendingQuickConnect,
    )
}

/**
 * Talks to the real server. The code request and the polling run on a client of
 * their own: these screens are also Add Server, and repointing the shared client
 * would break the live session (#318). Only the exchange goes through
 * [SessionManager].
 */
class JellyfinQuickConnectSignInService(
    private val client: JellyfinClient,
    private val session: SessionManager,
) : QuickConnectSignInService {
    override suspend fun isEnabled(serverUrl: String): Boolean = client.forProbe(serverUrl).isQuickConnectEnabled()

    override suspend fun initiate(serverUrl: String): PendingQuickConnect =
        try {
            val deviceId = session.deviceIdForCode(serverUrl)
            PendingQuickConnect(deviceId, client.forSignIn(serverUrl, deviceId).initiateQuickConnect())
                .also { session.lastCode.onIssued(serverUrl) }
        } catch (e: JellyfinError) {
            // 404: a server from before Quick Connect.
            throw if (e.isTurnedOff() || e.isNotFound()) QuickConnectError.Disabled else e
        }

    override suspend fun isApproved(
        serverUrl: String,
        pending: PendingQuickConnect,
    ): Boolean =
        try {
            client
                .forSignIn(serverUrl, pending.deviceId)
                .quickConnectState(pending.request.secret)
                .authenticated
                .also { isApproved -> if (isApproved) session.lastCode.clear() }
        } catch (e: JellyfinError) {
            if (e.isNotFound()) session.lastCode.onExpired()
            throw when {
                e.isNotFound() -> QuickConnectError.Expired
                e.isTurnedOff() -> QuickConnectError.Disabled
                else -> e
            }
        }

    override fun onCodeShown(isShown: Boolean) = session.lastCode.onShown(isShown)

    override suspend fun signIn(
        serverUrl: String,
        pending: PendingQuickConnect,
    ) = try {
        session.loginWithQuickConnect(serverUrl, pending.request.secret, pending.deviceId)
    } catch (e: JellyfinError) {
        // The server drops approved requests as well, after 10 minutes.
        throw if (e.isNotFound()) QuickConnectError.Expired else e
    }

    /** A 401, or a 403: no account is involved yet that could be refused. */
    private fun JellyfinError.isTurnedOff() = this is JellyfinError.InvalidCredentials || this is JellyfinError.SignInRefused

    private fun JellyfinError.isNotFound() = this is JellyfinError.HttpError && statusCode == 404
}

sealed interface QuickConnectSignInPhase {
    /** Not running: the sign-in form is showing. */
    data object Idle : QuickConnectSignInPhase

    data object Requesting : QuickConnectSignInPhase

    /** Showing [code] and polling for approval. */
    data class Waiting(
        val code: String,
    ) : QuickConnectSignInPhase

    /** Approved; trading the secret for a session. */
    data object SigningIn : QuickConnectSignInPhase

    data object SignedIn : QuickConnectSignInPhase

    data object Expired : QuickConnectSignInPhase

    data class Failed(
        val message: String,
    ) : QuickConnectSignInPhase
}

/**
 * Signs this device in with Quick Connect (port of the Apple
 * `QuickConnectViewModel`): ask for a code, show it, poll until a signed-in
 * device approves it, then trade the secret for a session.
 *
 * The whole attempt is one job in [scope]; [cancel] ends it and no request is
 * made after that. [scope] must be confined to one thread (a ViewModel's is).
 */
class QuickConnectSignIn(
    private val service: QuickConnectSignInService,
    private val scope: CoroutineScope,
    private val pollIntervalMillis: Long = POLL_INTERVAL_MILLIS,
    private val maxConsecutiveFailures: Int = MAX_CONSECUTIVE_FAILURES,
) {
    private val _phase = MutableStateFlow<QuickConnectSignInPhase>(QuickConnectSignInPhase.Idle)
    val phase: StateFlow<QuickConnectSignInPhase> = _phase.asStateFlow()

    private var attempt: Job? = null
    private var serverUrl: String? = null

    /** Whether to offer Quick Connect for [serverUrl] at all. */
    suspend fun isAvailable(serverUrl: String): Boolean = service.isEnabled(serverUrl)

    /** Starts a new request, replacing any running one. */
    fun start(serverUrl: String) {
        attempt?.cancel()
        this.serverUrl = serverUrl
        _phase.value = QuickConnectSignInPhase.Requesting
        attempt = scope.launch { run(serverUrl) }
    }

    /** Get New Code / Try Again: a fresh request against the same server. */
    fun requestNewCode() {
        serverUrl?.let { start(it) }
    }

    fun onCodeShown(isShown: Boolean) = service.onCodeShown(isShown)

    /** Stops polling and returns to the sign-in form. */
    fun cancel() {
        attempt?.cancel()
        attempt = null
        _phase.value = QuickConnectSignInPhase.Idle
    }

    private suspend fun run(serverUrl: String) {
        val outcome =
            try {
                val pending = service.initiate(serverUrl)
                coroutineContext.ensureActive()
                _phase.value = QuickConnectSignInPhase.Waiting(pending.request.code)
                awaitApproval(serverUrl, pending)
                coroutineContext.ensureActive()
                // Not retried when it fails: the reason is shown, with a way to start over.
                _phase.value = QuickConnectSignInPhase.SigningIn
                service.signIn(serverUrl, pending)
                QuickConnectSignInPhase.SignedIn
            } catch (e: CancellationException) {
                throw e
            } catch (e: QuickConnectError.Expired) {
                QuickConnectSignInPhase.Expired
            } catch (e: Exception) {
                QuickConnectSignInPhase.Failed(message(e))
            }
        // A cancelled attempt must not write over the form, or over a newer attempt.
        coroutineContext.ensureActive()
        _phase.value = outcome
    }

    /** Returns once approved. A failed poll is asked again, up to [maxConsecutiveFailures] in a row. */
    private suspend fun awaitApproval(
        serverUrl: String,
        pending: PendingQuickConnect,
    ) {
        var failures = 0
        while (true) {
            delay(pollIntervalMillis)
            try {
                if (service.isApproved(serverUrl, pending)) return
                failures = 0
            } catch (e: CancellationException) {
                throw e
            } catch (e: QuickConnectError) {
                throw e
            } catch (e: Exception) {
                failures++
                if (failures >= maxConsecutiveFailures) throw e
            }
        }
    }

    companion object {
        const val POLL_INTERVAL_MILLIS = 3_000L
        const val MAX_CONSECUTIVE_FAILURES = 5
        const val REFUSED_MESSAGE = "The server refused the Quick Connect sign-in. Get a new code and try again."

        /** "482917" as "482 917", so it reads across a room. */
        fun spaced(code: String): String = code.chunked(3).joinToString(" ")

        /**
         * The user-facing reason a sign-in failed. Built only from fixed copy,
         * never from an unknown exception's own text, which could name the
         * request URL and the secret in it.
         */
        fun message(error: Throwable): String =
            when (error) {
                is QuickConnectError -> error.message.orEmpty()
                // Not "wrong username or password": no password was involved.
                is JellyfinError.InvalidCredentials -> REFUSED_MESSAGE
                is SessionError -> error.message.orEmpty()
                else ->
                    signInFailureMessage(error)
                        ?: (error as? JellyfinError)?.userMessage
                        ?: "Something went wrong. Please try again."
            }
    }
}

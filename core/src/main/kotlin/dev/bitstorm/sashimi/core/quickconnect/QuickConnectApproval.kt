package dev.bitstorm.sashimi.core.quickconnect

import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.signInFailureMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What Settings › Sign In a TV asks the server, as an interface so the state holder is testable without one. */
interface QuickConnectApprovalClient {
    /** Whether the server accepts Quick Connect. Any failure reads as false. */
    suspend fun isQuickConnectEnabled(): Boolean

    /** Approves the request another device shows [code] for, with this device's session. */
    suspend fun authorizeQuickConnect(code: String): Boolean
}

/** Whether the server has Quick Connect turned on; the Settings row shows only for [AVAILABLE]. */
enum class QuickConnectAvailability { CHECKING, AVAILABLE, UNAVAILABLE }

sealed interface QuickConnectPhase {
    data object Entering : QuickConnectPhase

    data object Approving : QuickConnectPhase

    data object Approved : QuickConnectPhase

    data class Failed(
        val message: String,
    ) : QuickConnectPhase
}

data class QuickConnectApprovalState(
    val availability: QuickConnectAvailability = QuickConnectAvailability.CHECKING,
    /** ASCII digits only, at most [QuickConnectApproval.CODE_LENGTH]. */
    val code: String = "",
    val phase: QuickConnectPhase = QuickConnectPhase.Entering,
    /**
     * Whether the Sign In a TV sheet is showing. Held here, not in the
     * screen's `rememberSaveable`: on a phone, rotating swaps the bottom bar
     * for the side rail and the nav host is rebuilt, which drops saveable
     * state but keeps the destination's ViewModel.
     */
    val isOpen: Boolean = false,
) {
    val showsRow: Boolean get() = availability == QuickConnectAvailability.AVAILABLE

    val canApprove: Boolean
        get() = code.length == QuickConnectApproval.CODE_LENGTH && phase != QuickConnectPhase.Approving
}

/**
 * Settings › Sign In a TV (port of sashimi-apple #801): enter the code a TV
 * shows for Quick Connect and approve it with this device's session, signing
 * the TV in as the same user on the same server.
 *
 * Pure state: no Android types and no scope of its own. The caller launches
 * [refreshAvailability] and [approve] (and cancels a stale refresh on a server
 * switch). Kept out of the UI so a TV client could reuse it.
 */
class QuickConnectApproval(
    private val client: QuickConnectApprovalClient,
) {
    private val _state = MutableStateFlow(QuickConnectApprovalState())
    val state: StateFlow<QuickConnectApprovalState> = _state.asStateFlow()

    /** Bumped by [reset], so an approval answer for a closed sheet is dropped. */
    private var attempt = 0

    /** The server [refreshAvailability] last asked about. */
    private var checkedServer: String? = null

    /**
     * Asks the server whether Quick Connect is on (each time Settings shows).
     * A different [server] (a switch) hides the row until it answers; the
     * same one keeps showing the last answer meanwhile, so the row doesn't
     * blink on every visit.
     */
    suspend fun refreshAvailability(server: String?) {
        if (server != checkedServer) {
            checkedServer = server
            _state.update { it.copy(availability = QuickConnectAvailability.CHECKING) }
        }
        val enabled = client.isQuickConnectEnabled()
        _state.update {
            it.copy(availability = if (enabled) QuickConnectAvailability.AVAILABLE else QuickConnectAvailability.UNAVAILABLE)
        }
    }

    /** Digits only, at most six; editing after a result starts over. */
    fun setCode(input: String) {
        val digits = input.filter { it in '0'..'9' }.take(CODE_LENGTH)
        _state.update {
            if (digits == it.code) {
                it
            } else {
                it.copy(
                    code = digits,
                    phase = if (it.phase == QuickConnectPhase.Approving) it.phase else QuickConnectPhase.Entering,
                )
            }
        }
    }

    /** Shows the sheet, clean each time it opens. */
    fun open() {
        attempt++
        _state.update { it.copy(code = "", phase = QuickConnectPhase.Entering, isOpen = true) }
    }

    /** Hides the sheet; an approval still in flight is dropped when it answers. */
    fun close() {
        attempt++
        _state.update { it.copy(isOpen = false) }
    }

    suspend fun approve() {
        val current = _state.value
        if (!current.canApprove) return
        val mine = ++attempt
        _state.update { it.copy(phase = QuickConnectPhase.Approving) }
        val result =
            try {
                if (client.authorizeQuickConnect(current.code)) {
                    QuickConnectPhase.Approved
                } else {
                    QuickConnectPhase.Failed(NOT_FOUND_MESSAGE)
                }
            } catch (e: CancellationException) {
                if (mine == attempt) _state.update { it.copy(phase = QuickConnectPhase.Entering) }
                throw e
            } catch (e: Exception) {
                QuickConnectPhase.Failed(message(e))
            }
        if (mine == attempt) _state.update { it.copy(phase = result) }
    }

    companion object {
        const val CODE_LENGTH = 6
        const val NOT_FOUND_MESSAGE = "Code not found or expired"
        const val REFUSED_MESSAGE = "The server refused the approval. Quick Connect may be turned off."

        /** The user-facing reason an approval failed. Copy matches sashimi-apple. */
        fun message(error: Throwable): String =
            when {
                // 404: no request with that code (never issued, or expired
                // after 10 minutes). 400: malformed code. 500: Jellyfin's
                // answer for a code that was already approved.
                error is JellyfinError.HttpError && error.statusCode in setOf(400, 404, 500) -> NOT_FOUND_MESSAGE
                // Authorize is an auth request, so a 401 lands here and the
                // phone's own session is left alone. A 403 is about the account: it isn't let in.
                error is JellyfinError.InvalidCredentials -> REFUSED_MESSAGE
                else ->
                    signInFailureMessage(error)
                        ?: (error as? JellyfinError)?.userMessage
                        ?: "Something went wrong. Please try again."
            }
    }
}

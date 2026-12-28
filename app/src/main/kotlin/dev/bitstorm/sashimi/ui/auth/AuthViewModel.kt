package dev.bitstorm.sashimi.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.normalizeServerUrl
import dev.bitstorm.sashimi.core.network.signInFailure
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignIn
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInPhase
import dev.bitstorm.sashimi.core.quickconnect.QuickConnectSignInService
import dev.bitstorm.sashimi.core.server.FoundServer
import dev.bitstorm.sashimi.core.server.LocalNetwork
import dev.bitstorm.sashimi.core.server.LocalServerFinder
import dev.bitstorm.sashimi.core.server.LocalServerSearch
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionError
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText
import dev.bitstorm.sashimi.ui.util.words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** UI state for the two-step connect flow (ported from MobileAuthView). */
data class AuthUiState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val showLogin: Boolean = false,
    val isConnecting: Boolean = false,
    val errorMessage: UiText? = null,
    val normalizedUrl: String? = null,
    /** The server at [normalizedUrl] accepts Quick Connect, and this form offers it. */
    val quickConnectOffered: Boolean = false,
)

class AuthViewModel(
    client: JellyfinClient,
    private val session: SessionManager,
    /**
     * Reachability check for a candidate server. A throwaway client, never the
     * shared one: repointing that left the signed-in session credential-less and
     * aimed at the probe URL while the Add Server sheet was open (#318).
     */
    private val probe: suspend (serverUrl: String) -> Unit = { url -> client.forProbe(url).getPublicSystemInfo() },
    /** Null leaves Quick Connect out of the form, and the server is never asked about it. */
    quickConnectService: QuickConnectSignInService? = null,
    /** Go straight to a code once connected (TV, where typing a password is slow), rather than waiting to be asked. */
    private val startsWithQuickConnect: Boolean = false,
    /** The networks [findServers] asks on. */
    localNetworks: () -> List<LocalNetwork> = { emptyList() },
) : ViewModel() {
    private val quickConnect = quickConnectService?.let { QuickConnectSignIn(it, viewModelScope) }

    /** The code screen shows for anything but [QuickConnectSignInPhase.Idle]. */
    val quickConnectPhase: StateFlow<QuickConnectSignInPhase> =
        quickConnect?.phase ?: MutableStateFlow(QuickConnectSignInPhase.Idle)

    private val finder = LocalServerFinder(viewModelScope, localNetworks)

    /** To tell a server found from those saved. */
    val savedServers: StateFlow<List<ServerConfig>> = session.servers

    /** The Jellyfin servers on this network, once somebody asked for them. */
    val localServers: StateFlow<LocalServerSearch> = finder.search

    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    /** The connect or sign-in attempt in flight, so the user can cancel it. */
    private var attempt: Job? = null

    init {
        // As after a password: this outlives the screen, and what was typed before would come back.
        viewModelScope.launch {
            quickConnectPhase.collect { if (it == QuickConnectSignInPhase.SignedIn) startOver() }
        }
    }

    private fun startOver() {
        finder.clear()
        _state.value = AuthUiState()
    }

    /** Only ever on request. It holds nothing up: an address can be typed and connected to meanwhile. */
    fun findServers() = finder.start()

    /** Only the same as typing its address: nothing is sent to it before the person has seen that, and connects. */
    fun pickServer(server: FoundServer) {
        if (_state.value.isConnecting) return
        onServerUrlChange(server.url)
    }

    fun onServerUrlChange(value: String) = _state.update { it.copy(serverUrl = value) }

    fun onUsernameChange(value: String) = _state.update { it.copy(username = value) }

    fun onPasswordChange(value: String) = _state.update { it.copy(password = value) }

    fun dismissError() = _state.update { it.copy(errorMessage = null) }

    /** Abandon the attempt in flight. The form returns to idle with no error. */
    fun cancelAttempt() {
        attempt?.cancel()
        attempt = null
        _state.update { it.copy(isConnecting = false, errorMessage = null) }
    }

    /** The form was closed: this outlives it, and would open again as it was left, password included. */
    fun reset() {
        cancelAttempt()
        quickConnect?.cancel()
        startOver()
    }

    /** After an expired session: the same server and name again, so only the password is left to type. */
    fun prefillExpired() {
        if (session.logoutReason.value != LogoutReason.SESSION_EXPIRED) return
        // Only an untouched form: this runs again whenever the screen is rebuilt.
        if (_state.value != AuthUiState()) return
        session.activeServer?.takeIf { it.kind == ServerKind.JELLYFIN }?.let { prefill(serverUrl = it.url, username = it.username) }
    }

    /** Jump straight to the password step for a re-auth (prefilled server + user). */
    fun prefill(
        serverUrl: String,
        username: String,
    ) {
        // No client.configure here: session.login points the client at the
        // server itself, and only once the user actually signs in (#318).
        _state.update {
            it.copy(
                serverUrl = serverUrl,
                username = username,
                normalizedUrl = serverUrl,
                showLogin = true,
            )
        }
        // The password can be typed meanwhile; the button joins when the server answers.
        viewModelScope.launch {
            val offers = quickConnect?.isAvailable(serverUrl) == true
            _state.update { if (it.normalizedUrl == serverUrl) it.copy(quickConnectOffered = offers) else it }
        }
    }

    /**
     * Sign in again to a server that is already saved: checks it like a typed
     * address, so an unreachable one says so and Quick Connect is offered.
     */
    fun signInAgain(
        serverUrl: String,
        username: String,
    ) {
        _state.update { it.copy(serverUrl = serverUrl, username = username) }
        connect()
    }

    /** A step back to the address, to correct it. */
    fun backToAddress() {
        quickConnect?.cancel()
        _state.update { it.copy(showLogin = false, normalizedUrl = null, password = "", errorMessage = null) }
    }

    fun useDifferentServer() {
        quickConnect?.cancel()
        _state.update {
            it.copy(showLogin = false, serverUrl = "", normalizedUrl = null, password = "", errorMessage = null)
        }
    }

    /** Asks the server for a code; also Get New Code and Try Again. */
    fun startQuickConnect() {
        val url = _state.value.normalizedUrl ?: return
        _state.update { it.copy(errorMessage = null) }
        quickConnect?.start(url)
    }

    fun onQuickConnectCodeShown(isShown: Boolean) {
        quickConnect?.onCodeShown(isShown)
    }

    /** Back to the username and password. */
    fun cancelQuickConnect() {
        quickConnect?.cancel()
    }

    /** Step 1: normalize + probe the server with getPublicSystemInfo. */
    fun connect() {
        // The keyboard's Go action can fire while an attempt runs (#318).
        if (_state.value.isConnecting) return
        val raw = _state.value.serverUrl
        val normalized = normalizeServerUrl(raw)
        if (normalized == null) {
            _state.update { it.copy(errorMessage = uiText(R.string.auth_invalid_server_url)) }
            return
        }
        _state.update { it.copy(isConnecting = true, errorMessage = null) }
        attempt?.cancel()
        attempt =
            viewModelScope.launch {
                try {
                    probe(normalized) // reachability probe, bounded (#59)
                    val offersQuickConnect = quickConnect?.isAvailable(normalized) == true
                    finder.stop() // its page is about to go
                    _state.update {
                        it.copy(
                            isConnecting = false,
                            normalizedUrl = normalized,
                            showLogin = true,
                            quickConnectOffered = offersQuickConnect,
                        )
                    }
                    if (offersQuickConnect && startsWithQuickConnect) startQuickConnect()
                } catch (e: CancellationException) {
                    throw e // cancelAttempt() already reset the form
                } catch (e: Exception) {
                    _state.update {
                        it.copy(
                            isConnecting = false,
                            errorMessage = signInFailure(e)?.words ?: uiText(R.string.auth_connection_failed, why(e)),
                        )
                    }
                }
            }
    }

    /** Step 2: sign in against the probed server. [onComplete] dismisses a sheet. */
    fun signIn(onComplete: () -> Unit) {
        // A second Go/Enter must not cancel session.login mid-flight (orphaning
        // the server session it creates) or send the password twice (#318).
        if (_state.value.isConnecting) return
        val url = _state.value.normalizedUrl ?: return
        val username = _state.value.username
        val password = _state.value.password
        if (username.isEmpty()) return
        _state.update { it.copy(isConnecting = true, errorMessage = null) }
        attempt?.cancel()
        attempt =
            viewModelScope.launch {
                try {
                    session.login(serverUrl = url, username = username, password = password)
                    // This outlives the screen: kept, the form came back after a sign-out, or on
                    // the next Add Server, with this password still typed in.
                    startOver()
                    onComplete()
                } catch (e: CancellationException) {
                    throw e // cancelAttempt() already reset the form
                } catch (e: Exception) {
                    _state.update {
                        it.copy(
                            isConnecting = false,
                            errorMessage = signInFailure(e)?.words ?: uiText(R.string.auth_sign_in_failed, why(e)),
                        )
                    }
                }
            }
    }

    /** Why, after "Connection failed:": the app's words for its own failures, else the exception's. */
    private fun why(error: Exception): UiText =
        when (error) {
            is JellyfinError -> error.words
            is SessionError -> error.words
            else -> error.message?.let(UiText::Raw) ?: uiText(R.string.auth_unknown_error)
        }
}

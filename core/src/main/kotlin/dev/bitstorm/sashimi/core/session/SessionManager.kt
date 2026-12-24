package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.model.AuthenticationResult
import dev.bitstorm.sashimi.core.model.UserDto
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinAuthGateway
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.coroutines.CoroutineContext

/**
 * Multi-server session manager — the Android port of
 * Shared/Services/SessionManager.swift. Preserves the hard-won session lessons
 * from the Swift original (each is called out at its method). Swift used
 * @Published on a @MainActor object; here the same state is exposed as
 * [StateFlow]s and the persistence is injected so the recover/reauth logic is
 * unit-testable without Android.
 */
class SessionManager(
    private val gateway: JellyfinAuthGateway,
    private val serverStore: ServerStore,
    private val tokenStore: TokenStore,
    private val scope: CoroutineScope,
    /** Where the account changes when its session expires: the main thread, as with every other change of account. */
    private val main: CoroutineContext,
    /** Seam for deterministic tests; production uses random UUIDs. */
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val removedServers: RemovedServers = InMemoryRemovedServers(),
    /** The user removed a server or signed out of it; never called for an expired session. */
    private val onServerRemoved: suspend (serverId: String) -> Unit = {},
    /**
     * Who is signed in from here on, null for nobody. Called before anything else
     * says so: what belongs to the account before must be gone by the time a
     * screen looks at the new one.
     */
    private val onAccount: (JellyfinAccount?) -> Unit = {},
    /**
     * An account has no saved entry any more: it was removed, or signed out by
     * hand ([signedOut]). Not when its session merely expired. Called after
     * [onAccount] has named the next one.
     */
    private val onAccountGone: (gone: JellyfinAccount, signedOut: Boolean) -> Unit = { _, _ -> },
) {
    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    /**
     * True until the first restoreSession() has finished.
     *
     * Without this third state, "not yet restored" and "signed out" were
     * indistinguishable, so every cold launch for a signed-in user rendered the
     * Connect to Server screen first and then swapped to the shell. That gap is
     * EncryptedSharedPreferences lazy init (AndroidKeyStore + Tink) plus two
     * SharedPreferences reads, typically 100-300ms and longer on first-ever key
     * generation, and anything typed into the URL field in that window was
     * thrown away mid-keystroke.
     */
    private val _isRestoring = MutableStateFlow(true)
    val isRestoring: StateFlow<Boolean> = _isRestoring.asStateFlow()

    private val _currentUser = MutableStateFlow<UserDto?>(null)
    val currentUser: StateFlow<UserDto?> = _currentUser.asStateFlow()

    private val _serverUrl = MutableStateFlow<String?>(null)
    val serverUrl: StateFlow<String?> = _serverUrl.asStateFlow()

    private val _servers = MutableStateFlow<List<ServerConfig>>(emptyList())
    val servers: StateFlow<List<ServerConfig>> = _servers.asStateFlow()

    private val _activeServerId = MutableStateFlow<String?>(null)
    val activeServerId: StateFlow<String?> = _activeServerId.asStateFlow()

    private val _logoutReason = MutableStateFlow<LogoutReason?>(null)
    val logoutReason: StateFlow<LogoutReason?> = _logoutReason.asStateFlow()

    /**
     * Set when the user picks a saved server whose token was dropped by a past
     * session expiry — the UI presents a prefilled re-auth for it. Cleared on
     * success or cancel.
     */
    private val _reauthServer = MutableStateFlow<ServerConfig?>(null)
    val reauthServer: StateFlow<ServerConfig?> = _reauthServer.asStateFlow()

    val activeServer: ServerConfig?
        get() = _servers.value.firstOrNull { it.id == _activeServerId.value }

    private val signIns = Mutex()

    init {
        // Wire the 401 handler: the client fires this with the failing request's
        // server URL and token; we only expire the session when they are the ACTIVE
        // server's (401-only-on-active-server lesson, JellyfinClient.swift).
        gateway.sessionExpiredHandler = ::onSessionExpired
    }

    fun clearReauthServer() {
        _reauthServer.value = null
    }

    fun consumeLogoutReason() {
        _logoutReason.value = null
    }

    private fun tokenKey(id: String): String = "accessToken.$id"

    private fun deviceIdKey(id: String): String = "deviceId.$id"

    /**
     * The saved token for one server with the device id it was given to, or null when it has none (never signed in,
     * or dropped by a past session expiry). Lets cross-server features build a
     * client of their own for that server without touching the shared one.
     */
    fun credentialFor(serverId: String): Credential? {
        val token = tokenStore.get(tokenKey(serverId)) ?: return null
        // Entries saved by earlier versions have no id with their token: it was this install's.
        return Credential(token, tokenStore.get(deviceIdKey(serverId)) ?: gateway.installId)
    }

    /** One that can't be deleted now is of no use to anybody: nothing asks for it without its entry. */
    private fun deleteCredential(serverId: String) {
        runCatching { tokenStore.deleteAll(setOf(tokenKey(serverId), deviceIdKey(serverId))) }
    }

    // MARK: - Session lifecycle

    suspend fun restoreSession() {
        try {
            restoreSessionInternal()
        } finally {
            // finally, not a trailing statement: every early return above and any
            // throw must still clear the flag, or the splash becomes permanent.
            _isRestoring.value = false
        }
    }

    private suspend fun restoreSessionInternal() {
        _servers.value = serverStore.loadServers()
        val savedId = serverStore.getActiveServerId()

        // The active server first; when its token is gone (a past expiry) or the
        // id points at a removed server, any other server that is still signed
        // in, rather than the sign-in screen.
        val signedIn =
            _servers.value
                .sortedByDescending { it.id == savedId }
                .firstNotNullOfOrNull { s -> credentialFor(s.id)?.let { s to it } }
        if (signedIn == null) {
            _activeServerId.value = savedId
            return
        }
        activate(signedIn.first, signedIn.second)
        if (signedIn.first.id != savedId) saveServers()
    }

    /**
     * The client first: Home and the side menu load again as soon as the active
     * server changes, and would otherwise ask the previous server.
     */
    private fun activate(
        server: ServerConfig,
        credential: Credential,
    ) {
        gateway.configure(server.url, credential, server.userId)
        onAccount(server.account)
        _activeServerId.value = server.id
        _serverUrl.value = server.url
        _currentUser.value = UserDto(id = server.userId, name = server.username)
        _isAuthenticated.value = true
    }

    // MARK: - Add / switch / remove

    /**
     * Signs into a server and ADDS it to the saved list (making it active).
     *
     * Recovery lesson (SessionManager.swift): if the server is already saved but
     * has NO live session, its entry survived a past session-expiry/sign-out
     * (the entry is kept, the token dropped). Rather than erroring "duplicate",
     * re-save the fresh token and reactivate — the user is re-authenticating. A
     * genuine duplicate (live session for that exact server) still throws
     * DuplicateServer.
     */
    suspend fun login(
        serverUrl: String,
        username: String,
        password: String,
    ) = signIn(serverUrl) { it.authenticate(username, password) }

    /** [login], with an approved Quick Connect request in place of the password. */
    suspend fun loginWithQuickConnect(
        serverUrl: String,
        secret: String,
    ) = signIn(serverUrl) { it.authenticateWithQuickConnect(secret) }

    /**
     * Everything up to a saved session runs on a client of its own, so the shared
     * one keeps serving the live session until this one is ready to replace it (#318).
     *
     * One at a time: the server revokes tokens in the order it gets to the requests,
     * so with two under way there is no telling which token is the live one. A retry
     * waits for the attempt before it, at most the length of one request.
     */
    private suspend fun signIn(
        serverUrl: String,
        authenticate: suspend (JellyfinAuthGateway) -> AuthenticationResult,
    ) = signIns.withLock { signInAlone(serverUrl, authenticate) }

    private suspend fun signInAlone(
        serverUrl: String,
        authenticate: suspend (JellyfinAuthGateway) -> AuthenticationResult,
    ) {
        val candidate = gateway.forSignIn(serverUrl, gateway.installId)
        var hadToken = false
        // Not cancellable, though the wait is bounded: since 10.9 the server revokes this
        // device's old token as it issues a new one. Backing out in between would keep the
        // dead one, and the next request would sign the user out. Hence plain runCatching too.
        val answer =
            withContext(NonCancellable) {
                runCatching {
                    val result = authenticate(candidate)
                    val existing = _servers.value.firstOrNull { it.url == serverUrl && it.userId == result.user.id }
                    hadToken = existing != null && credentialFor(existing.id) != null
                    if (existing != null && hadToken) {
                        saveCredential(result.toCredential(), existing.id)
                        if (existing.id == _activeServerId.value) restoreActiveClient()
                    }
                    result to existing
                }
            }
        // Before the answer is looked at: whoever cancelled must not be shown its error later.
        currentCoroutineContext().ensureActive()
        val (result, existing) = answer.getOrThrow()

        if (existing != null) {
            // Genuine duplicate: the live session goes on, with the token just saved.
            if (hadToken && _isAuthenticated.value && _activeServerId.value == existing.id) throw SessionError.DuplicateServer
            if (!hadToken) saveCredential(result.toCredential(), existing.id)
            activate(existing, result.toCredential())
            saveServers()
            return
        }

        var serverName = hostOf(serverUrl) ?: "Jellyfin"
        runCatchingCancellable { candidate.getPublicSystemInfo() }.getOrNull()?.serverName?.let { serverName = it }

        val config =
            ServerConfig(
                id = idGenerator(),
                name = serverName,
                url = serverUrl,
                username = result.user.name,
                userId = result.user.id,
            )

        saveCredential(result.toCredential(), config.id)
        _servers.value = _servers.value + config
        activate(config, result.toCredential())
        saveServers()
        // activate() knows only what is saved; the server's answer has the picture too.
        _currentUser.value = result.user
        _logoutReason.value = null
        _reauthServer.value = null
    }

    /** Before anything else: a rejected write fails the sign-in visibly, not as a session that vanishes on next launch. */
    private fun saveCredential(
        credential: Credential,
        serverId: String,
    ) {
        val values = mapOf(tokenKey(serverId) to credential.token, deviceIdKey(serverId) to credential.deviceId)
        // One that throws has saved nothing either.
        if (!runCatching { tokenStore.saveAll(values) }.getOrDefault(false)) throw SessionError.CredentialStorageFailed
    }

    /** Signed in as [gateway]'s install (see [signInAlone]). */
    private fun AuthenticationResult.toCredential() = Credential(accessToken, gateway.installId)

    /** Points the shared client at the active server with its saved credential. */
    private fun restoreActiveClient() {
        val server = activeServer ?: return
        val credential = credentialFor(server.id) ?: return
        gateway.configure(server.url, credential, server.userId)
    }

    /**
     * Switch the active server. Reauth lesson (SessionManager.swift): when the
     * chosen server's token was dropped by a past expiry, raise [reauthServer]
     * for a prefilled re-auth instead of silently doing nothing.
     */
    fun switchServer(id: String) {
        if (id == _activeServerId.value) return
        val server = _servers.value.firstOrNull { it.id == id } ?: return
        val credential = credentialFor(server.id)
        if (credential == null) {
            _reauthServer.value = server
            return
        }
        activate(server, credential)
        saveServers()
    }

    /**
     * Remove a saved server. Removing the active one activates the next;
     * removing the last returns to the signed-out state.
     */
    fun removeServer(id: String) = removeServer(id, signsOut = false)

    private fun removeServer(
        id: String,
        signsOut: Boolean,
    ) {
        val servers = _servers.value.toMutableList()
        val idx = servers.indexOfFirst { it.id == id }
        if (idx < 0) return
        removedServers.add(id)
        val credential = credentialFor(id)
        // Before the list: a kill in between leaves an entry to sign in to again, never a token without one.
        deleteCredential(id)
        val removed = servers.removeAt(idx)
        _servers.value = servers

        if (_activeServerId.value == id) {
            // The next server that is still signed in, not just the next one.
            val signedIn = servers.firstNotNullOfOrNull { s -> credentialFor(s.id)?.let { s to it } }
            val next = signedIn?.first
            val nextCredential = signedIn?.second
            if (next != null && nextCredential != null) {
                activate(next, nextCredential)
                saveServers()
            } else {
                onAccount(null)
                _activeServerId.value = null
                saveServers()
                gateway.clearCredentials()
                _serverUrl.value = null
                _currentUser.value = null
                _logoutReason.value = LogoutReason.USER_INITIATED
                _isAuthenticated.value = false
            }
        } else {
            saveServers()
        }
        // The same account can be saved twice, and is still there then.
        if (servers.none { it.account.key == removed.account.key }) onAccountGone(removed.account, signsOut)
        // Last: with the shared client moved on, a request of its still out with this
        // token cannot be refused and read as the next session expiring.
        scope.launch { finishRemoval(removed, credential) }
    }

    /**
     * Best effort: signing out here never waits for the server or depends on it. A
     * session that expired has no [credential] left, so there is nothing to end.
     *
     * Downloads first: one still running would lose its token half-way, and could
     * then be saved as finished without its subtitles.
     */
    private suspend fun finishRemoval(
        server: ServerConfig,
        credential: Credential?,
    ) {
        runCatchingCancellable { onServerRemoved(server.id) }
        if (credential != null) runCatchingCancellable { gateway.endSession(server.url, credential) }
    }

    /**
     * Sign out of the ACTIVE server. Logout lesson (SessionManager.swift): a
     * session expiry KEEPS the entry (only drops the dead token) so the user can
     * re-authenticate; a user-initiated sign-out removes it entirely. When
     * another saved server is still signed in, the user stays signed in there
     * ("Sign out of this server?" promises nothing more); otherwise this is a
     * full sign-out with no active server left behind.
     */
    fun logout(reason: LogoutReason = LogoutReason.USER_INITIATED) {
        val active = _activeServerId.value
        if (active != null) {
            if (reason == LogoutReason.SESSION_EXPIRED) {
                deleteCredential(active)
            } else {
                removeServer(active, signsOut = true)
                // removeServer activated another signed-in server: nothing more to clear.
                if (_isAuthenticated.value && _activeServerId.value != null) return
            }
        }
        onAccount(null)
        gateway.clearCredentials()
        _serverUrl.value = null
        _currentUser.value = null
        _logoutReason.value = reason
        _isAuthenticated.value = false
    }

    /**
     * 401-only-on-active-server lesson (JellyfinClient.swift): the client fires
     * this for any non-auth 401, with the server and the token of that request.
     * Only the active server's own token can end the session: a 401 during an
     * Add Server probe (client briefly repointed), or about somebody who has
     * switched away since, must not nuke the live session.
     */
    private fun onSessionExpired(
        failingServerUrl: String,
        refusedToken: String?,
    ) {
        scope.launch(main) {
            // Signing in again revokes the old token before its own answer arrives. Only
            // when that is over is it known whether this was the end of the session.
            signIns.withLock {
                val active = activeServer ?: return@withLock
                if (!_isAuthenticated.value || !normalizedEquals(active.url, failingServerUrl)) return@withLock
                val saved = tokenStore.get(tokenKey(active.id))
                // One that can't be read is no session to go back to either.
                if (saved == null || saved == refusedToken) logout(reason = LogoutReason.SESSION_EXPIRED)
            }
        }
    }

    private fun saveServers() {
        serverStore.saveServers(_servers.value)
        serverStore.setActiveServerId(_activeServerId.value)
    }

    private fun normalizedEquals(
        a: String,
        b: String,
    ): Boolean = a.trimEnd('/') == b.trimEnd('/')

    private fun hostOf(url: String): String? = runCatching { java.net.URI(url).host }.getOrNull()
}

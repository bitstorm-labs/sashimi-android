package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.model.AuthenticationResult
import dev.bitstorm.sashimi.core.model.UserDto
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinAuthGateway
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.quickconnect.ShownCode
import dev.bitstorm.sashimi.core.server.PlexSwitch
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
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
    /** For each sign-in. */
    private val newDeviceId: () -> String = JellyfinClient::newDeviceId,
    private val removedServers: RemovedServers = InMemoryRemovedServers(),
    /** The user removed a server or signed out of it; never called for an expired session. */
    private val onServerRemoved: suspend (server: ServerConfig, credential: Credential?) -> Unit = { _, _ -> },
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
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    /** Null where there are no Plex servers. */
    private val plex: PlexSwitch? = null,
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

    private val _capabilities = MutableStateFlow(ServerCapabilities.JELLYFIN)

    /** What the active server's kind can do; changes before [activeServerId] does. With nobody signed in, Jellyfin's. */
    val capabilities: StateFlow<ServerCapabilities> = _capabilities.asStateFlow()

    private val _logoutReason = MutableStateFlow<LogoutReason?>(null)
    val logoutReason: StateFlow<LogoutReason?> = _logoutReason.asStateFlow()

    /**
     * Set when the user picks a saved server whose token was dropped by a past
     * session expiry — the UI presents a prefilled re-auth for it. Cleared on
     * success or cancel.
     */
    private val _reauthServer = MutableStateFlow<ServerConfig?>(null)
    val reauthServer: StateFlow<ServerConfig?> = _reauthServer.asStateFlow()

    /**
     * A saved Plex server its account can't use any more: its owner stopped sharing it, or it left the account.
     * Signing in again would change nothing, so the person is told, and asked whether to remove it.
     */
    private val _unsharedServer = MutableStateFlow<ServerConfig?>(null)
    val unsharedServer: StateFlow<ServerConfig?> = _unsharedServer.asStateFlow()

    private val _movedTo = MutableSharedFlow<ServerConfig>(extraBufferCapacity = 1)

    /** The server the app went on to by itself, as the one in use was of no more use. Not one somebody picked. */
    val movedTo: SharedFlow<ServerConfig> = _movedTo.asSharedFlow()

    /** Asked about already, and kept: not again for every picture it refuses. */
    private var keptUnshared: String? = null

    /** Whether there is anything to open a Plex server with. */
    val canUsePlex: Boolean get() = plex?.isSupported == true

    val activeServer: ServerConfig?
        get() = _servers.value.firstOrNull { it.id == _activeServerId.value }

    /** Held while the list and the credentials are being brought in line: at the start, and as a sign-in is saved. */
    private val accounts = Mutex()
    private var isLoaded = false

    init {
        // Wire the 401 handler: the client fires this with the failing request's
        // server URL and token; we only expire the session when they are the ACTIVE
        // server's (401-only-on-active-server lesson, JellyfinClient.swift).
        gateway.sessionExpiredHandler = ::onSessionExpired
    }

    fun clearReauthServer() {
        _reauthServer.value = null
    }

    /** plex.tv doesn't list [server] for its account any more. [asksAgain]: also when they chose to keep it. */
    fun reportUnshared(
        server: ServerConfig,
        asksAgain: Boolean = false,
    ) {
        if (server.id == keptUnshared && !asksAgain) return
        // Asked instead of signing in again, which would only end here once more.
        if (!_isAuthenticated.value) _logoutReason.value = null
        if (_reauthServer.value?.id == server.id) _reauthServer.value = null
        _unsharedServer.value = _servers.value.firstOrNull { it.id == server.id }
    }

    /** The answer to [unsharedServer]. */
    fun answerUnshared(removes: Boolean) {
        val server = _unsharedServer.value ?: return
        _unsharedServer.value = null
        if (removes) {
            val before = _activeServerId.value
            removeServer(server.id)
            activeServer?.takeIf { it.id != before }?.let(_movedTo::tryEmit)
        } else {
            keptUnshared = server.id
            if (!_isAuthenticated.value) goToAnotherServer()
        }
    }

    /** To any saved server that is signed in, when the active one is of no use. False when there is none. */
    private fun goToAnotherServer(): Boolean {
        val (server, credential) =
            _servers.value.filter { it.id != _activeServerId.value }.firstNotNullOfOrNull(::signedIn) ?: return false
        activate(server, credential)
        saveServers()
        _logoutReason.value = null
        _movedTo.tryEmit(server)
        return true
    }

    /** When each Plex server was last given a token, for as long as the app runs. */
    private val plexSignedInAt = mutableMapOf<String, Long>()
    private val refusedAtOnce = mutableSetOf<String>()

    /**
     * Whether [serverId] turned down a token fresh from plex.tv: another one would fare no better, so
     * the person is told before anything is tried again. Says so once.
     */
    fun takeRefusedAtOnce(serverId: String): Boolean = refusedAtOnce.remove(serverId)

    /** Picked Plex servers that didn't answer, and so weren't added with the others. */
    private val _plexLeftOut = MutableStateFlow<List<String>>(emptyList())
    val plexLeftOut: StateFlow<List<String>> = _plexLeftOut.asStateFlow()

    fun reportPlexLeftOut(names: List<String>) {
        _plexLeftOut.value = names
    }

    fun consumeLogoutReason() {
        _logoutReason.value = null
    }

    /** One that isn't saved yet is a Jellyfin server being signed in to. */
    private fun keysOf(serverId: String): CredentialKeys =
        CredentialKeys.of(_servers.value.firstOrNull { it.id == serverId }?.kind ?: ServerKind.JELLYFIN)

    /**
     * The saved token for one server with the device id it was given to, or null when it has none (never signed in,
     * or dropped by a past session expiry). Lets cross-server features build a
     * client of their own for that server without touching the shared one.
     */
    fun credentialFor(serverId: String): Credential? {
        val keys = keysOf(serverId)
        val saved = tokenStore.getAll(keys.both(serverId)) ?: return null
        val token = saved[keys.token(serverId)] ?: return null
        // Entries saved by earlier versions have no id with their token: it was this install's.
        return Credential(token, saved[keys.deviceId(serverId)] ?: gateway.installId)
    }

    /** One that can't be deleted now is of no use to anybody: nothing asks for it without its entry. */
    private fun deleteCredential(serverId: String) {
        runCatching { tokenStore.deleteAll(keysOf(serverId).both(serverId)) }
    }

    // MARK: - Session lifecycle

    suspend fun restoreSession() {
        try {
            accounts.withLock { restoreSessionInternal() }
        } finally {
            // finally, not a trailing statement: every early return above and any
            // throw must still clear the flag, or the splash becomes permanent.
            _isRestoring.value = false
        }
    }

    /** Once: from then on [servers] is what counts. Whoever comes first, so nothing is saved over a list not read yet. */
    private fun loadServers() {
        if (isLoaded) return
        _servers.value = serverStore.loadServers()
        isLoaded = true
    }

    private fun restoreSessionInternal() {
        loadServers()
        val savedId = serverStore.getActiveServerId()
        deleteUnlistedCredentials()

        // The active server first; when its token is gone (a past expiry) or the
        // id points at a removed server, any other server that is still signed
        // in, rather than the sign-in screen.
        val signedIn =
            _servers.value
                .sortedByDescending { it.id == savedId }
                .firstNotNullOfOrNull(::signedIn)
        if (signedIn == null) {
            _activeServerId.value = savedId
            return
        }
        activate(signedIn.first, signedIn.second)
        if (signedIn.first.id != savedId) saveServers()
    }

    /**
     * A kill during a sign-in can leave a credential whose server never reached the list.
     * Only when the list is sure to be whole: a missing or unreadable one says nothing
     * about whose credentials are still wanted.
     */
    private fun deleteUnlistedCredentials() {
        val listed = _servers.value.map { it.id }.toSet()
        if (listed.isEmpty() || serverStore.hasUnreadableServers()) return
        val unlisted = tokenStore.keys().orEmpty().filter { key -> CredentialKeys.serverIdOf(key)?.let { it !in listed } == true }
        if (unlisted.isNotEmpty()) runCatching { tokenStore.deleteAll(unlisted.toSet()) }
    }

    private fun canOpen(server: ServerConfig) = server.kind == ServerKind.JELLYFIN || plex?.isSupported == true

    /** With its credential, when the app can go on there without anybody signing in. */
    private fun signedIn(server: ServerConfig): Pair<ServerConfig, Credential>? =
        if (canOpen(server)) credentialFor(server.id)?.let { server to it } else null

    /**
     * Requests go to [server] from here on. The other kind's client is left signed in to nothing, and
     * never before the new one is in place: in between, a request would go to the server being left.
     */
    private fun point(
        server: ServerConfig,
        credential: Credential,
    ) {
        when (server.kind) {
            ServerKind.JELLYFIN -> {
                gateway.configure(server.url, credential, server.userId)
                plex?.leavePlex()
            }
            ServerKind.PLEX -> {
                checkNotNull(plex).activatePlex(server, credential) { token -> onPlexTokenRefused(server.id, token) }
                gateway.clearCredentials()
            }
        }
    }

    private fun pointNowhere() {
        gateway.clearCredentials()
        plex?.leavePlex()
        _capabilities.value = ServerCapabilities.JELLYFIN
    }

    /**
     * The client first: Home and the side menu load again as soon as the active
     * server changes, and would otherwise ask the previous server.
     */
    private fun activate(
        server: ServerConfig,
        credential: Credential,
    ) {
        point(server, credential)
        onAccount(server.account)
        _capabilities.value = ServerCapabilities.of(server.kind)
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
    ) = signIn(serverUrl, newDeviceId(), knownDeviceId = gateway.installId) { it.authenticate(username, password) }

    /** [login], with an approved Quick Connect request in place of the password. [deviceId] is the one that asked for the code. */
    suspend fun loginWithQuickConnect(
        serverUrl: String,
        secret: String,
        deviceId: String,
    ) = signIn(serverUrl, deviceId) { it.authenticateWithQuickConnect(secret) }

    /**
     * Adds the Plex servers somebody has picked, or signs in to them again: one is the same when its
     * [PlexServerInfo.machineIdentifier] and the account are, whatever its addresses are now. The first
     * becomes the active one. As with [login], one that is in use already is no news: when there is
     * nothing else, that is a [SessionError.DuplicateServer]. All of them are saved, or none.
     *
     * The tokens are only kept, never ended on the server: they belong to the Plex account, not to these entries.
     *
     * May be called from any thread. The account changes on the main one, as always.
     *
     * [isWanted] is asked there, with nothing in between: false saves nothing and is the answer.
     */
    suspend fun addPlexServers(
        picked: List<PlexSignIn>,
        isWanted: () -> Boolean = { true },
    ): Boolean =
        accounts.withLock {
            check(canUsePlex) { "No client for Plex" }
            withContext(main) { isWanted().also { if (it) savePlexServers(picked) } }
        }

    suspend fun addPlexServer(
        name: String,
        url: String,
        username: String,
        accountId: String,
        info: PlexServerInfo,
        credential: Credential,
    ) = addPlexServers(listOf(PlexSignIn(name, url, username, accountId, info, credential)))

    private fun savePlexServers(picked: List<PlexSignIn>) {
        loadServers()
        val inUse = activeServer?.takeIf { _isAuthenticated.value }?.account?.key
        val entries =
            picked
                .map { it to it.entry(idGenerator()) }
                .distinctBy { (_, entry) -> entry.account.key }
                .filter { (_, entry) -> entry.account.key != inUse }
                .map { (sign, entry) ->
                    val saved = _servers.value.firstOrNull { it.kind == ServerKind.PLEX && it.account.key == entry.account.key }
                    (if (saved == null) entry else entry.copy(id = saved.id)) to sign.credential
                }
        val (first, firstCredential) = entries.firstOrNull() ?: throw SessionError.DuplicateServer
        val before = entries.associate { (entry, _) -> entry.id to credentialFor(entry.id) }
        val written = mutableListOf<String>()
        try {
            for ((entry, credential) in entries) {
                saveCredential(credential, entry.id, replacing = before[entry.id], CredentialKeys.PLEX)
                written += entry.id
            }
        } catch (e: SessionError.CredentialStorageFailed) {
            for (id in written) {
                before[id]?.let { write(it, id, CredentialKeys.PLEX) }
                    ?: runCatching { tokenStore.deleteAll(CredentialKeys.PLEX.both(id)) }
            }
            throw e
        }
        val again = entries.associate { (entry, _) -> entry.id to entry }
        val now = nowMillis()
        again.keys.forEach { plexSignedInAt[it] = now }
        refusedAtOnce -= again.keys
        val known = _servers.value.map { it.id }.toSet()
        _servers.value = _servers.value.map { again[it.id] ?: it } + entries.map { it.first }.filter { it.id !in known }
        // Signed in all the same when it fails: see [adopt].
        runCatching { serverStore.saveServers(_servers.value) }
        activate(first, firstCredential)
        serverStore.setActiveServerId(first.id)
        _logoutReason.value = null
        _reauthServer.value = null
        if (_unsharedServer.value?.id in again) _unsharedServer.value = null
        if (keptUnshared in again) keptUnshared = null
    }

    /**
     * What is known of a Plex server has changed, the address that answers for one. Says nothing about
     * who is signed in. May be called from any thread; the change is made on the main one.
     */
    suspend fun updatePlexServer(
        serverId: String,
        change: (PlexServerInfo) -> PlexServerInfo,
    ) = withContext(main) {
        val servers = _servers.value.map { if (it.id == serverId && it.plex != null) it.copy(plex = change(it.plex)) else it }
        if (servers != _servers.value) {
            _servers.value = servers
            serverStore.saveServers(servers)
        }
    }

    /**
     * plex.tv has given out another token for a saved Plex server. The server's entry stays as it is, and who is signed
     * in too. False when the server isn't saved any more or the token couldn't be. May be called from any thread.
     */
    suspend fun savePlexToken(
        serverId: String,
        token: String,
    ): Boolean =
        withContext(main) {
            val isSaved = _servers.value.any { it.id == serverId && it.kind == ServerKind.PLEX }
            val old = if (isSaved) credentialFor(serverId) else null
            when {
                // Signed out of meanwhile: that stands.
                old == null -> false
                old.token == token -> true
                else -> write(old.copy(token = token), serverId, CredentialKeys.PLEX)
            }
        }

    /** The Quick Connect code on the sign-in screens. */
    val lastCode = ShownCode(nowMillis)

    /** For a code the person asks for: after one that was passed over, as this install, which some accounts need. */
    fun deviceIdForCode(serverUrl: String): String = if (lastCode.wasPassedOver(serverUrl)) gateway.installId else newDeviceId()

    /**
     * Everything up to a saved session runs on a client of its own, so the shared
     * one keeps serving the live session until this one is ready to replace it (#318).
     */
    private suspend fun signIn(
        serverUrl: String,
        newDeviceId: String,
        /** Some accounts can only sign in with this one. Tried once, when [newDeviceId] may be the reason for a refusal. */
        knownDeviceId: String? = null,
        authenticate: suspend (JellyfinAuthGateway) -> AuthenticationResult,
    ) {
        // Before asking for a token there would be no place for.
        if (tokenStore.getAll(emptySet()) == null) throw SessionError.CredentialStorageFailed
        var deviceId = newDeviceId
        var candidate = gateway.forSignIn(serverUrl, deviceId)
        val caller = currentCoroutineContext()
        // Not cancellable, though the wait is bounded: the answer is the token to end when
        // nobody wants it any more. Hence plain runCatching too.
        val answer =
            withContext(NonCancellable) {
                runCatching { authenticate(candidate) }.recoverCatching { refusal ->
                    if (refusal !is JellyfinError.SignInRefused || knownDeviceId == null) throw refusal
                    caller.ensureActive()
                    deviceId = knownDeviceId
                    candidate = gateway.forSignIn(serverUrl, deviceId)
                    // Whatever became of this one, the first answer is what the person has to know.
                    runCatching { authenticate(candidate) }.getOrElse { throw refusal }
                }
            }
        // Before a failure is looked at: whoever cancelled must not be shown it later.
        if (answer.isFailure) caller.ensureActive()
        val result = answer.getOrThrow()
        val credential = Credential(result.accessToken, deviceId)
        val entry =
            try {
                currentCoroutineContext().ensureActive()
                val name = if (entryFor(serverUrl, result.user) == null) nameOf(serverUrl, candidate) else null
                val refused = liveCredential(serverUrl, result.user)?.takeIf { gateway.isRefused(serverUrl, it) }
                accounts.withLock {
                    currentCoroutineContext().ensureActive()
                    loadServers()
                    adopt(credential, serverUrl, result.user, name, refused).also { start(it, credential, result.user) }
                }
            } catch (e: Throwable) {
                discard(credential, serverUrl, result.user)
                throw e
            }
        // Last, and nobody waits for it. At the entry's own address, as whoever it was then.
        entry.replaced?.let { old -> scope.launch { endUnusedSession(entry.server.url, old) } }
    }

    /** What the active server is used with, when that is the entry somebody is signing in to again. */
    private fun liveCredential(
        serverUrl: String,
        user: UserDto,
    ): Credential? =
        entryFor(serverUrl, user)
            ?.takeIf { _isAuthenticated.value && _activeServerId.value == it.id }
            ?.let { credentialFor(it.id) }

    private fun start(
        entry: SignedInEntry,
        credential: Credential,
        user: UserDto,
    ) {
        lastCode.clear()
        activate(entry.server, credential)
        serverStore.setActiveServerId(entry.server.id)
        if (entry.isNew) {
            // activate() knows only what is saved; the server's answer has the picture too.
            _currentUser.value = user
            _logoutReason.value = null
            _reauthServer.value = null
        }
    }

    /**
     * A session nobody wants after all. Made with the device id its entry already had, it has
     * taken the place of the entry's own on the server, so the entry must go on with it.
     */
    private fun discard(
        credential: Credential,
        serverUrl: String,
        user: UserDto,
    ) {
        val entry = entryFor(serverUrl, user)
        if (entry != null && credentialFor(entry.id)?.deviceId == credential.deviceId) {
            if (write(credential, entry.id) && _activeServerId.value == entry.id && _isAuthenticated.value) {
                gateway.configure(entry.url, credential, entry.userId)
            }
            return
        }
        scope.launch { endUnusedSession(serverUrl, credential) }
    }

    /** [entry] with what its server calls itself, which one saved by an older app doesn't have. */
    private fun withJellyfinId(
        entry: ServerConfig,
        jellyfinId: String?,
    ): ServerConfig {
        if (jellyfinId == null || jellyfinId == entry.jellyfinId) return entry
        val updated = entry.copy(jellyfinId = jellyfinId)
        _servers.value = _servers.value.map { if (it.id == entry.id) updated else it }
        // Signed in all the same when it fails: only a hint at sign-in is lost.
        runCatching { serverStore.saveServers(_servers.value) }
        return updated
    }

    private class SignedInEntry(
        val server: ServerConfig,
        val isNew: Boolean,
        val replaced: Credential?,
    )

    /** Saves the session, to the entry there is or to a new one called [name]. Never suspends: nothing can come in between. */
    private fun adopt(
        credential: Credential,
        serverUrl: String,
        user: UserDto,
        name: String?,
        /** Known not to be a live session any more, whatever it looks like here. */
        refused: Credential?,
    ): SignedInEntry {
        val existing = entryFor(serverUrl, user)
        if (existing != null) {
            val old = credentialFor(existing.id)
            // Genuine duplicate: the live session goes on as it is.
            if (liveCredential(serverUrl, user).let { it != null && it != refused }) throw SessionError.DuplicateServer
            saveCredential(credential, existing.id, replacing = old)
            return SignedInEntry(withJellyfinId(existing, user.serverId), isNew = false, replaced = old)
        }
        val server =
            ServerConfig(
                id = idGenerator(),
                name = name ?: hostOf(serverUrl) ?: DEFAULT_NAME,
                url = serverUrl,
                username = user.name,
                userId = user.id,
                jellyfinId = user.serverId,
            )
        saveCredential(credential, server.id, replacing = null)
        _servers.value = _servers.value + server
        // Signed in all the same when it fails: the entry has its session now.
        runCatching { serverStore.saveServers(_servers.value) }
        return SignedInEntry(server, isNew = true, replaced = null)
    }

    private fun entryFor(
        serverUrl: String,
        user: UserDto,
    ) = _servers.value.firstOrNull { it.kind == ServerKind.JELLYFIN && it.url == serverUrl && it.userId == user.id }

    private suspend fun nameOf(
        serverUrl: String,
        candidate: JellyfinAuthGateway,
    ): String =
        runCatchingCancellable { candidate.getPublicSystemInfo() }.getOrNull()?.serverName
            ?: hostOf(serverUrl)
            ?: DEFAULT_NAME

    /** Before anything else: a rejected write fails the sign-in visibly, not as a session that vanishes on next launch. */
    private fun saveCredential(
        credential: Credential,
        serverId: String,
        replacing: Credential?,
        keys: CredentialKeys = CredentialKeys.JELLYFIN,
    ) {
        if (write(credential, serverId, keys)) return
        // What the disk refused can still be there until the app is closed, and is about to be ended.
        if (replacing == null) runCatching { tokenStore.deleteAll(keys.both(serverId)) } else write(replacing, serverId, keys)
        throw SessionError.CredentialStorageFailed
    }

    /** One that throws has saved nothing either. */
    private fun write(
        credential: Credential,
        serverId: String,
        keys: CredentialKeys = CredentialKeys.JELLYFIN,
    ): Boolean {
        val values = mapOf(keys.token(serverId) to credential.token, keys.deviceId(serverId) to credential.deviceId)
        return runCatching { tokenStore.saveAll(values) }.getOrDefault(false)
    }

    /**
     * Switch the active server. Reauth lesson (SessionManager.swift): when the
     * chosen server's token was dropped by a past expiry, raise [reauthServer]
     * for a prefilled re-auth instead of silently doing nothing.
     */
    fun switchServer(id: String) {
        if (id == _activeServerId.value && _isAuthenticated.value) return
        val server = _servers.value.firstOrNull { it.id == id }?.takeIf(::canOpen) ?: return
        val credential = credentialFor(server.id)
        if (credential == null) {
            _reauthServer.value = server
            return
        }
        if (keptUnshared == id) keptUnshared = null
        activate(server, credential)
        saveServers()
        _logoutReason.value = null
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
        if (_unsharedServer.value?.id == id) _unsharedServer.value = null
        if (_reauthServer.value?.id == id) _reauthServer.value = null
        val credential = credentialFor(id)
        // Before the list: a kill in between leaves an entry to sign in to again, never a token without one.
        deleteCredential(id)
        val removed = servers.removeAt(idx)
        _servers.value = servers

        if (_activeServerId.value == id) {
            // The next server that is still signed in, not just the next one.
            val signedIn = servers.firstNotNullOfOrNull(::signedIn)
            val next = signedIn?.first
            val nextCredential = signedIn?.second
            if (next != null && nextCredential != null) {
                activate(next, nextCredential)
                saveServers()
            } else {
                onAccount(null)
                _activeServerId.value = null
                saveServers()
                pointNowhere()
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
        runCatchingCancellable { onServerRemoved(server, credential) }
        // A Plex token is the account's, and in use by its other servers.
        if (credential != null && server.kind == ServerKind.JELLYFIN) endUnusedSession(server.url, credential)
    }

    /** For a credential nothing uses any more, unless an entry still has its token. */
    private suspend fun endUnusedSession(
        serverUrl: String,
        credential: Credential,
    ) {
        val tokenKeys = _servers.value.filter { it.kind == ServerKind.JELLYFIN }.map { CredentialKeys.JELLYFIN.token(it.id) }
        val saved = tokenStore.getAll(tokenKeys.toSet()) ?: return
        if (credential.token !in saved.values) runCatchingCancellable { gateway.endSession(serverUrl, credential) }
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
                // Kept though it is gone: they know, so the app just goes on elsewhere.
                if (active == keptUnshared && _unsharedServer.value == null && goToAnotherServer()) return
            } else {
                removeServer(active, signsOut = true)
                // removeServer activated another signed-in server: nothing more to clear.
                if (_isAuthenticated.value && _activeServerId.value != null) return
            }
        }
        onAccount(null)
        pointNowhere()
        _serverUrl.value = null
        _currentUser.value = null
        // Signing in again is no use for a server that is no longer shared: that is another question.
        val isUnshared = active != null && (active == _unsharedServer.value?.id || active == keptUnshared)
        _logoutReason.value =
            when {
                reason != LogoutReason.SESSION_EXPIRED || !isUnshared -> reason
                _unsharedServer.value != null -> null
                else -> LogoutReason.NO_LONGER_SHARED
            }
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
            val active = activeServer?.takeIf { it.kind == ServerKind.JELLYFIN } ?: return@launch
            if (!_isAuthenticated.value || !normalizedEquals(active.url, failingServerUrl)) return@launch
            val saved = credentialFor(active.id)?.token
            // One that can't be read is no session to go back to either.
            if (saved == null || saved == refusedToken) logout(reason = LogoutReason.SESSION_EXPIRED)
        }
    }

    /** [onSessionExpired] for Plex, by the entry: its address says nothing. */
    private fun onPlexTokenRefused(
        serverId: String,
        refusedToken: String,
    ) {
        scope.launch(main) {
            if (!_isAuthenticated.value || _activeServerId.value != serverId) return@launch
            val saved = credentialFor(serverId)?.token
            val signedInAt = plexSignedInAt[serverId]
            if (saved == refusedToken && signedInAt != null && nowMillis() - signedInAt < AT_ONCE_MILLIS) refusedAtOnce += serverId
            if (saved == null || saved == refusedToken) logout(reason = LogoutReason.SESSION_EXPIRED)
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

    private companion object {
        const val DEFAULT_NAME = "Jellyfin"

        /** Nobody gets signed out on Plex's side this soon after signing in. */
        const val AT_ONCE_MILLIS = 60_000L
    }
}

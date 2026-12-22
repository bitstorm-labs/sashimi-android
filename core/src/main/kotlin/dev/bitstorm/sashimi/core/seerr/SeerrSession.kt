package dev.bitstorm.sashimi.core.seerr

import dev.bitstorm.sashimi.core.session.TokenStore
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI

/** Where the session is. Port of sashimi-apple SeerrAuthState. */
sealed interface SeerrAuthState {
    /** No account: nothing about requests appears anywhere in the app. */
    data object NotConfigured : SeerrAuthState

    /** A sign-in is being exchanged for a session. */
    data object SigningIn : SeerrAuthState

    /** Plex's sign-in page is open and the PIN is being polled. */
    data class AwaitingPlex(
        val code: String,
    ) : SeerrAuthState

    data class SignedIn(
        val account: SeerrUser,
    ) : SeerrAuthState

    /** The server stopped accepting the session: Settings asks to sign in again; elsewhere requests hide. */
    data object Expired : SeerrAuthState

    val user: SeerrUser? get() = (this as? SignedIn)?.account

    /** Requests appear in the side menu and Libraries: signed in, or expired so the page can say so. */
    val showsRequestsEntry: Boolean get() = this is SignedIn || this == Expired
}

/** Non-secret Seerr settings (server, last user, Plex client id). The cookie goes in a [TokenStore]. */
interface SeerrSettingsStore {
    fun getString(key: String): String?

    fun getInt(key: String): Int?

    fun putString(
        key: String,
        value: String?,
    )

    fun putInt(
        key: String,
        value: Int?,
    )
}

/**
 * The person's Seerr account: which server, whether they're signed in, and
 * the client the request screens use. Each person signs in as themselves
 * (Plex or a Seerr login), so approvals and quotas work as on the website.
 * No admin API key is ever stored. Port of sashimi-apple SeerrSession.
 */
class SeerrSession(
    private val settings: SeerrSettingsStore,
    private val cookies: TokenStore,
    private val pollIntervalMillis: Long = 2_000,
    private val clientFactory: (baseUrl: String, cookie: String?) -> SeerrClient = { url, cookie -> SeerrClient(url, cookie) },
    private val plexFactory: (clientId: String) -> PlexPinClient = { PlexPinClient(it, "1.0") },
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * Gets the Plex token once Seerr accepted it (the Watchlist links with it).
     * Not a suspend function on purpose: sign-in can't wait on the Watchlist,
     * which may be missing, failing or slow; the link runs on its own
     * ([dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker.autoLinkInBackground]).
     * Its failures are swallowed: it can never change Seerr's state or error.
     */
    private val onPlexToken: ((token: String) -> Unit)? = null,
) {
    private val plexSignIn = PlexPinSignIn(settings, plexFactory, pollIntervalMillis, PLEX_TIMEOUT_MILLIS, clock)

    private val _state = MutableStateFlow<SeerrAuthState>(SeerrAuthState.NotConfigured)
    val state: StateFlow<SeerrAuthState> = _state.asStateFlow()

    /** The address the person typed on this device. Kept while the server sets one, so it comes back if that's cleared. */
    private var storedUrl: String? =
        settings.getString(KEY_SERVER)?.let { raw ->
            // An address saved by an older version that this one can't parse is kept, never
            // dropped: the person is told (see init) and a sign-in reports the real error.
            normalizedServerUrl(raw) ?: raw.trim().takeIf { it.isNotEmpty() }
        }

    /** The address the Jellyfin server sets (Sashimi Lists 0.3.0 `requestsUrl`); it wins over [storedUrl]. */
    private val _serverSetUrl = MutableStateFlow<String?>(null)
    val serverSetUrl: StateFlow<String?> = _serverSetUrl.asStateFlow()

    /** The address in use. Null until one is entered or set by the server: there is no default server. */
    private val _serverUrl = MutableStateFlow(storedUrl)
    val serverUrl: StateFlow<String?> = _serverUrl.asStateFlow()

    /**
     * The Jellyfin server suggested a plain-http address off the local network,
     * and it was not used: a sign-in sent there would cross the internet in the clear.
     */
    private val _serverSetRefused = MutableStateFlow(false)
    val serverSetRefused: StateFlow<Boolean> = _serverSetRefused.asStateFlow()

    /** Server-set addresses the viewer has said yes to; sign-ins go there without asking again. */
    private val confirmedServerSet: MutableSet<String> = readConfirmed(settings.getString(KEY_CONFIRMED_SERVER_SET))

    /** The server sets the address: Requests settings show it locked, with only the sign-in buttons. */
    val isServerSet: Boolean get() = _serverSetUrl.value != null

    /** Without an address nothing talks to Seerr or Plex, and no request UI appears. */
    val hasServer: Boolean get() = _serverUrl.value != null

    /** The server's own name ("MondoVision"), for "from MondoVision". */
    private val _applicationTitle = MutableStateFlow(settings.getString(KEY_TITLE) ?: "Seerr")
    val applicationTitle: StateFlow<String> = _applicationTitle.asStateFlow()

    var partialRequestsEnabled: Boolean = true
        private set
    var localLoginEnabled: Boolean = true
        private set

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    init {
        storedUrl?.takeIf { normalizedServerUrl(it) == null }?.let {
            _errorMessage.value = "Your saved Requests server address ($it) doesn't look right. Check it and sign in again."
        }
    }

    /** Bumped after a request is sent, approved, declined or cancelled, so open lists reload. */
    private val _requestsRevision = MutableStateFlow(0)
    val requestsRevision: StateFlow<Int> = _requestsRevision.asStateFlow()

    @Volatile
    var client: SeerrClient? = null
        private set

    val isActive: Boolean get() = _state.value.user != null

    /** What the signed-in account may do; none while signed out. */
    val permissions: SeerrPermissions get() = _state.value.user?.permissionSet ?: SeerrPermissions.NONE

    val user: SeerrUser? get() = _state.value.user

    fun clearError() {
        _errorMessage.value = null
    }

    /**
     * Only while signed out, and not during a sign-in: a session belongs to the server that issued it.
     * While the server sets the address this one is stored for later and
     * changes nothing now.
     */
    fun setServerAddress(text: String): Boolean {
        if (isActive) return false
        val url = normalizedServerUrl(text) ?: return false
        // A sign-in under way owns the state and only resets it for its own address:
        // moved from under it, the screen would stay on "signing in".
        if (_state.value == SeerrAuthState.SigningIn && !isServerSet && url != _serverUrl.value) return false
        if (url != storedUrl) {
            storedUrl = url
            settings.putString(KEY_SERVER, url)
        }
        if (!isServerSet && url != _serverUrl.value) {
            _serverUrl.value = url
            if (_state.value == SeerrAuthState.Expired) _state.value = SeerrAuthState.NotConfigured
        }
        return true
    }

    /**
     * The address the Jellyfin server sets (null: none, the plugin is too old,
     * or it couldn't be read; an invalid one counts as none). When the address
     * in use changes, the session goes with it: the new server's own sign-in
     * on this device is restored if there is one, else it's signed out.
     *
     * Reads the address with [fetch]. A failure counts as none (the contract's
     * rule): the device's own address and box come back.
     */
    suspend fun syncServerSetAddress(fetch: suspend () -> String?) {
        applyServerSetAddress(runCatchingCancellable { fetch() }.getOrNull())
    }

    /**
     * The address a sign-in would go to, when the Jellyfin server chose it and
     * the viewer hasn't yet agreed to send a Plex token or password there. A
     * Jellyfin server (a friend's, or a compromised one) must not be able to
     * collect credentials by naming an address. Null: no question to ask.
     */
    fun addressNeedingConfirmation(): String? {
        val set = _serverSetUrl.value ?: return null
        if (set != _serverUrl.value) return null
        // The viewer typed this address themselves on this device.
        if (set == storedUrl?.let(::canonicalServerSetUrl)) return null
        return set.takeUnless { it in confirmedServerSet }
    }

    /** The viewer said yes to [url]: remembered per address, so they're asked once. */
    fun confirmServerSetAddress(url: String): Boolean {
        // Binds to the exact address the question showed: if the server changed
        // it since, the yes is for an address no longer in use and counts for nothing.
        if (url != addressNeedingConfirmation()) return false
        val normalized = url
        if (confirmedServerSet.add(normalized)) {
            settings.putString(KEY_CONFIRMED_SERVER_SET, writeConfirmed(confirmedServerSet))
        }
        if (_errorMessage.value == CONFIRM_FIRST) _errorMessage.value = null
        return true
    }

    /**
     * True (with a message) when a sign-in must not go ahead: the address still
     * needs [confirmServerSetAddress], or it is no longer [expected], the one
     * the person was shown when they tapped.
     */
    private fun awaitingConfirmation(expected: String? = null): Boolean {
        if (expected != null && expected != _serverUrl.value) {
            _errorMessage.value = ADDRESS_CHANGED
            return true
        }
        if (addressNeedingConfirmation() == null) return false
        _errorMessage.value = CONFIRM_FIRST
        return true
    }

    private suspend fun applyServerSetAddress(url: String?) {
        val normalized = url?.let(::canonicalServerSetUrl)
        val refused = normalized != null && !isAcceptableServerSet(url)
        _serverSetRefused.value = refused
        val set = normalized.takeUnless { refused }
        if (set == _serverSetUrl.value) return
        _serverSetUrl.value = set
        val effective = set ?: storedUrl
        if (effective == _serverUrl.value) return
        _serverUrl.value = effective
        client = null
        _errorMessage.value = null
        _state.value = SeerrAuthState.NotConfigured
        restore()
    }

    // MARK: Launch

    /** At launch: a stored cookie is checked with the server. An unreachable server keeps the last account. */
    suspend fun restore() {
        // No server or no account: stay off the network entirely.
        val server = _serverUrl.value ?: return
        val cookie = cookies.get(cookieKey(server)) ?: return
        refreshPublicSettings()
        var client: SeerrClient? = null
        try {
            // Inside the try: a malformed saved address must not throw out of the launch coroutine.
            client = clientFactory(server, cookie)
            // The cookie came from the store: nothing to save, and a failed re-save must not sign out an accepted session.
            signedIn(server, client.currentUser(), cookie, client, persist = false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SeerrError.Unauthorized) {
            expire(server)
        } catch (_: Exception) {
            // The address changed while the server was being asked: this account isn't the one in use.
            if (server != _serverUrl.value) return
            val user = lastKnownUser(server) ?: return
            this.client = client ?: return
            _state.value = SeerrAuthState.SignedIn(user)
        }
    }

    suspend fun refreshPublicSettings() {
        val server = _serverUrl.value ?: return
        val public =
            try {
                clientFactory(server, null).publicSettings()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return
            }
        // The address changed while this server answered: its name and rules aren't the other one's.
        if (server != _serverUrl.value) return
        public.applicationTitle?.takeIf { it.isNotEmpty() }?.let {
            _applicationTitle.value = it
            settings.putString(KEY_TITLE, it)
        }
        partialRequestsEnabled = public.partialRequestsEnabled ?: true
        localLoginEnabled = public.localLogin ?: true
    }

    // MARK: Sign in

    /** [expectedServer]: the address the person saw when they tapped; a different one in use now refuses. */
    suspend fun signInLocal(
        email: String,
        password: String,
        expectedServer: String? = null,
    ) {
        _errorMessage.value = null
        val server = _serverUrl.value ?: return noServer()
        if (awaitingConfirmation(expectedServer)) return
        val previous = _state.value
        _state.value = SeerrAuthState.SigningIn
        try {
            // Inside the try: an address OkHttp can't use (a port above 65535, an IPv6 zone id) is an error to show.
            val client = clientFactory(server, null)
            val result = client.signInLocal(email.trim(), password)
            if (!signedIn(server, result.user, result.cookie, client)) {
                signInEnded(server, previous)
                return
            }
            refreshPublicSettings()
        } catch (e: CancellationException) {
            signInEnded(server, previous)
            throw e
        } catch (e: Exception) {
            _errorMessage.value = if (signInEnded(server, previous)) e.message else ADDRESS_CHANGED
        }
    }

    /**
     * A sign-in to [server] ended without an account: back to signed out (or
     * expired, if it was). False, changing nothing, when the state is no longer
     * this sign-in's to reset: the address in use changed while it ran and that
     * server's own session may be restored by now, or the sign-in itself went
     * through and only the settings read after it was cancelled.
     */
    private fun signInEnded(
        server: String,
        previous: SeerrAuthState = SeerrAuthState.NotConfigured,
    ): Boolean {
        if (server != _serverUrl.value || _state.value != SeerrAuthState.SigningIn) return false
        _state.value = if (previous == SeerrAuthState.Expired) SeerrAuthState.Expired else SeerrAuthState.NotConfigured
        return true
    }

    /** Step 1 of Plex sign-in: a PIN (strong for the web page the phone opens). */
    suspend fun beginPlexSignIn(
        strong: Boolean = true,
        expectedServer: String? = null,
    ): PlexPin? {
        _errorMessage.value = null
        if (!hasServer) {
            noServer()
            return null
        }
        // Asked before Plex's page opens: the token it yields goes to this address.
        if (awaitingConfirmation(expectedServer)) return null
        // Bound before begin() suspends: an address that changes meanwhile is not the one agreed to.
        val bound = expectedServer ?: _serverUrl.value
        return try {
            val pin = plexSignIn.begin(strong)
            if (bound != _serverUrl.value) {
                _errorMessage.value = ADDRESS_CHANGED
                return null
            }
            plexServer = bound
            pin.also { _state.value = SeerrAuthState.AwaitingPlex(it.code) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _errorMessage.value = "Couldn't start Plex sign-in. ${e.message}"
            null
        }
    }

    /**
     * Step 2: poll until the person links the PIN, then trade the Plex token
     * for a Seerr session. Ends on cancel, on expiry (15 minutes), or on sign-in.
     */
    suspend fun completePlexSignIn(pin: PlexPin) {
        try {
            val waiting = SeerrAuthState.AwaitingPlex(pin.code)
            val token = plexSignIn.awaitToken(pin) { _state.value == waiting }
            if (token != null) {
                if (_state.value == waiting) exchangePlexToken(token)
                return
            }
            if (_state.value == waiting) {
                _state.value = SeerrAuthState.NotConfigured
                _errorMessage.value = "The Plex code expired. Try again."
            }
        } finally {
            // However it ends, the next sign-in binds its own address.
            plexServer = null
        }
    }

    fun cancelPlexSignIn() {
        plexServer = null
        if (_state.value is SeerrAuthState.AwaitingPlex) _state.value = SeerrAuthState.NotConfigured
    }

    fun plexWebSignInUrl(pin: PlexPin): String = plexSignIn.webSignInUrl(pin)

    /** The address a Plex sign-in began against; the token is only ever sent there. */
    @Volatile private var plexServer: String? = null

    private suspend fun exchangePlexToken(token: String) {
        val server =
            _serverUrl.value ?: run {
                _state.value = SeerrAuthState.NotConfigured
                return noServer()
            }
        // The address may have changed while Plex's page was open: the token only goes where sign-in began.
        val began = plexServer
        if (began == null || awaitingConfirmation(began)) {
            _state.value = SeerrAuthState.NotConfigured
            return
        }
        _state.value = SeerrAuthState.SigningIn
        try {
            val client = clientFactory(server, null)
            val result = client.signInWithPlex(token)
            if (!signedIn(server, result.user, result.cookie, client)) {
                signInEnded(server)
                return
            }
            refreshPublicSettings()
        } catch (e: CancellationException) {
            signInEnded(server)
            throw e
        } catch (e: Exception) {
            if (!signInEnded(server)) {
                _errorMessage.value = ADDRESS_CHANGED
                return
            }
            _errorMessage.value =
                if (e ==
                    SeerrError.InvalidCredentials
                ) {
                    "That Plex account doesn't have access to ${_applicationTitle.value}."
                } else {
                    e.message
                }
            return
        }
        onPlexToken?.let { handOff -> runCatchingCancellable { handOff(token) } }
    }

    private fun noServer() {
        _errorMessage.value = "Enter your server address first."
    }

    // MARK: Sign out and expiry

    /**
     * Signs out on this device first, then tells the server. The local part
     * can't be skipped: a cancelled or failed logout call used to leave the
     * cookie stored and the account signed in.
     */
    suspend fun signOut() {
        val client = client
        forget(client?.baseUrl ?: _serverUrl.value)
        _state.value = SeerrAuthState.NotConfigured
        client?.logout()
    }

    /**
     * Request screens hand their errors here. A 401/403 is checked with
     * `/auth/me` before it counts as a sign-out: Seerr also answers 401 for
     * things like cancelling a request that's no longer pending.
     */
    suspend fun handle(error: Throwable) {
        if (error != SeerrError.Unauthorized) return
        val client = client ?: return
        try {
            client.currentUser()
        } catch (e: CancellationException) {
            throw e
        } catch (_: SeerrError.Unauthorized) {
            // Only if this is still the session in use: the address may have changed meanwhile.
            if (this.client === client) expire(client.baseUrl)
        } catch (_: Exception) {
            // Unreachable: not evidence of a sign-out.
        }
    }

    fun requestsChanged() {
        _requestsRevision.update { it + 1 }
    }

    /**
     * Keeps [cookie] as [server]'s session, the server the sign-in went to.
     * False when the account isn't signed in here: the address in use changed
     * meanwhile (the cookie is still kept under [server], whose session it is),
     * or the cookie couldn't be stored, which would lose the sign-in at the
     * next launch, so it fails now with a message instead. [persist] false:
     * the cookie was read from the store (a launch check), so it isn't saved again.
     */
    private fun signedIn(
        server: String,
        user: SeerrUser,
        cookie: String,
        client: SeerrClient,
        persist: Boolean = true,
    ): Boolean {
        if (persist && !cookies.save(cookie, cookieKey(server))) {
            if (server == _serverUrl.value) _errorMessage.value = COULD_NOT_SAVE
            return false
        }
        if (server != _serverUrl.value) {
            _errorMessage.value = ADDRESS_CHANGED
            return false
        }
        rememberUser(server, user)
        this.client = client
        _errorMessage.value = null
        _state.value = SeerrAuthState.SignedIn(user)
        return true
    }

    /** [server]'s session ended. Only its cookie goes when the address in use has moved on to another server. */
    private fun expire(server: String) {
        if (server != _serverUrl.value) {
            cookies.delete(cookieKey(server))
            return
        }
        forget(server)
        _state.value = SeerrAuthState.Expired
    }

    /** Drops [server]'s session: the one being signed out, which may no longer be the address in use. */
    private fun forget(server: String?) {
        server?.let {
            cookies.delete(cookieKey(it))
            settings.putInt(userKey(KEY_USER_ID, it), null)
            settings.putString(userKey(KEY_USER_NAME, it), null)
            settings.putInt(userKey(KEY_PERMISSIONS, it), null)
        }
        clearLegacyUser()
        client = null
    }

    /**
     * The account last signed in on [server], for an offline restore. Kept per
     * server like the cookie: one global slot showed the last-used server's user
     * and permission bits on another server whose cookie survived (#318).
     */
    private fun rememberUser(
        server: String,
        user: SeerrUser,
    ) {
        settings.putInt(userKey(KEY_USER_ID, server), user.id)
        settings.putString(userKey(KEY_USER_NAME, server), user.name)
        settings.putInt(userKey(KEY_PERMISSIONS, server), user.permissions)
        clearLegacyUser()
    }

    /**
     * [server]'s account; before the first sign-in or launch check since the
     * per-server keys, the old global slot, as earlier versions read it.
     */
    private fun lastKnownUser(server: String): SeerrUser? {
        settings.getInt(userKey(KEY_USER_ID, server))?.let { id ->
            return SeerrUser(
                id = id,
                displayName = settings.getString(userKey(KEY_USER_NAME, server)),
                permissions = settings.getInt(userKey(KEY_PERMISSIONS, server)),
            )
        }
        val id = settings.getInt(KEY_USER_ID) ?: return null
        return SeerrUser(id = id, displayName = settings.getString(KEY_USER_NAME), permissions = settings.getInt(KEY_PERMISSIONS))
    }

    private fun clearLegacyUser() {
        settings.putInt(KEY_USER_ID, null)
        settings.putString(KEY_USER_NAME, null)
        settings.putInt(KEY_PERMISSIONS, null)
    }

    companion object {
        private const val PLEX_TIMEOUT_MILLIS = 15 * 60 * 1000L

        const val KEY_SERVER = "seerr.serverURL"
        const val KEY_USER_ID = "seerr.user.id"
        const val KEY_USER_NAME = "seerr.user.name"
        const val KEY_PERMISSIONS = "seerr.user.permissions"
        const val KEY_TITLE = "seerr.applicationTitle"
        const val KEY_PLEX_CLIENT_ID = "seerr.plexClientIdentifier"
        const val KEY_CONFIRMED_SERVER_SET = "seerr.confirmedServerSetAddresses"

        private const val CONFIRM_FIRST = "Confirm the Requests server before signing in."
        private const val ADDRESS_CHANGED = "The Requests server changed. Check it and sign in again."
        private const val COULD_NOT_SAVE = "Couldn't save the sign-in on this device. Try again."

        /**
         * Whether the Jellyfin server may set [raw] as the Requests address. No
         * user info ever. https anywhere; plain http only for a literal private
         * IPv4 (10/8, 172.16/12, 192.168/16, 127/8), a loopback, link-local or
         * unique-local IPv6 literal, or a `.local` name. Anything else (a public
         * name, a numeric or hex single label, a private address with a public
         * suffix) would carry a sign-in over the internet in the clear.
         */
        fun isAcceptableServerSet(raw: String): Boolean {
            val normalized = canonicalServerSetUrl(raw) ?: return false
            val text = raw.trim().let { if (it.contains("://")) it else "https://$it" }
            val uri = runCatchingCancellable { URI(text) }.getOrNull() ?: return false
            if (uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true) return false
            if (!normalized.startsWith("http://")) return true
            val host = uri.host?.lowercase() ?: return false
            if (host.startsWith("[")) {
                val v6 = host.trim('[', ']')
                return v6 == "::1" ||
                    v6.startsWith("fe8") ||
                    v6.startsWith("fe9") ||
                    v6.startsWith("fea") ||
                    v6.startsWith("feb") ||
                    v6.startsWith("fc") ||
                    v6.startsWith("fd")
            }
            privateIpv4(host)?.let { return it }
            val labels = host.split('.')
            return labels.size >= 2 &&
                labels.last() == "local" &&
                labels.none { it.isEmpty() } &&
                labels.dropLast(1).none { l -> l.all { it.isDigit() } || l.startsWith("0x") }
        }

        /** Null when [host] isn't a dotted-decimal IPv4 literal; else whether it's private or loopback. */
        private fun privateIpv4(host: String): Boolean? {
            val parts = host.split('.')
            if (parts.size != 4 || parts.any { p -> p.isEmpty() || p.length > 3 || !p.all { it.isDigit() } }) return null
            // "010.0.0.1" may be read as octal by a resolver: refuse rather than guess which address it is.
            if (parts.any { it.length > 1 && it.startsWith('0') }) return false
            val o = parts.map { it.toInt() }
            if (o.any { it > 255 }) return false
            return o[0] == 10 || o[0] == 127 || (o[0] == 172 && o[1] in 16..31) || (o[0] == 192 && o[1] == 168)
        }

        /**
         * An address the person typed (or saved by an earlier version):
         * "requests.example.com" to https://requests.example.com, trailing
         * slashes dropped, otherwise kept as written so stored sessions keep
         * their key. Lenient on purpose, checked with OkHttp (what the client
         * actually requests): underscore and IDN hosts are fine. Whitespace or
         * a control character anywhere is refused, as are a port out of range
         * and anything but http and https.
         */
        fun normalizedServerUrl(text: String): String? {
            var trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            if (!trimmed.contains("://")) trimmed = "https://$trimmed"
            trimmed = trimmed.trimEnd('/')
            val scheme = trimmed.substringBefore("://").lowercase()
            if (scheme != "http" && scheme != "https") return null
            val parsed = trimmed.toHttpUrlOrNull() ?: return null
            if (parsed.host.isEmpty()) return null
            return trimmed
        }

        /**
         * A server-set address (and every confirmed one), strictly: parsed and
         * rebuilt as scheme://host[:port][/path] (lowercase scheme and host, no
         * user info, query or fragment, trailing slashes dropped). Only http and
         * https, a host java.net.URI accepts, no whitespace or control
         * characters. What's returned is stored, compared and shown, so the
         * Jellyfin server can't smuggle anything past the question.
         */
        fun canonicalServerSetUrl(text: String): String? {
            var trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            if (!trimmed.contains("://")) trimmed = "https://$trimmed"
            val uri = runCatchingCancellable { URI(trimmed) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
            val port = if (uri.port != -1) ":${uri.port}" else ""
            val path = uri.rawPath.orEmpty().trimEnd('/')
            return "$scheme://$host$port$path"
        }

        /** Shown under a typed http:// Requests address, as the Jellyfin sign-in does for its own. */
        const val UNENCRYPTED_WARNING = "This server uses http://, so your password, Plex sign-in and requests are sent unencrypted."

        /** True when [text] would be used as a plain-http address. A bare host becomes https, so it isn't. */
        fun isUnencrypted(text: String): Boolean = normalizedServerUrl(text)?.lowercase()?.startsWith("http://") == true

        /** Just the host of a normalized address: all the confirmation question shows. */
        fun displayHost(url: String): String? = canonicalServerSetUrl(url)?.let { runCatchingCancellable { URI(it).host }.getOrNull() }

        /** The confirmed set as a JSON array: an entry can never split into two. Unparseable or non-canonical entries are dropped. */
        internal fun readConfirmed(stored: String?): MutableSet<String> {
            val array =
                stored?.let { runCatchingCancellable { Json.parseToJsonElement(it) as? JsonArray }.getOrNull() } ?: return mutableSetOf()
            return array
                .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                .filter { canonicalServerSetUrl(it) == it }
                .toMutableSet()
        }

        internal fun writeConfirmed(set: Set<String>): String = JsonArray(set.map(::JsonPrimitive)).toString()

        /** The secure-store key for one server's cookie, so a second server never receives this one's session. */
        fun cookieKey(url: String): String = "seerr.session.${url.lowercase()}"

        /** A last-known-user setting ([KEY_USER_ID] and friends) for one server. */
        fun userKey(
            key: String,
            url: String,
        ): String = "$key.${url.lowercase()}"
    }
}

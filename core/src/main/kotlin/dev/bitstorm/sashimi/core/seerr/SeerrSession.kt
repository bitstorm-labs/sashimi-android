package dev.bitstorm.sashimi.core.seerr

import dev.bitstorm.sashimi.core.plex.PlexAccountCheck
import dev.bitstorm.sashimi.core.plex.PlexAccountStore
import dev.bitstorm.sashimi.core.session.JellyfinAccount
import dev.bitstorm.sashimi.core.session.TokenStore
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
 *
 * It belongs to one Jellyfin account at a time ([useAccount]), and so does all
 * it stores: the address, the sign-in and which addresses may be used.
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
    /** Every Jellyfin account saved on this device, once that is known: whose a sign-in kept by an earlier version can be. */
    private val savedAccounts: () -> List<JellyfinAccount> = { emptyList() },
    /** The Plex account the whole app shares: a sign-in here uses it, and one made here becomes it. Null keeps the two apart. */
    private val plexAccount: PlexAccountStore? = null,
) {
    /** Whose session this is. Without one there is no server, no sign-in and nothing is stored. */
    @Volatile private var account: JellyfinAccount? = null

    /** Counts the changes of [account]: what was asked before one is nobody's business after it. */
    @Volatile private var turn = 0

    /** Where something was asked, and for whom. */
    private data class Place(
        val account: JellyfinAccount,
        val server: String,
        val turn: Int,
    )

    /** Null without an account or an address. */
    @Synchronized
    private fun place(): Place? {
        val account = account ?: return null
        return _serverUrl.value?.let { Place(account, it, turn) }
    }

    /** The same account, all along. Its address may have changed. */
    private fun isSameAccount(place: Place) = place.turn == turn

    private fun isInUse(place: Place) = isSameAccount(place) && place.server == _serverUrl.value

    private val plexSignIn = PlexPinSignIn(settings, plexFactory, pollIntervalMillis, PLEX_TIMEOUT_MILLIS, clock)

    private val _state = MutableStateFlow<SeerrAuthState>(SeerrAuthState.NotConfigured)
    val state: StateFlow<SeerrAuthState> = _state.asStateFlow()

    /** The address the person typed on this device. Kept while the server sets one, so it comes back if that's cleared. */
    @Volatile private var storedUrl: String? = null

    /** The address the Jellyfin server sets (Sashimi Lists 0.3.0 `requestsUrl`); it wins over [storedUrl]. */
    private val _serverSetUrl = MutableStateFlow<String?>(null)
    val serverSetUrl: StateFlow<String?> = _serverSetUrl.asStateFlow()

    /** The address in use. Null until one is entered or set by the server: there is no default server. */
    private val _serverUrl = MutableStateFlow<String?>(null)
    val serverUrl: StateFlow<String?> = _serverUrl.asStateFlow()

    /**
     * The Jellyfin server suggested a plain-http address off the local network,
     * and it was not used: a sign-in sent there would cross the internet in the clear.
     */
    private val _serverSetRefused = MutableStateFlow(false)
    val serverSetRefused: StateFlow<Boolean> = _serverSetRefused.asStateFlow()

    /** Server-set addresses the viewer has said yes to; sign-ins go there without asking again. */
    @Volatile private var confirmedServerSet: Set<String> = emptySet()

    /** The server sets the address: Requests settings show it locked, with only the sign-in buttons. */
    val isServerSet: Boolean get() = _serverSetUrl.value != null

    /** Without an address nothing talks to Seerr or Plex, and no request UI appears. */
    val hasServer: Boolean get() = _serverUrl.value != null

    /** The server's own name ("Movie Night"), for "from Movie Night". */
    private val _applicationTitle = MutableStateFlow("Seerr")
    val applicationTitle: StateFlow<String> = _applicationTitle.asStateFlow()

    var partialRequestsEnabled: Boolean = true
        private set
    var localLoginEnabled: Boolean = true
        private set

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /**
     * [next] is signed in to Jellyfin now, or nobody. The session of whoever was
     * before is gone when this returns, also when both use the same request
     * server. Their own is still stored; [restore] brings back [next]'s.
     */
    @Synchronized
    fun useAccount(next: JellyfinAccount?) {
        if (next == account) return
        turn++
        account = next
        client = null
        plexPlace = null
        sharedPlexRefused = false
        restoresAddress = false
        _state.value = SeerrAuthState.NotConfigured
        _errorMessage.value = null
        _serverSetUrl.value = null
        _serverSetRefused.value = false
        partialRequestsEnabled = true
        localLoginEnabled = true
        readStored()
    }

    /** What is stored for [account]. An address the server sets stays in use. */
    @Synchronized
    private fun readStored() {
        // An address saved by an older version that this one can't parse is kept, never
        // dropped: the person is told and a sign-in reports the real error.
        storedUrl = stored(KEY_SERVER)?.let { raw -> normalizedServerUrl(raw) ?: raw.trim().takeIf { it.isNotEmpty() } }
        confirmedServerSet = readConfirmed(stored(KEY_CONFIRMED_SERVER_SET))
        _applicationTitle.value = stored(KEY_TITLE) ?: "Seerr"
        if (!isServerSet) _serverUrl.value = storedUrl
        storedUrl?.takeIf { normalizedServerUrl(it) == null }?.let {
            _errorMessage.value = "Your saved Requests server address ($it) doesn't look right. Check it and sign in again."
        }
    }

    private fun stored(key: String): String? = account?.let { settings.getString(accountKey(key, it)) }

    private fun store(
        key: String,
        value: String?,
    ) {
        account?.let { settings.putString(accountKey(key, it), value) }
    }

    /** Bumped after a request is sent, approved, declined or cancelled, so open lists reload. */
    private val _requestsRevision = MutableStateFlow(0)
    val requestsRevision: StateFlow<Int> = _requestsRevision.asStateFlow()

    @Volatile
    var client: SeerrClient? = null
        private set

    /** False once the session [client] was for has ended: its answers are nothing to show whoever has the next one. */
    fun isUsing(client: SeerrClient): Boolean = this.client === client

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
    @Synchronized
    fun setServerAddress(text: String): Boolean {
        if (account == null || isActive) return false
        val url = normalizedServerUrl(text) ?: return false
        // A sign-in under way owns the state and only resets it for its own address:
        // moved from under it, the screen would stay on "signing in".
        if (_state.value == SeerrAuthState.SigningIn && !isServerSet && url != _serverUrl.value) return false
        if (url != storedUrl) {
            storedUrl = url
            store(KEY_SERVER, url)
        }
        store(KEY_CARRIED_OVER, null)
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
     * rule): the device's own address and box come back. An answer that arrives
     * once somebody else has signed in is dropped.
     */
    suspend fun syncServerSetAddress(fetch: suspend () -> String?) {
        val askedIn = turn
        val url = runCatchingCancellable { fetch() }.getOrNull()
        if (!applyServerSetAddress(url, askedIn)) return
        restore()
        restoresAddress = false
    }

    /** The address changed, and its own sign-in hasn't been looked up to the end yet. */
    @Volatile private var restoresAddress = false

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
        if (set == storedUrl?.let(::canonicalServerSetUrl) && storedUrl != stored(KEY_CARRIED_OVER)) return null
        return set.takeUnless { it in confirmedServerSet }
    }

    /** The viewer said yes to [url]: remembered per address, so they're asked once. */
    @Synchronized
    fun confirmServerSetAddress(url: String): Boolean {
        // Binds to the exact address the question showed: if the server changed
        // it since, the yes is for an address no longer in use and counts for nothing.
        if (url != addressNeedingConfirmation()) return false
        val normalized = url
        if (normalized !in confirmedServerSet) {
            confirmedServerSet = confirmedServerSet + normalized
            store(KEY_CONFIRMED_SERVER_SET, writeConfirmed(confirmedServerSet))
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

    /** True when its own sign-in is still to be looked up. */
    @Synchronized
    private fun applyServerSetAddress(
        url: String?,
        askedIn: Int,
    ): Boolean {
        if (askedIn != turn || account == null) return false
        val normalized = url?.let(::canonicalServerSetUrl)
        val refused = normalized != null && !isAcceptableServerSet(url)
        _serverSetRefused.value = refused
        val set = normalized.takeUnless { refused }
        val effective = set ?: storedUrl
        if (set != _serverSetUrl.value) {
            _serverSetUrl.value = set
            if (effective != _serverUrl.value) {
                _serverUrl.value = effective
                client = null
                _errorMessage.value = null
                _state.value = SeerrAuthState.NotConfigured
                restoresAddress = true
            }
        }
        // Also when the last sync was stopped here: the viewer would stay signed out until the next launch.
        return restoresAddress
    }

    // MARK: Launch

    /** At launch and for each [account]: a stored cookie is checked with the server. An unreachable server keeps the last account. */
    suspend fun restore() {
        settleSharedSignIns()
        // Signed in, or signing in, by now: there is nothing to bring back.
        if (_state.value != SeerrAuthState.NotConfigured) return
        // No server or no account: stay off the network entirely.
        val place = place() ?: return
        val server = place.server
        val cookie = cookies.get(cookieKey(place.account, server)) ?: return
        refreshPublicSettings()
        var client: SeerrClient? = null
        try {
            // Inside the try: a malformed saved address must not throw out of the launch coroutine.
            client = clientFactory(server, cookie)
            // The cookie came from the store: nothing to save, and a failed re-save must not sign out an accepted session.
            restored(place, client.currentUser(), cookie, client)
        } catch (e: CancellationException) {
            throw e
        } catch (_: SeerrError.Unauthorized) {
            expire(place, cookie)
        } catch (_: Exception) {
            keepLastKnownUser(place, client ?: return)
        }
    }

    /** Not once the person signed in, or began to, while the stored [cookie] was being checked. */
    @Synchronized
    private fun restored(
        place: Place,
        user: SeerrUser,
        cookie: String,
        client: SeerrClient,
    ) {
        if (_state.value == SeerrAuthState.NotConfigured) signedIn(place, user, cookie, client, persist = false)
    }

    @Synchronized
    private fun keepLastKnownUser(
        place: Place,
        client: SeerrClient,
    ) {
        // The address or the account changed while the server was being asked: this sign-in isn't the one in use.
        if (!isInUse(place) || _state.value != SeerrAuthState.NotConfigured) return
        val user = lastKnownUser(place) ?: return
        this.client = client
        _state.value = SeerrAuthState.SignedIn(user)
    }

    suspend fun refreshPublicSettings() {
        val place = place() ?: return
        val public =
            try {
                clientFactory(place.server, null).publicSettings()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return
            }
        applyPublicSettings(place, public)
    }

    @Synchronized
    private fun applyPublicSettings(
        place: Place,
        public: SeerrPublicSettings,
    ) {
        // The address or the account changed while this server answered: its name and rules aren't the other one's.
        if (!isInUse(place)) return
        public.applicationTitle?.takeIf { it.isNotEmpty() }?.let {
            _applicationTitle.value = it
            store(KEY_TITLE, it)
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
        val place = place() ?: return noServer()
        if (awaitingConfirmation(expectedServer)) return
        val previous = _state.value
        if (!signInBegins(place)) return
        try {
            // Inside the try: an address OkHttp can't use (a port above 65535, an IPv6 zone id) is an error to show.
            val client = clientFactory(place.server, null)
            val result = client.signInLocal(email.trim(), password)
            if (!signedIn(place, result.user, result.cookie, client)) {
                signInEnded(place, previous)
                return
            }
            refreshPublicSettings()
        } catch (e: CancellationException) {
            signInEnded(place, previous)
            throw e
        } catch (e: Exception) {
            say(place, if (signInEnded(place, previous)) e.message else ADDRESS_CHANGED)
        }
    }

    /** False when the address or the account just changed. */
    @Synchronized
    private fun signInBegins(
        place: Place,
        /** For a sign-in with Plex: [SeerrSession.plexTurn] as it began. */
        plexTurn: Int? = null,
    ): Boolean {
        if (!isInUse(place)) return false
        if (plexTurn != null && plexTurn != this.plexTurn) return false
        _state.value = SeerrAuthState.SigningIn
        return true
    }

    /** Only to the account it is about. */
    @Synchronized
    private fun say(
        place: Place,
        message: String?,
    ) {
        if (isSameAccount(place)) _errorMessage.value = message
    }

    /**
     * A sign-in at [place] ended without an account: back to signed out (or
     * expired, if it was). False, changing nothing, when the state is no longer
     * this sign-in's to reset: the address or the account changed while it ran and that
     * server's own session may be restored by now, or the sign-in itself went
     * through and only the settings read after it was cancelled.
     */
    @Synchronized
    private fun signInEnded(
        place: Place,
        previous: SeerrAuthState = SeerrAuthState.NotConfigured,
    ): Boolean {
        if (!isInUse(place) || _state.value != SeerrAuthState.SigningIn) return false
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
        val bound = place() ?: return null
        return try {
            val pin = plexSignIn.begin(strong)
            pin.takeIf { plexSignInBegins(bound, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            say(bound, "Couldn't start Plex sign-in. ${e.message}")
            null
        }
    }

    @Synchronized
    private fun plexSignInBegins(
        place: Place,
        pin: PlexPin,
    ): Boolean {
        if (!isInUse(place)) {
            say(place, ADDRESS_CHANGED)
            return false
        }
        plexPlace = place
        _state.value = SeerrAuthState.AwaitingPlex(pin.code)
        return true
    }

    /**
     * Sign in with Plex from beginning to end. The app's Plex account signs in at once; without one, or
     * after the request server has turned it down, [onPin] gets a PIN to show or to open Plex's page for.
     */
    suspend fun signInWithPlex(
        strong: Boolean,
        expectedServer: String? = null,
        onPin: (PlexPin) -> Unit = {},
    ) {
        if (signInWithSharedPlex(expectedServer)) return
        val pin = beginPlexSignIn(strong, expectedServer) ?: return
        onPin(pin)
        completePlexSignIn(pin)
    }

    /** The app's account has no access here: the next try is for another one. */
    @Volatile private var sharedPlexRefused = false

    /** Whether the next sign-in with Plex is for another account than the app's. */
    val needsAnotherPlexAccount: Boolean get() = sharedPlexRefused

    /** Goes up as the app signs out of Plex. */
    @Volatile private var plexTurn = 0

    /** Signed out of Plex: a sign-in with its token that hasn't had its answer yet comes to nothing. */
    @Synchronized
    fun endPlexSignIn() {
        plexTurn++
        cancelPlexSignIn()
    }

    /** True when that is the end of it, for better or worse. False when Plex has to be asked. */
    private suspend fun signInWithSharedPlex(expectedServer: String?): Boolean {
        // First: reading the token takes a while, and they may sign out of Plex meanwhile.
        val turn = plexTurn
        val token = plexAccount?.token().takeUnless { sharedPlexRefused }
        if (turn != plexTurn) return true
        if (token == null) return false
        _errorMessage.value = null
        val place = place() ?: return false
        if (awaitingConfirmation(expectedServer)) return true
        exchangePlexToken(token, place, turn)
        // Signed out of Plex meanwhile: that is the end of this too.
        if (turn != plexTurn) return true
        if (isActive || !isSameAccount(place)) return true
        // Turned down here. By plex.tv as well, it had simply ended.
        if (plexAccount?.revalidate() != PlexAccountCheck.REJECTED) {
            sharedPlexRefused = _errorMessage.value == noAccess()
            return true
        }
        _errorMessage.value = null
        return false
    }

    /** Signed in with Plex, as far as is known: earlier versions didn't write it down. */
    val isSignedInWithPlex: Boolean
        @Synchronized get() {
            val place = place()?.takeIf { isActive } ?: return false
            return settings.getInt(userKey(KEY_WITH_PLEX, place.account, place.server)) == 1
        }

    /**
     * Step 2: poll until the person links the PIN, then trade the Plex token
     * for a Seerr session. Ends on cancel, on expiry (15 minutes), or on sign-in.
     */
    suspend fun completePlexSignIn(pin: PlexPin) {
        val began = plexPlace
        val turn = plexTurn
        try {
            val waiting = SeerrAuthState.AwaitingPlex(pin.code)
            val token = plexSignIn.awaitToken(pin) { _state.value == waiting }
            if (token != null) {
                // First, and whatever comes of it: Requests turning it down doesn't make it any less their account.
                if (_state.value == waiting) plexAccount?.adopt(token) { _state.value == waiting }
                if (_state.value == waiting) exchangePlexToken(token, began, turn)
                return
            }
            if (_state.value == waiting) {
                _state.value = SeerrAuthState.NotConfigured
                _errorMessage.value = "The Plex code expired. Try again."
            }
        } finally {
            // However it ends, the next sign-in binds its own address.
            if (plexPlace == began) plexPlace = null
        }
    }

    fun cancelPlexSignIn() {
        plexPlace = null
        if (_state.value is SeerrAuthState.AwaitingPlex) _state.value = SeerrAuthState.NotConfigured
    }

    fun plexWebSignInUrl(pin: PlexPin): String = plexSignIn.webSignInUrl(pin)

    /** Where a Plex sign-in began, and for whom; the token is only ever sent there. */
    @Volatile private var plexPlace: Place? = null

    private suspend fun exchangePlexToken(
        token: String,
        began: Place?,
        /** [plexTurn] from before the token was there. */
        turn: Int,
    ) {
        // The address may have changed while Plex's page was open: the token only goes where sign-in began.
        if (began == null || awaitingConfirmation(began.server)) {
            _state.value = SeerrAuthState.NotConfigured
            return
        }
        // Somebody else has signed in to Jellyfin: the token isn't theirs.
        if (!signInBegins(began, turn)) return
        try {
            val client = clientFactory(began.server, null)
            val result = client.signInWithPlex(token)
            if (!signedIn(began, result.user, result.cookie, client, plexTurn = turn)) {
                signInEnded(began)
                if (turn != plexTurn) client.logout()
                return
            }
            sharedPlexRefused = false
            refreshPublicSettings()
        } catch (e: CancellationException) {
            signInEnded(began)
            throw e
        } catch (e: Exception) {
            if (!signInEnded(began)) {
                say(began, ADDRESS_CHANGED)
                return
            }
            if (turn != plexTurn) return
            say(
                began,
                if (e == SeerrError.InvalidCredentials) {
                    noAccess()
                } else {
                    e.message
                },
            )
            return
        }
        // The Watchlist it would be linked to is somebody else's by now.
        if (!isSameAccount(began) || turn != plexTurn) return
        onPlexToken?.let { handOff -> runCatchingCancellable { handOff(token) } }
    }

    private fun noAccess() = "That Plex account doesn't have access to ${_applicationTitle.value}."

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
        endLocally()?.logout()
    }

    /** The client that was signed in, to tell the server with. */
    @Synchronized
    private fun endLocally(): SeerrClient? {
        val client = client
        account?.let { forget(it, client?.baseUrl ?: _serverUrl.value) }
        _state.value = SeerrAuthState.NotConfigured
        return client
    }

    /**
     * Request screens hand their errors here. A 401/403 is checked with
     * `/auth/me` before it counts as a sign-out: Seerr also answers 401 for
     * things like cancelling a request that's no longer pending.
     */
    suspend fun handle(error: Throwable) {
        if (error != SeerrError.Unauthorized) return
        val client = client ?: return
        val place = place()?.copy(server = client.baseUrl) ?: return
        try {
            client.currentUser()
        } catch (e: CancellationException) {
            throw e
        } catch (_: SeerrError.Unauthorized) {
            // Only if this is still the session in use: the address may have changed meanwhile.
            if (this.client === client) expire(place, client.sessionCookie)
        } catch (_: Exception) {
            // Unreachable: not evidence of a sign-out.
        }
    }

    fun requestsChanged() {
        _requestsRevision.update { it + 1 }
    }

    /**
     * Keeps [cookie] as the session of [place], where the sign-in went.
     * False when the account isn't signed in here: the address in use changed
     * meanwhile (the cookie is still kept for that address, whose session it is),
     * somebody else has signed in to Jellyfin (nothing is kept or said), or the cookie couldn't be stored, which would lose the sign-in at the
     * next launch, so it fails now with a message instead. [persist] false:
     * the cookie was read from the store (a launch check), so it isn't saved again.
     */
    @Synchronized
    private fun signedIn(
        place: Place,
        user: SeerrUser,
        cookie: String,
        client: SeerrClient,
        persist: Boolean = true,
        /** For a sign-in with Plex: [SeerrSession.plexTurn] as it began. */
        plexTurn: Int? = null,
    ): Boolean {
        if (!isSameAccount(place)) return false
        if (plexTurn != null && plexTurn != this.plexTurn) return false
        if (persist) {
            if (!cookies.save(cookie, cookieKey(place.account, place.server))) {
                if (isInUse(place)) _errorMessage.value = COULD_NOT_SAVE
                return false
            }
            rememberAddress(place.account, place.server)
            settings.putInt(userKey(KEY_WITH_PLEX, place.account, place.server), plexTurn?.let { 1 })
        }
        if (!isInUse(place)) {
            _errorMessage.value = ADDRESS_CHANGED
            return false
        }
        rememberUser(place.account, place.server, user)
        this.client = client
        _errorMessage.value = null
        _state.value = SeerrAuthState.SignedIn(user)
        return true
    }

    /**
     * The server refused [cookie], the session of [place]. A newer sign-in there stays.
     * Only the cookie goes when that is no longer the address or the account in use.
     */
    @Synchronized
    private fun expire(
        place: Place,
        cookie: String?,
    ) {
        val key = cookieKey(place.account, place.server)
        if (cookies.get(key).let { it != null && it != cookie }) return
        if (!isInUse(place)) {
            cookies.delete(key)
            return
        }
        forget(place.account, place.server)
        // One under way says itself how it ends.
        if (_state.value != SeerrAuthState.SigningIn) _state.value = SeerrAuthState.Expired
    }

    /**
     * [gone] signed out of Jellyfin by hand, or its saved entry was removed:
     * whoever signs in to it next signs in to Requests again. Signing out may
     * keep the typed address ([keepsAddress]).
     */
    @Synchronized
    fun forgetAccount(
        gone: JellyfinAccount,
        keepsAddress: Boolean,
    ) {
        for (url in addressesOf(gone)) forget(gone, url)
        val rest =
            listOf(KEY_ADDRESSES, KEY_CONFIRMED_SERVER_SET) +
                if (keepsAddress) emptyList() else listOf(KEY_SERVER, KEY_CARRIED_OVER, KEY_TITLE)
        for (key in rest) settings.putString(accountKey(key, gone), null)
    }

    /** Everywhere [account] has signed in, so that all of it can be found again to forget it. */
    private fun addressesOf(account: JellyfinAccount): Set<String> =
        settings.getString(accountKey(KEY_ADDRESSES, account))?.let(::readAddresses).orEmpty()

    private fun rememberAddress(
        account: JellyfinAccount,
        url: String,
    ) = settings.putString(accountKey(KEY_ADDRESSES, account), writeConfirmed(addressesOf(account) + url))

    /** Drops [server]'s session: the one being signed out, which may no longer be the address in use. */
    private fun forget(
        account: JellyfinAccount,
        server: String?,
    ) {
        server?.let {
            cookies.delete(cookieKey(account, it))
            settings.putInt(userKey(KEY_USER_ID, account, it), null)
            settings.putString(userKey(KEY_USER_NAME, account, it), null)
            settings.putInt(userKey(KEY_PERMISSIONS, account, it), null)
            settings.putInt(userKey(KEY_WITH_PLEX, account, it), null)
        }
        if (account.key == this.account?.key) client = null
    }

    /**
     * The account last signed in on [server], for an offline restore. Kept per
     * server like the cookie: one global slot showed the last-used server's user
     * and permission bits on another server whose cookie survived (#318).
     */
    private fun rememberUser(
        account: JellyfinAccount,
        server: String,
        user: SeerrUser,
    ) {
        settings.putInt(userKey(KEY_USER_ID, account, server), user.id)
        settings.putString(userKey(KEY_USER_NAME, account, server), user.name)
        settings.putInt(userKey(KEY_PERMISSIONS, account, server), user.permissions)
    }

    /** Who was last signed in at [place]. */
    private fun lastKnownUser(place: Place): SeerrUser? {
        fun key(name: String) = userKey(name, place.account, place.server)
        val id = settings.getInt(key(KEY_USER_ID)) ?: return null
        return SeerrUser(id = id, displayName = settings.getString(key(KEY_USER_NAME)), permissions = settings.getInt(key(KEY_PERMISSIONS)))
    }

    // MARK: What earlier versions kept for the whole device

    private val settling = Mutex()

    /**
     * Earlier versions kept one address and one sign-in per request server for
     * the whole device. A sign-in moves to the saved account its request user
     * is linked to, and with it the address and the yes to it. When that can't
     * be told for certain it is forgotten and the person signs in again.
     *
     * All of it leaves its old place before anything is asked: stopped halfway,
     * it is gone rather than there for the next one. Nothing is restored before
     * this is through.
     */
    private suspend fun settleSharedSignIns() =
        settling.withLock {
            // A switch in between must not lose a sign-in that has its owner.
            withContext(NonCancellable) {
                val typed = settings.getString(KEY_SERVER)?.let { normalizedServerUrl(it) ?: it.trim().ifEmpty { null } }
                val confirmed = readConfirmed(settings.getString(KEY_CONFIRMED_SERVER_SET))
                val shared = (setOfNotNull(typed) + confirmed).associateWith { cookies.get(sharedCookieKey(it)) }
                clearShared(shared.keys)
                if (shared.isEmpty()) return@withContext
                val moved =
                    shared.filter { (url, cookie) ->
                        cookie != null && moveToItsOwner(url, cookie, wasTyped = url == typed, wasConfirmed = url in confirmed)
                    }
                if (typed != null && typed !in moved) carryAddressOver(typed)
                if (_state.value == SeerrAuthState.NotConfigured) readStored()
            }
        }

    private fun clearShared(urls: Set<String>) {
        for (url in urls) {
            cookies.delete(sharedCookieKey(url))
            settings.putInt(sharedUserKey(KEY_USER_ID, url), null)
            settings.putString(sharedUserKey(KEY_USER_NAME, url), null)
            settings.putInt(sharedUserKey(KEY_PERMISSIONS, url), null)
        }
        for (key in listOf(KEY_SERVER, KEY_CONFIRMED_SERVER_SET, KEY_TITLE, KEY_USER_NAME)) settings.putString(key, null)
        for (key in listOf(KEY_USER_ID, KEY_PERMISSIONS)) settings.putInt(key, null)
    }

    /** False when nobody, or more than one, can be told to be its owner. */
    private suspend fun moveToItsOwner(
        url: String,
        cookie: String,
        wasTyped: Boolean,
        wasConfirmed: Boolean,
    ): Boolean {
        if (savedAccounts().isEmpty()) return false
        val user = runCatchingCancellable { clientFactory(url, cookie).currentUser() }.getOrNull() ?: return false
        val linked = user.jellyfinUserId?.takeIf { it.isNotBlank() } ?: return false

        fun plain(id: String) = id.replace("-", "").lowercase()
        // The same user on two servers: which of them it was isn't known.
        val owner = savedAccounts().distinctBy { it.key }.singleOrNull { plain(it.userId) == plain(linked) } ?: return false
        // One made since the update is newer.
        if (cookies.get(cookieKey(owner, url)) == null) {
            if (!cookies.save(cookie, cookieKey(owner, url))) return false
            rememberUser(owner, url, user)
            rememberAddress(owner, url)
        }
        if (wasTyped && settings.getString(accountKey(KEY_SERVER, owner)) == null) settings.putString(accountKey(KEY_SERVER, owner), url)
        if (wasConfirmed) {
            val known = readConfirmed(settings.getString(accountKey(KEY_CONFIRMED_SERVER_SET, owner)))
            settings.putString(accountKey(KEY_CONFIRMED_SERVER_SET, owner), writeConfirmed(known + url))
        }
        return true
    }

    /** The address alone, to save typing it again. Whoever gets it hasn't said yes to it: [KEY_CARRIED_OVER]. */
    @Synchronized
    private fun carryAddressOver(url: String) {
        if (account == null || stored(KEY_SERVER) != null) return
        store(KEY_SERVER, url)
        store(KEY_CARRIED_OVER, url)
    }

    companion object {
        private const val PLEX_TIMEOUT_MILLIS = 15 * 60 * 1000L

        const val KEY_SERVER = "seerr.serverURL"

        /** [KEY_SERVER], when it is only an address an earlier version kept for the whole device. */
        const val KEY_CARRIED_OVER = "seerr.serverURL.carriedOver"

        /** The request servers an account has signed in to. */
        const val KEY_ADDRESSES = "seerr.addresses"
        const val KEY_USER_ID = "seerr.user.id"
        const val KEY_USER_NAME = "seerr.user.name"
        const val KEY_PERMISSIONS = "seerr.user.permissions"

        /** Whether it was Plex that signed them in. */
        const val KEY_WITH_PLEX = "seerr.signedInWithPlex"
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
        internal fun readConfirmed(stored: String?): Set<String> =
            stored
                ?.let(::readAddresses)
                .orEmpty()
                .filter { canonicalServerSetUrl(it) == it }
                .toSet()

        private fun readAddresses(stored: String): Set<String> =
            runCatchingCancellable { Json.parseToJsonElement(stored) as? JsonArray }
                .getOrNull()
                .orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                .toSet()

        internal fun writeConfirmed(set: Set<String>): String = JsonArray(set.map(::JsonPrimitive)).toString()

        /** A setting of one account's. */
        fun accountKey(
            key: String,
            account: JellyfinAccount,
        ): String = "$key.${account.key}"

        /** The secure-store key for one account's cookie on one server, so neither another server nor another account ever gets it. */
        fun cookieKey(
            account: JellyfinAccount,
            url: String,
        ): String = "seerr.session.${account.key}|${url.lowercase()}"

        /** A last-known-user setting ([KEY_USER_ID] and friends) for one account on one server. */
        fun userKey(
            key: String,
            account: JellyfinAccount,
            url: String,
        ): String = "$key.${account.key}|${url.lowercase()}"

        /** Where earlier versions kept a server's cookie, whoever was signed in to Jellyfin. */
        fun sharedCookieKey(url: String): String = "seerr.session.${url.lowercase()}"

        /** Likewise for a last-known-user setting. */
        fun sharedUserKey(
            key: String,
            url: String,
        ): String = "$key.${url.lowercase()}"
    }
}

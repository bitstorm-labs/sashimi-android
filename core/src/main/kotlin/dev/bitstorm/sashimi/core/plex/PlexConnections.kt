package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.PlexClientFactory
import dev.bitstorm.sashimi.core.session.PlexServerAddress
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.core.session.ServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.lang.ref.WeakReference

/** Why a saved Plex server can't be used any more, in plex.tv's own words. */
enum class PlexTrouble {
    /** The Plex account has to be signed in to again. */
    SIGN_IN_NEEDED,

    /** plex.tv doesn't list the server for the account: signing in again won't help. */
    NO_LONGER_SHARED,
}

data class PlexServerTrouble(
    /** The saved entry's. */
    val serverId: String,
    val reason: PlexTrouble,
)

/** What is kept of the saved Plex servers, and changed here: the session's part of it. */
interface SavedPlexServers {
    /** Every saved server, of either kind. */
    fun all(): List<ServerConfig>

    fun server(serverId: String): ServerConfig?

    suspend fun update(
        serverId: String,
        change: (PlexServerInfo) -> PlexServerInfo,
    )

    /** False when it couldn't be kept, or the server isn't saved any more. */
    suspend fun saveToken(
        serverId: String,
        token: String,
    ): Boolean

    /** Where the person's requests go, if anywhere. */
    fun requestsServer(): String? = null
}

/**
 * Makes the clients for saved Plex servers and keeps them going: a server that stops answering is
 * looked for at its other addresses, and one that refuses its token gets the one plex.tv has now.
 *
 * A client starts at the address that answered last, without waiting for anything; the active
 * server's is looked for right away behind that, since the phone may be somewhere else today.
 * The token goes to the address in use only, and to one over plain http not before the server has
 * said there who it is: after a launch, and again after a change of network.
 *
 * Nobody is signed out for a refused token until plex.tv has said that it has no other. With
 * plex.tv out of reach everything stays as it is.
 */
class PlexConnections(
    private val saved: SavedPlexServers,
    /** Made when it is first needed, and not on the thread that starts the app: it opens the store of the tokens. */
    access: () -> PlexServerAccess,
    /** The app's. */
    private val version: String,
    private val scope: CoroutineScope,
    private val http: OkHttpClient? = null,
    private val putBacks: PlexPutBackStore? = null,
    /** Whether an account has a Plex Pass: see [PlexAccountStore.plexPass]. */
    private val plexPass: suspend (accountUuid: String) -> PlexPass = { PlexPass.UNKNOWN },
    /** Of any clock that only goes forward. */
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) : PlexClientFactory {
    private class Live(
        val client: WeakReference<PlexClient>,
        val onTokenRefused: ((token: String) -> Unit)?,
    )

    private class Lookup(
        val startedAt: Long,
        val job: Job,
    )

    private val access by lazy(access)

    // All guarded by this.
    private val storedSubtitles = mutableMapOf<String, PlexStoredSubtitles>()
    private val clients = mutableMapOf<String, List<Live>>()
    private val lookups = mutableMapOf<Pair<String, PlexClientFailure>, Lookup>()

    private val _trouble = MutableStateFlow<PlexServerTrouble?>(null)

    /** The server plex.tv has last given up, until it is reached again or [forgetTrouble]. */
    val trouble: StateFlow<PlexServerTrouble?> = _trouble.asStateFlow()

    fun forgetTrouble() {
        _trouble.value = null
    }

    /** With [onTokenRefused] it is the active server's. */
    override fun create(
        server: ServerConfig,
        credential: Credential,
        onTokenRefused: ((token: String) -> Unit)?,
    ): MediaServerClient {
        val info = checkNotNull(server.plex) { "Not a Plex server" }
        val client =
            PlexClient(
                machineIdentifier = info.machineIdentifier,
                accountUuid = server.userId,
                baseUrl = info.lastGoodUri ?: server.url,
                token = credential.token,
                identity = PlexIdentity(credential.deviceId, version),
                http = http,
                isSavedServer = ::isSavedServer,
                storedSubtitles = storedSubtitles(info.machineIdentifier, server.userId),
                plexPass = { plexPass(server.userId) },
            )
        client.setOnFailure { failure -> onFailure(server.id, failure) }
        synchronized(this) {
            clients[server.id] =
                clients[server.id].orEmpty().filter { it.client.get() != null } + Live(WeakReference(client), onTokenRefused)
        }
        if (onTokenRefused != null) {
            _trouble.update { it.takeIf { trouble -> trouble?.serverId != server.id } }
            look(server.id, PlexClientFailure.NETWORK, isUrgent = true)
            scope.launch { client.putBackSubtitles() }
        }
        return client
    }

    private fun storedSubtitles(
        machineIdentifier: String,
        accountUuid: String,
    ): PlexStoredSubtitles {
        val key = PlexClient.storageKey(machineIdentifier, accountUuid)
        return synchronized(this) { storedSubtitles.getOrPut(key) { PlexStoredSubtitles(key, putBacks) } }
    }

    /**
     * The device is on another network than before, or on none with a null [activeServerId]: the best address may be
     * another one now, also when this one still answers.
     */
    fun networkChanged(activeServerId: String?) {
        synchronized(this) { clients.values.flatten() }.forEach { it.client.get()?.networkChanged() }
        if (activeServerId != null && live(activeServerId).isNotEmpty()) {
            look(activeServerId, PlexClientFailure.NETWORK, isUrgent = true, startsOver = true)
        }
    }

    /** Whether any saved server, of either kind, or the one for requests is at [host]. */
    fun isSavedServer(host: String): Boolean {
        val addresses =
            saved.all().flatMap { server ->
                val plex = server.plex
                plex?.addresses.orEmpty().map { it.uri } + listOf(server.url, plex?.lastGoodUri.orEmpty())
            } + saved.requestsServer().orEmpty()
        return addresses.any { it.toHttpUrlOrNull()?.host?.trimEnd('.') == host }
    }

    /** For [addPlexPictures]: every server there is a client for. */
    fun pictureCredentials(): List<PlexCredential> =
        synchronized(this) { clients.values.flatten() }.mapNotNull { it.client.get()?.credential }

    private fun live(serverId: String): List<PlexClient> = synchronized(this) { clients[serverId].orEmpty() }.mapNotNull { it.client.get() }

    /** Whoever asked waits a moment for the outcome: their request can then still succeed. */
    private suspend fun onFailure(
        serverId: String,
        failure: PlexClientFailure,
    ) {
        val lookup = look(serverId, failure) ?: return
        withTimeoutOrNull(WAIT_MS) { lookup.join() }
    }

    /**
     * One at a time, and one in [PAUSE_MS] unless it [isUrgent]: a page's worth of failed requests
     * asks once. With [startsOver] one under way, which asked on another network, is given up. Null when it was looked for just now and there is nothing to wait for.
     */
    private fun look(
        serverId: String,
        failure: PlexClientFailure,
        isUrgent: Boolean = false,
        startsOver: Boolean = false,
    ): Job? =
        synchronized(this) {
            val key = serverId to failure
            val last = lookups[key]
            when {
                last?.job?.isActive == true && !startsOver -> last.job
                last != null && !isUrgent && nowMillis() - last.startedAt < PAUSE_MS -> null
                else ->
                    scope
                        .launch {
                            if (startsOver) last?.job?.cancelAndJoin()
                            when (failure) {
                                PlexClientFailure.NETWORK -> find(serverId)
                                PlexClientFailure.UNAUTHORIZED -> renew(serverId)
                            }
                        }.also { lookups[key] = Lookup(nowMillis(), it) }
            }
        }

    private suspend fun find(serverId: String) {
        val server = saved.server(serverId) ?: return
        val info = server.plex ?: return
        val known = info.addresses.map { PlexConnectionInfo(it.uri, it.isLocal, it.isRelay) }
        when (val found = access.find(info.machineIdentifier, known, server.userId)) {
            is PlexAccess.Reached -> reached(serverId, found)
            is PlexAccess.Unreachable -> found.choice?.let { keep(serverId, it, uri = null) }
            PlexAccess.NoLongerShared -> _trouble.value = PlexServerTrouble(serverId, PlexTrouble.NO_LONGER_SHARED)
            // As it also looks with the network gone and nobody signed in. A server that answers asks for it itself.
            PlexAccess.SignInNeeded -> Unit
        }
    }

    private suspend fun renew(serverId: String) {
        val server = saved.server(serverId) ?: return
        val info = server.plex ?: return
        val refused = live(serverId).map { it.token }.toSet()
        when (val found = access.renew(info.machineIdentifier, server.userId)) {
            is PlexAccess.Reached -> {
                found.choice?.let { adoptToken(serverId, it) }
                reached(serverId, found)
            }
            is PlexAccess.Unreachable ->
                found.choice?.let {
                    adoptToken(serverId, it)
                    keep(serverId, it, uri = null)
                }
            PlexAccess.NoLongerShared -> giveUp(serverId, PlexTrouble.NO_LONGER_SHARED, refused)
            PlexAccess.SignInNeeded -> giveUp(serverId, PlexTrouble.SIGN_IN_NEEDED, refused)
        }
    }

    private suspend fun reached(
        serverId: String,
        found: PlexAccess.Reached,
    ) {
        live(serverId).forEach { it.repoint(found.connection.uri) }
        keep(serverId, found.choice, found.connection.uri)
        _trouble.update { it.takeIf { trouble -> trouble?.serverId != serverId } }
    }

    private suspend fun keep(
        serverId: String,
        choice: PlexServerChoice?,
        uri: String?,
    ) = saved.update(serverId) { info ->
        val addresses = choice?.connections.orEmpty().map { PlexServerAddress(it.uri, it.isLocal, it.isRelay) }
        info.copy(
            isOwned = choice?.isOwned ?: info.isOwned,
            sharedBy = if (choice == null) info.sharedBy else choice.sourceTitle,
            addresses = addresses.ifEmpty { info.addresses },
            lastGoodUri = uri ?: info.lastGoodUri,
        )
    }

    /** What is in use goes on with it, a film too. */
    private suspend fun adoptToken(
        serverId: String,
        choice: PlexServerChoice,
    ) {
        if (choice.accessToken.isEmpty() || !saved.saveToken(serverId, choice.accessToken)) return
        live(serverId).forEach { it.refresh(choice.accessToken) }
    }

    private fun giveUp(
        serverId: String,
        reason: PlexTrouble,
        refused: Set<String>,
    ) {
        _trouble.value = PlexServerTrouble(serverId, reason)
        val listeners = synchronized(this) { clients[serverId].orEmpty() }.mapNotNull { it.onTokenRefused }
        for (listener in listeners.distinct()) refused.forEach(listener)
    }

    private companion object {
        const val PAUSE_MS = 30_000L

        /** Longer than an address at home takes to answer, shorter than anybody waits for a page. */
        const val WAIT_MS = 4_000L
    }
}

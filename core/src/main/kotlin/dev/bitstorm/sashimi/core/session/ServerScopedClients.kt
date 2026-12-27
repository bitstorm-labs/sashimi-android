package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.server.MediaServerClient

/**
 * Picks the client for work that belongs to one saved server: a title opened
 * from another server's filmography, its playback, its downloads, its theme.
 *
 * The shared client follows the active server and is never repointed. Every
 * other server gets a dedicated client from [ServerClientRegistry], built
 * without a session-expiry handler, so a 401 from a non-active server can
 * never sign the user out of the active one.
 *
 * Which kind of server it is decides [factory]; nothing here gives work for one server to a client of another.
 */
class ServerScopedClients(
    private val shared: MediaServerClient,
    private val activeServerId: () -> String?,
    private val servers: () -> List<ServerConfig>,
    private val credentialFor: (serverId: String) -> Credential?,
    /** Gets the records that name no server, which are Jellyfin's: they are older than any other kind. */
    private val unattributed: MediaServerClient = shared,
    /** Signed in to nothing, for a download whose server is gone. */
    private val nobody: () -> MediaServerClient = { unattributed },
    factory: (server: ServerConfig, credential: Credential) -> MediaServerClient?,
) {
    private val registry = ServerClientRegistry(factory)

    /**
     * For interactive work on [serverId] (the player, theme songs). Null or the
     * active server gets the shared client as it is now, keeping its sign-out-on-401
     * behaviour for the active session. Any other server gets its dedicated
     * client. Null when that server is no longer saved or has no token.
     *
     * A switch moves the shared client before it says which server is active. So the client is
     * asked itself, and as a copy, which can't move between that and its use.
     */
    fun clientFor(serverId: String?): MediaServerClient? {
        val active = shared.pinned()
        if (serverId == null) return active
        return if (serverId == activeServerId() && !active.isElsewhereThan(serverId)) active else dedicated(serverId)
    }

    /** Signed in to nothing isn't: what is played from this device needs no session. */
    private fun MediaServerClient.isElsewhereThan(serverId: String) =
        isConfigured && servers().firstOrNull { it.id == serverId }?.let(::isOn) != true

    /**
     * A client bound to [serverId] alone, even when it is the active server.
     * For anything that must keep talking to that server after the user
     * switches: a pinned detail route, or a download record. Null when the
     * server is no longer saved or has no token.
     */
    fun dedicated(serverId: String): MediaServerClient? {
        val server = servers().firstOrNull { it.id == serverId } ?: return null
        val credential = credentialFor(serverId) ?: return null
        return registry.clientFor(server, credential)
    }

    /**
     * The client for a stored record (a download) stamped with [serverId].
     * A record with no server (null, or the empty id a download is stamped
     * with when no saved server could be attributed to it) keeps the old
     * behaviour: the shared Jellyfin client.
     */
    fun forRecord(serverId: String?): MediaServerClient? = if (serverId.isNullOrEmpty()) unattributed else dedicated(serverId)

    /**
     * For watching a title. [serverId] as in [clientFor]. Without one, a download goes with the server
     * it came from, whichever is active now. It also plays when that server is gone: its client then
     * just answers nothing, where the active server's would answer for another title with the same id.
     */
    fun forPlayback(
        serverId: String?,
        downloadServerId: String?,
    ): MediaServerClient? =
        when {
            serverId != null || downloadServerId == null -> clientFor(serverId)
            downloadServerId.isEmpty() -> unattributed
            else -> clientFor(downloadServerId) ?: nobody()
        }

    /** Whether [client] is signed in where a download from [serverId] came from, as the person it is for. */
    fun isFor(
        client: MediaServerClient,
        serverId: String,
    ): Boolean =
        if (serverId.isEmpty()) {
            client.kind == unattributed.kind && client.storageKey == unattributed.storageKey
        } else {
            servers().firstOrNull { it.id == serverId }?.let(client::isOn) == true
        }

    /** The dedicated client for a server whose config and credential the caller already holds. Null when there is none for its kind. */
    fun dedicated(
        server: ServerConfig,
        credential: Credential,
    ): MediaServerClient? = registry.clientFor(server, credential)
}

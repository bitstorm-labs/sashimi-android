package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.server.ServerKind

/**
 * Where the token store keeps a server's token, and the id it was given to.
 *
 * Plex has names of its own: at its start, an app from before there were Plex servers deletes
 * every `accessToken.` and `deviceId.` whose server it doesn't find in its list.
 */
internal enum class CredentialKeys(
    val kind: ServerKind,
    private val tokenPrefix: String,
    private val deviceIdPrefix: String,
) {
    JELLYFIN(ServerKind.JELLYFIN, "accessToken.", "deviceId."),
    PLEX(ServerKind.PLEX, "plexToken.", "plexClientId."),
    ;

    fun token(serverId: String) = tokenPrefix + serverId

    fun deviceId(serverId: String) = deviceIdPrefix + serverId

    fun both(serverId: String) = setOf(token(serverId), deviceId(serverId))

    companion object {
        fun of(kind: ServerKind) = entries.first { it.kind == kind }

        /** The server a stored key belongs to, or null for a key of something else. */
        fun serverIdOf(key: String): String? =
            entries.flatMap { listOf(it.tokenPrefix, it.deviceIdPrefix) }.firstOrNull(key::startsWith)?.let(key::removePrefix)
    }
}

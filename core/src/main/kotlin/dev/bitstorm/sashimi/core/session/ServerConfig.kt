package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.server.ServerKind
import kotlinx.serialization.Serializable

/** One way to reach a Plex server. A server has several; the app uses the best one that answers. */
@Serializable
data class PlexServerAddress(
    val uri: String,
    val isLocal: Boolean = false,
    val isRelay: Boolean = false,
)

/** What a saved Plex server has on top of a [ServerConfig]. No token: this isn't stored encrypted. */
@Serializable
data class PlexServerInfo(
    /** The server's own id, which stays the same whatever its addresses are. */
    val machineIdentifier: String,
    /** False for one that somebody else shares with this account. */
    val isOwned: Boolean = true,
    /** Who shares it. */
    val sharedBy: String? = null,
    val addresses: List<PlexServerAddress> = emptyList(),
    /** The address that answered last, to try first. */
    val lastGoodUri: String? = null,
)

/**
 * A saved server + account. Ported from the Swift `ServerConfig`.
 * Tokens live in the encrypted token store, keyed by [id] ([CredentialKeys]); everything
 * else persists as JSON in the (unencrypted) server store.
 *
 * [kind], [plex] and a missing [jellyfinId] are left out of a Jellyfin entry's JSON, which is what it was before they existed.
 */
@Serializable
data class ServerConfig(
    val id: String,
    var name: String,
    val url: String,
    val username: String,
    /** The account there. On Plex the Plex account, the same one on every server it can use. */
    val userId: String,
    val kind: ServerKind = ServerKind.JELLYFIN,
    /** Set when [kind] is Plex. */
    val plex: PlexServerInfo? = null,
    /** What a Jellyfin server calls itself to others. Null for one saved before this was kept. Anybody can say it: no proof of anything. */
    val jellyfinId: String? = null,
) {
    /** "Server · username", as every Sashimi app lists it. */
    val label: String get() = if (username.isBlank()) name else "$name · $username"

    /** A Plex server is known by its id: its address changes. */
    val account: JellyfinAccount get() = JellyfinAccount(plex?.let { "plex:${it.machineIdentifier}" } ?: url, userId)

    /** The name, or the whole [label] when another of [servers] has the same name: two users on one server. */
    fun labelAmong(servers: List<ServerConfig>): String = if (servers.count { it.name == name } > 1) label else name

    /** "Jellyfin", "Plex", "Plex · Shared by Sam": what kind of server it is. */
    val origin: String
        get() =
            when (kind) {
                ServerKind.JELLYFIN -> "Jellyfin"
                ServerKind.PLEX -> listOfNotNull("Plex", plex?.sharedBy?.let { "Shared by $it" }).joinToString(" · ")
            }

    /** Its [origin], where that tells anything: null while all of [servers] are Jellyfin's. */
    fun originAmong(servers: List<ServerConfig>): String? = origin.takeIf { servers.any { it.kind != ServerKind.JELLYFIN } }

    /**
     * What tells it from others of [servers] with the same [label], and null when there are none: the address,
     * with http:// or https:// only where the rest of it is the same too.
     */
    fun addressAmong(servers: List<ServerConfig>): String? {
        val alike = servers.filter { it.label == label }
        if (alike.size < 2) return null
        val forms = listOf<(ServerConfig) -> String>({ it.url.trimEnd('/').replace(Scheme, "") }, { it.url.trimEnd('/') })
        return forms.firstOrNull { form -> alike.count { form(it) == form(this) } == 1 }?.invoke(this) ?: url
    }
}

/** A Plex server somebody has picked, with their account and what signs them in there. */
class PlexSignIn(
    val name: String,
    /** The address that answered. */
    val url: String,
    val username: String,
    val accountId: String,
    val info: PlexServerInfo,
    val credential: Credential,
) {
    fun entry(id: String) = ServerConfig(id, name, url, username, accountId, ServerKind.PLEX, info)
}

private val Scheme = Regex("^https?://", RegexOption.IGNORE_CASE)

/** One person on one server, whichever saved entry signed them in. What belongs to them alone is stored under [key]. */
data class JellyfinAccount(
    val serverUrl: String,
    val userId: String,
) {
    val key: String get() = "${serverUrl.trim().trimEnd('/').lowercase()}|${userId.lowercase()}"
}

enum class LogoutReason {
    USER_INITIATED,
    SESSION_EXPIRED,

    /** A Plex server its account can't use any more, kept all the same. Signing in again would change nothing. */
    NO_LONGER_SHARED,
}

/** Errors surfaced by the SessionManager. Ported from Swift `SessionError`. */
sealed class SessionError(
    message: String,
) : Exception(message) {
    /** The token store rejected the access-token write. Login aborts so the
     * failure is visible now rather than a silent sign-out on next launch. */
    object CredentialStorageFailed :
        SessionError("Could not save credentials securely. Please try signing in again.")

    /** Same server URL + user already saved (with a live session). */
    object DuplicateServer :
        SessionError("That server and user are already added.")
}

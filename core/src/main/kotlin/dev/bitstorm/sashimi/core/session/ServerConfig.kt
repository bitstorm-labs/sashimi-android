package dev.bitstorm.sashimi.core.session

import kotlinx.serialization.Serializable

/**
 * A saved Jellyfin server + account. Ported from the Swift `ServerConfig`.
 * Tokens live in the encrypted token store under "accessToken.<id>"; everything
 * else persists as JSON in the (unencrypted) server store.
 */
@Serializable
data class ServerConfig(
    val id: String,
    var name: String,
    val url: String,
    val username: String,
    val userId: String,
) {
    /** "Server · username", as every Sashimi app lists it. */
    val label: String get() = if (username.isBlank()) name else "$name · $username"

    val account: JellyfinAccount get() = JellyfinAccount(url, userId)

    /** The name, or the whole [label] when another of [servers] has the same name: two users on one server. */
    fun labelAmong(servers: List<ServerConfig>): String = if (servers.count { it.name == name } > 1) label else name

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

private val Scheme = Regex("^https?://", RegexOption.IGNORE_CASE)

/** One person on one Jellyfin server, whichever saved entry signed them in. What belongs to them alone is stored under [key]. */
data class JellyfinAccount(
    val serverUrl: String,
    val userId: String,
) {
    val key: String get() = "${serverUrl.trim().trimEnd('/').lowercase()}|${userId.lowercase()}"
}

enum class LogoutReason {
    USER_INITIATED,
    SESSION_EXPIRED,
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

package dev.bitstorm.sashimi.core.network

/**
 * Errors surfaced by [JellyfinClient]. Ported from the Swift `JellyfinError`
 * enum (Shared/Services/JellyfinClient.swift), including the user-facing
 * messages. [userMessage] mirrors Swift's `errorDescription`.
 */
sealed class JellyfinError(
    message: String,
) : Exception(message) {
    val userMessage: String get() = message ?: "Something went wrong. Please try again."

    object NotConfigured : JellyfinError("Not connected to a server. Please sign in.")

    object InvalidResponse : JellyfinError("The server returned an unexpected response. Try again.")

    object InvalidCredentials : JellyfinError("Incorrect username or password.")

    /**
     * A 403 to a name and password: the account is limited to certain devices, or is
     * disabled, locked out, or not allowed in now. The server doesn't say which. A wrong
     * password on a working account is a 401.
     */
    object SignInRefused : JellyfinError("Incorrect username or password.")

    object SessionExpired : JellyfinError("Session expired. Please sign in again.")

    /** An admin endpoint refused a valid token (403): the user is not an admin. */
    object Forbidden : JellyfinError("Your account isn't allowed to do that.")

    object DecodingError : JellyfinError("Could not load content. Try again.")

    data class HttpError(
        val statusCode: Int,
    ) : JellyfinError(
            when (statusCode) {
                401, 403 -> "Session expired. Please sign in again."
                404 -> "Content not found. It may have been removed."
                in 500..599 -> "Server is having issues. Try again later."
                else -> "Something went wrong. Please try again."
            },
        )

    class NetworkError(
        val underlying: Throwable,
    ) : JellyfinError("No internet connection. Check your network.")
}

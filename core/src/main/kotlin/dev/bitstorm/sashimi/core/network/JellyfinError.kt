package dev.bitstorm.sashimi.core.network

/**
 * Errors surfaced by [JellyfinClient]. Ported from the Swift `JellyfinError`
 * enum (Shared/Services/JellyfinClient.swift). The exception messages are for
 * logs and stored diagnostics: what the viewer reads is chosen by the app, from
 * the kind of error, in their language.
 */
sealed class JellyfinError(
    message: String,
) : Exception(message) {
    object NotConfigured : JellyfinError("Not connected to a server. Please sign in.")

    object InvalidResponse : JellyfinError("The server returned an unexpected response. Try again.")

    object InvalidCredentials : JellyfinError("Incorrect username or password.")

    /**
     * The server took the name and password and lets nobody in all the same. It doesn't
     * say why; the device id can be the reason.
     */
    object SignInRefused : JellyfinError("The server didn't allow this sign-in.")

    object SessionExpired : JellyfinError("Session expired. Please sign in again.")

    /** An admin endpoint refused a valid token (403): the user is not an admin. */
    object Forbidden : JellyfinError("Your account isn't allowed to do that.")

    object DecodingError : JellyfinError("Could not load content. Try again.")

    data class HttpError(
        val statusCode: Int,
        /** Why, when the server says so in words for the viewer. */
        val serverWords: String? = null,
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

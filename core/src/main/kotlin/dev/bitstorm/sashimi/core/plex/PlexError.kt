package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.network.ServerFailure

/**
 * What can go wrong with Plex, told apart as far as somebody can do something about it. No
 * message ever holds a token, an address or a server's raw answer; [PlaybackRefused] alone
 * carries Plex's own words, which are written for the viewer.
 */
sealed class PlexError(
    message: String,
) : Exception(message) {
    val userMessage: String get() = message ?: "Something went wrong. Please try again."

    /** Nobody has signed in with Plex on this device. */
    object NotSignedIn : PlexError("Sign in with Plex first.")

    /** Plex refused the token (401). Whether signing in again helps, plex.tv knows: see [PlexServerAccess]. */
    object Unauthorized : PlexError("Plex no longer accepts this sign-in. Sign in again.")

    /** The account is fine and plex.tv doesn't list the server for it any more. */
    object NoLongerShared : PlexError("This Plex server is no longer shared with your account.")

    /** The server knows who asks and doesn't let them (403). */
    object Forbidden : PlexError("Your account isn't allowed to do that.")

    /** Plex won't play it, for instance away from home without a pass. In Plex's words. */
    class PlaybackRefused(
        /** Plex's words; null when it gave only a [code]. */
        val text: String?,
        val code: Int? = null,
    ) : PlexError(text ?: "Plex won't play this title (decision $code).")

    object Network : PlexError("Couldn't reach Plex.")

    object Decoding : PlexError("Plex sent a response Sashimi couldn't read.")

    class HttpStatus(
        val code: Int,
    ) : PlexError("Plex answered with status $code.")

    /** Something Jellyfin has and Plex doesn't. */
    object Unsupported : PlexError("Plex doesn't support this.")

    /** The same as [ServerFailure.of] says of a Jellyfin error, which doesn't know these. */
    val serverFailure: ServerFailure
        get() =
            when (this) {
                Network -> ServerFailure.UNREACHABLE
                Forbidden, NoLongerShared, is PlaybackRefused, Unauthorized, NotSignedIn -> ServerFailure.NOT_ALLOWED
                is HttpStatus ->
                    when (code) {
                        NOT_FOUND -> ServerFailure.GONE
                        in BEHIND_PROXY -> ServerFailure.UNREACHABLE
                        else -> ServerFailure.ERROR
                    }
                Decoding, Unsupported -> ServerFailure.ERROR
            }

    private companion object {
        const val NOT_FOUND = 404
        val BEHIND_PROXY = 502..504
    }
}

package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.plex.PlexDownloadRefusal

/**
 * Why a download failed. The database holds [stored], and the app puts it into words when it is shown.
 * Rows written by earlier versions hold the English sentence itself: [of] reads those too.
 */
sealed interface DownloadError {
    val stored: String

    enum class Reason : DownloadError {
        SIGNED_OUT,
        FORBIDDEN,
        NOT_SAVED,
        EMPTY_FILE,
        UNUSABLE_ID,
        MISSING_FILE,
        NOT_ENOUGH_SPACE,
        EMPTY_RESPONSE,
        NO_URL,
        NOT_SIGNED_IN,
        FAILED,
        NOT_READY_UNREACHABLE,
        PLEX_NOT_SIGNED_IN,
        PLEX_UNREACHABLE,
        PLEX_UNREADABLE,
        PLEX_UNSUPPORTED,
        PLEX_UNAUTHORIZED,
        PLEX_NOT_SHARED,
        PLEX_ACCOUNT_FORBIDDEN,
        JELLYFIN_NOT_CONFIGURED,
        JELLYFIN_INVALID_RESPONSE,
        JELLYFIN_SESSION_EXPIRED,
        JELLYFIN_FORBIDDEN,
        JELLYFIN_DECODING,
        JELLYFIN_NETWORK,
        ;

        override val stored: String get() = PREFIX + name
    }

    data class ServerError(
        val code: Int,
    ) : DownloadError {
        override val stored: String get() = "$PREFIX$SERVER:$code"
    }

    data class PlexStatus(
        val code: Int,
    ) : DownloadError {
        override val stored: String get() = "$PREFIX$PLEX_STATUS:$code"
    }

    data class PlexRefused(
        val refusal: PlexDownloadRefusal,
    ) : DownloadError {
        override val stored: String get() = "$PREFIX$PLEX_REFUSED:${refusal.name}"
    }

    /** Jellyfin answered a request with this status. */
    data class JellyfinStatus(
        val code: Int,
    ) : DownloadError {
        override val stored: String get() = "$PREFIX$JELLYFIN_STATUS:$code"
    }

    /** Plex won't play it, and gave only the number of its decision. */
    data class PlexDecision(
        val code: Int?,
    ) : DownloadError {
        override val stored: String get() = "$PREFIX$PLEX_DECISION:${code ?: ""}"
    }

    /** Words that are not the app's: what a server or the system said. */
    data class Said(
        val text: String,
    ) : DownloadError {
        override val stored: String get() = text
    }

    companion object {
        private const val PREFIX = "download-error:"
        private const val SERVER = "SERVER_ERROR"
        private const val PLEX_STATUS = "PLEX_STATUS"
        private const val PLEX_REFUSED = "PLEX_REFUSED"
        private const val JELLYFIN_STATUS = "JELLYFIN_STATUS"
        private const val PLEX_DECISION = "PLEX_DECISION"

        fun of(stored: String): DownloadError =
            if (stored.startsWith(PREFIX)) {
                // A code this version doesn't know is nothing to show as it is.
                coded(stored.removePrefix(PREFIX)) ?: Reason.FAILED
            } else {
                earlier(stored) ?: Said(stored)
            }

        private fun coded(code: String): DownloadError? {
            val name = code.substringBefore(':')
            val detail = code.substringAfter(':', "")
            return when (name) {
                SERVER -> detail.toIntOrNull()?.let(::ServerError)
                PLEX_STATUS -> detail.toIntOrNull()?.let(::PlexStatus)
                JELLYFIN_STATUS -> detail.toIntOrNull()?.let(::JellyfinStatus)
                PLEX_DECISION -> PlexDecision(detail.toIntOrNull())
                PLEX_REFUSED -> PlexDownloadRefusal.entries.firstOrNull { it.name == detail }?.let(::PlexRefused)
                else -> Reason.entries.firstOrNull { it.name == name }
            }
        }

        /** What versions before the codes wrote, word for word. Data to be read, never shown from here. */
        private fun earlier(text: String): DownloadError? =
            EARLIER[text]
                ?: EARLIER_SERVER.matchEntire(text)?.let { match -> match.groupValues[1].toIntOrNull()?.let(::ServerError) }
                ?: EARLIER_PLEX_STATUS.matchEntire(text)?.let { match -> match.groupValues[1].toIntOrNull()?.let(::PlexStatus) }
                ?: EARLIER_PLEX_DECISION.matchEntire(text)?.let { match -> PlexDecision(match.groupValues[1].toIntOrNull()) }

        private val EARLIER_SERVER = Regex("Server error (\\d+)")
        private val EARLIER_PLEX_STATUS = Regex("Plex answered with status (\\d+)\\.")

        private val EARLIER_PLEX_DECISION = Regex("Plex won't play this title \\(decision (\\d+|null)\\)\\.")

        private val EARLIER: Map<String, DownloadError> =
            mapOf(
                "This download's server is signed out. Reconnect it in Settings, then retry." to Reason.SIGNED_OUT,
                "This account isn't allowed to download from this server. Ask the server's admin to allow downloads." to
                    Reason.FORBIDDEN,
                "Couldn't save the download. Check free space and try again." to Reason.NOT_SAVED,
                "The server sent an empty file. Try again, or pick another quality." to Reason.EMPTY_FILE,
                "This title can't be downloaded: the server gave it an unexpected id." to Reason.UNUSABLE_ID,
                "The downloaded file is missing from this device. Retry to download it again." to Reason.MISSING_FILE,
                "Not enough disk space." to Reason.NOT_ENOUGH_SPACE,
                "Empty response" to Reason.EMPTY_RESPONSE,
                "Could not build download URL" to Reason.NO_URL,
                "Not signed in" to Reason.NOT_SIGNED_IN,
                "Download failed" to Reason.FAILED,
                "No internet connection. Check your network." to Reason.JELLYFIN_NETWORK,
                "Session expired. Please sign in again." to Reason.JELLYFIN_SESSION_EXPIRED,
                "Not connected to a server. Please sign in." to Reason.JELLYFIN_NOT_CONFIGURED,
                "The server returned an unexpected response. Try again." to Reason.JELLYFIN_INVALID_RESPONSE,
                "Your account isn't allowed to do that." to Reason.JELLYFIN_FORBIDDEN,
                "Could not load content. Try again." to Reason.JELLYFIN_DECODING,
                // These didn't say the status; the one here reads the same.
                "Content not found. It may have been removed." to JellyfinStatus(404),
                "Server is having issues. Try again later." to JellyfinStatus(500),
                "Something went wrong. Please try again." to JellyfinStatus(0),
                "Plex no longer accepts this sign-in. Sign in again." to Reason.PLEX_UNAUTHORIZED,
                "This Plex server is no longer shared with your account." to Reason.PLEX_NOT_SHARED,
                "This video wasn't ready after 12 hours, and the server can't be reached." to Reason.NOT_READY_UNREACHABLE,
                "Sign in with Plex first." to Reason.PLEX_NOT_SIGNED_IN,
                "Couldn't reach Plex." to Reason.PLEX_UNREACHABLE,
                "Plex sent a response Sashimi couldn't read." to Reason.PLEX_UNREADABLE,
                "Plex doesn't support this." to Reason.PLEX_UNSUPPORTED,
                "The server's owner doesn't allow downloads from this library." to
                    PlexRefused(PlexDownloadRefusal.OWNER_FORBIDS),
                "Downloading from Plex needs a Plex Pass." to PlexRefused(PlexDownloadRefusal.NEEDS_PLEX_PASS),
                "This Plex server didn't say whether downloads are allowed." to PlexRefused(PlexDownloadRefusal.UNCLEAR),
                "This title is split over several files, so it can't be downloaded." to
                    PlexRefused(PlexDownloadRefusal.SEVERAL_FILES),
                "This Plex server sends its files from another address, so they can't be downloaded." to
                    PlexRefused(PlexDownloadRefusal.SENT_ELSEWHERE),
                "This Plex server has no secure connection, and downloads need one." to
                    PlexRefused(PlexDownloadRefusal.NOT_SECURE),
                "The server took too long to prepare this video." to PlexRefused(PlexDownloadRefusal.TOOK_TOO_LONG),
                "The server couldn't prepare this video." to PlexRefused(PlexDownloadRefusal.NOT_PREPARED),
                "The server didn't send a video." to PlexRefused(PlexDownloadRefusal.NO_VIDEO),
            )
    }
}

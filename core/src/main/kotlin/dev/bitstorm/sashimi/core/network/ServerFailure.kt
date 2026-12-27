package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.plex.PlexError

/** What went wrong with a request, as far as the viewer can do something about it. */
enum class ServerFailure(
    /** What to do about it, as the second sentence of a message in passing. */
    val hint: String,
) {
    /** No connection, or a proxy that answers for a server that is down. */
    UNREACHABLE("Check your server and try again."),

    /** The server answers, and no longer has it. */
    GONE("It's no longer on your server."),
    NOT_ALLOWED("Your account isn't allowed to do that."),

    /** The server answers, with an error. */
    ERROR("Your server had a problem. Try again later."),
    ;

    /** "Couldn't start Shuffle. Check your server and try again." */
    fun after(what: String): String = "$what $hint"

    companion object {
        /** Gateway answers: the proxy is up, the server behind it is not. */
        private val BEHIND_PROXY = setOf(502, 503, 504)
        private const val NOT_FOUND = 404

        /**
         * For what every server has, such as its libraries. A 404 for those comes from a proxy
         * whose server is down: some answer that way.
         */
        fun ofServer(error: Throwable?): ServerFailure = of(error).let { if (it == GONE) UNREACHABLE else it }

        fun of(error: Throwable?): ServerFailure =
            when (error) {
                is PlexError -> error.serverFailure
                is JellyfinError.NetworkError -> UNREACHABLE
                is JellyfinError.Forbidden -> NOT_ALLOWED
                is JellyfinError.HttpError ->
                    when (error.statusCode) {
                        in BEHIND_PROXY -> UNREACHABLE
                        NOT_FOUND -> GONE
                        else -> ERROR
                    }
                else -> ERROR
            }
    }
}

package dev.bitstorm.sashimi.ui.util

import dev.bitstorm.sashimi.core.network.ServerFailure

/** What a page says in place of what it couldn't load: [what], and why, or only that the server can't be reached. */
internal fun failed(
    failure: ServerFailure,
    what: String,
): String =
    when (failure) {
        ServerFailure.UNREACHABLE -> "Couldn't reach your server. Check that it's running, then try again."
        ServerFailure.NOT_ALLOWED -> "$what Your account isn't allowed to see it."
        else -> failure.after(what)
    }

/** For what every server has: see [ServerFailure.ofServer]. */
internal fun failed(
    error: Throwable?,
    what: String,
): String = failed(ServerFailure.ofServer(error), what)

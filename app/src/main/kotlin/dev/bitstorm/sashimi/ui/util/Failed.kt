package dev.bitstorm.sashimi.ui.util

import dev.bitstorm.sashimi.core.network.ServerFailure

/** What a page says in place of what it couldn't load: [what], unless the server can't be reached at all. */
internal fun failed(
    error: Throwable?,
    what: String,
): String = if (ServerFailure.ofServer(error) == ServerFailure.UNREACHABLE) "Couldn't reach your server." else what

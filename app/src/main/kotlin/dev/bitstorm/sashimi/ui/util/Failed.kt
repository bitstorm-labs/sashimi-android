package dev.bitstorm.sashimi.ui.util

import androidx.annotation.StringRes
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.network.ServerFailure

/** What to do about it, as a whole sentence. */
@get:StringRes
internal val ServerFailure.hintRes: Int
    get() =
        when (this) {
            ServerFailure.UNREACHABLE -> R.string.common_failure_unreachable_hint
            ServerFailure.GONE -> R.string.common_failure_gone_hint
            ServerFailure.NOT_ALLOWED -> R.string.common_failure_not_allowed_hint
            ServerFailure.ERROR -> R.string.common_failure_error_hint
        }

/** "Couldn't start Shuffle. Check your server and try again.": [what] is a whole sentence, and why follows. */
internal fun ServerFailure.after(what: UiText): UiText = UiText.Sentences(listOf(what, uiText(hintRes)))

internal fun ServerFailure.after(
    @StringRes what: Int,
): UiText = after(uiText(what))

/** What a page says in place of what it couldn't load: [what], and why, or only that the server can't be reached. */
internal fun failed(
    failure: ServerFailure,
    what: UiText,
): UiText =
    when (failure) {
        ServerFailure.UNREACHABLE -> uiText(R.string.common_failure_unreachable_page)
        ServerFailure.NOT_ALLOWED -> UiText.Sentences(listOf(what, uiText(R.string.common_failure_not_allowed_page)))
        else -> failure.after(what)
    }

internal fun failed(
    failure: ServerFailure,
    @StringRes what: Int,
): UiText = failed(failure, uiText(what))

/** For what every server has: see [ServerFailure.ofServer]. */
internal fun failed(
    error: Throwable?,
    @StringRes what: Int,
): UiText = failed(ServerFailure.ofServer(error), what)

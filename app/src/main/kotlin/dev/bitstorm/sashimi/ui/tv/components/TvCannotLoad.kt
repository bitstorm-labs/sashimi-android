package dev.bitstorm.sashimi.ui.tv.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus

/**
 * A page in place of [what] ("this title"), saying why it can't be shown. Try Again keeps
 * the focus while [isTrying], and does nothing then.
 */
@Composable
internal fun TvCannotLoad(
    failure: ServerFailure,
    what: String,
    isTrying: Boolean,
    onRetry: () -> Unit,
    /** Null where there is nowhere to go back to. */
    onBack: (() -> Unit)?,
) {
    val canRetry = failure != ServerFailure.GONE || onBack == null
    val (title, text) = words(failure, what)
    Column(
        // TalkBack reads this out when the page comes up, and again when it has something else to say.
        Modifier.fillMaxSize().semantics { paneTitle = "$title. $text" },
        Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(text, color = SashimiTextSecondary, fontSize = 16.sp, textAlign = TextAlign.Center)
        val first = remember { FocusRequester() }
        TvFirstFocus(first)
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(14.dp)) {
            if (canRetry) TvTryAgain(isTrying, onRetry, Modifier.focusRequester(first), TvButtonStyle.Submit)
            if (onBack != null) {
                TvButton("Back", onBack, if (canRetry) Modifier else Modifier.focusRequester(first), style = TvButtonStyle.Submit)
            }
        }
    }
}

/** Says "Trying…" while [isTrying], also through TalkBack, and does nothing then. */
@Composable
internal fun TvTryAgain(
    isTrying: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier,
    style: TvButtonStyle,
) = TvButton(
    if (isTrying) "Trying…" else "Try Again",
    onClick = { if (!isTrying) onRetry() },
    modifier.semantics { liveRegion = LiveRegionMode.Polite },
    style = style,
)

private fun words(
    failure: ServerFailure,
    what: String,
): Pair<String, String> =
    when (failure) {
        ServerFailure.UNREACHABLE ->
            "Can't reach your server" to "Check that it's running and that this TV is on the right network."
        ServerFailure.GONE ->
            "Can't find $what" to "It's no longer on your server."
        ServerFailure.NOT_ALLOWED, ServerFailure.ERROR ->
            "Couldn't load $what" to failure.hint
    }

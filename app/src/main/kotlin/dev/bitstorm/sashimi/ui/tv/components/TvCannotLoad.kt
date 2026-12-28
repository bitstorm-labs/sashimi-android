package dev.bitstorm.sashimi.ui.tv.components

import androidx.annotation.StringRes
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.util.hintRes

/** What couldn't be shown, with its title for each way of failing. */
internal enum class TvPage(
    @param:StringRes val gone: Int,
    @param:StringRes val failed: Int,
) {
    TITLE(R.string.common_tv_title_gone, R.string.common_tv_title_failed),
    LIBRARY(R.string.common_tv_library_gone, R.string.common_tv_library_failed),
    HOME(R.string.common_tv_home_gone, R.string.common_tv_home_failed),
    GUIDE(R.string.common_tv_guide_gone, R.string.common_tv_guide_failed),
    LIST(R.string.common_tv_list_gone, R.string.common_tv_list_failed),
}

/**
 * A page in place of [page], saying why it can't be shown. Try Again keeps
 * the focus while [isTrying], and does nothing then.
 */
@Composable
internal fun TvCannotLoad(
    failure: ServerFailure,
    page: TvPage,
    isTrying: Boolean,
    onRetry: () -> Unit,
    /** Null where there is nowhere to go back to. */
    onBack: (() -> Unit)?,
    @StringRes goneText: Int = ServerFailure.GONE.hintRes,
) {
    val (title, text) = words(failure, page, goneText)
    Column(
        Modifier.fillMaxSize(),
        Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Text(title, Modifier.announced(title, text), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(text, color = SashimiTextSecondary, fontSize = 16.sp, textAlign = TextAlign.Center)
        val first = remember { FocusRequester() }
        TvFirstFocus(first)
        Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(14.dp)) {
            TvTryAgain(isTrying, onRetry, Modifier.focusRequester(first), TvButtonStyle.Submit)
            if (onBack != null) TvButton(stringResource(R.string.common_back), onBack, style = TvButtonStyle.Submit)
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
    stringResource(if (isTrying) R.string.common_trying else R.string.common_try_again),
    onClick = { if (!isTrying) onRetry() },
    modifier.announced(),
    style = style,
)

@Composable
private fun words(
    failure: ServerFailure,
    page: TvPage,
    @StringRes goneText: Int,
): Pair<String, String> =
    when (failure) {
        ServerFailure.UNREACHABLE ->
            stringResource(R.string.common_tv_unreachable_title) to stringResource(R.string.common_tv_unreachable_text)
        ServerFailure.GONE ->
            stringResource(page.gone) to stringResource(goneText)
        ServerFailure.NOT_ALLOWED ->
            stringResource(page.failed) to stringResource(R.string.common_failure_not_allowed_page)
        ServerFailure.ERROR ->
            stringResource(page.failed) to stringResource(failure.hintRes)
    }

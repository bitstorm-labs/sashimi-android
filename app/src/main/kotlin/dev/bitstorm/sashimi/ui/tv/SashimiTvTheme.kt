package dev.bitstorm.sashimi.ui.tv

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.tv.focus.TvBringIntoViewSpec

/** The 960 x 540 dp TV canvas: anything a viewer must see stays inside these margins (5%). */
object TvMargins {
    val Side = 48.dp
    val Vertical = 27.dp
}

/**
 * The phone's colours, plus the scrolling a remote needs. Material 3 rather than
 * tv-material: shared pieces read the same theme, and tv-material's focusable
 * surfaces ignore the pointer and act on an OK release they never saw pressed.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SashimiTvTheme(content: @Composable () -> Unit) {
    SashimiTheme {
        CompositionLocalProvider(
            LocalContentColor provides SashimiTextPrimary,
            // Text sets its own size on TV: Material's body style would add letter
            // spacing and a line height meant for 16 sp to all of it.
            LocalTextStyle provides TextStyle.Default,
            LocalBringIntoViewSpec provides TvBringIntoViewSpec,
            content = content,
        )
    }
}

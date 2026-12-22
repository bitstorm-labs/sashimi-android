package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester

private val LocalViewerIsElsewhere = staticCompositionLocalOf { { false } }

/** Tells the pages in [content] whether the viewer has gone to the menu beside them. */
@Composable
fun TvPageFocus(
    isElsewhere: () -> Boolean,
    content: @Composable () -> Unit,
) = CompositionLocalProvider(LocalViewerIsElsewhere provides isElsewhere, content = content)

/**
 * Gives a page its first focus once [ready], when there is something to focus.
 * A viewer who is in the side menu by then stays there: sections open as focus
 * passes them, and one that loaded late must not pull the viewer in.
 */
@Composable
fun TvFirstFocus(
    first: FocusRequester,
    ready: Boolean = true,
) {
    val isElsewhere = LocalViewerIsElsewhere.current
    LaunchedEffect(ready) { if (ready && !isElsewhere()) first.requestFocus() }
}

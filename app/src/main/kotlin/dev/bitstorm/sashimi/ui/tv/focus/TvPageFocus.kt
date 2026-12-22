package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester

private val LocalMenuHasFocus = staticCompositionLocalOf { { false } }

/** Tells the pages in [content] whether focus is in the menu beside them. */
@Composable
fun TvPageFocus(
    menuHasFocus: () -> Boolean,
    content: @Composable () -> Unit,
) = CompositionLocalProvider(LocalMenuHasFocus provides menuHasFocus, content = content)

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
    val menuHasFocus = LocalMenuHasFocus.current
    LaunchedEffect(ready) { if (ready && !menuHasFocus()) first.requestFocus() }
}

package dev.bitstorm.sashimi.ui.tv.focus

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester

private val LocalViewerIsElsewhere = staticCompositionLocalOf { { false } }

/** Tells the pages in [content] whether the viewer has gone to the menu beside them, or has a question over them to answer. */
@Composable
fun TvPageFocus(
    isElsewhere: () -> Boolean,
    content: @Composable () -> Unit,
) {
    val isOutside = LocalViewerIsElsewhere.current
    CompositionLocalProvider(LocalViewerIsElsewhere provides { isOutside() || isElsewhere() }, content = content)
}

/**
 * Gives a page its first focus once [ready], when there is something to focus.
 * A viewer who is in the side menu by then stays there: sections open as focus
 * passes them, and one that loaded late must not pull the viewer in.
 */
@Composable
fun TvFirstFocus(
    first: FocusRequester,
    ready: Boolean = true,
    /** Something else on the page that the viewer chose while it loaded. */
    unless: () -> Boolean = { false },
) {
    val isElsewhere = LocalViewerIsElsewhere.current
    LaunchedEffect(ready) { if (ready) first.requestFocusWhenPlaced(unless = { isElsewhere() || unless() }) }
}

/** Follows a page whose content changed for something else, as [shown] says: [first] is then the new content's own. */
@Composable
fun TvNextFocus(
    shown: Any?,
    first: FocusRequester,
    unless: () -> Boolean = { false },
) {
    val isElsewhere = LocalViewerIsElsewhere.current
    var last by remember { mutableStateOf(shown) }
    LaunchedEffect(shown) {
        if (shown != last) first.requestFocusWhenPlaced(unless = { isElsewhere() || unless() })
        last = shown
    }
}

/**
 * Gives [page] focus again when what had it went away. A viewer who went to the
 * side menu stays there, and nothing happens while [isPaused]: a menu or panel
 * over the page has the focus then.
 */
@Composable
fun TvLostFocus(
    page: FocusRequester,
    /** Read again when it counts: the focus may be back by then, and asking twice would move it. */
    hasFocus: () -> Boolean,
    isPaused: Boolean,
) {
    val isElsewhere = LocalViewerIsElsewhere.current
    var hadFocus by remember { mutableStateOf(false) }
    LaunchedEffect(hasFocus(), isPaused) {
        if (hasFocus()) hadFocus = true
        if (!hasFocus() && hadFocus && !isPaused) page.requestFocusWhenPlaced(unless = isElsewhere)
    }
}

/**
 * Focuses something that may still be on its way: a lazy list places its items a
 * frame after they are asked for, and until then there is nothing to focus. False
 * when nothing turned up.
 */
suspend fun FocusRequester.requestFocusWhenPlaced(unless: () -> Boolean = { false }): Boolean {
    repeat(FRAMES_TO_WAIT) {
        if (unless() || requestFocus(FocusDirection.Enter)) return true
        withFrameNanos {}
    }
    return false
}

private const val FRAMES_TO_WAIT = 10

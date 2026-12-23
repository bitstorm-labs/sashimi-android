package dev.bitstorm.sashimi.ui.lists

import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * [open], while this page is the one on screen. The answer it waits for can
 * come when another page or a film is over it, and must not open anything there.
 */
@Composable
internal fun onlyWhileShown(open: (id: String) -> Unit): (id: String) -> Unit {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return { if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) open(it) }
}

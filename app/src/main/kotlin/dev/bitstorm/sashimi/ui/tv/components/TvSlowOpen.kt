package dev.bitstorm.sashimi.ui.tv.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * For a press that has to ask the server where to go, as Play on a show does:
 * finds out, then opens it. A second press while the first is waiting does
 * nothing, and nothing opens over a page the viewer has gone on to.
 */
@Composable
fun rememberTvSlowOpen(): (find: suspend () -> (() -> Unit)?) -> Unit {
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val waiting = remember { arrayOfNulls<Job>(1) }
    return { find ->
        if (waiting[0]?.isActive != true) {
            waiting[0] =
                scope.launch {
                    val open = find()
                    // A page's own lifecycle leaves RESUMED as soon as another opens over it.
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) open?.invoke()
                }
        }
    }
}

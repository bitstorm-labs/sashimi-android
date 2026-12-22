package dev.bitstorm.sashimi.ui.tv.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * For a press that has to ask the server where to go, as Play on a show does:
 * finds out, then opens it.
 */
@Composable
fun rememberTvSlowOpen(): (find: suspend () -> (() -> Unit)?) -> Unit {
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
    return { find -> scope.launch { find()?.invoke() } }
}

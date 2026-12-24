package dev.bitstorm.sashimi.core.util

import dev.bitstorm.sashimi.core.network.KeepsTrying
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob

/**
 * A process-lifetime scope for work that outlives any screen. A bare
 * `SupervisorJob()` keeps siblings alive but leaves an uncaught throw in one
 * child (say `ExoPlayer.Builder.build` in a hero trailer) to the thread's
 * default handler, which kills the process. Here the throw is handed to
 * [onUncaught] and the app lives on: the feature that threw simply goes quiet.
 * No page waits for it, so its reads keep trying ([KeepsTrying]).
 */
fun appCoroutineScope(onUncaught: (Throwable) -> Unit = {}): CoroutineScope =
    CoroutineScope(SupervisorJob() + KeepsTrying + CoroutineExceptionHandler { _, e -> onUncaught(e) })

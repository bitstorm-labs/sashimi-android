package dev.bitstorm.sashimi.core.util

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * [map] with up to [limit] calls of [transform] in flight at once, results in
 * input order. For per-item server lookups on hot paths (#316): one after
 * another, twenty `getItem` calls on a slow server held a Home row for
 * seconds; all at once would flood the server. Four matches the Watchlist's
 * Seerr badges.
 */
suspend fun <T, R> Iterable<T>.mapBounded(
    limit: Int = 4,
    transform: suspend (T) -> R,
): List<R> =
    coroutineScope {
        val gate = Semaphore(limit)
        map { async { gate.withPermit { transform(it) } } }.awaitAll()
    }

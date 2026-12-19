package dev.bitstorm.sashimi.core.util

import kotlinx.coroutines.delay

/**
 * Runs [block] until it succeeds, waiting [delaysMillis] between attempts
 * (one more attempt than there are delays). Null when every attempt failed.
 * Cancellation is never swallowed, so a caller that moved on stops retrying.
 *
 * For background loads with no screen of their own to show a retry on, where
 * one failure would otherwise stick until something unrelated changed.
 */
suspend fun <T> retryWithBackoff(
    delaysMillis: List<Long> = listOf(2_000, 5_000, 15_000, 30_000, 60_000),
    block: suspend () -> T,
): T? {
    for (attempt in 0..delaysMillis.size) {
        runCatchingCancellable { block() }.onSuccess { return it }
        delaysMillis.getOrNull(attempt)?.let { delay(it) }
    }
    return null
}

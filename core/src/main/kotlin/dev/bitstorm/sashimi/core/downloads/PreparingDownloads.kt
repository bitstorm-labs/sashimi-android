package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** The downloads a server is preparing, and when to ask about each again. */
internal class PreparingDownloads(
    private val scope: CoroutineScope,
    private val check: suspend () -> Unit,
    /** Has the app woken for them, should it be gone by then. With true after the waking up that is about to end. */
    private val wakeLater: (isLastEnding: Boolean) -> Unit,
) {
    // Both guarded by this.
    private val due = mutableMapOf<DownloadKey, Long>()
    private var timer: Job? = null
    private var isWakingEnding = false

    private fun now() = System.nanoTime() / 1_000_000

    fun wait(
        key: DownloadKey,
        millis: Long,
    ) = synchronized(this) {
        due[key] = now() + millis
        restartTimer()
        wakeLater(isWakingEnding)
        isWakingEnding = false
    }

    /** Whether nothing is left to be woken for, unless [isMoreComing]. What waits from then on asks for it anew. */
    fun mayStopWaking(isMoreComing: Boolean): Boolean =
        synchronized(this) {
            (due.isEmpty() && !isMoreComing).also { isWakingEnding = it }
        }

    fun forget(key: DownloadKey) =
        synchronized(this) {
            if (due.remove(key) != null) restartTimer()
        }

    operator fun contains(key: DownloadKey): Boolean = synchronized(this) { key in due }

    fun isNotEmpty(): Boolean = synchronized(this) { due.isNotEmpty() }

    fun due(isEveryone: Boolean): List<DownloadKey> = synchronized(this) { due.filterValues { isEveryone || it <= now() }.keys.toList() }

    private fun restartTimer() {
        timer?.cancel()
        val next = due.values.minOrNull() ?: return
        timer =
            scope.launch {
                delay((next - now()).coerceAtLeast(0))
                // On its own: the next timer is set in there, and ends this one.
                scope.launch { check() }
            }
    }
}

/**
 * Asks about the videos a server is preparing when Android has put the app to sleep or ended it. While the app runs it
 * asks by itself, more often. No notification: it takes a moment.
 */
class DownloadWakeWorker(
    context: Context,
    params: WorkerParameters,
    private val manager: () -> DownloadManager?,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val manager = manager() ?: return Result.retry()
        return if (manager.wakeUp()) Result.retry() else Result.success()
    }

    companion object {
        const val NAME = "sashimi-download-wake"
        private const val WAIT_SECONDS = 60L

        /** Each time there is still something to wait for, the next is a minute further off. */
        fun schedule(
            workManager: WorkManager,
            /** WorkManager still counts it as running, and would drop another. */
            isLastEnding: Boolean,
            networkType: NetworkType,
        ) {
            val policy = if (isLastEnding) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
            workManager.enqueueUniqueWork(NAME, policy, request(networkType).build())
        }

        fun request(networkType: NetworkType): OneTimeWorkRequest.Builder =
            OneTimeWorkRequestBuilder<DownloadWakeWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(networkType).build())
                .setInitialDelay(WAIT_SECONDS, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.LINEAR, WAIT_SECONDS, TimeUnit.SECONDS)
    }
}

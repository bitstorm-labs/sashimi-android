package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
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
    /** Has the app woken for them, should it be gone by then. */
    private val wakeLater: () -> Unit,
) {
    // Both guarded by this.
    private val due = mutableMapOf<DownloadKey, Long>()
    private var timer: Job? = null

    private fun now() = System.nanoTime() / 1_000_000

    fun wait(
        key: DownloadKey,
        millis: Long,
    ) {
        val isFirst =
            synchronized(this) {
                due[key] = now() + millis
                restartTimer()
                due.size == 1
            }
        if (isFirst) wakeLater()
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
        return if (manager.checkWaiting(isEveryone = true)) Result.retry() else Result.success()
    }

    companion object {
        private const val NAME = "sashimi-download-wake"
        private const val WAIT_SECONDS = 60L

        /** Each time there is still something to wait for, the next is a minute further off. */
        fun schedule(workManager: WorkManager) {
            val request =
                OneTimeWorkRequestBuilder<DownloadWakeWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setInitialDelay(WAIT_SECONDS, TimeUnit.SECONDS)
                    .setBackoffCriteria(BackoffPolicy.LINEAR, WAIT_SECONDS, TimeUnit.SECONDS)
                    .build()
            workManager.enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }
    }
}

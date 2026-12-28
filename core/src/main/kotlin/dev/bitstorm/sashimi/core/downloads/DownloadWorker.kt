package dev.bitstorm.sashimi.core.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import dev.bitstorm.sashimi.core.network.KeepsTrying
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.withContext

/**
 * WorkManager entry point for a single download. All the real work lives in
 * [DownloadManager.performDownload] (so the streaming/resume logic sits next to
 * its dependencies); this worker bridges WorkManager's lifecycle to it and
 * publishes a foreground-service progress notification.
 *
 * Running as a foreground service (via [setForeground]) keeps long downloads
 * alive through Doze/background limits and shows the user live progress. The work
 * is constrained to a connected network and survives process death — WorkManager
 * re-runs it, and the OkHttp Range resume picks up the partial file.
 */
class DownloadWorker(
    private val context: Context,
    params: WorkerParameters,
    private val words: DownloadNotificationWords,
    /** Null while the app is still starting; the work is then tried again. */
    private val manager: () -> DownloadManager?,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(KeepsTrying) { download() }

    private suspend fun download(): Result {
        val itemId = inputData.getString(KEY_ITEM_ID) ?: return Result.failure()
        // Work enqueued before downloads were keyed by server (#86) carries no
        // server id. DownloadManager.recover() cancels it and re-enqueues the
        // row under its full key, so a leftover one must not also download.
        val serverId = inputData.getString(KEY_SERVER_ID) ?: return Result.success()
        val key = DownloadKey(serverId, itemId)
        val manager = manager() ?: return Result.retry()

        ensureChannel()
        val notificationId = notificationId(key)
        // Only the call is guarded (e.g. the app may not be allowed to start a foreground
        // service from the background). The foreground-service TYPE failure is thrown in
        // WorkManager's own service, which this cannot see: that is the manifest's job.
        // Not for one that only finds out that it has to wait: the notification would come and go.
        if (!manager.isHeld()) runCatchingCancellable { setForeground(foregroundInfo(notificationId, words.preparing(), -1)) }

        return manager.performDownload(
            key = key,
            isStopped = { isStopped },
            onProgress = { title, percent ->
                runCatchingCancellable { setForeground(foregroundInfo(notificationId, title, percent)) }
            },
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // Also when it exists: that renames it after a change of language, and changes nothing else.
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, words.channelName(), NotificationManager.IMPORTANCE_LOW),
        )
    }

    /** Builds the progress notification; [percent] < 0 renders an indeterminate bar. */
    private fun foregroundInfo(
        notificationId: Int,
        title: String,
        percent: Int,
    ): ForegroundInfo {
        val builder =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setContentTitle(title)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
        if (percent < 0) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setContentText(words.percent(percent)).setProgress(100, percent.coerceIn(0, 100), false)
        }
        val notification: Notification = builder.build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val KEY_ITEM_ID = "itemId"
        const val KEY_SERVER_ID = "serverId"
        const val TAG = "sashimi-download"
        private const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID_BASE = 4201

        /**
         * Stable, per-item foreground-notification id. With MAX_CONCURRENT=2 the
         * two live workers must not share one id (4201) or their foreground
         * notifications collide; deriving it from the item id keeps each worker's
         * notification distinct while staying stable across the worker's retries.
         */
        fun notificationId(key: DownloadKey): Int = NOTIFICATION_ID_BASE + (key.hashCode() and 0xFFFF)

        fun itemTag(key: DownloadKey): String = "item:${key.serverId}/${key.itemId}"

        fun uniqueName(key: DownloadKey): String = "download-${key.serverId}/${key.itemId}"

        /** The unique work name used before downloads were keyed by server (#86). */
        fun legacyUniqueName(itemId: String): String = "download-$itemId"
    }
}

/**
 * The words of the download notification, which the app has in its resources. Each is asked for as
 * the notification is posted, so it is in the language of that moment.
 */
interface DownloadNotificationWords {
    fun channelName(): String

    fun preparing(): String

    fun percent(percent: Int): String
}

/**
 * Builds the download workers with the app's [DownloadManager]. The app hands it to
 * WorkManager in its `Configuration`, with WorkManager's own startup initializer
 * removed from the manifest: initialized that way it would not know this factory
 * and could not build the worker.
 *
 * [manager] is read when a worker runs, not when it is built: WorkManager starts
 * while the manager is still being constructed.
 */
class DownloadWorkerFactory(
    private val words: DownloadNotificationWords,
    private val manager: () -> DownloadManager?,
) : WorkerFactory() {
    /** Null for any other worker, which WorkManager then builds itself. */
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? =
        when (workerClassName) {
            DownloadWorker::class.java.name -> DownloadWorker(appContext, workerParameters, words, manager)
            DownloadWakeWorker::class.java.name -> DownloadWakeWorker(appContext, workerParameters, manager)
            else -> null
        }
}

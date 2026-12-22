package dev.bitstorm.sashimi

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import dev.bitstorm.sashimi.core.downloads.DownloadWorker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The two halves of WorkManager's setup, which only work together: the app's
 * configuration carries the factory that can build a DownloadWorker, and the
 * merged manifest no longer starts WorkManager without it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class WorkManagerSetupTest {
    /**
     * Through the started app. A worker that gets no manager answers retry,
     * silently and forever; with one it finds there is no such download and is done.
     */
    @Test
    @Config(application = SashimiApplication::class)
    fun `a worker built by the app's own factory reaches the download manager`() {
        val app: SashimiApplication = ApplicationProvider.getApplicationContext()
        val worker =
            TestListenableWorkerBuilder<DownloadWorker>(app)
                .setWorkerFactory(app.workManagerConfiguration.workerFactory)
                .setInputData(workDataOf(DownloadWorker.KEY_ITEM_ID to "none", DownloadWorker.KEY_SERVER_ID to "none"))
                .build()

        assertEquals(ListenableWorker.Result.success(), runBlocking { worker.doWork() })
    }

    @Test
    fun `WorkManager does not start itself, and the other startup initializers still do`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val startup =
            context.packageManager
                .getProviderInfo(ComponentName(context, "androidx.startup.InitializationProvider"), PackageManager.GET_META_DATA)
                .metaData
                .keySet()
        assertFalse("$startup", startup.any { it.contains("WorkManagerInitializer") })
        assertTrue("$startup", startup.any { it.contains("ProcessLifecycleInitializer") })
    }
}

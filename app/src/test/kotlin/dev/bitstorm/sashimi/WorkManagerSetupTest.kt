package dev.bitstorm.sashimi

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkerFactory
import dev.bitstorm.sashimi.core.downloads.DownloadWorkerFactory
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
    @Test
    fun `the app's WorkManager configuration builds download workers`() {
        val factory: WorkerFactory = SashimiApplication().workManagerConfiguration.workerFactory
        assertTrue("$factory", factory is DownloadWorkerFactory)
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

package dev.bitstorm.sashimi.di

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadQuality
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesStore
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.session.PrefsKeepNextEpisodesStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app's own objects. A sandbox of its own: they stay for as long as the process does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, instrumentedPackages = ["dev.bitstorm.sashimi.keepnext"])
class KeepNextRemovedInAppTest {
    @Test
    fun `a download removed in the app is remembered for keep next, also at the next launch`() =
        runBlocking {
            val app: Application = ApplicationProvider.getApplicationContext()
            WorkManager.initialize(app, Configuration.Builder().build())
            ServiceLocator.init(app)
            val manager = ServiceLocator.downloadManager
            ServiceLocator.keepNextEpisodes.set(3, "server-a", "show")
            manager.enqueueDownload(
                BaseItemDto(id = "e1", name = "Pilot", type = ItemType.EPISODE, seriesId = "show"),
                DownloadQuality.LOW,
                "server-a",
            )

            withTimeout(20_000) {
                while (manager.allDownloads().isEmpty()) delay(10)
                manager.delete(DownloadKey("server-a", "e1")).join()
            }

            val relaunched = KeepNextEpisodesStore(PrefsKeepNextEpisodesStore(app))
            assertEquals(setOf("e1"), relaunched.removedEpisodes("server-a", "show"))
        }
}

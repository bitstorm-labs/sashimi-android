package dev.bitstorm.sashimi.ui.player

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.core.downloads.DownloadDatabase
import dev.bitstorm.sashimi.core.downloads.DownloadFileManager
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.untilOnMain
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The player opened where nothing says which server. A sandbox of its own: the app's own objects stay for as long as the process does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, instrumentedPackages = ["dev.bitstorm.sashimi.offlineroute"])
class PlayerOfflineRouteTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `a download is played as its own server's, and not as the active one's`() {
        val app: Application = ApplicationProvider.getApplicationContext()
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        DownloadFileManager(app)
            .videoFile(DownloadKey("gone", "e1"), "video.mkv")
            .writeBytes(checkNotNull(javaClass.getResource("/two-english.mkv")).readBytes())
        val row =
            DownloadedItemEntity(
                itemId = "e1",
                name = "Film",
                itemType = "Movie",
                status = DownloadStatus.COMPLETED.wireName,
                videoFileName = "video.mkv",
                dateAdded = 1,
                serverId = "gone",
            )
        DownloadDatabase.open(app, legacyServerId = { "" }).run {
            runBlocking { downloadDao().upsert(row) }
            close()
        }
        ServiceLocator.init(app)
        ServiceLocator.jellyfin.configure("http://127.0.0.1:1", "token", "user")
        untilOnMain("the downloads are read") { ServiceLocator.downloadServerFor("e1") != null }

        compose.setContent { SashimiTheme { PlayerScreen("e1", startFromBeginning = false, trailerItemId = null, onExit = {}) } }
        compose.waitForIdle()
        val vm = ViewModelProvider(compose.activity)["player-active-e1--", PlayerViewModel::class.java]
        untilOnMain("it plays") { vm.player.mediaItemCount > 0 && !vm.state.value.isLoading }
        vm.selectQuality(QualityOption.P720)
        assertEquals(
            "the active server isn't the one it plays with",
            "To change the quality, sign in to the server this download is from.",
            vm.state.value.notice
                ?.english(),
        )
    }
}

package dev.bitstorm.sashimi.ui.downloads

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadWait
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.DownloadedShows
import dev.bitstorm.sashimi.core.downloads.key
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.ui.settings.DownloadSettings
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The two download settings, and what the Downloads page says while they hold something up. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DownloadSettingsScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        context
            .getSharedPreferences(AppSettings.PREFS, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    private fun shows(content: @Composable () -> Unit) =
        compose.setContent {
            SashimiTheme {
                Surface(Modifier.fillMaxSize(), color = SashimiBackground) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
                }
            }
        }

    private fun picture(name: String) {
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun `both are where Apple has them, and as they were until they are touched`() {
        val settings = AppSettings(context)
        shows { DownloadSettings(settings, usedBytes = 4_200_000_000, freeBytes = 61_000_000_000, onDeleteAll = {}) }
        val switches = compose.onAllNodes(isToggleable())
        switches.assertCountEquals(2)
        compose.onNodeWithText("Download over Mobile Data").assertExists()
        compose.onNodeWithText("Delete Downloads After Watching").assertExists()
        switches[0].assertIsOn()
        switches[1].assertIsOff()
        picture("download-settings-default")

        switches[0].performClick()
        switches[1].performClick()
        switches[0].assertIsOff()
        switches[1].assertIsOn()
        assertFalse(settings.downloadOverMobileData.value)
        assertTrue(settings.deleteDownloadsAfterWatching.value)
        picture("download-settings-changed")
    }

    private fun film(
        name: String,
        status: DownloadStatus,
        progress: Double = 0.0,
        bytes: Long = 0,
    ) = DownloadedItemEntity(
        serverId = "one",
        itemId = name,
        name = name,
        itemType = "Movie",
        status = status.wireName,
        progress = progress,
        downloadedBytes = bytes,
        totalBytes = 1_900_000_000,
        quality = "original",
    )

    @Test
    fun `what waits for Wi-Fi says so`() {
        val done = listOf(film("Salt Road", DownloadStatus.COMPLETED), film("Tidewater", DownloadStatus.COMPLETED))
        shows {
            ActiveRow(film("Low Water", DownloadStatus.PREPARING, 0.43, 817_000_000), null, DownloadWait.WIFI, onCancel = {}, poster = null)
            ActiveRow(film("Glass Harbour", DownloadStatus.QUEUED), null, DownloadWait.WIFI, onCancel = {}, poster = null)
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                completedDownloads(
                    lines = DownloadedShows.lines(done, emptySet()),
                    servers = emptyList(),
                    onFold = {},
                    lowQuality = emptySet(),
                    onRedownload = null,
                    onPlay = {},
                    onDelete = {},
                    posterOf = { null },
                    showPosterOf = { null },
                    waitingForWifi = setOf(done.first().key),
                )
            }
        }
        compose.onAllNodesWithText("Waiting for Wi-Fi").assertCountEquals(2)
        compose.onAllNodesWithText("Pictures and subtitles wait for Wi-Fi").assertCountEquals(1)
        picture("downloads-wait-for-wifi")
    }
}

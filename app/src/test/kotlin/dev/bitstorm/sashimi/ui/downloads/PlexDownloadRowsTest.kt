package dev.bitstorm.sashimi.ui.downloads

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.core.downloads.DownloadError
import dev.bitstorm.sashimi.core.downloads.DownloadPhase
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.LiveTransfer
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.plex.PlexDownloadRefusal
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** What the Downloads page and the download dialog say about a title on a Plex server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlexDownloadRowsTest {
    @get:Rule
    val compose = createComposeRule()

    private fun row(
        name: String,
        status: DownloadStatus,
        error: String? = null,
    ) = DownloadedItemEntity(
        serverId = "one",
        itemId = name,
        name = name,
        itemType = "Movie",
        status = status.wireName,
        quality = "high",
        errorMessage = error,
    )

    @Test
    fun `one being prepared and one refused say so in full`() {
        val refusal = DownloadError.PlexRefused(PlexDownloadRefusal.OWNER_FORBIDS).stored
        compose.setContent {
            SashimiTheme {
                Column(
                    Modifier.fillMaxSize().background(SashimiBackground).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val preparing = LiveTransfer(phase = DownloadPhase.PREPARING_ON_SERVER)
                    ActiveRow(row("Low Water", DownloadStatus.QUEUED), preparing, waiting = null, onCancel = {}, poster = null)
                    ActiveRow(row("Glass Harbour", DownloadStatus.QUEUED), null, waiting = null, onCancel = {}, poster = null)
                    FailedRow(row("The Long Way Round", DownloadStatus.FAILED, refusal), {}, {}, poster = null)
                }
            }
        }
        compose.onNodeWithText("The server is preparing the video…").assertIsDisplayed()
        compose.onNodeWithText("Queued").assertIsDisplayed()
        val shown = mutableListOf<TextLayoutResult>()
        compose
            .onNodeWithText("The server's owner doesn't allow downloads from this library.")
            .fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult]
            .action!!(shown)
        assertFalse("the reason isn't cut off", shown.single().hasVisualOverflow)
        compose.onRoot().save("downloads-1-rows")
    }

    @Test
    fun `the subtitle that goes along is asked for, and none is an answer`() {
        val picked = mutableListOf<Int?>()
        compose.setContent {
            SashimiTheme {
                DownloadSubtitleDialog(
                    listOf(MediaStream(index = 3, displayTitle = "English (SRT)"), MediaStream(index = 4, language = "tha")),
                    onDismiss = {},
                    onPick = { picked += it?.index },
                )
            }
        }
        compose.onNode(isDialog()).save("downloads-2-subtitles")
        compose.onNodeWithText("Plex remembers your choice.", substring = true).assertIsDisplayed()
        val choices = listOf("English (SRT)", "Thai", "No Subtitles")
        val edges = choices.map { compose.onNodeWithText(it, useUnmergedTree = true).getUnclippedBoundsInRoot().left }
        assertEquals("they begin at one edge", 1, edges.toSet().size)
        choices.forEach { compose.onNodeWithText(it).performClick() }
        assertEquals(listOf(3, 4, null), picked)
    }

    private fun SemanticsNodeInteraction.save(name: String) =
        File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }.outputStream().use {
            captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
}

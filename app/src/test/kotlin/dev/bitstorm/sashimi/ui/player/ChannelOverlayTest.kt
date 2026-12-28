package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.channels.OnAir
import dev.bitstorm.sashimi.core.channels.ProgrammeLine
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant

/** What the phone lays over a channel. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChannelOverlayTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val done = mutableListOf<String>()

    private fun show(name: String) {
        val now = Instant.now()
        val onAir =
            OnAir(
                title = "Marrow Bay Radio",
                detail = ProgrammeLine(2, 4, "Dead Air After Midnight"),
                isNew = true,
                start = now.minusSeconds(1_200),
                end = now.plusSeconds(1_490),
                nextTitle = "The Paper Regatta",
                nextStart = now.plusSeconds(1_490),
            )
        val images = ImageUrlBuilder { HeldServer().client }
        compose.setContent {
            SashimiTheme {
                CompositionLocalProvider(LocalImageUrls provides images) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF2E4057))) {
                        ChannelOverlay(
                            channel = ChannelUi(VirtualChannel("one", "Late Films", 7), onAir, showsBar = true),
                            showsControls = true,
                            isPaused = false,
                            behindLiveMs = { 0 },
                            use24Hour = false,
                            onClose = { done += "close" },
                            onPip = {},
                            onOpenSettings = {},
                            onChannel = { done += if (it) "up" else "down" },
                            playPause = { IconButton({ done += "pause" }, Modifier.size(56.dp)) { Text("Pause") } },
                        )
                    }
                }
            }
        }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun everythingIsThere() {
        val pause = compose.onNodeWithText("Pause").getUnclippedBoundsInRoot()
        val bar = compose.onNodeWithText("LATE FILMS").getUnclippedBoundsInRoot()
        assertTrue("the bar at ${bar.top} lies over the pause button, which ends at ${pause.bottom}", bar.top - 8.dp > pause.bottom)
        for (words in listOf("Marrow Bay Radio", "S2 E4 · Dead Air After Midnight")) compose.onNodeWithText(words).assertIsDisplayed()
        compose.onNodeWithText("The Paper Regatta", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Pause").performClick()
        compose.onNodeWithContentDescription("Channel up").performClick()
        compose.onNodeWithContentDescription("Channel down").performClick()
        assertEquals(listOf("pause", "up", "down"), done)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun `upright, everything can be read and pressed`() {
        show("phone-channel")
        everythingIsThere()
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun `on its side, everything can be read and pressed`() {
        show("phone-channel-on-its-side")
        everythingIsThere()
    }
}

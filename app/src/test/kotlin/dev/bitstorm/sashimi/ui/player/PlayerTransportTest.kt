package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The buttons in the middle of the picture on a phone and a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerTransportTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var episodes by mutableStateOf<EpisodeButtons?>(EpisodeButtons(canPlayPrevious = true, canPlayNext = true))
    private val done = mutableListOf<String>()

    private fun show() =
        compose.setContent {
            SashimiTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF4A3050))) {
                    PlayerTransport(
                        episodes,
                        onPreviousEpisode = { done += "previous" },
                        onNextEpisode = { done += "next" },
                        onSkipBy = { done += "skip $it" },
                        Modifier.align(Alignment.Center),
                    ) { Icon(Icons.Filled.Pause, "Pause", Modifier.size(64.dp), tint = Color.White) }
                }
            }
        }

    private fun button(name: String) = compose.onNodeWithContentDescription(name)

    private fun picture(name: String) {
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `previous and next are either side, dimmed with nowhere to go, and gone for a film`() {
        show()
        listOf("Previous Episode", "Rewind 10 seconds", "Forward 10 seconds", "Next Episode").forEach { button(it).performClick() }
        assertEquals(listOf("previous", "skip -10000", "skip 10000", "next"), done)
        picture("phone-episodes")

        done.clear()
        episodes = EpisodeButtons(canPlayPrevious = false, canPlayNext = true)
        button("Previous Episode").assertIsNotEnabled().performClick()
        button("Next Episode").assertIsEnabled()
        assertEquals(emptyList<String>(), done)
        picture("phone-first-episode")

        episodes = null
        button("Previous Episode").assertDoesNotExist()
        button("Next Episode").assertDoesNotExist()
        picture("phone-film")
    }

    @Test
    @Config(qualifiers = "w320dp-h569dp-xhdpi")
    fun `all five fit on the narrowest phone`() {
        show()
        val names = listOf("Previous Episode", "Rewind 10 seconds", "Pause", "Forward 10 seconds", "Next Episode")
        val places = names.map { button(it).fetchSemanticsNode().boundsInRoot }
        assertTrue("$places", places.zipWithNext().all { (left, right) -> left.right <= right.left })
        assertTrue(
            "$places",
            places.first().left > 0 &&
                places.last().right <
                compose
                    .onRoot()
                    .fetchSemanticsNode()
                    .size.width,
        )
        picture("phone-narrow-episodes")
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun `on a tablet`() {
        show()
        button("Next Episode").assertIsEnabled()
        picture("tablet-episodes")
    }
}

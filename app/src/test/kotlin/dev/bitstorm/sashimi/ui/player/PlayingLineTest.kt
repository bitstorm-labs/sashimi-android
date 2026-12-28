package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.graphics.Bitmap
import android.view.Display
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.core.playback.AudioPath
import dev.bitstorm.sashimi.core.playback.PictureRange
import dev.bitstorm.sashimi.core.playback.PictureTransfer
import dev.bitstorm.sashimi.core.playback.PlayerReading
import dev.bitstorm.sashimi.core.playback.PlayingFacts
import dev.bitstorm.sashimi.core.playback.StreamInfo
import dev.bitstorm.sashimi.core.playback.StreamMethod
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDisplay
import java.io.File

private const val PHONE = "w411dp-h891dp-xhdpi"

/** The line saying what picture and sound are playing, in the phone's and tablet's controls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayingLineTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val best =
        PlayingFacts(
            PlayerReading(
                width = 3840,
                height = 2160,
                videoMimeType = "video/dolby-vision",
                videoCodecs = "dvhe.08.06",
                transfer = PictureTransfer.PQ,
                isDolbyVisionDecoder = true,
                audioMimeType = "audio/eac3-joc",
                audioPath = AudioPath.PASSTHROUGH_ATMOS,
                channels = 6,
            ),
        )

    private val film =
        PlayerUiState(
            isLoading = false,
            title = "The Night the Lighthouse Forgot Its Own Name",
            subtitle = UiText.Raw("S2:E4 · Harbour Lights"),
            streamInfo = StreamInfo(StreamMethod.DIRECT_PLAY, "24 Mbps"),
            activeQuality = UiText.Raw("Auto"),
            playing = best,
        )

    private val converted =
        film.copy(
            streamInfo = StreamInfo(StreamMethod.TRANSCODE, "H264 4 Mbps"),
            activeQuality = UiText.Raw("Auto · 4 Mbps"),
            playing =
                PlayingFacts(
                    PlayerReading(1280, 720, "video/avc", transfer = PictureTransfer.SDR, audioPath = AudioPath.DECODED, channels = 2),
                ),
            speed = 1.5f,
        )

    private fun controls(state: PlayerUiState) {
        shadowOf(ShadowDisplay.getDefaultDisplay()).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.1f, 1, 2, 3)
        compose.setContent {
            SashimiTheme {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3D4E6E), Color(0xFF17131F))))) {
                    PlayerTopBar(state, onClose = {}, onPip = {}, onOpenSettings = {}, Modifier.align(Alignment.TopStart))
                    PlayerTransport(null, {}, {}, {}, Modifier.align(Alignment.Center)) {
                        Icon(Icons.Filled.Pause, contentDescription = "Pause", Modifier.size(56.dp), tint = Color.White)
                    }
                    PlayerScrubber(
                        chapters = emptyList(),
                        currentMs = { 660_000 },
                        totalMs = { 3_600_000 },
                        onSeek = {},
                        onHeld = {},
                        modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
                    ) { _, _ -> }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun screenshot(name: String) {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/player-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun shows(
        name: String,
        state: PlayerUiState,
        spoken: String,
    ) {
        controls(state)
        compose.onNodeWithContentDescription(spoken).assertIsDisplayed()
        screenshot(name)
    }

    private val bestInWords = "4K, Dolby Vision, Dolby Atmos"
    private val convertedInWords = "720p, Stereo, Speed 1.5"

    @Test
    fun phonePortrait() = shows("phone-portrait-original", film, bestInWords)

    @Test
    fun phonePortraitConverted() = shows("phone-portrait-converted-speed", converted, convertedInWords)

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun phoneLandscape() = shows("phone-landscape-original", film, bestInWords)

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun phoneLandscapeConverted() = shows("phone-landscape-converted-speed", converted, convertedInWords)

    @Test
    @Config(qualifiers = "sw800dp-w1280dp-h800dp-land-hdpi")
    fun tablet() = shows("tablet-original", film, bestInWords)

    @Test
    fun `the title has the same room with the line as without it`() {
        controls(film)
        val title = compose.onNodeWithText(film.title).getUnclippedBoundsInRoot()
        val line = compose.onNodeWithContentDescription(bestInWords).getUnclippedBoundsInRoot()
        assert(line.top >= title.bottom) { "$line beside $title" }
    }

    @Test
    fun `where there is no room the sound goes first, then the range, and all of it is still read`() {
        var width = 260.dp
        val state = androidx.compose.runtime.mutableStateOf(width)
        compose.setContent { SashimiTheme { PlayingLine(film, Modifier.width(state.value), PictureRange.entries.toSet()) } }

        fun at(room: androidx.compose.ui.unit.Dp): String {
            width = room
            state.value = width
            compose.waitForIdle()
            compose.onNodeWithContentDescription(bestInWords).assertIsDisplayed()
            return compose.onNodeWithContentDescription(bestInWords).getUnclippedBoundsInRoot().let { "${it.right - it.left}" }
        }
        val all = at(260.dp)
        val less = at(140.dp)
        val least = at(60.dp)
        assert(all != less && less != least) { "$all, $less, $least" }
    }

    @Test
    fun `nothing known shows nothing`() {
        controls(film.copy(playing = PlayingFacts()))
        compose.onNodeWithContentDescription(bestInWords).assertDoesNotExist()
    }
}

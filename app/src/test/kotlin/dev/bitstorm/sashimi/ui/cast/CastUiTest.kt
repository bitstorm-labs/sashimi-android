package dev.bitstorm.sashimi.ui.cast

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import dev.bitstorm.sashimi.core.cast.CastConnection
import dev.bitstorm.sashimi.core.cast.CastDeviceInfo
import dev.bitstorm.sashimi.core.cast.CastState
import dev.bitstorm.sashimi.core.cast.CastTrouble
import dev.bitstorm.sashimi.core.cast.FakeCastDevices
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.EpisodeNeighbours
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Casting as it is seen on a phone and a tablet, with a made-up TV and titles. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = PHONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CastUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val devices = FakeCastDevices()
    private val done = mutableListOf<String>()
    private val episode =
        BaseItemDto(
            id = "e2",
            name = "The Lantern Keeper",
            type = ItemType.EPISODE,
            seriesName = "Harbour Lights",
            seriesId = "s",
            parentIndexNumber = 1,
            indexNumber = 2,
        )
    private var state by mutableStateOf(
        CastState(
            tvName = "Living Room TV",
            serverId = "a",
            itemId = "e2",
            item = episode,
            isLoading = false,
            isPlaying = true,
            durationMs = 2_700_000,
            chapters = listOf(PlayerChapter("Opening", 0), PlayerChapter("The storm", 900_000), PlayerChapter("Ashore", 1_900_000)),
            audioTracks = listOf(AudioTrack(1, "English 5.1", "eng"), AudioTrack(2, "Español", "spa")),
            subtitleTracks = listOf(SubtitleTrack.OFF, SubtitleTrack(3, "English", "eng", isExternal = false)),
            selectedAudioIndex = 1,
            neighbours = EpisodeNeighbours(episode.copy(id = "e1"), episode.copy(id = "e3")),
        ),
    )

    @Before
    fun setUp() {
        val painted =
            object : Interceptor {
                override suspend fun intercept(chain: Interceptor.Chain): ImageResult =
                    SuccessResult(evening().asImage(), chain.request, DataSource.MEMORY)
            }
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(ApplicationProvider.getApplicationContext()).components { add(painted) }.build(),
        )
    }

    @After
    fun tearDown() = SingletonImageLoader.reset()

    private fun evening(): Bitmap {
        val picture = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val colors = intArrayOf(0xFF1B2A4A.toInt(), 0xFFB0566B.toInt(), 0xFFF2B36B.toInt())
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 0f, 720f, colors, null, Shader.TileMode.CLAMP) }
        Canvas(picture).drawRect(0f, 0f, 1280f, 720f, paint)
        return picture
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent { SashimiTheme(content = content) }

    private fun picture(
        name: String,
        isDialog: Boolean = false,
    ) {
        val file = File("build/cast-screenshots/$name.png").apply { parentFile?.mkdirs() }
        val node = if (isDialog) compose.onNode(isDialog()) else compose.onRoot()
        val image = node.captureToImage().asAndroidBitmap()
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun press(name: String) = compose.onNodeWithContentDescription(name).performClick()

    @Composable
    private fun Button() =
        Box(Modifier.fillMaxSize().background(Color(0xFF243044))) {
            Box(Modifier.align(Alignment.TopEnd)) { CastButton(devices, onPick = { done += it }, onHeld = { done += "held $it" }) }
        }

    @Test
    fun `there is a button only when there is a TV, and it lists them`() {
        val all = listOf(CastDeviceInfo("tv", "Living Room TV"), CastDeviceInfo("bed", "Bedroom"))
        devices.devices.value = emptyList()
        show { Button() }
        compose.onNodeWithContentDescription("Play on a TV").assertDoesNotExist()
        devices.devices.value = all
        press("Play on a TV")
        compose.waitForIdle()
        assertEquals("the controls stay", "held true", done.last())
        picture("phone-picker", isDialog = true)
        compose.onNodeWithText("Bedroom").performClick()
        compose.waitForIdle()
        assertTrue("$done", "bed" in done)
        assertEquals("held false", done.last())
    }

    @Test
    fun `on the way to a TV it can't be pressed again`() {
        devices.connection.value = CastConnection.Connecting("Living Room TV")
        show { Button() }
        compose.onNodeWithContentDescription("Connecting to Living Room TV").assertIsNotEnabled()
    }

    private fun controls(showsEpisodes: Boolean = true) =
        show {
            CastControls(
                state,
                positionMs = { 1_080_000 },
                showsEpisodes = showsEpisodes,
                actions =
                    CastActions(
                        close = { done += "close" },
                        stop = { done += "stop" },
                        playPause = { done += "playPause" },
                        skipBy = { done += "skip $it" },
                        previous = { done += "previous" },
                        next = { done += "next" },
                        quality = { done += it.name },
                        audio = { done += it.displayName },
                        subtitle = { done += it.displayName },
                    ),
                picture = "evening",
            )
        }

    @Test
    fun `the controls do what they say`() {
        controls()
        compose.onNodeWithText("Playing on Living Room TV").assertIsDisplayed()
        compose.onNodeWithText("Harbour Lights").assertIsDisplayed()
        picture("phone-controls")
        listOf(
            "Previous Episode",
            "Rewind 10 seconds",
            "Pause",
            "Forward 10 seconds",
            "Next Episode",
            "Close the controls",
        ).forEach(::press)
        compose.onNodeWithText("Stop casting").performClick()
        assertEquals(listOf("previous", "skip -10000", "playPause", "skip 10000", "next", "close", "stop"), done)

        state = state.copy(isPlaying = false)
        press("Play")
        compose.onNodeWithText("Paused on Living Room TV").assertIsDisplayed()

        state = state.copy(isLost = true)
        compose.onNodeWithText("Lost the connection to Living Room TV. Trying again…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Play").assertDoesNotExist()
    }

    @Test
    fun `quality, audio and subtitles are picked in a list`() {
        controls()
        press("Quality, audio and subtitles")
        picture("phone-settings", isDialog = true)
        assertEquals("a TV is never sent 4K", 0, compose.onAllNodesWithText("4K", substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithText("Español").performScrollTo().performClick()
        press("Quality, audio and subtitles")
        compose.onNodeWithText(QualityOption.P720.menuLabel).performScrollTo().performClick()
        press("Quality, audio and subtitles")
        compose.onNodeWithText("Off").performScrollTo().performClick()
        assertEquals(listOf("Español", "P720", "Off"), done)
        compose.onNodeWithText("Español").assertDoesNotExist()
    }

    @Test
    fun `without the setting there are no episode buttons`() {
        controls(showsEpisodes = false)
        compose.onNodeWithContentDescription("Next Episode").assertDoesNotExist()
        press("Pause")
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi")
    fun `everything fits a phone on its side`() = everythingFits("phone-side-controls")

    @Test
    @Config(qualifiers = "w320dp-h569dp-xhdpi")
    fun `and the smallest phone`() = everythingFits("phone-small-controls")

    @Test
    @Config(qualifiers = TABLET)
    fun `and a tablet`() = everythingFits("tablet-controls")

    private fun everythingFits(name: String) {
        controls()
        picture(name)
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val nodes =
            listOf("Previous Episode", "Pause", "Next Episode").map(compose::onNodeWithContentDescription) +
                compose.onNodeWithText("Stop casting") + compose.onNodeWithText("The Lantern Keeper", substring = true)
        nodes.forEach {
            it.assertIsDisplayed()
            val bounds = it.fetchSemanticsNode().boundsInRoot
            val whole = it.fetchSemanticsNode().size
            assertTrue("$bounds in $screen", bounds.height >= whole.height - 1 && bounds.width >= whole.width - 1)
        }
    }

    @Composable
    private fun Page() =
        Box(Modifier.fillMaxSize().background(SashimiBackground)) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                CastBar(
                    state,
                    positionMs = { 1_080_000 },
                    onOpen = { done += "open" },
                    onPlayPause = { done += "playPause" },
                    onStop = { done += "stop" },
                    picture = "evening",
                )
                NavigationBar {
                    NavigationBarItem(true, {}, { Icon(Icons.Filled.Home, null) }, label = { Text("Home") })
                    NavigationBarItem(false, {}, { Icon(Icons.Filled.Search, null) }, label = { Text("Search") })
                }
            }
        }

    @Test
    fun `the bar opens the controls, pauses and stops`() {
        show { Page() }
        picture("phone-bar")
        press("Pause")
        press("Stop casting")
        compose.onNodeWithText("Harbour Lights").performClick()
        assertEquals(listOf("playPause", "stop", "open"), done)
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `the bar on a tablet`() {
        show { Page() }
        compose.onNodeWithText("Playing on Living Room TV").assertIsDisplayed()
        picture("tablet-bar")
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `the list on a tablet`() {
        show { Button() }
        press("Play on a TV")
        picture("tablet-picker", isDialog = true)
    }

    @Test
    fun `every reason has its words, and none is needed without one`() {
        val resources = compose.activity.resources
        val said = CastTrouble.entries.map { castMessage(resources, "Living Room TV", it) }
        assertEquals(
            said.size,
            said
                .filterNotNull()
                .filter { it.isNotBlank() }
                .toSet()
                .size,
        )
        assertEquals(null, castMessage(resources, "Living Room TV", null))
    }
}

private const val PHONE = "w411dp-h891dp-xhdpi"
private const val TABLET = "w1280dp-h800dp-land-xhdpi"

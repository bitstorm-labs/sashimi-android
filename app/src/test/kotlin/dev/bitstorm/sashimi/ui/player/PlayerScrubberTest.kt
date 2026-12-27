package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.center
import androidx.compose.ui.test.down
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import dev.bitstorm.sashimi.core.playback.PlayerChapter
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
import kotlin.math.abs

private const val MINUTE_MS = 60_000L

/** The bar on a phone and a tablet, over plain values. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlayerScrubberTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var chapters by mutableStateOf(
        listOf(
            PlayerChapter("Opening", 0),
            PlayerChapter("The Storm", 10 * MINUTE_MS),
            PlayerChapter(null, 30 * MINUTE_MS),
            PlayerChapter("A Very Long Name for What Happens Once Everybody Has Gone Home", 45 * MINUTE_MS),
        ),
    )
    private var positionMs = 12 * MINUTE_MS
    private val seeks = mutableListOf<Long>()
    private val held = mutableListOf<Boolean>()

    private fun show() =
        compose.setContent {
            SashimiTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF4A3050))) {
                    PlayerScrubber(
                        chapters = chapters,
                        currentMs = { positionMs },
                        totalMs = { 60 * MINUTE_MS },
                        onSeek = {
                            seeks += it
                            positionMs = it
                        },
                        onHeld = { held += it },
                        modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
                    )
                }
            }
        }

    private fun picture(name: String) {
        compose.waitForIdle()
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        val views = compose.onAllNodes(isRoot()).fetchSemanticsNodes().map { (it.root as ViewRootForTest).view }
        val image = createBitmap(views.maxOf { it.width }, views.maxOf { it.height })
        // The list is in a window of its own.
        for (view in views) {
            val at = IntArray(2).also(view::getLocationOnScreen)
            Canvas(image).apply { translate(at[0].toFloat(), at[1].toFloat()) }.let(view::draw)
        }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val bar get() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))

    private fun current() =
        compose.onNodeWithContentDescription("Chapters").fetchSemanticsNode().config[SemanticsProperties.StateDescription]

    @Test
    fun `the chapter playing is named between the times, and picking another goes there`() {
        show()
        assertEquals("Chapter 2 · The Storm", current())
        picture("phone-chapters")
        compose.onNodeWithContentDescription("Chapters").performClick()
        compose.onNodeWithText("Chapter 1 · Opening").assertIsDisplayed()
        compose.onNodeWithText("Chapter 3").assertIsDisplayed()
        compose.onNodeWithText("30:00").assertIsDisplayed()
        compose.onNodeWithContentDescription("Playing now").assertIsDisplayed()
        assertEquals("the controls stay while it is open", true, held.last())
        picture("phone-chapters-list")
        compose.onNodeWithText("Chapter 3").performClick()
        compose.waitForIdle()
        assertEquals(listOf(30 * MINUTE_MS), seeks)
        assertEquals("Chapter 3", current())
        assertEquals(false, held.last())
    }

    @Test
    fun `under a finger it is the chapter there, and the controls stay`() {
        show()
        bar.performTouchInput {
            down(center)
            moveTo(center.copy(x = width * 0.8f))
        }
        compose.waitForIdle()
        assertTrue(current(), current().startsWith("Chapter 4 · A Very Long Name"))
        assertEquals("nothing moves until the finger is up", emptyList<Long>(), seeks)
        assertEquals(true, held.last())
        picture("phone-chapters-scrubbing")
        bar.performTouchInput { up() }
        compose.waitForIdle()
        assertTrue("$seeks", abs(seeks.single() - 48 * MINUTE_MS) < 3 * MINUTE_MS)
        assertEquals(false, held.last())
    }

    @Test
    fun `the bar is marked where they start`() {
        chapters = listOf(PlayerChapter("A", 0), PlayerChapter("B", 45 * MINUTE_MS))
        show()

        /** How often something interrupts the bar, right of the thumb. */
        fun interruptions(): Int {
            val image = bar.captureToImage().asAndroidBitmap()
            val colours = (image.width * 40 / 100..image.width * 90 / 100).map { image.getPixel(it, image.height / 2) }
            return colours.zipWithNext().count { (one, next) -> one == colours.first() && next != one }
        }
        assertEquals(1, interruptions())
        chapters = emptyList()
        compose.waitForIdle()
        assertEquals("and not without any", 0, interruptions())
        compose.onNodeWithContentDescription("Chapters").assertDoesNotExist()
        picture("phone-no-chapters")
    }

    @Test
    fun `before the first one starts there is none to name`() {
        chapters = listOf(PlayerChapter("A", 20 * MINUTE_MS), PlayerChapter("B", 45 * MINUTE_MS))
        show()
        compose.onNodeWithContentDescription("Chapters").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun `a tablet has them too`() {
        show()
        compose.onNodeWithContentDescription("Chapters").performClick()
        compose.onNodeWithText("Chapter 1 · Opening").assertIsDisplayed()
        val list = compose.onNodeWithText("Chapter 1 · Opening").fetchSemanticsNode()
        val button = compose.onNodeWithContentDescription("Chapters").fetchSemanticsNode()
        assertTrue("the list is at its button", list.positionOnScreen.x in button.positionOnScreen.x..button.boundsInWindow.right)
        picture("tablet-chapters-list")
    }

    @Test
    fun `a long list opens at the one playing`() {
        chapters = List(40) { PlayerChapter("Song", it * MINUTE_MS) }
        positionMs = 33 * MINUTE_MS + 1
        show()
        compose.onNodeWithContentDescription("Chapters").performClick()
        compose.onNodeWithText("Chapter 34 · Song").assertIsDisplayed()
    }
}

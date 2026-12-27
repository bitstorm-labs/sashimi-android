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
import androidx.compose.runtime.mutableIntStateOf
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
import org.junit.Assert.assertFalse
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
    private var isThere by mutableStateOf(true)
    private var positionMs = 12 * MINUTE_MS
    private val seeks = mutableListOf<Long>()
    private val held = mutableListOf<Boolean>()

    private fun show() =
        compose.setContent {
            SashimiTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF4A3050))) {
                    if (isThere) {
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
        }

    /** The bar's own colours, from left to right. */
    private fun row(): List<Int> {
        compose.waitForIdle()
        val image = bar.captureToImage().asAndroidBitmap()
        return List(image.width) { image.getPixel(it, image.height / 2) }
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
    @Config(qualifiers = "ar-ldrtl-w411dp-h891dp-xhdpi")
    fun `read from right to left, the marks are where the bar gets to them`() {
        chapters = emptyList()
        show()
        val unmarked = row()
        chapters = listOf(PlayerChapter("A", 0), PlayerChapter("B", 45 * MINUTE_MS))
        val marks =
            row()
                .zip(unmarked)
                .withIndex()
                .filter { (_, colours) -> colours.first != colours.second }
                .map { it.index }
        // Not the one at the start: that is the bar's own end.
        val mark = marks.filter { it < unmarked.size * 9 / 10 }.average() / unmarked.size
        assertTrue("$mark", mark in 0.23..0.27)
        picture("phone-chapters-rtl")
    }

    @Test
    fun `there is none in the gap round the thumb`() {
        chapters = listOf(PlayerChapter("A", 0), PlayerChapter("B", 50 * MINUTE_MS))
        show()
        val before = row()
        for ((minute, isMarked) in listOf(11L to false, 13L to false, 9L to true, 15L to true)) {
            chapters = listOf(PlayerChapter("A", 0), PlayerChapter("Near", minute * MINUTE_MS), PlayerChapter("B", 50 * MINUTE_MS))
            assertEquals("$minute", isMarked, row() != before)
        }
    }

    @Test
    fun `before the first one starts there is none to name, and the list opens all the same`() {
        chapters = listOf(PlayerChapter("A", 20 * MINUTE_MS), PlayerChapter("B", 45 * MINUTE_MS))
        show()
        val button = compose.onNodeWithContentDescription("Chapters")
        assertFalse(SemanticsProperties.StateDescription in button.fetchSemanticsNode().config)
        button.performClick()
        compose.onNodeWithContentDescription("Playing now").assertDoesNotExist()
        compose.onNodeWithText("Chapter 2 · B").performClick()
        compose.waitForIdle()
        assertEquals(listOf(45 * MINUTE_MS), seeks)
    }

    @Test
    fun `a finger that rests on the bar keeps the controls too`() {
        show()
        bar.performTouchInput { down(center) }
        compose.waitForIdle()
        assertEquals(true, held.last())
        bar.performTouchInput { up() }
        compose.waitForIdle()
        assertEquals(false, held.last())
    }

    @Test
    fun `controls that go away under a finger are let go`() {
        show()
        bar.performTouchInput {
            down(center)
            moveTo(center.copy(x = width * 0.8f))
        }
        compose.waitForIdle()
        assertEquals(true, held.last())
        isThere = false
        compose.waitForIdle()
        assertEquals(false, held.last())
    }

    @Test
    fun `the controls go away by themselves, but not while they are held`() {
        var isHeld by mutableStateOf(true)
        var used by mutableIntStateOf(0)
        var hidden = 0
        compose.mainClock.autoAdvance = false
        compose.setContent { HideWhenIdle(isShown = true, isHeld, used) { hidden++ } }
        compose.mainClock.advanceTimeBy(20_000)
        assertEquals("held", 0, hidden)
        compose.runOnIdle { isHeld = false }
        compose.mainClock.advanceTimeBy(4_000)
        compose.runOnIdle { used++ }
        compose.mainClock.advanceTimeBy(4_000)
        assertEquals("used a moment ago", 0, hidden)
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(1, hidden)
    }

    @Test
    fun `hundreds of chapters don't paint the bar over`() {
        chapters = emptyList()
        show()

        /** Right of the thumb. */
        fun colours(): List<Int> {
            compose.waitForIdle()
            val image = bar.captureToImage().asAndroidBitmap()
            return (image.width * 40 / 100..image.width * 90 / 100).map { image.getPixel(it, image.height / 2) }
        }
        val unmarked = colours().distinct().single()
        chapters = List(600) { PlayerChapter(null, it * 6_000L) }
        val colours = colours()
        val bare = colours.count { it == unmarked }
        assertTrue("$bare of ${colours.size}", bare > colours.size / 2 && bare < colours.size)
        picture("phone-chapters-hundreds")
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xhdpi", fontScale = 2f)
    fun `on its side with large text, a list with long names opens at the one playing`() {
        // The long ones come first, so the list is much longer up there.
        chapters = List(30) { PlayerChapter(if (it < 15) "A Name That Takes Several Lines ".repeat(6) else "Song", it * MINUTE_MS) }
        for (minute in listOf(14, 16, 29, 0)) {
            positionMs = minute * MINUTE_MS + 1
            if (minute == 14) show()
            compose.mainClock.advanceTimeBy(1_000)
            compose.onNodeWithContentDescription("Chapters").performClick()
            compose.onNodeWithContentDescription("Playing now", useUnmergedTree = true).assertIsDisplayed()
            if (minute == 16) picture("phone-chapters-list-landscape")
            compose.onNodeWithContentDescription("Playing now").performClick()
        }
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

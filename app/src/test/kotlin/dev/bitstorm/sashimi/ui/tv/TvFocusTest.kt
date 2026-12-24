package dev.bitstorm.sashimi.ui.tv

import android.app.Application
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvMenu
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.TvRow
import dev.bitstorm.sashimi.ui.tv.focus.ignoreHeldOk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shared focus pieces, driven by D-pad keys at the TV canvas size. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvFocusTest {
    @get:Rule
    val tv = TvComposeRule()

    private val chosen = mutableStateListOf<String>()

    @Composable
    private fun NameCard(
        name: String,
        modifier: Modifier = Modifier,
        onLongClick: (() -> Unit)? = null,
    ) = TvCard(
        onClick = { chosen += name },
        artSize = DpSize(110.dp, 165.dp),
        modifier = modifier,
        onLongClick = onLongClick,
        art = {},
        caption = { Text(name) },
    )

    private fun ringIsDrawn(tag: String): Boolean {
        tv.compose.waitForIdle()
        val image =
            tv.compose
                .onNodeWithTag(tag)
                .captureToImage()
                .asAndroidBitmap()
        val accent = SashimiAccent.toArgb()
        return (0 until image.width).any { x -> (0 until image.height).any { y -> image.getPixel(x, y) == accent } }
    }

    @Test
    fun `only the focused card has a ring`() {
        val first = FocusRequester()
        tv.show {
            TvRow(listOf("0", "1"), key = { it }, focusRequester = first) { index, modifier ->
                // The ring is drawn outside the card, so look at a box around it.
                Column(Modifier.testTag("box $index").padding(8.dp)) { NameCard("Card $index", modifier) }
            }
            TvFirstFocus(first)
        }
        assertTrue(ringIsDrawn("box 0"))
        assertFalse(ringIsDrawn("box 1"))

        tv.press(KEYCODE_DPAD_RIGHT)

        assertFalse(ringIsDrawn("box 0"))
        assertTrue(ringIsDrawn("box 1"))
    }

    @Test
    fun `a row takes focus back at the card it was left on`() {
        val top = FocusRequester()
        tv.show {
            Column {
                TvButton("Top", onClick = {}, Modifier.focusRequester(top))
                TvRow((0..19).toList(), key = { "$it" }) { index, modifier -> NameCard("Card $index", modifier) }
            }
            LaunchedEffect(Unit) { top.requestFocus() }
        }
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_RIGHT, times = 9)
        val left = tv.focusedText()
        assertEquals("Card 9", left)

        tv.press(KEYCODE_DPAD_UP)
        assertEquals("Top", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)

        assertEquals(left, tv.focusedText())
    }

    @Test
    fun `the focused card stays in place while the row moves under it`() {
        val first = FocusRequester()
        tv.show {
            TvRow((0..19).toList(), key = { "$it" }, focusRequester = first) { index, modifier -> NameCard("Card $index", modifier) }
            TvFirstFocus(first)
        }
        val places =
            (4..7).map { index ->
                tv.press(KEYCODE_DPAD_RIGHT, times = if (index == 4) 4 else 1)
                assertEquals("Card $index", tv.focusedText())
                tv
                    .text("Card $index")
                    .fetchSemanticsNode()
                    .positionInRoot.x
            }
        assertEquals(places.toString(), 1, places.map { Math.round(it) }.toSet().size)
    }

    @Test
    fun `a card that goes away hands focus to its neighbour, and a refresh leaves focus alone`() {
        val first = FocusRequester()
        var names by mutableStateOf(listOf("A", "B", "C", "D"))
        tv.show {
            TvRow(names, key = { it }, focusRequester = first) { name, modifier -> NameCard(name, modifier) }
            TvFirstFocus(first)
        }
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals("B", tv.focusedText())

        names = listOf("New", "A", "B", "C", "D")
        tv.compose.waitForIdle()
        assertEquals("a card added in front doesn't move it", "B", tv.focusedText())

        names = names - "B"
        tv.compose.waitForIdle()
        assertEquals("C", tv.focusedText())

        // The last card has no one after it, so the one before takes over.
        tv.press(KEYCODE_DPAD_RIGHT)
        names = names - "D"
        tv.compose.waitForIdle()
        assertEquals("C", tv.focusedText())
    }

    @Test
    fun `OK opens a card`() {
        val card = FocusRequester()
        tv.show {
            NameCard("Card", Modifier.focusRequester(card))
            LaunchedEffect(Unit) { card.requestFocus() }
        }
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("Card"), chosen.toList())
    }

    @Test
    fun `a pointer can click a card`() {
        tv.show { NameCard("Card") }
        tv.text("Card").performClick()
        assertEquals(listOf("Card"), chosen.toList())
    }

    @Test
    fun `holding OK opens the menu, and letting go picks nothing from it`() {
        val card = FocusRequester()
        val entry = FocusRequester()
        tv.show {
            var open by remember { mutableStateOf(false) }
            Column {
                NameCard("Card", Modifier.focusRequester(card), onLongClick = { open = true })
                if (open) {
                    Column(Modifier.ignoreHeldOk()) {
                        TvButton("Play", onClick = { chosen += "Play" }, Modifier.focusRequester(entry))
                    }
                    LaunchedEffect(Unit) { entry.requestFocus() }
                }
            }
            LaunchedEffect(Unit) { card.requestFocus() }
        }

        tv.hold(KEYCODE_DPAD_CENTER)
        assertEquals("Play", tv.focusedText())
        tv.release(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), chosen.toList())

        // A fresh press does choose.
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("Play"), chosen.toList())
    }

    @Test
    fun `TalkBack reads a card's name before what is on it`() {
        val card = FocusRequester()
        tv.show {
            TvCard(
                onClick = {},
                artSize = DpSize(110.dp, 165.dp),
                modifier = Modifier.focusRequester(card),
                art = { Text("4K") },
                overlay = { Text("3 new") },
                caption = {
                    Text("Night Desk")
                    Text("2024")
                },
            )
            TvFirstFocus(card)
        }
        assertEquals(listOf("Night Desk", "2024", "4K", "3 new"), tv.focusedSpeech())
        val name = tv.compose.onNodeWithText("Night Desk", useUnmergedTree = true).fetchSemanticsNode()
        val art = tv.compose.onNodeWithText("3 new", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("the name is still under the picture", name.boundsInRoot.top - art.boundsInRoot.top >= 160 * 2)
    }

    @Test
    fun `TalkBack reads out what a dialog asks, though the focus is on Cancel`() {
        tv.show { TvDialog("Stop this stream?", "Low Water stops on their device.", "Cancel", onDismiss = {}, "Stop stream") }
        assertEquals("Cancel", tv.focusedText())
        assertEquals(listOf("Stop this stream?", "Low Water stops on their device."), tv.announced())
    }

    @Test
    fun `TalkBack reads out what a menu is about`() {
        tv.show { TvMenu("Night Desk", listOf(TvMenuRow("Play") {}), onDismiss = {}) }
        assertEquals(listOf("Night Desk"), tv.announced())
    }
}

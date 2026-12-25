package dev.bitstorm.sashimi.ui.tv.wrapped

import android.app.Application
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import dev.bitstorm.sashimi.core.wrapped.BiggestDay
import dev.bitstorm.sashimi.core.wrapped.MovieOfYear
import dev.bitstorm.sashimi.core.wrapped.ShowOfYear
import dev.bitstorm.sashimi.core.wrapped.TopShow
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.WrappedWindow
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val HOUR = 3_600L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvWrappedStoryTest {
    @get:Rule
    val tv = TvComposeRule()

    private var closed = 0

    private val year =
        Wrapped(
            year = 2026,
            window = WrappedWindow(open = true),
            eligible = true,
            since = "2026-01-26",
            totalSeconds = 789 * HOUR,
            episodes = 2237,
            movies = 20,
            showOfYear = ShowOfYear("1", "Marrow Bay Radio", 70 * HOUR, 214),
            topShows =
                listOf("Marrow Bay Radio" to 70, "Night Desk" to 52, "Kettle & Crow" to 41, "Harbour Nine" to 33, "Signal Hill" to 28)
                    .map { (name, hours) -> TopShow(name, name, hours * HOUR) },
            movieOfYear = MovieOfYear("2", "The Glass Orchard", 11),
            topGenre = "Drama",
            viewerType = "night_owl",
            peakHour = 21,
            biggestDay = BiggestDay("2026-03-20", 9 * HOUR),
            longestStreakDays = 12,
        )

    /** The cards turn on Compose's own clock, so the test holds it: left alone it would run to the last one. */
    private fun show(wrapped: Wrapped = year) {
        tv.compose.mainClock.autoAdvance = false
        tv.show { TvWrappedStory(wrapped, posterUrl = { id, _ -> id?.let { "http://stub.local/$it" } }, onClose = { closed++ }) }
        pass(500)
    }

    private fun pass(ms: Long) {
        tv.compose.mainClock.advanceTimeBy(ms)
        tv.compose.waitForIdle()
    }

    private fun press(
        keyCode: Int,
        times: Int = 1,
    ) = repeat(times) {
        tv.press(keyCode)
        pass(500)
    }

    private fun assertShows(text: String) = assertTrue("$text should be up, not ${tv.focusedWords()}", text in tv.focusedWords())

    @Test
    fun `the cards turn by themselves, and the last one stays`() {
        show()
        assertShows("Your 2026, wrapped")
        pass(5_000)
        assertShows("Your 2026, wrapped")
        pass(1_000)
        assertShows("789 hours")
        pass(6 * 6_100)
        assertShows("Your 2026")
        assertShows("Viewer")
        pass(60_000)
        assertShows("Your 2026")
        assertEquals(0, closed)
    }

    @Test
    fun `Left and Right move, and only OK closes the last card`() {
        show()
        press(KEYCODE_DPAD_RIGHT)
        assertShows("789 hours")
        press(KEYCODE_DPAD_LEFT)
        assertShows("Your 2026, wrapped")
        press(KEYCODE_DPAD_LEFT)
        assertShows("Your 2026, wrapped")
        press(KEYCODE_DPAD_CENTER)
        assertShows("789 hours")
        press(KEYCODE_DPAD_RIGHT, times = 9)
        assertShows("Your 2026")
        assertEquals(0, closed)
        press(KEYCODE_DPAD_CENTER)
        assertEquals(1, closed)
    }

    @Test
    fun `a held key is one card`() {
        show()
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        pass(100)
        assertShows("You watched for")
    }

    @Test
    fun `a click goes on and then closes, for a screen reader that keeps the keys`() {
        show()
        val story = tv.compose.onNode(isFocused())
        story.performSemanticsAction(SemanticsActions.OnClick)
        pass(500)
        assertShows("789 hours")
        press(KEYCODE_DPAD_RIGHT, times = 9)
        assertEquals(0, closed)
        story.performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(1, closed)
    }

    @Test
    fun `a pointer clicks the right half to go on and the left half to go back`() {
        show()

        fun clickAt(across: Float) {
            tv.compose.onNode(isFocused()).performMouseInput { click(Offset(width * across, height / 2f)) }
            pass(500)
        }
        clickAt(0.9f)
        assertShows("789 hours")
        clickAt(0.1f)
        assertShows("Your 2026, wrapped")
        clickAt(0.1f)
        assertShows("Your 2026, wrapped")
        repeat(10) { if (closed == 0) clickAt(0.9f) }
        assertEquals(1, closed)
    }

    @Test
    fun `Play and Pause stop the clock, and the cards still go by hand`() {
        show()
        press(KEYCODE_MEDIA_PLAY_PAUSE)
        assertShows("Paused")
        pass(20_000)
        assertShows("Your 2026, wrapped")
        press(KEYCODE_DPAD_RIGHT)
        assertShows("789 hours")
        assertShows("Paused")
        press(KEYCODE_MEDIA_PLAY_PAUSE)
        assertFalse("Paused" in tv.focusedWords())
        pass(6_000)
        assertShows("2,237 episodes")
    }

    @Test
    fun `every card on a wide screen`() {
        show()
        press(KEYCODE_MEDIA_PLAY_PAUSE)
        val cards =
            listOf(
                "intro" to "Since Jan 26",
                "time" to "That's 33 days of watching",
                "count" to "plus 20 movies",
                "show" to "Your show of the year",
                "shows" to "Your top 5 shows",
                "movie" to "The Glass Orchard",
                "habits" to "Night owl",
                "summary" to "Longest streak",
            )
        cards.forEachIndexed { i, (name, text) ->
            assertShows(text)
            tv.screenshot("wrapped-${i + 1}-$name")
            press(KEYCODE_DPAD_RIGHT)
        }
    }

    @Test
    fun `long names stay on the screen, and a year without a movie still has its genre`() {
        val long = "The Extraordinary Adventures of the Night Ferry and Everybody Who Missed It"
        show(
            year.copy(
                showOfYear = year.showOfYear?.copy(name = long),
                topShows = year.topShows.map { it.copy(id = null, name = long) },
                movieOfYear = null,
                viewerType = null,
            ),
        )
        press(KEYCODE_MEDIA_PLAY_PAUSE)
        press(KEYCODE_DPAD_RIGHT, times = 3)
        assertShows(long)
        tv.screenshot("wrapped-long-show")
        press(KEYCODE_DPAD_RIGHT)
        tv.screenshot("wrapped-long-shows")
        press(KEYCODE_DPAD_RIGHT)
        assertShows("Drama")
        tv.screenshot("wrapped-genre")
        press(KEYCODE_DPAD_RIGHT)
        assertShows("Biggest day")
        tv.screenshot("wrapped-days")
        press(KEYCODE_DPAD_RIGHT)
        tv.screenshot("wrapped-long-summary")
    }
}

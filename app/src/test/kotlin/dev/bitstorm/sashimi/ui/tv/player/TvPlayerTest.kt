package dev.bitstorm.sashimi.ui.tv.player

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.onAllNodesWithContentDescription
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.model.MediaSegmentType
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.PlayerMenu
import dev.bitstorm.sashimi.core.playback.StreamInfo
import dev.bitstorm.sashimi.core.playback.StreamMethod
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.ui.player.PlayerUiState
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val MINUTE_MS = 60_000L

/** The player's screen with a remote, over plain state: keys in, player calls out. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvPlayerTest {
    @get:Rule
    val tv = TvComposeRule()

    private val done = mutableListOf<String>()
    private var positionMs = 20 * MINUTE_MS + 52_000

    private val audio =
        listOf("English - Dolby Digital+ - 5.1 - Default", "Spanish - AAC - Stereo", "French - AAC - Stereo")
            .mapIndexed { index, name -> AudioTrack(index + 1, name, null) }

    private var state by mutableStateOf(
        PlayerUiState(
            isLoading = false,
            title = "Marrow Bay Radio",
            subtitle = "S2:E4 · Dead Air After Midnight",
            streamInfo = StreamInfo(StreamMethod.DIRECT_PLAY, "Original", "HEVC 1080p"),
            audioTracks = audio,
            selectedAudioIndex = 1,
            subtitleTracks = listOf(SubtitleTrack.OFF, SubtitleTrack(4, "English - SUBRIP", "eng", isExternal = false)),
            videoWidth = 1920,
            videoHeight = 1080,
            showPlayButton = false,
        ),
    )

    private val item =
        BaseItemDto(
            id = "e",
            name = "Dead Air After Midnight",
            type = ItemType.EPISODE,
            seriesName = "Marrow Bay Radio",
            premiereDate = "2025-10-14T12:00:00Z",
            overview = "June plays back the tape and hears a caller who has not rung in yet.",
        )

    private val intro = MediaSegmentDto(id = "i", type = MediaSegmentType.INTRO, startSeconds = 1_200.0, endSeconds = 1_300.0)

    private fun rows(menu: PlayerMenu): List<TvMenuRow> =
        when (menu) {
            PlayerMenu.INFO -> emptyList()
            PlayerMenu.SPEED -> speedRows(state) { done += "speed $it" }
            PlayerMenu.SUBTITLES -> subtitleRows(state) { done += "subtitle $it" }
            PlayerMenu.QUALITY -> qualityRows(state) { done += "quality ${it.label}" }
            PlayerMenu.VIEW_MODE ->
                viewModeRows(
                    VideoViewMode.ZOOM,
                    VideoViewMode.NORMAL,
                    { done += "view ${it.label}" },
                    { done += "all" },
                )
            PlayerMenu.AUDIO ->
                state.audioTracks.map { track ->
                    TvMenuRow(track.displayName, isCurrent = track.index == state.selectedAudioIndex) { done += "audio ${track.index}" }
                }
        }

    private fun show() =
        tv.show {
            TvPlayer(
                state = state,
                item = item,
                clock = TvPlayerClock({ positionMs }, { 52 * MINUTE_MS }),
                actions =
                    TvPlayerActions(
                        onTogglePlayPause = {
                            done += "toggle"
                            state = state.copy(showPlayButton = !state.showPlayButton)
                        },
                        onSkipBy = { done += "skip $it" },
                        onSeekTo = { done += "seek $it" },
                        onPlay = { done += "play" },
                        onSkipSegment = { done += "skip segment" },
                        onRetry = { done += "retry" },
                        onExit = { done += "exit" },
                    ),
                use24Hour = false,
                menuRows = ::rows,
                video = { Box(Modifier.fillMaxSize().background(Color(0xFF4A3050))) },
            )
        }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    /** The buttons are on screen whenever the controls are, except while scrubbing. */
    private fun controlsShow() =
        tv.compose
            .onAllNodesWithContentDescription("Audio")
            .fetchSemanticsNodes()
            .isNotEmpty()

    private fun pass(ms: Long) {
        tv.compose.mainClock.advanceTimeBy(ms)
        tv.compose.waitForIdle()
    }

    @Test
    fun `OK pauses at once and shows the controls, and they go after five idle seconds`() {
        show()
        assertFalse(controlsShow())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("toggle"), done)
        assertTrue(controlsShow())

        pass(4_000)
        // A key that changes nothing still counts as using it.
        tv.press(KEYCODE_DPAD_DOWN)
        pass(4_000)
        assertTrue("four seconds after the last key", controlsShow())
        pass(2_000)
        assertFalse(controlsShow())
    }

    @Test
    fun `holding OK pauses once`() {
        show()
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("toggle"), done)
    }

    @Test
    fun `Left and Right skip ten seconds, shown or hidden`() {
        show()
        tv.press(KEYCODE_DPAD_LEFT)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFalse("skipping leaves the picture clear", controlsShow())
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertEquals(listOf("skip -10000", "skip 10000", "skip 10000"), done)
    }

    @Test
    fun `holding Right scrubs, OK goes there, and letting go doesn't skip as well`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 5)
        tv.release(KEYCODE_DPAD_RIGHT)
        assertEquals("nothing moves until OK", emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_CENTER)
        val target = done.single().removePrefix("seek ").toLong()
        assertTrue("$target is ahead of $positionMs", target > positionMs)
    }

    @Test
    fun `Back cancels a scrub`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 3)
        tv.release(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_BACK)
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("toggle"), done)
    }

    @Test
    fun `Play or Pause while scrubbing plays from there, and is left to the system otherwise`() {
        show()
        tv.press(KEYCODE_MEDIA_PLAY_PAUSE)
        tv.press(KEYCODE_MEDIA_PAUSE)
        assertEquals("the media session has these", emptyList<String>(), done)

        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 3)
        tv.release(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_MEDIA_PAUSE)
        assertEquals("Pause isn't Play", emptyList<String>(), done)
        tv.press(KEYCODE_MEDIA_PLAY_PAUSE)
        assertEquals(2, done.size)
        assertTrue(done[0].startsWith("seek "))
        assertEquals("play", done[1])
    }

    @Test
    fun `a pause from elsewhere shows the controls`() {
        show()
        state = state.copy(showPlayButton = true)
        tv.compose.waitForIdle()
        assertTrue(controlsShow())
    }

    @Test
    fun `the buttons and their menus, and Back steps out one at a time`() {
        show()
        tv.press(KEYCODE_DPAD_UP, times = 2)
        val seen = mutableListOf(tv.focusedText())
        repeat(5) {
            tv.press(KEYCODE_DPAD_RIGHT)
            seen += tv.focusedText()
        }
        assertEquals(listOf("Info", "Speed", "Subtitles", "Quality", "View Mode", "Audio"), seen)

        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("English - Dolby Digital+ - 5.1 - Default")
        pass(10_000)
        assertFocused("English - Dolby Digital+ - 5.1 - Default")
        tv.press(KEYCODE_BACK)
        assertFocused("Audio")
        tv.press(KEYCODE_BACK)
        assertTrue(controlsShow())
        tv.press(KEYCODE_BACK)
        assertFalse(controlsShow())
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_BACK)
        assertEquals(listOf("exit"), done)
    }

    @Test
    fun `choosing a track closes the menu and returns to its button`() {
        show()
        tv.press(KEYCODE_DPAD_UP, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("audio 2"), done)
        assertFocused("Audio")
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Down went back to the bar", "toggle", done.last())
    }

    @Test
    fun `an open menu keeps focus when the skip button appears, and OK skips once it is all closed`() {
        show()
        tv.press(KEYCODE_DPAD_UP, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("1×")
        state = state.copy(skipSegment = intro)
        tv.compose.waitForIdle()
        assertFocused("1×")
        tv.press(KEYCODE_BACK, times = 3)
        assertFalse(controlsShow())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("skip segment"), done)
    }

    @Test
    fun `an error offers Retry, and Back leaves`() {
        state = state.copy(error = "The connection dropped.", errorRetryable = true)
        show()
        assertFocused("Retry")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertEquals(listOf("retry", "exit"), done)
    }

    @Test
    fun `after an error is over the remote works the player again`() {
        state = state.copy(error = "The connection dropped.", errorRetryable = true)
        show()
        state = state.copy(error = null)
        tv.compose.waitForIdle()
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals(listOf("skip -10000"), done)
    }

    @Test
    fun `while loading only Back does anything`() {
        state = state.copy(isLoading = true)
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_BACK)
        assertEquals(listOf("exit"), done)
    }

    @Test
    fun screenshots() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.screenshot("player-controls")
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 4)
        tv.release(KEYCODE_DPAD_RIGHT)
        tv.screenshot("player-scrub")
        tv.press(KEYCODE_BACK)
        tv.press(KEYCODE_DPAD_UP)
        tv.screenshot("player-info-button")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.screenshot("player-info")
        tv.press(KEYCODE_DPAD_RIGHT, times = 5)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.screenshot("player-audio")
        tv.press(KEYCODE_BACK, times = 3)
        state = state.copy(skipSegment = intro)
        tv.compose.waitForIdle()
        pass(1_000)
        tv.screenshot("player-skip")
    }
}

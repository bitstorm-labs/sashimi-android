package dev.bitstorm.sashimi.ui.tv.player

import android.app.Application
import android.content.Context
import android.view.Display
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
import android.view.KeyEvent.KEYCODE_MEDIA_NEXT
import android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
import android.view.KeyEvent.KEYCODE_MEDIA_REWIND
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.model.MediaSegmentType
import dev.bitstorm.sashimi.core.playback.AudioPath
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.PlayerMenu
import dev.bitstorm.sashimi.core.playback.PlayerReading
import dev.bitstorm.sashimi.core.playback.PlayingFacts
import dev.bitstorm.sashimi.core.playback.StreamInfo
import dev.bitstorm.sashimi.core.playback.StreamMethod
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.core.playback.UpNext
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.core.remote.RemoteCommand
import dev.bitstorm.sashimi.core.remote.RemoteMessageBoard
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.player.EpisodeButtons
import dev.bitstorm.sashimi.ui.player.PlayerUiState
import dev.bitstorm.sashimi.ui.player.UpNextScreen
import dev.bitstorm.sashimi.ui.player.UpNextUi
import dev.bitstorm.sashimi.ui.player.WhileOutOfSight
import dev.bitstorm.sashimi.ui.player.labelRes
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.WithServerMessages
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.util.Formatting
import dev.bitstorm.sashimi.ui.util.UiText
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDisplay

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

    /** Whether a skip or a seek gets there. */
    private var itMoves = false

    private val audio =
        listOf("English - Dolby Digital+ - 5.1 - Default", "Spanish - AAC - Stereo", "French - AAC - Stereo")
            .mapIndexed { index, name -> AudioTrack(index + 1, name, null) }

    private var state by mutableStateOf(
        PlayerUiState(
            isLoading = false,
            title = "Marrow Bay Radio",
            subtitle = UiText.Raw("S2:E4 · Dead Air After Midnight"),
            streamInfo = StreamInfo(StreamMethod.DIRECT_PLAY, "HEVC 1080p"),
            audioTracks = audio,
            selectedAudioIndex = 1,
            subtitleTracks = listOf(SubtitleTrack.OFF, SubtitleTrack(4, "English - SUBRIP", "eng", isExternal = false)),
            videoWidth = 1920,
            videoHeight = 1080,
            showPlayButton = false,
        ),
    )

    private var item by mutableStateOf(
        BaseItemDto(
            id = "e",
            name = "Dead Air After Midnight",
            type = ItemType.EPISODE,
            seriesName = "Marrow Bay Radio",
            premiereDate = "2025-10-14T12:00:00Z",
            overview = "June plays back the tape and hears a caller who has not rung in yet.",
        ),
    )

    private var episodes by mutableStateOf<EpisodeButtons?>(null)
    private var chapters by mutableStateOf(emptyList<PlayerChapter>())

    private val intro = MediaSegmentDto(id = "i", type = MediaSegmentType.INTRO, startSeconds = 1_200.0, endSeconds = 1_300.0)

    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources

    private fun rows(menu: PlayerMenu): List<TvMenuRow> =
        when (menu) {
            PlayerMenu.INFO -> emptyList()
            PlayerMenu.CHAPTERS -> chapterRows(resources, chapters, positionMs) { done += "seek $it" }
            PlayerMenu.SPEED -> speedRows(state) { done += "speed $it" }
            PlayerMenu.SUBTITLES -> subtitleRows(resources, state) { done += "subtitle $it" }
            PlayerMenu.QUALITY -> qualityRows(resources, state) { done += "quality ${it.label}" }
            PlayerMenu.VIEW_MODE ->
                viewModeRows(
                    resources,
                    VideoViewMode.ZOOM,
                    VideoViewMode.NORMAL,
                    { done += "view ${resources.getString(it.labelRes)}" },
                    { done += "all" },
                )
            PlayerMenu.AUDIO ->
                state.audioTracks.map { track ->
                    TvMenuRow(track.displayName, isCurrent = track.index == state.selectedAudioIndex) { done += "audio ${track.index}" }
                }
        }

    private var videoIsCovered = false
    private var direction = LayoutDirection.Ltr

    private fun show() {
        move(Lifecycle.State.RESUMED)
        tv.show {
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalLayoutDirection provides direction) {
                Box(
                    Modifier.onKeyEvent {
                        actAsSystem(it.nativeKeyEvent)
                        false
                    },
                ) { WithServerMessages(messages) { Player() } }
            }
        }
    }

    private val messageTime = TestScope()
    private val messages = RemoteMessageBoard(messageTime.backgroundScope)

    private fun say(
        text: String,
        ms: Long,
        header: String = "Sashimi",
    ) = tv.compose.runOnIdle { messages.show(RemoteCommand.DisplayMessage(header, text, ms)) }

    private fun messageAges(ms: Long) {
        tv.compose.runOnIdle {
            messageTime.advanceTimeBy(ms)
            messageTime.runCurrent()
        }
        pass(1_000)
    }

    @Test
    fun `a message from the server is over the film for as long as it was sent for, and the remote still works the film`() {
        show()
        val focused = tv.focusedWords()
        say("Dinner in ten minutes", 10_000)
        tv.compose.waitForIdle()
        pass(500)
        tv.text("Dinner in ten minutes").assertIsDisplayed()
        tv.text("Sashimi").assertIsDisplayed()
        tv.screenshot("message-player")
        assertEquals(focused, tv.focusedWords())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("toggle"), done)
        tv.press(KEYCODE_BACK)
        tv.press(KEYCODE_BACK)
        assertEquals("Back leaves the film, not the message", listOf("toggle", "exit"), done)
        messageAges(9_000)
        tv.text("Dinner in ten minutes").assertIsDisplayed()
        messageAges(1_001)
        tv.text("Dinner in ten minutes").assertDoesNotExist()
    }

    @Test
    fun `a new message takes the place of the last, and a long one leaves the film in view`() {
        show()
        say("Dinner in ten minutes", 10_000)
        say(List(200) { "word" }.joinToString(" "), 10_000, header = List(200) { "title" }.joinToString(" "))
        pass(500)
        tv.text("Dinner in ten minutes").assertDoesNotExist()
        val message = tv.compose.onNodeWithText("word word", substring = true).fetchSemanticsNode()
        val screen =
            tv.compose
                .onRoot()
                .fetchSemanticsNode()
                .size.height
        assertTrue(message.boundsInRoot.bottom < screen * 0.45f)
    }

    @Composable
    private fun Player() =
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
                    onSkipBy = {
                        done += "skip $it"
                        if (itMoves) positionMs += it
                    },
                    onSeekTo = {
                        done += "seek $it"
                        if (itMoves) positionMs = it
                    },
                    onPlay = {
                        done += "play"
                        state = state.copy(showPlayButton = false)
                    },
                    onSkipSegment = { done += "skip segment" },
                    onRetry = {
                        done += "retry"
                        state = state.copy(error = null)
                    },
                    onPlayNext = {
                        done += "play next"
                        state = state.copy(upNext = null)
                    },
                    onPreviousEpisode = { done += "previous episode" },
                    onNextEpisode = { done += "next episode" },
                    onExit = { done += "exit" },
                ),
            episodes = episodes,
            upNext = {
                state.upNext?.let {
                    UpNextScreen(
                        it,
                        onPlay = { done += "play next" },
                        onSkip = { done += "skip next" },
                        onCancel = { done += "cancel" },
                        onReplay = { done += "replay" },
                        onDone = { done += "exit" },
                    )
                }
            },
            use24Hour = false,
            chapters = chapters,
            menuRows = ::rows,
            video = { covered ->
                videoIsCovered = covered
                Box(Modifier.fillMaxSize().background(Color(0xFF4A3050)))
            },
        )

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

    // Below Android 14, where Robolectric's screen can be given its HDR types.
    @Test
    @Config(sdk = [33])
    fun `the line under the clock says what is playing`() {
        shadowOf(ShadowDisplay.getDefaultDisplay()).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.1f, 1, 2, 3)
        state =
            state.copy(
                streamInfo = StreamInfo(StreamMethod.DIRECT_PLAY, "24 Mbps"),
                playing =
                    PlayingFacts(
                        PlayerReading(
                            width = 3840,
                            height = 2160,
                            videoMimeType = "video/dolby-vision",
                            videoCodecs = "dvhe.08.06",
                            isDolbyVisionDecoder = true,
                            audioPath = AudioPath.PASSTHROUGH_ATMOS,
                            channels = 6,
                        ),
                    ),
            )
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.compose.onNodeWithContentDescription("4K, Dolby Vision, Dolby Atmos").assertIsDisplayed()
        tv.screenshot("player-playing-line")
        state =
            state.copy(
                streamInfo = StreamInfo(StreamMethod.TRANSCODE, "H264 4 Mbps"),
                playing = PlayingFacts(PlayerReading(width = 1280, height = 720, audioPath = AudioPath.DECODED, channels = 2)),
                speed = 1.5f,
            )
        tv.compose.waitForIdle()
        tv.compose.onNodeWithContentDescription("720p, Stereo, Speed 1.5").assertIsDisplayed()
        tv.screenshot("player-playing-line-converted")
    }

    private fun withChapters() {
        chapters =
            listOf("Opening" to 0L, "The Storm" to 18L, null to 30L, "Harbour" to 45L)
                .map { (title, minutes) -> PlayerChapter(title, minutes * MINUTE_MS) }
    }

    @Test
    fun `a title with chapters has a button for them, and picking one goes there`() {
        withChapters()
        show()
        tv.press(KEYCODE_DPAD_UP, times = 2)
        tv.screenshot("player-chapters-bar")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Chapters")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Chapter 2 · The Storm")
        tv.text("18:00").assertIsDisplayed()
        tv.screenshot("player-chapters")
        tv.press(KEYCODE_DPAD_DOWN, times = 2)
        assertFocused("Chapter 4 · Harbour")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("seek ${45 * MINUTE_MS}"), done)
        assertFocused("Chapters")
    }

    /** Over the right half when they are [mirrored] and otherwise over the left, the bar is played. */
    private fun assertMarked(mirrored: Boolean) {
        chapters = listOf(PlayerChapter("A", 0), PlayerChapter("B", 39 * MINUTE_MS))
        show()
        tv.press(KEYCODE_DPAD_UP)
        val image =
            tv.compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
        val density = image.width / 960f

        fun colour(
            fraction: Float,
            upDp: Int = 0,
        ): Int {
            val side = TvMargins.Side.value
            val along = if (mirrored) 1 - fraction else fraction
            return image.getPixel(((side + (960 - 2 * side) * along) * density).toInt(), ((540 - 81 - 8 - upDp) * density).toInt())
        }
        assertNotEquals("where the second one starts", colour(0.77f), colour(0.75f))
        assertEquals("and nowhere else", colour(0.77f), colour(0.6f))
        assertEquals("the thumb is where it plays", android.graphics.Color.WHITE, colour(20.87f / 52, upDp = 5))
        assertNotEquals(android.graphics.Color.WHITE, colour(1 - 20.87f / 52, upDp = 5))
        tv.screenshot(if (mirrored) "player-chapters-bar-rtl" else "player-chapters-marks")
    }

    @Test
    fun `the bar is marked where chapters start`() = assertMarked(mirrored = false)

    @Test
    fun `right to left, the marks and the thumb are mirrored with the bar`() {
        direction = LayoutDirection.Rtl
        assertMarked(mirrored = true)
    }

    @Test
    fun `without chapters there is no button for them`() {
        show()
        tv.press(KEYCODE_DPAD_UP, times = 2)
        tv.compose.onNodeWithContentDescription("Speed").assertIsDisplayed()
        tv.compose.onNodeWithContentDescription("Chapters").assertDoesNotExist()
    }

    @Test
    fun `while scrubbing the chapter there is named, and read out`() {
        withChapters()
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.text("Chapter 2 · The Storm").assertDoesNotExist()
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 5)
        tv.release(KEYCODE_DPAD_RIGHT)
        tv.text("Chapter 2 · The Storm").assertIsDisplayed()
        assertTrue(tv.focusedState(), tv.focusedState().orEmpty().endsWith("Chapter 2 · The Storm"))
        tv.screenshot("player-chapters-scrubbing")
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
    fun `Play while scrubbing plays from there, and Pause does not`() {
        show()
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

    /** The media session's part of each key: Android gives it what the screen leaves. */
    private val leftToSystem = mutableListOf<String>()

    private fun actAsSystem(event: KeyEvent) {
        if (!KeyEvent.isMediaSessionKey(event.keyCode)) return
        val isDown = event.action == KeyEvent.ACTION_DOWN
        leftToSystem += if (isDown) "down ${event.repeatCount}" else "up"
        if (event.keyCode !in PlayAndPause || !isDown || event.repeatCount > 0) return
        val pauses = event.keyCode == KEYCODE_MEDIA_PAUSE || (event.keyCode == KEYCODE_MEDIA_PLAY_PAUSE && !state.showPlayButton)
        state = state.copy(showPlayButton = pauses)
    }

    /** Holds [keyCode] a moment and lets go. Whoever acts on it must get all of it, and nobody else any. */
    private fun whoActsOn(keyCode: Int): List<String> {
        tv.compose.waitForIdle()
        done.clear()
        leftToSystem.clear()
        tv.hold(keyCode, repeats = 2)
        tv.release(keyCode)
        if (leftToSystem.isEmpty()) return done.toList()
        assertEquals("a press is never split", listOf("down 0", "down 1", "down 2", "up"), leftToSystem)
        return done + "system"
    }

    /** [before] sets the scene anew for each key. */
    private fun assertActs(
        onPlay: List<String>,
        onToggle: List<String>,
        onPause: List<String>,
        before: () -> Unit,
    ) {
        for ((key, expected) in listOf(
            KEYCODE_MEDIA_PLAY to onPlay,
            KEYCODE_MEDIA_PLAY_PAUSE to onToggle,
            KEYCODE_MEDIA_PAUSE to onPause,
        )) {
            before()
            assertEquals(KeyEvent.keyCodeToString(key), expected, whoActsOn(key))
        }
    }

    private val system = listOf("system")

    /** On a paused video Play is ours: Android ignores it until the app has made a sound. */
    private fun assertActsOncePlayingAndPaused() {
        assertActs(system, system, system) { state = state.copy(showPlayButton = false) }
        assertActs(listOf("play"), listOf("play"), system) { state = state.copy(showPlayButton = true) }
    }

    @Test
    fun `Play and Pause act once, playing or paused`() {
        show()
        assertActsOncePlayingAndPaused()
    }

    @Test
    fun `Play and Pause act once with the buttons in use, and with a menu open`() {
        show()
        tv.press(KEYCODE_DPAD_UP, times = 2)
        assertActsOncePlayingAndPaused()
        tv.press(KEYCODE_DPAD_CENTER)
        assertActsOncePlayingAndPaused()
    }

    @Test
    fun `Play and Pause act once while loading`() {
        show()
        for (isPaused in listOf(true, false)) {
            assertActs(system, system, system) { state = state.copy(isLoading = true, showPlayButton = isPaused) }
        }
    }

    @Test
    fun `Play and Pause act once while scrubbing`() {
        show()
        for (isPaused in listOf(true, false)) {
            for (key in listOf(KEYCODE_MEDIA_PLAY, KEYCODE_MEDIA_PLAY_PAUSE, KEYCODE_MEDIA_PAUSE)) {
                tv.press(KEYCODE_BACK, times = 3)
                state = state.copy(showPlayButton = isPaused)
                tv.compose.waitForIdle()
                pass(6_000)
                tv.press(KEYCODE_DPAD_UP)
                tv.hold(KEYCODE_DPAD_RIGHT, repeats = 3)
                tv.release(KEYCODE_DPAD_RIGHT)
                val acts = whoActsOn(key).map { it.substringBefore(" ") }
                assertEquals(if (key == KEYCODE_MEDIA_PAUSE) system else listOf("seek", "play"), acts)
            }
        }
    }

    @Test
    fun `Play acts once on Up Next and on an error, though both go away with it`() {
        show()
        assertActs(listOf("play next"), listOf("play next"), emptyList()) { state = state.copy(upNext = upNext) }
        assertActs(listOf("retry"), listOf("retry"), emptyList()) {
            state = state.copy(upNext = null, error = UiText.Raw("The connection dropped."), errorRetryable = true)
        }
    }

    @Test
    fun `Play and Pause act once when a stream loads while scrubbing`() {
        show()
        for (key in PlayAndPause) {
            state = state.copy(isLoading = false)
            tv.press(KEYCODE_BACK, times = 3)
            pass(6_000)
            tv.press(KEYCODE_DPAD_UP)
            tv.hold(KEYCODE_DPAD_RIGHT, repeats = 3)
            tv.release(KEYCODE_DPAD_RIGHT)
            state = state.copy(isLoading = true, showPlayButton = false)
            assertEquals(KeyEvent.keyCodeToString(key), system, whoActsOn(key))
        }
    }

    @Test
    fun `a media key held as Up Next moves on does nothing to the next episode`() {
        show()
        for (key in listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_NEXT, KEYCODE_MEDIA_REWIND, KEYCODE_MEDIA_FAST_FORWARD)) {
            state = state.copy(upNext = upNext)
            tv.compose.waitForIdle()
            done.clear()
            leftToSystem.clear()
            tv.hold(key, repeats = 2)
            state = state.copy(upNext = null)
            tv.compose.waitForIdle()
            tv.repeat(key)
            tv.release(key)
            val once = if (key == KEYCODE_MEDIA_NEXT) listOf("play next") else emptyList()
            assertEquals(KeyEvent.keyCodeToString(key), once, done + leftToSystem)
        }
    }

    @Test
    fun `Rewind and Fast Forward still move the point while scrubbing`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 3)
        tv.release(KEYCODE_DPAD_RIGHT)
        leftToSystem.clear()
        tv.hold(KEYCODE_MEDIA_FAST_FORWARD, repeats = 6)
        tv.release(KEYCODE_MEDIA_FAST_FORWARD)
        assertEquals(emptyList<String>(), leftToSystem)
        tv.press(KEYCODE_MEDIA_PLAY)
        val further = done.first().substringAfter("seek ").toLong()
        done.clear()
        pass(6_000)
        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 3)
        tv.release(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_MEDIA_PLAY)
        assertTrue("$further from $done", further > done.first().substringAfter("seek ").toLong())
    }

    @Test
    fun `a Play still held from the page before does nothing here`() {
        state = state.copy(showPlayButton = true)
        show()
        tv.repeat(KEYCODE_MEDIA_PLAY_PAUSE)
        tv.release(KEYCODE_MEDIA_PLAY_PAUSE)
        assertEquals(emptyList<String>(), done + leftToSystem)
    }

    @Test
    fun `a pause from elsewhere shows the controls`() {
        show()
        state = state.copy(showPlayButton = true)
        tv.compose.waitForIdle()
        assertTrue(controlsShow())
    }

    /** The activity's own lifecycle, for leaving and coming back. */
    private val owner =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }

    private fun move(to: Lifecycle.State) {
        tv.compose.runOnUiThread { owner.lifecycle.currentState = to }
        tv.compose.waitForIdle()
    }

    private fun leaveAndReturn(meanwhile: () -> Unit = {}) {
        move(Lifecycle.State.CREATED)
        meanwhile()
        pass(10_000)
        move(Lifecycle.State.RESUMED)
    }

    @Test
    fun `coming back to a paused video shows the controls, not just a still or black picture`() {
        show()
        leaveAndReturn()
        assertFalse("it plays on", controlsShow())

        leaveAndReturn { state = state.copy(showPlayButton = true) }
        assertTrue(controlsShow())
        pass(6_000)
        assertFalse(controlsShow())
        leaveAndReturn()
        assertTrue("a second time", controlsShow())
    }

    @Test
    fun `a video that finishes loading after coming back, paused, shows the controls`() {
        state = state.copy(isLoading = true)
        show()
        leaveAndReturn { state = state.copy(showPlayButton = true) }
        pass(20_000)
        state = state.copy(isLoading = false)
        tv.compose.waitForIdle()
        assertTrue(controlsShow())
    }

    @Test
    fun `the video hears when the controls cover its foot`() {
        show()
        assertFalse(videoIsCovered)
        tv.press(KEYCODE_DPAD_UP)
        assertTrue(videoIsCovered)
        pass(6_000)
        assertFalse(videoIsCovered)
    }

    @Test
    fun `the focused button on Up Next is drawn whole`() {
        // Taller than the picture beside it, so the buttons are at the very foot.
        val next =
            BaseItemDto(
                id = "n",
                name = "The Keeper’s Frequency ".repeat(9),
                type = ItemType.EPISODE,
                overview = "A long night. ".repeat(60),
            )
        state = state.copy(upNext = UpNextUi(UpNext.start(next, autoPlay = true)))
        show()
        pass(1_000)
        val play = tv.compose.onNodeWithContentDescription("Play, starts in", substring = true).fetchSemanticsNode()
        assertEquals("grown by its focus, and nothing cut off", play.size.height * 1.05f, play.boundsInRoot.height, 1f)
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
        state = state.copy(error = UiText.Raw("The connection dropped."), errorRetryable = true)
        show()
        assertFocused("Retry")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertEquals(listOf("retry", "exit"), done)
    }

    @Test
    fun `after an error is over the remote works the player again`() {
        state = state.copy(error = UiText.Raw("The connection dropped."), errorRetryable = true)
        show()
        state = state.copy(error = null)
        tv.compose.waitForIdle()
        tv.press(KEYCODE_DPAD_LEFT)
        assertEquals(listOf("skip -10000"), done)
    }

    @Test
    fun `previous and next episode are at the end of the buttons`() {
        episodes = EpisodeButtons(canPlayPrevious = true, canPlayNext = true)
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("Info")
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertFocused("Previous Episode")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Next Episode")
        pass(500)
        tv.screenshot("player-episodes")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("previous episode", "next episode"), done)
    }

    @Test
    fun `at the first episode previous is dimmed and passed over`() {
        episodes = EpisodeButtons(canPlayPrevious = false, canPlayNext = true)
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_UP)
        tv.compose.onNodeWithContentDescription("Previous Episode").assertIsNotEnabled()
        tv.press(KEYCODE_DPAD_RIGHT, times = 6)
        assertFocused("Next Episode")
        pass(500)
        tv.screenshot("player-first-episode")
    }

    @Test
    fun `after going on to the last episode the remote still works`() {
        episodes = EpisodeButtons(canPlayPrevious = true, canPlayNext = true)
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_RIGHT, times = 7)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("next episode"), done)
        episodes = EpisodeButtons()
        state = state.copy(isLoading = true)
        tv.compose.waitForIdle()
        item = item.copy(id = "last")
        state = state.copy(isLoading = false)
        episodes = EpisodeButtons(canPlayPrevious = true, canPlayNext = false)
        tv.compose.waitForIdle()
        assertFalse(controlsShow())
        done.clear()
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("toggle"), done)
        tv.press(KEYCODE_DPAD_UP)
        assertTrue(controlsShow())
        assertTrue("${tv.focusedWords()}", tv.focusedWords().isNotEmpty())
    }

    @Test
    fun `without them the buttons are as they were`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("Info")
        tv.compose.onNodeWithContentDescription("Next Episode").assertDoesNotExist()
        tv.compose.onNodeWithContentDescription("Previous Episode").assertDoesNotExist()
    }

    private val upNext =
        UpNextUi(UpNext.start(BaseItemDto(id = "n", name = "The Keeper’s Frequency", type = ItemType.EPISODE), autoPlay = true))

    @Test
    fun `on Up Next, Play plays it and no other media key reaches the finished episode`() {
        show()
        state = state.copy(upNext = upNext)
        tv.compose.waitForIdle()
        for (key in listOf(KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_REWIND, KEYCODE_MEDIA_FAST_FORWARD, KEYCODE_MEDIA_PREVIOUS)) {
            assertTrue("$key is taken", takes(key))
        }
        assertEquals(emptyList<String>(), done)
        assertTrue("Next is the one it shows", takes(KEYCODE_MEDIA_NEXT))
        assertEquals(listOf("play next"), done)
        done.clear()
        state = state.copy(upNext = upNext)
        tv.compose.waitForIdle()
        assertTrue(takes(KEYCODE_MEDIA_PLAY))
        state = state.copy(upNext = upNext)
        tv.compose.waitForIdle()
        assertTrue(takes(KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(listOf("play next", "play next"), done)
    }

    @Test
    fun `on an error, Play retries`() {
        state = state.copy(error = UiText.Raw("The connection dropped."), errorRetryable = true)
        show()
        assertTrue(takes(KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(listOf("retry"), done)
        state = state.copy(error = UiText.Raw("The connection dropped."), errorRetryable = false)
        tv.compose.waitForIdle()
        assertTrue("nothing to retry, and still not for the player underneath", takes(KEYCODE_MEDIA_PLAY))
        assertEquals(listOf("retry"), done)
    }

    /** Whether the screen handled the key; one it leaves goes to the media session. */
    private fun takes(keyCode: Int): Boolean {
        var taken = false
        tv.compose.runOnUiThread {
            taken = tv.compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            tv.compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        tv.compose.waitForIdle()
        return taken
    }

    @Test
    fun `an open menu doesn't carry on into the next episode`() {
        show()
        tv.press(KEYCODE_DPAD_UP, times = 2)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("1×")
        state = state.copy(upNext = upNext)
        tv.compose.waitForIdle()
        state = state.copy(upNext = null)
        item = item.copy(id = "n")
        tv.compose.waitForIdle()
        assertFalse(controlsShow())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("toggle", done.last())
    }

    @Test
    fun `an unfinished scrub doesn't carry on into the next episode`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 3)
        tv.release(KEYCODE_DPAD_RIGHT)
        item = item.copy(id = "n")
        tv.compose.waitForIdle()
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("toggle"), done)
    }

    @Test
    fun `an OK still held from Skip Credits doesn't press Play on Up Next`() {
        state = state.copy(skipSegment = intro)
        show()
        tv.hold(KEYCODE_DPAD_CENTER, repeats = 2)
        state = state.copy(skipSegment = null, upNext = upNext)
        tv.compose.waitForIdle()
        // The remote goes on repeating, and a button takes a repeat for a press.
        tv.compose.runOnUiThread {
            tv.compose.activity.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KEYCODE_DPAD_CENTER, 3))
        }
        tv.release(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("skip segment"), done)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("skip segment", "play next"), done)
    }

    @Test
    fun `Rewind and Fast Forward move the scrub point, not the video`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 1)
        tv.release(KEYCODE_DPAD_RIGHT)
        assertTrue(takes(KEYCODE_MEDIA_FAST_FORWARD))
        assertTrue(takes(KEYCODE_MEDIA_FAST_FORWARD))
        assertTrue(takes(KEYCODE_MEDIA_REWIND))
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_CENTER)
        val target = done.single().removePrefix("seek ").toLong()
        assertTrue("$target is ten seconds and a little past $positionMs", target - positionMs in 10_000L..30_000L)
    }

    @Test
    fun `two keys in one frame both count`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 1)
        tv.release(KEYCODE_DPAD_RIGHT)
        tv.compose.runOnUiThread {
            repeat(3) {
                tv.compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_RIGHT))
                tv.compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_RIGHT))
            }
        }
        tv.press(KEYCODE_DPAD_CENTER)
        val target = done.single().removePrefix("seek ").toLong()
        assertTrue("$target is three skips past $positionMs", target - positionMs >= 30_000L)
    }

    @Test
    fun `a pointer shows the controls, opens a menu and presses Skip Intro`() {
        show()
        tv.compose.onRoot().performMouseInput { moveTo(Offset(400f, 300f)) }
        tv.compose.waitForIdle()
        assertTrue(controlsShow())
        tv.compose.onNodeWithContentDescription("Audio").performMouseInput { click() }
        tv.compose.waitForIdle()
        tv.text("Spanish - AAC - Stereo").assertExists()
        tv.press(KEYCODE_BACK, times = 3)
        state = state.copy(skipSegment = intro)
        tv.compose.waitForIdle()
        tv.compose.onNodeWithContentDescription("Skip Intro", substring = true).performMouseInput { click() }
        tv.compose.waitForIdle()
        assertEquals(listOf("skip segment"), done)
    }

    @Test
    fun `leaving the app and Stop from the dashboard reach the player`() {
        val commands = MutableSharedFlow<RemoteCommand>(extraBufferCapacity = 4)
        tv.compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        tv.show {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                WhileOutOfSight(onLeft = { done += "left" }, onBack = { done += "back" })
                StopFromServer(commands) { done += "exit" }
            }
        }
        done.clear()
        tv.compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        tv.compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        assertEquals(listOf("left", "back"), done)
        commands.tryEmit(RemoteCommand.Stop)
        commands.tryEmit(RemoteCommand.Stop)
        tv.compose.waitForIdle()
        assertEquals("a second Stop must not close the page underneath", listOf("left", "back", "exit"), done)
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

    @Test
    fun `TalkBack says what plays and where it is, as of the last key`() {
        show()
        assertEquals(listOf("Marrow Bay Radio. S2:E4 · Dead Air After Midnight"), tv.focusedSpeech())
        assertEquals("Playing, 20 minutes 52 seconds", tv.focusedState())
        positionMs += 5_000
        state = state.copy(notice = UiText.Raw("Lowering quality for your connection"))
        pass(1_000)
        assertEquals("no counting over the film", "Playing, 20 minutes 52 seconds", tv.focusedState())
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("Paused, 20 minutes 57 seconds", tv.focusedState())
    }

    @Test
    fun `TalkBack says where a scrub has got to, and when OK skips the intro`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 5)
        tv.release(KEYCODE_DPAD_RIGHT)
        val scrubbed = tv.focusedState()
        tv.press(KEYCODE_DPAD_CENTER)
        val target = done.single().removePrefix("seek ").toLong()
        assertEquals(Formatting.spoken(target / 1_000).english(), scrubbed)

        tv.press(KEYCODE_BACK)
        state = state.copy(skipSegment = intro)
        tv.compose.waitForIdle()
        assertEquals("Skip Intro", tv.focusedState())
    }

    @Test
    fun `TalkBack says where a skip has got to, not where it was`() {
        itMoves = true
        show()
        // A frame while the key is down: Left and Right count once they are let go.
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 0)
        tv.compose.waitForIdle()
        assertEquals("Playing, 20 minutes 52 seconds", tv.focusedState())
        tv.release(KEYCODE_DPAD_RIGHT)
        tv.compose.waitForIdle()
        assertEquals("Playing, 21 minutes 2 seconds", tv.focusedState())
    }

    @Test
    fun `TalkBack says where it is once Skip Intro is no longer offered`() {
        state = state.copy(skipSegment = intro)
        show()
        assertEquals("Skip Intro", tv.focusedState())
        positionMs += 60_000
        state = state.copy(skipSegment = null)
        tv.compose.waitForIdle()
        assertEquals("Playing, 21 minutes 52 seconds", tv.focusedState())
    }

    @Test
    fun `a screen reader's click on a scrub says where that went`() {
        itMoves = true
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.hold(KEYCODE_DPAD_RIGHT, repeats = 5)
        tv.release(KEYCODE_DPAD_RIGHT)
        tv.compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).performSemanticsAction(SemanticsActions.OnClick)
        tv.compose.waitForIdle()
        assertTrue("it moved", positionMs > 21 * MINUTE_MS)
        assertEquals("Playing, ${Formatting.spoken(positionMs / 1_000).english()}", tv.focusedState())
    }

    @Test
    fun `TalkBack says that it is loading, not that it is paused`() {
        state = state.copy(isLoading = true, showPlayButton = true)
        show()
        assertEquals("Loading", tv.focusedState())
    }

    @Test
    fun `a screen reader's click pauses`() {
        show()
        val film = SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)
        tv.compose.onNode(film).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("toggle"), done)
    }

    @Test
    fun `TalkBack reads out why it can't play, and what the player says in passing`() {
        show()
        state = state.copy(notice = UiText.Raw("Lowering quality for your connection"))
        tv.compose.waitForIdle()
        assertEquals(listOf("Lowering quality for your connection"), tv.announced())
        state = state.copy(notice = null, error = UiText.Raw("This video can't be played."))
        tv.compose.waitForIdle()
        assertEquals(listOf("This video can't be played."), tv.announced())
    }

    @Test
    fun `the controls stay longer for who asked Android for more time`() {
        val patient =
            object : AccessibilityManager {
                override fun calculateRecommendedTimeoutMillis(
                    originalTimeoutMillis: Long,
                    containsIcons: Boolean,
                    containsText: Boolean,
                    containsControls: Boolean,
                ) = if (containsControls) 30_000L else originalTimeoutMillis
            }
        tv.show { CompositionLocalProvider(LocalAccessibilityManager provides patient) { Player() } }
        tv.press(KEYCODE_DPAD_CENTER)
        pass(29_000)
        assertTrue(controlsShow())
        pass(2_000)
        assertFalse(controlsShow())
    }

    @Test
    fun `a pointer shows on Skip Intro, on the player's buttons and on Up Next's`() {
        state = state.copy(skipSegment = intro)
        show()
        // The controls lift the skip button, and it keeps still from then on.
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_UP)
        assertTrue(tv.showsPointerOn(tv.compose.onNodeWithContentDescription("Skip Intro", substring = true)))
        assertTrue(tv.showsPointerOn(tv.compose.onNodeWithContentDescription("Audio")))

        val next = BaseItemDto(id = "n", name = "The Keeper’s Frequency", type = ItemType.EPISODE)
        state = state.copy(skipSegment = null, upNext = UpNextUi(UpNext.start(next, autoPlay = false)))
        pass(1_000)
        val cancel = tv.text("Cancel")
        assertTrue(tv.showsPointerOn(cancel))
        val button = cancel.fetchSemanticsNode()
        assertEquals("grown as if focused, and not only tinted", button.size.width * 1.05f, button.boundsInRoot.width, 1f)
    }
}

private val PlayAndPause = setOf(KEYCODE_MEDIA_PLAY, KEYCODE_MEDIA_PAUSE, KEYCODE_MEDIA_PLAY_PAUSE)

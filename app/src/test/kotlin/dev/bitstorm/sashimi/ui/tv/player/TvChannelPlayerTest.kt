package dev.bitstorm.sashimi.ui.tv.player

import android.app.Application
import android.content.Context
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_CHANNEL_UP
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.channels.ChannelNowPlaying
import dev.bitstorm.sashimi.core.channels.OnAir
import dev.bitstorm.sashimi.core.channels.ProgrammeLine
import dev.bitstorm.sashimi.core.channels.TunedChannel
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.ui.player.ChannelUi
import dev.bitstorm.sashimi.ui.player.PlayerUiState
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvChannelPlayerTest {
    @get:Rule
    val tv = TvComposeRule()

    private val done = mutableListOf<String>()
    private var behindMs = 0L
    private val inGuide = FocusRequester()
    private val now = Instant.now()
    private val films = VirtualChannel("one", "Late Films", 7, "Films after dark", logo = "x")

    private var state by mutableStateOf(
        PlayerUiState(
            isLoading = false,
            isChannel = true,
            title = "Marrow Bay Radio",
            subtitle = UiText.Raw("S2 E4 · Dead Air After Midnight"),
            showPlayButton = false,
            subtitleTracks = listOf(SubtitleTrack.OFF, SubtitleTrack(4, "English - SUBRIP", "eng", isExternal = false)),
        ),
    )

    private var channel by mutableStateOf<ChannelUi?>(
        ChannelUi(
            films,
            OnAir(
                title = "Marrow Bay Radio",
                detail = ProgrammeLine(2, 4, "Dead Air After Midnight"),
                isNew = true,
                start = now.minusSeconds(1_200),
                end = now.plusSeconds(1_490),
                nextTitle = "The Paper Regatta",
                nextStart = now.plusSeconds(1_490),
            ),
            showsBar = true,
        ),
    )

    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources

    private fun show() =
        tv.show {
            TvChannelPlayer(
                state = state,
                channel = channel,
                behindLiveMs = { behindMs },
                actions =
                    TvChannelActions(
                        onChannel = { done += if (it) "up" else "down" },
                        onShowBar = {
                            done += "show"
                            channel = channel?.copy(showsBar = true)
                        },
                        onHideBar = {
                            done += "hide"
                            channel = channel?.copy(showsBar = false)
                        },
                        onPlay = { done += "play" },
                        onPause = { done += "pause" },
                        onRetry = { done += "retry" },
                        onExit = { done += "exit" },
                    ),
                use24Hour = false,
                options =
                    channelOptions(
                        resources,
                        subtitles = subtitleRows(resources, state) { done += "subtitle $it" },
                        audio = audioRows(resources, state) {},
                        quality = qualityRows(resources, state) { done += "quality" },
                        viewModes = emptyList(),
                    ),
                guide = { onClose ->
                    TvButton("Guide of ${channel?.channel?.name}", onClose, Modifier.focusRequester(inGuide))
                    LaunchedEffect(Unit) { inGuide.requestFocus() }
                    BackHandler(onBack = onClose)
                },
                video = { Box(Modifier.fillMaxSize().background(Color(0xFF2E4057))) },
            )
        }

    @Test
    fun `the bar says whose picture it is, what is on, and what follows`() {
        show()
        listOf("LATE FILMS", "Films after dark", "Marrow Bay Radio", "NEW", "The Paper Regatta").forEach { tv.text(it).assertIsDisplayed() }
        tv.compose
            .onNode(
                androidx.compose.ui.test
                    .hasText("25 min left", substring = true),
                useUnmergedTree = true,
            ).assertIsDisplayed()
        tv.screenshot("channel-bar")
        val said = tv.announced()
        assertTrue("$said", said.any { "Late Films. Marrow Bay Radio." in it && it.endsWith("Next: The Paper Regatta.") })
    }

    @Test
    fun `Up and Down change the channel once a press, and OK shows and hides the bar`() {
        show()
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_CHANNEL_UP)
        tv.hold(KEYCODE_DPAD_UP)
        tv.release(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("NEXT").assertDoesNotExist()
        tv.screenshot("channel-mark")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("up", "down", "up", "up", "hide", "show"), done)
        tv.press(KEYCODE_BACK)
        assertEquals("exit", done.last())
    }

    @Test
    fun `a held OK opens the options, and what is picked there closes them`() {
        show()
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        tv.text("Quality").assertIsDisplayed()
        tv.screenshot("channel-options")
        assertEquals("Subtitles: Off", tv.focusedText())
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("the channel isn't changed from in there", listOf("subtitle 4"), done)
        tv.text("Quality").assertDoesNotExist()
        tv.press(KEYCODE_DPAD_UP)
        assertEquals("up", done.last())
        tv.hold(KEYCODE_DPAD_CENTER)
        tv.release(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertEquals("Back closes them first", "up", done.last())
    }

    @Test
    fun `Left and Right open the guide, which has the remote until it closes`() {
        show()
        for (key in listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT)) {
            tv.hold(key)
            tv.release(key)
            assertEquals("Guide of Late Films", tv.focusedText())
            tv.text("NEXT").assertDoesNotExist()
            tv.press(KEYCODE_DPAD_UP)
            tv.press(KEYCODE_BACK)
            assertEquals("neither the channel nor the player", emptyList<String>(), done)
            tv.text("NEXT").assertIsDisplayed()
        }
        tv.press(KEYCODE_DPAD_UP)
        assertEquals(listOf("up"), done)
    }

    @Test
    fun `paused, and then behind`() {
        state = state.copy(showPlayButton = true)
        behindMs = 4 * 60_000L + 5_000
        show()
        tv.text("PAUSED").assertIsDisplayed()
        assertEquals("Paused", tv.focusedState())
        tv.screenshot("channel-paused")
        tv.press(KEYCODE_MEDIA_PLAY_PAUSE)
        assertEquals(listOf("play"), done)
        state = state.copy(showPlayButton = false)
        tv.text("4 min behind live").assertIsDisplayed()
        tv.press(KEYCODE_MEDIA_PLAY)
        tv.hold(KEYCODE_MEDIA_PLAY_PAUSE)
        tv.release(KEYCODE_MEDIA_PLAY_PAUSE)
        tv.press(KEYCODE_MEDIA_PAUSE)
        assertEquals("also for a film without sound", listOf("play", "pause", "pause"), done)
    }

    @Test
    fun `a break shows what comes, and the channel can still be changed`() {
        val item = BaseItemDto(id = "e", name = "The Paper Regatta", type = ItemType.MOVIE, productionYear = 2019)
        val next = ChannelNowPlaying("e", 0.0, now.plusSeconds(90), now.plusSeconds(6_000), isBreak = true)
        channel = ChannelUi(films, upNext = TunedChannel(films, next, item, 0))
        state = state.copy(title = "The Paper Regatta", subtitle = UiText.Raw("2019"))
        show()
        tv.text("Up next on Late Films").assertIsDisplayed()
        tv.text("The Paper Regatta").assertIsDisplayed()
        tv.screenshot("channel-break")
        tv.press(KEYCODE_DPAD_UP)
        assertEquals(listOf("up"), done)
    }

    @Test
    fun `off the air has its own buttons, and the other channels are still there`() {
        channel = channel?.copy(showsBar = false)
        state = state.copy(error = UiText.Raw("This channel is off the air right now."), errorRetryable = true)
        show()
        assertEquals("Retry", tv.focusedText())
        tv.screenshot("channel-off-air")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_UP)
        assertEquals(listOf("retry", "up"), done)
        state = state.copy(error = null)
        tv.compose.waitForIdle()
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals("the remote works the channel again", "show", done.last())
    }

    @Test
    fun `a screen reader can do all of it`() {
        show()
        val node = tv.compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNode()
        assertEquals("Late Films. Marrow Bay Radio. S2 E4 · Dead Air After Midnight", tv.focusedText())
        val actions = node.config.getOrNull(SemanticsActions.CustomActions).orEmpty()
        assertEquals(listOf("Guide", "Channel up", "Channel down"), actions.map { it.label })
        tv.compose.runOnIdle { actions.single { it.label == "Channel up" }.action() }
        node.config[SemanticsActions.OnLongClick].action!!.let { tv.compose.runOnIdle { it() } }
        tv.text("Quality").assertIsDisplayed()
        assertEquals(listOf("up"), done)
    }
}

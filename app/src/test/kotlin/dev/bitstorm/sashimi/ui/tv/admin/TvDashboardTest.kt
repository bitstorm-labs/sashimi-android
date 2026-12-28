package dev.bitstorm.sashimi.ui.tv.admin

import android.app.Application
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.rememberLifecycleOwner
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.admin.ActivityLogEntryDto
import dev.bitstorm.sashimi.core.admin.AdminGate
import dev.bitstorm.sashimi.core.admin.AdminText
import dev.bitstorm.sashimi.core.admin.EncodingOptionsDto
import dev.bitstorm.sashimi.core.admin.HealthSnapshot
import dev.bitstorm.sashimi.core.admin.PlayStateDto
import dev.bitstorm.sashimi.core.admin.ScheduledTaskDto
import dev.bitstorm.sashimi.core.admin.SessionInfoDto
import dev.bitstorm.sashimi.core.admin.StorageHealth
import dev.bitstorm.sashimi.core.admin.StorageRow
import dev.bitstorm.sashimi.core.admin.SystemInfoDto
import dev.bitstorm.sashimi.core.admin.TaskResultDto
import dev.bitstorm.sashimi.core.admin.TranscodingInfoDto
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.ui.admin.AdminViewModel
import dev.bitstorm.sashimi.ui.tv.TvComposeRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast
import java.time.Instant
import java.util.concurrent.TimeUnit

/** The server's dashboard with a remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w960dp-h540dp-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvDashboardTest {
    @get:Rule
    val tv = TvComposeRule()

    private val done = mutableListOf<String>()

    private fun video(
        codec: String,
        width: Int,
        rate: Int,
        range: String? = null,
        name: String? = null,
    ) = MediaStream(
        type = "Video",
        codec = codec,
        width = width,
        height = width * 9 / 16,
        bitRate = rate,
        videoRangeType = range,
        displayTitle = name,
        realFrameRate = 24f,
    )

    private fun audio(
        codec: String,
        channels: Int,
        name: String? = null,
    ) = MediaStream(type = "Audio", codec = codec, channels = channels, displayTitle = name, isDefault = true, index = 1)

    private fun minutes(count: Double) = (count * 600_000_000).toLong()

    private fun stream(
        id: String,
        user: String,
        device: String,
        item: BaseItemDto,
        at: Double,
        client: String = "Sashimi",
        isPaused: Boolean = false,
        info: TranscodingInfoDto? = null,
        address: String = "192.168.1.9",
        takesCommands: Boolean = true,
    ) = SessionInfoDto(
        id = id,
        userName = user,
        client = client,
        applicationVersion = "0.38.0",
        deviceName = device,
        supportsRemoteControl = takesCommands,
        nowPlayingItem = item,
        playState = PlayStateDto(positionTicks = minutes(at), isPaused = isPaused, audioStreamIndex = 1),
        transcodingInfo = info,
        remoteEndPoint = address,
    )

    private fun episode(
        name: String,
        series: String,
        season: Int,
        number: Int,
        length: Double,
        vararg streams: MediaStream,
    ) = BaseItemDto(
        id = name,
        name = name,
        type = ItemType.EPISODE,
        seriesName = series,
        seriesId = series,
        parentIndexNumber = season,
        indexNumber = number,
        runTimeTicks = minutes(length),
        mediaStreams = streams.toList(),
    )

    private fun movie(
        name: String,
        year: Int,
        length: Double,
        vararg streams: MediaStream,
    ) = BaseItemDto(
        id = name,
        name = name,
        type = ItemType.MOVIE,
        productionYear = year,
        runTimeTicks = minutes(length),
        mediaStreams = streams.toList(),
    )

    private val nell =
        stream(
            "nell",
            "Nell",
            "Living Room TV",
            episode("Dead Air After Midnight", "Marrow Bay Radio", 2, 4, 52.2, video("hevc", 1920, 5_800_000), audio("eac3", 6)),
            20.9,
        )
    private val augie =
        stream(
            "augie",
            "Augie",
            "Augie's Phone",
            movie(
                "The Glass Orchard",
                2025,
                124.2,
                video("hevc", 3840, 58_000_000, "DOVI", "4K HEVC Dolby Vision"),
                audio("truehd", 8, "English - Dolby TrueHD - 7.1"),
            ),
            78.7,
            info =
                TranscodingInfoDto(
                    audioCodec = "aac",
                    videoCodec = "h264",
                    isVideoDirect = false,
                    isAudioDirect = false,
                    bitrate = 8_000_000,
                    width = 1920,
                    height = 1080,
                    audioChannels = 2,
                    framerate = 57.6f,
                    hardwareAccelerationType = "qsv",
                    transcodeReasons = listOf("ContainerBitrateExceedsLimit"),
                ),
            address = "203.0.113.9",
        )
    private val wick =
        stream(
            "wick",
            "Wick",
            "Firefox",
            episode("The Quiet Floor", "Night Desk", 1, 7, 46.0, video("h264", 1920, 8_000_000), audio("dts", 6)),
            5.5,
            client = "Jellyfin Web",
            isPaused = true,
            info =
                TranscodingInfoDto(
                    audioCodec = "aac",
                    videoCodec = "h264",
                    isVideoDirect = true,
                    isAudioDirect = false,
                    bitrate = 8_400_000,
                    audioChannels = 6,
                    framerate = 24f,
                    transcodeReasons = listOf("AudioCodecNotSupported"),
                ),
            takesCommands = false,
        )
    private val june =
        stream("june", "June", "Bedroom TV", episode("Low Water", "Kettle & Crow", 3, 2, 43.7, video("hevc", 3840, 14_800_000)), 31.0)
    private val otto =
        stream("otto", "Otto", "Otto's Tablet", movie("Salt and Thunder", 2024, 118.0, video("h264", 1920, 7_100_000)), 26.2)

    private fun ago(hours: Long) =
        Instant
            .now()
            .minusSeconds(hours * 3600 + 60)
            .toString()

    private val health =
        HealthSnapshot(
            info = SystemInfoDto("My server", "10.11.5"),
            tasks = listOf(ScheduledTaskDto("1", "Scan", "RefreshLibrary", lastExecutionResult = TaskResultDto("Completed", ago(4)))),
            activity =
                listOf(
                    ActivityLogEntryDto(1, "Nell is playing Dead Air After Midnight on Living Room TV", "VideoPlayback", date = ago(0)),
                    ActivityLogEntryDto(2, "Augie is playing The Glass Orchard", "VideoPlayback", date = ago(1)),
                    ActivityLogEntryDto(3, "Winter Atlas was added", "ItemAdded", date = ago(2)),
                    ActivityLogEntryDto(4, "Wick is online from Firefox", "SessionStarted", date = ago(3)),
                    ActivityLogEntryDto(5, "Failed login attempt", "AuthenticationFailed", date = ago(5)),
                    ActivityLogEntryDto(6, "One too many", "VideoPlayback", date = ago(6)),
                ),
            storage =
                listOf(
                    StorageRow(AdminText.Raw("Movies, Shows"), 31_900_000_000_000, 40_000_000_000_000),
                    StorageRow(StorageHealth.CACHE_LABEL, 860_000_000_000, 1_000_000_000_000),
                ),
            encoding = EncodingOptionsDto("qsv"),
        )

    private var state by mutableStateOf(TvDashboardState(listOf(nell, augie, wick), health))

    private fun show() =
        tv.show {
            TvDashboard(state, onStop = { done += "stop ${it.id}" }, onMessage = { to, text -> done += "message ${to.id} $text" })
        }

    private fun streams(vararg streams: SessionInfoDto) {
        state = state.copy(streams = streams.toList())
        tv.compose.waitForIdle()
    }

    private fun assertFocused(name: String) = assertTrue("$name should have focus, not ${tv.focusedWords()}", name in tv.focusedWords())

    @Test
    fun `the page says who is watching what, and how the server is`() {
        show()
        assertFocused("Dead Air After Midnight")
        assertFocused("Playing")
        assertFocused("Direct Play")
        assertTrue(tv.focusIsVisible())
        tv.text("My server · Jellyfin 10.11.5").assertExists()
        tv.text("2 converting").assertExists()
        tv.text("86% full").assertExists()
        tv.text("In use · 1 stream").assertExists()
        tv.text("Failed login attempt").assertExists()
        tv.text("One too many").assertDoesNotExist()
        tv.screenshot("dashboard")
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        assertFocused("The Quiet Floor")
        assertFocused("Paused")
    }

    @Test
    fun `TalkBack can go to what is only there to read, and nobody else has to`() {
        show()
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Dead Air After Midnight")
    }

    @Test
    fun `with TalkBack, Down reads out the activity and the health`() {
        tv.turnOnTalkBack()
        show()
        assertFocused("Dead Air After Midnight")
        tv.press(KEYCODE_DPAD_DOWN)
        val activity = tv.focusedSpeech()
        assertEquals("Recent activity", activity.first())
        assertTrue("$activity", "1 hour" in activity)
        assertTrue(tv.focusIsVisible())
        tv.press(KEYCODE_DPAD_RIGHT)
        val health = tv.focusedSpeech()
        assertEquals("Health", health.first())
        assertTrue("$health", health.any { it.endsWith("4 hours ago") })
        tv.screenshot("dashboard-talkback")
        tv.press(KEYCODE_DPAD_UP)
        assertFocused("Dead Air After Midnight")
    }

    @Test
    fun `more than three streams slide, and it says which one this is`() {
        streams(nell, augie, wick, june, otto)
        show()
        tv.text("1 of 5").assertExists()
        tv.press(KEYCODE_DPAD_RIGHT, times = 3)
        assertFocused("Low Water")
        assertTrue(tv.focusIsOnScreen())
        tv.text("4 of 5").assertExists()
        tv.screenshot("dashboard-many")
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Salt and Thunder")
        assertTrue(tv.focusIsOnScreen())
    }

    @Test
    fun `the focus stays when streams come and go`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        streams(augie, wick, june)
        assertFocused("The Glass Orchard")
        streams(wick, june)
        assertFocused("The Quiet Floor")
        streams(wick)
        assertFocused("The Quiet Floor")
        streams()
        assertFocused("Nobody's watching")
        assertTrue(tv.focusIsVisible())
        tv.text("Ready").assertExists()
        tv.screenshot("dashboard-empty")
        streams(otto)
        assertFocused("Salt and Thunder")
    }

    @Test
    fun `stopping always asks, and starts on Cancel`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Send a message")
        tv.text("Augie's Phone · Remote").assertExists()
        tv.text("4K HEVC Dolby Vision").assertExists()
        tv.text("Intel Quick Sync").assertExists()
        assertTrue(tv.focusIsOnScreen())
        tv.screenshot("dashboard-stream")
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Stop stream")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Cancel")
        tv.text("The Glass Orchard stops on Augie's Phone.").assertExists()
        tv.screenshot("dashboard-stop")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)
        assertFocused("Stop stream")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertEquals(emptyList<String>(), done)
        assertFocused("Stop stream")
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("stop augie"), done)
        assertFocused("The Glass Orchard")
    }

    @Test
    fun `a message is typed and sent, and an empty one isn't`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.text("To Nell on Living Room TV").assertExists()
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Send")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)
        tv.press(KEYCODE_DPAD_UP)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.compose.onNode(isFocused()).performTextReplacement("Dinner in ten minutes")
        tv.screenshot("dashboard-message")
        tv.press(KEYCODE_BACK)
        tv.press(KEYCODE_DPAD_DOWN)
        assertFocused("Send")
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("message nell Dinner in ten minutes"), done)
        assertFocused("Dead Air After Midnight")
    }

    @Test
    fun `Back from the message is to the stream, and from there to its card`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_BACK)
        assertFocused("Send a message")
        tv.press(KEYCODE_BACK)
        assertFocused("Dead Air After Midnight")
    }

    @Test
    fun `an app that takes no commands offers none, and says so`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT, times = 2)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("Close")
        tv.text("Stop stream").assertDoesNotExist()
        tv.text("Send a message").assertDoesNotExist()
        tv.text("Jellyfin Web doesn't take commands, so the stream can't be stopped or sent a message from here.").assertExists()
        tv.screenshot("dashboard-no-commands")
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("The Quiet Floor")
    }

    @Test
    fun `a stream that ends while it is asked about can't be stopped any more`() {
        show()
        tv.press(KEYCODE_DPAD_RIGHT)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        streams(nell, wick)
        assertFocused("Close")
        tv.text("This stream has ended.").assertExists()
        tv.text("Stop this stream?").assertDoesNotExist()
        // The next episode: what was asked about is over, so it isn't asked again.
        streams(nell, augie, wick)
        assertFocused("Send a message")
        tv.text("Stop this stream?").assertDoesNotExist()
        streams(nell, wick)
        tv.press(KEYCODE_DPAD_CENTER)
        assertFocused("The Quiet Floor")
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `the question about stopping goes when the next episode starts, also without a gap`() {
        show()
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_DOWN)
        tv.press(KEYCODE_DPAD_CENTER)
        tv.press(KEYCODE_DPAD_RIGHT)
        assertFocused("Stop stream")
        // Time passing is no new title.
        streams(nell.copy(playState = PlayStateDto(positionTicks = minutes(21.0))), augie, wick)
        tv.text("Stop this stream?").assertExists()
        streams(nell.copy(nowPlayingItem = june.nowPlayingItem), augie, wick)
        tv.text("Stop this stream?").assertDoesNotExist()
        // The OK that was on its way asks about the new one, and starts on Cancel.
        tv.press(KEYCODE_DPAD_CENTER)
        assertEquals(emptyList<String>(), done)
        assertFocused("Cancel")
        tv.text("Low Water stops on Living Room TV.").assertExists()
    }

    @Test
    fun `a server that can't be reached keeps the last update, or says it is trying`() {
        state = TvDashboardState(isFailing = true, isHealthFailing = true)
        show()
        assertFocused("Can't reach the server")
        tv.screenshot("dashboard-offline")
        state = TvDashboardState(listOf(nell), health)
        tv.compose.waitForIdle()
        assertFocused("Dead Air After Midnight")
        state = state.copy(isFailing = true)
        tv.compose.waitForIdle()
        assertFocused("Dead Air After Midnight")
        tv.text("Can't reach the server. Showing the last update.").assertExists()
    }

    // With the view model

    private val server = HeldServer()
    private val gate = AdminGate()
    private var closed = 0
    private var lifecycle by mutableStateOf(Lifecycle.State.RESUMED)

    private fun showForReal() {
        server.json("/Sessions", """[{"Id":"nell","UserName":"Nell","NowPlayingItem":{"Id":"1","Name":"Low Water","Type":"Movie"}}]""")
        val vm = AdminViewModel(server.client, gate, CoroutineScope(Dispatchers.Main), elsewhere = {})
        tv.show {
            val owner = rememberLifecycleOwner(lifecycle)
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { TvDashboardScreen(onClose = { closed++ }, vm) }
        }
        pass(seconds = 0)
    }

    private fun pass(seconds: Long) {
        ShadowLooper.idleMainLooper(seconds, TimeUnit.SECONDS)
        tv.compose.waitForIdle()
    }

    @Test
    fun `the server is asked only while the page is in front`() {
        showForReal()
        assertFocused("Low Water")
        val before = server.asked("GET /Sessions")
        pass(seconds = 6)
        assertEquals(before + 1, server.asked("GET /Sessions"))
        // Covered, as by signing in to another server.
        lifecycle = Lifecycle.State.STARTED
        pass(seconds = 1)
        val covered = server.requested.size
        pass(seconds = 60)
        assertEquals(covered, server.requested.size)
        lifecycle = Lifecycle.State.RESUMED
        pass(seconds = 1)
        assertTrue(server.requested.size > covered)
    }

    @Test
    fun `an admin who isn't one any more is told, and the page closes`() {
        showForReal()
        assertEquals(0, closed)
        server.fail("/Sessions", status = 403)
        pass(seconds = 6)
        assertEquals(1, closed)
        assertEquals("Your account can't manage this server any more.", ShadowToast.getTextOfLatestToast())
        assertFalse(gate.isAdmin.value)
        val asked = server.asked("GET /Sessions")
        pass(seconds = 60)
        assertEquals(asked, server.asked("GET /Sessions"))
    }
}

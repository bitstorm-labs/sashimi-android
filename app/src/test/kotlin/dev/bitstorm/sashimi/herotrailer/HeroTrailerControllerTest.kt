package dev.bitstorm.sashimi.herotrailer

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.downloads.NetworkMonitor
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.playback.CodecCapabilities
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.playback.PlaybackEngine
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.ui.player.assertKeepsASurface
import dev.bitstorm.sashimi.ui.util.haveMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * The detail-screen trailer over a visit: when it starts, which screen has it,
 * and above all that the server's encode is stopped with it. The player is
 * real; the main looper is never run, so nothing it loads (or fails to) is
 * reported back and only the controller's own decisions show.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HeroTrailerControllerTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val app: Application = ApplicationProvider.getApplicationContext()
    private var settings = AppSettings(app)
    private val themeIsPlaying = MutableStateFlow(false)
    private var activeServer = "a"

    private val lookup = "GET /Users/${StubJellyfin.USER}/Items/s1/LocalTrailers"
    private val stopEncode = "DELETE /Videos/ActiveEncodings"
    private val series = BaseItemDto(id = "s1", name = "Show", type = ItemType.SERIES)

    @Before
    fun setUp() {
        // Nothing listens there: the player must not go looking for a host.
        server.client.configure("http://127.0.0.1:1", "token", StubJellyfin.USER)
        settings.setHeroTrailers(true)
        val connectivity = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wifi = ShadowNetworkCapabilities.newInstance()
        shadowOf(wifi).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(wifi).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, wifi)

        server.json(lookup, """[{"Id":"t1","Name":"Trailer","Type":"Trailer","RunTimeTicks":1200000000}]""")
        server.json(
            "POST /Items/t1/PlaybackInfo",
            """{"PlaySessionId":"ps1","MediaSources":[{"Id":"t1","TranscodingUrl":"/videos/t1/main.m3u8"}]}""",
        )
        server.json(stopEncode, "")
    }

    private fun controller(): HeroTrailerController {
        val noDecoders =
            object : CodecCapabilities {
                override fun canDecode(mimeType: String) = false
            }
        return HeroTrailerController(
            context = app,
            client = { server.client },
            engine = { PlaybackEngine(server.client, DeviceProfileBuilder(noDecoders)) },
            activeServerId = { activeServer },
            settings = settings,
            network = NetworkMonitor(app),
            themeIsPlaying = themeIsPlaying,
            themeEnding = MutableSharedFlow(),
            appScope = rule.appScope,
        )
    }

    private fun HeroTrailerController.show(
        owner: String,
        item: BaseItemDto? = series,
    ) = screenShown(owner, item, screenServerId = null, isCompactWidth = false)

    private fun TestScope.wait(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    /** A controller whose trailer runs on the screen "page". */
    private fun TestScope.playing(): HeroTrailerController =
        controller().also {
            it.show("page")
            wait(HeroTrailerController.START_DELAY_MS)
            assertNotNull("the trailer runs", it.player.value)
        }

    @Test
    fun `flicking past a title asks the server nothing`() =
        rule.test {
            val trailers = controller()
            trailers.show("page")
            wait(HeroTrailerController.START_DELAY_MS - 1)
            trailers.screenDismissed("page")
            wait(10_000)

            assertNull(trailers.player.value)
            assertTrue(server.requested.isEmpty())
        }

    @Test
    fun `with little memory a trailer runs only for a viewer who asked for them`() =
        rule.test {
            app.haveMemory(gigabytes = 1.4)
            app
                .getSharedPreferences("sashimi_settings", Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
            settings = AppSettings(app)
            val trailers = controller()
            trailers.show("page")
            wait(HeroTrailerController.START_DELAY_MS)
            assertNull(trailers.player.value)
            assertTrue(server.requested.isEmpty())

            settings.setHeroTrailers(true)
            playing()
        }

    @Test
    fun `a trailer is decoded onto a surface before its page has one`() =
        rule.test {
            playing().player.value!!.assertKeepsASurface()
        }

    @Test
    fun `leaving the page lets go of the player and stops the server's encode`() =
        rule.test {
            val trailers = playing()
            assertEquals("page", trailers.activeOwner.value)

            trailers.screenDismissed("page")
            wait(0)

            assertNull(trailers.player.value)
            assertNull(trailers.activeOwner.value)
            assertEquals(1, server.asked(stopEncode))
        }

    @Test
    fun `a page of the same show on top takes the running trailer over`() =
        rule.test {
            val trailers = playing()
            val player = trailers.player.value

            trailers.show("episode", BaseItemDto(id = "e1", name = "Pilot", type = ItemType.EPISODE, seriesId = "s1"))
            trailers.screenHidden("page")
            wait(1_000)

            assertSame(player, trailers.player.value)
            assertEquals("episode", trailers.activeOwner.value)
            assertEquals(0, server.asked(stopEncode))
        }

    @Test
    fun `a page without a trailer on top stops the one underneath`() =
        rule.test {
            val trailers = playing()

            trailers.show("person", item = null)
            wait(0)

            assertNull(trailers.player.value)
            assertEquals(1, server.asked(stopEncode))
        }

    @Test
    fun `pressing Play during the wait means it never starts`() =
        rule.test {
            val trailers = controller()
            trailers.show("page")
            wait(1_000)
            trailers.stopForPlayback()
            wait(10_000)

            assertNull(trailers.player.value)
            assertTrue(server.requested.isEmpty())
        }

    @Test
    fun `a server switch while the encode is negotiated stops that encode and plays nothing`() =
        rule.test {
            val trailers = controller()
            trailers.show("page")
            var held = server.hold()
            wait(HeroTrailerController.START_DELAY_MS)
            // The lookup answers; the negotiation after it is held.
            val lookupAnswer = held
            held = server.hold()
            lookupAnswer.release()
            runCurrent()
            assertEquals(1, held.count)

            activeServer = "b"
            server.resume()
            held.release()
            runCurrent()

            assertNull(trailers.player.value)
            assertEquals(1, server.asked(stopEncode))
        }

    @Test
    fun `turning the setting off stops a running trailer`() =
        rule.test {
            val trailers = playing()
            settings.setHeroTrailers(false)
            wait(0)

            assertNull(trailers.player.value)
            assertEquals(1, server.asked(stopEncode))
        }

    @Test
    fun `a trailer is silent while a theme plays and stays silent after it`() =
        rule.test {
            val trailers = playing()
            assertEquals(1f, trailers.player.value!!.volume, 0f)

            themeIsPlaying.value = true
            wait(0)
            assertEquals(0f, trailers.player.value!!.volume, 0f)
            themeIsPlaying.value = false
            wait(0)
            assertEquals(0f, trailers.player.value!!.volume, 0f)
        }

    @Test
    fun `a show without a trailer is looked up once`() =
        rule.test {
            server.json(lookup, "[]")
            val trailers = controller()
            repeat(2) {
                trailers.show("page")
                wait(HeroTrailerController.START_DELAY_MS)
                trailers.screenDismissed("page")
                wait(0)
            }

            assertNull(trailers.player.value)
            assertEquals(1, server.asked(lookup))
        }
}

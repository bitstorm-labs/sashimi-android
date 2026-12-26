package dev.bitstorm.sashimi.themesong

import android.app.Application
import android.content.Context
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.themesong.ThemeTarget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * A show's theme over a visit: when it is asked for, what keeps it quiet, and
 * that it hands the audio focus back. The player is real; the main looper is
 * never run, so its loading is never reported and only the service's own
 * decisions show.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ThemeSongServiceTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val settings = AppSettings(app)
    private val audio = shadowOf(app.getSystemService(Context.AUDIO_SERVICE) as AudioManager)

    private val show = ThemeTarget(serverId = null, seriesId = "s1")
    private val otherShow = ThemeTarget(serverId = null, seriesId = "s2")
    private val lookup = "GET /Items/s1/ThemeMedia"

    @Before
    fun setUp() {
        // Nothing listens there: the player must not go looking for a host.
        server.client.configure("http://127.0.0.1:1", "token", StubJellyfin.USER)
        settings.setThemeSongsEnabled(true)
        server.json(lookup, """{"ThemeSongsResult":{"Items":[{"Id":"theme1","Name":"Theme","Type":"Audio"}]}}""")
        server.json("GET /Items/s2/ThemeMedia", """{"ThemeSongsResult":{"Items":[{"Id":"theme2","Name":"Theme","Type":"Audio"}]}}""")
    }

    private fun service() = ThemeSongService(app, { server.client }, settings, rule.appScope)

    private fun TestScope.wait(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    private fun TestScope.playing(): ThemeSongService =
        service().also {
            it.detailAppeared(show)
            wait(ThemeSongService.START_DELAY_MS)
            assertTrue("the theme plays", it.isPlaying.value)
        }

    @Test
    fun `flicking past a show asks the server nothing`() =
        rule.test {
            val themes = service()
            themes.detailAppeared(show)
            wait(ThemeSongService.START_DELAY_MS - 1)
            themes.detailDisappeared(show)
            wait(5_000)

            assertFalse(themes.isPlaying.value)
            assertTrue(server.requested.isEmpty())
        }

    @Test
    fun `leaving the show fades the theme out and hands the audio back`() =
        rule.test {
            val themes = playing()
            assertEquals(
                "never the kind of focus that stops someone's music",
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                audio.lastAudioFocusRequest.durationHint,
            )
            assertNull(audio.lastAbandonedAudioFocusRequest)

            themes.detailDisappeared(show)
            wait(ThemeSongService.FADE_SHOW_CHANGE_MS / 2)
            assertTrue("still fading", themes.isPlaying.value)
            wait(ThemeSongService.FADE_SHOW_CHANGE_MS)

            assertFalse(themes.isPlaying.value)
            assertNotNull(audio.lastAbandonedAudioFocusRequest)
        }

    @Test
    fun `an episode of the same show does not start the theme again`() =
        rule.test {
            val themes = playing()
            themes.detailAppeared(show)
            wait(2_000)
            themes.detailDisappeared(show)
            wait(2_000)

            assertTrue("one page of the show is still open", themes.isPlaying.value)
            assertEquals(1, server.asked(lookup))
        }

    @Test
    fun `opening another show plays that one's theme instead`() =
        rule.test {
            val themes = playing()
            themes.detailAppeared(otherShow)
            wait(ThemeSongService.FADE_SHOW_CHANGE_MS)
            assertFalse(themes.isPlaying.value)
            wait(ThemeSongService.START_DELAY_MS)

            assertTrue(themes.isPlaying.value)
            assertEquals(1, server.asked("GET /Items/s2/ThemeMedia"))
        }

    @Test
    fun `video starting silences the theme fast`() =
        rule.test {
            val themes = playing()
            themes.stopForPlayback()
            wait(ThemeSongService.FADE_HARD_CUT_MS)

            assertFalse(themes.isPlaying.value)
        }

    @Test
    fun `someone's own music is never interrupted, nor is a theme started without the focus`() =
        rule.test {
            audio.setIsMusicActive(true)
            val themes = service()
            themes.detailAppeared(show)
            wait(5_000)
            assertFalse(themes.isPlaying.value)
            assertTrue("not even looked up", server.requested.isEmpty())
            themes.detailDisappeared(show)
            wait(1_000)

            audio.setIsMusicActive(false)
            audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
            themes.detailAppeared(show)
            wait(5_000)
            assertFalse(themes.isPlaying.value)
        }

    @Test
    fun `a show without a theme is asked about once, a failed question again`() =
        rule.test {
            val themes = service()

            fun visit() {
                themes.detailAppeared(show)
                wait(ThemeSongService.START_DELAY_MS)
                themes.detailDisappeared(show)
                wait(1_000)
            }
            server.fail(lookup)
            visit()
            visit()
            assertEquals("a failure says nothing about the show", 2, server.asked(lookup))

            server.json(lookup, """{"ThemeSongsResult":{"Items":[]}}""")
            visit()
            visit()
            assertEquals("an empty answer is kept", 3, server.asked(lookup))
        }

    @Test
    fun `a switch during the lookup does not ask the next server for this one's theme`() =
        rule.test {
            MockWebServer().use { home ->
                MockWebServer().use { away ->
                    server.client.configure(home.url("/").toString(), "token", StubJellyfin.USER)
                    server.answer = {
                        server.client.configure(away.url("/").toString(), "other", "u2")
                        null
                    }
                    playing()
                    assertEquals("/Audio/theme1/stream.mp3", home.takeRequest(10, TimeUnit.SECONDS)?.requestUrl?.encodedPath)
                    assertEquals(0, away.requestCount)
                }
            }
        }

    @Test
    fun `turning the setting off stops the theme`() =
        rule.test {
            val themes = playing()
            settings.setThemeSongsEnabled(false)
            wait(ThemeSongService.FADE_HARD_CUT_MS)

            assertFalse(themes.isPlaying.value)
        }
}

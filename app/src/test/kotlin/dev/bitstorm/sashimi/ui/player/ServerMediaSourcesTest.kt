package dev.bitstorm.sashimi.ui.player

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import dev.bitstorm.sashimi.untilOnMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ServerMediaSourcesTest {
    @get:Rule val web = MockWebServer()

    private fun play(awaitAddress: (String) -> Unit) {
        val app = RuntimeEnvironment.getApplication()
        val player = ExoPlayer.Builder(app).setMediaSourceFactory(serverMediaSources(app, awaitAddress)).build()
        player.setMediaItem(MediaItem.fromUri(web.url("/film.mp4?X-Plex-Token=t").toString()))
        player.prepare()
        untilOnMain("an error") { player.playerError != null }
        player.release()
    }

    @Test
    fun `a film isn't fetched where the server isn't`() {
        play { throw IOException("moved") }
        assertEquals(0, web.requestCount)
    }

    @Test
    fun `and is where it is`() {
        repeat(5) { web.enqueue(MockResponse().setResponseCode(404)) }
        val asked = CopyOnWriteArrayList<String>()
        play { asked += it }
        assertTrue(web.requestCount > 0)
        assertTrue(asked.first().endsWith("/film.mp4?X-Plex-Token=t"))
    }
}

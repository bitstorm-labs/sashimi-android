package dev.bitstorm.sashimi.ui.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.toBitmap
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Coil 3 ships no network fetcher of its own: without coil-network-okhttp on the
 * classpath every http(s) poster fails silently. These pin the default
 * ImageLoader (the one AsyncImage uses) to fetching over the network with the
 * trickplay request's auth header, and to still reading downloaded artwork files.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CoilImageLoadingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun `default loader fetches http images and sends the trickplay auth header`() =
        runBlocking {
            server.enqueue(MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(PNG_1X1)))
            val url = server.url("/Videos/item/Trickplay/320/0.jpg").toString()

            val result = ImageLoader(context).execute(trickplaySheetRequest(context, url, "MediaBrowser Token=\"t\""))

            val recorded = server.takeRequest(5, TimeUnit.SECONDS)
            assertNotNull("the image request never reached the server", recorded)
            assertEquals("MediaBrowser Token=\"t\"", recorded!!.getHeader(JellyfinClient.AUTHORIZATION_HEADER))
            assertTrue("expected a decoded image, got $result", result is SuccessResult)
            // The same conversion TrickplayPreview and WrappedPosterPalette use.
            val bitmap = result.image?.toBitmap()
            assertEquals(1, bitmap?.width)
            assertEquals(1, bitmap?.height)
        }

    @Test
    fun `default loader still reads downloaded artwork files`() {
        val loader = ImageLoader(context)
        val options = Options(context)
        val file = File(context.filesDir, "poster.jpg").apply { writeBytes(PNG_1X1) }

        val mapped = loader.components.map(file, options)

        assertNotNull("no fetcher for a local artwork file", loader.components.newFetcher(mapped, options, loader))
    }

    private companion object {
        val PNG_1X1: ByteArray =
            Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==",
            )
    }
}

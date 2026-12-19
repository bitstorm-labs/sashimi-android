package dev.bitstorm.sashimi.core.network

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The app's own subtitle fetch is authorized by header; the token isn't copied into the URL too. */
class SubtitleFetchAuthTest {
    @Test
    fun `the subtitle fetch carries the token in the header, not the URL`() =
        runBlocking {
            val seen = mutableListOf<Request>()
            val http =
                OkHttpClient
                    .Builder()
                    .addInterceptor(
                        Interceptor { chain ->
                            seen += chain.request()
                            Response
                                .Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("ok")
                                .body("WEBVTT\n".toResponseBody("text/vtt".toMediaType()))
                                .build()
                        },
                    ).build()
            val client =
                JellyfinClient(deviceId = "test", httpClient = http).also {
                    it.configure(serverUrl = "https://jf.example", accessToken = "secret-token", userId = "u1")
                }

            assertNotNull(client.fetchSubtitleVtt("abc", 3, "src"))

            val request = seen.single()
            assertNull(request.url.queryParameter("api_key"))
            assertTrue(request.url.toString().contains("/Videos/abc/abc/Subtitles/3/Stream.vtt"))
            assertEquals("src", request.url.queryParameter("MediaSourceId"))
            assertTrue(request.header(JellyfinClient.AUTHORIZATION_HEADER).orEmpty().contains("secret-token"))
        }

    @Test
    fun `the player's subtitle URL still carries the token, for its own server only`() {
        val client =
            JellyfinClient(deviceId = "test").also {
                it.configure(serverUrl = "https://jf.example", accessToken = "secret-token", userId = "u1")
            }
        val url = client.subtitleStreamUrl("abc", 3, "src")!!
        assertTrue(url.startsWith("https://jf.example/"))
        assertTrue(url.contains("api_key=secret-token"))
    }
}

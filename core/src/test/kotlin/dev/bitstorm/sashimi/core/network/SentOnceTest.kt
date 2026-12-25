package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.edit.ArtworkKind
import dev.bitstorm.sashimi.core.edit.ItemArtwork
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A connection from before breaks once the server has the request: it may have been done. */
class SentOnceTest {
    @get:Rule val server = MockWebServer()

    private val changes = mutableListOf<String>()

    private fun sent(change: suspend (JellyfinClient) -> Unit): List<String> {
        changes.clear()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.method == "GET") return MockResponse().setBody("[]")
                    synchronized(changes) { changes += "${request.method} on request ${request.sequenceNumber} of its connection" }
                    return MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
                }
            }
        val client = JellyfinClient(deviceId = "device")
        client.configure(serverUrl = server.url("/").toString(), accessToken = "token", userId = "ann")
        val result =
            runBlocking {
                client.getArtwork("f")
                runCatchingCancellable { change(client) }
            }
        assertEquals(JellyfinError.NetworkError::class, result.exceptionOrNull()?.let { it::class })
        return synchronized(changes) { changes.toList() }
    }

    @Test
    fun `a picture is deleted once`() {
        val sent = sent { it.deleteArtwork("f", ItemArtwork("Backdrop", 0, "one")) }
        assertEquals(listOf("DELETE on request 1 of its connection"), sent)
    }

    @Test
    fun `a backdrop is added once`() {
        val sent = sent { it.useArtwork("f", ArtworkKind.BACKDROP, "https://pictures.test/a.jpg") }
        assertEquals(listOf("POST on request 1 of its connection"), sent)
    }
}

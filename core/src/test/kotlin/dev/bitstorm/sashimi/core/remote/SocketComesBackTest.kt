package dev.bitstorm.sashimi.core.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.TimeUnit

/** The server closes the socket of a session it ended, over a real connection. */
class SocketComesBackTest {
    private val server = MockWebServer()
    private val http = OkHttpClient()
    private val scope = CoroutineScope(Dispatchers.IO)

    @After
    fun tearDown() {
        // The sockets first, or the server waits for them.
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        server.shutdown()
        http.dispatcher.executorService.shutdown()
    }

    private open class ServerEnd : WebSocketListener() {
        /** As a real server does: the client waits for it. */
        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            webSocket.close(1000, null)
        }
    }

    @Test
    fun `a socket the server closes comes back, as whoever is signed in by then`() =
        runBlocking {
            var token = "old"
            server.enqueue(
                MockResponse().withWebSocketUpgrade(
                    object : ServerEnd() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) {
                            token = "new"
                            webSocket.close(1000, null)
                        }
                    },
                ),
            )
            server.enqueue(MockResponse().withWebSocketUpgrade(ServerEnd()))
            server.start()
            val connection =
                RemoteControlConnection(
                    connector = OkHttpRemoteSocketConnector(http),
                    resolveTarget = { RemoteTarget(server.url("/socket").toString(), "Token=\"$token\"") },
                    registerCapabilities = {},
                    backoff = ReconnectBackoff(jitter = { 0.0 }),
                )
            scope.launch { connection.run(MutableStateFlow(RemoteSessionKey("s1", "u1"))) }

            val seen = List(2) { server.takeRequest(10, TimeUnit.SECONDS)?.getHeader("Authorization") }
            assertEquals(listOf("Token=\"old\"", "Token=\"new\""), seen)
            withTimeout(10_000) { connection.state.first { it == RemoteControlConnection.State.CONNECTED } }
            Unit
        }
}

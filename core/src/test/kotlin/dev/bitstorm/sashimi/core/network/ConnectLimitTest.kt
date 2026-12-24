package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.util.appCoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory
import kotlin.time.Duration.Companion.seconds

/** How long a page waits for a server that is off, slow, or back again. No real time passes: the sockets only say how long they'd take. */
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectLimitTest {
    /** What a connection does. */
    private enum class Line {
        /** Nobody there: the time to connect runs out. */
        DEAD,

        /** Refused at once: the server is there, and isn't running yet. */
        REFUSED,

        /** Connects at once, and answers after 20 seconds. */
        SLOW,

        /** Connects, and nothing ever comes. */
        SILENT,
    }

    /** One for each connection; the last goes on. */
    private var lines = listOf(Line.DEAD)
    private var connections = 0

    /** When set, IPv4 addresses do this, whatever [lines] says. */
    private var onIpv4: Line? = null
    private var waitedMs = 0L

    /** When set, whoever has 30 seconds to connect uses them all: until this opens. */
    private var backgroundWaits: CountDownLatch? = null
    private val waitingInBackground = CountDownLatch(OKHTTP_LINE)

    private inner class Wire(
        private var line: Line,
    ) : Socket() {
        private var readTimeoutMs = 0
        private var isUp = false

        override fun connect(
            endpoint: SocketAddress,
            timeout: Int,
        ) {
            backgroundWaits?.takeIf { timeout == BACKGROUND_CONNECT_MS }?.let {
                waitingInBackground.countDown()
                it.await()
                throw SocketTimeoutException("after $timeout ms")
            }
            if ((endpoint as InetSocketAddress).address is Inet4Address) onIpv4?.let { line = it }
            if (line == Line.DEAD) runsOut(timeout)
            if (line == Line.REFUSED) throw ConnectException("refused")
            isUp = true
        }

        private fun runsOut(timeoutMs: Int): Nothing {
            check(timeoutMs > 0) { "would wait for ever" }
            waitedMs += timeoutMs
            throw SocketTimeoutException("after $timeoutMs ms")
        }

        override fun isConnected() = isUp

        override fun setSoTimeout(timeout: Int) {
            readTimeoutMs = timeout
        }

        override fun getSoTimeout() = readTimeoutMs

        override fun getOutputStream() = ByteArrayOutputStream()

        override fun getInputStream(): InputStream =
            object : InputStream() {
                private val body = """{"Id":"x","Name":"n","Type":"Movie"}"""
                private val answer =
                    ByteArrayInputStream(
                        "HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray(),
                    )
                private var hasAnswered = false

                override fun read(): Int = error("read in blocks")

                override fun read(
                    into: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    if (!hasAnswered) {
                        if (line == Line.SILENT || readTimeoutMs < ANSWERS_AFTER_MS) runsOut(readTimeoutMs)
                        waitedMs += ANSWERS_AFTER_MS
                        hasAnswered = true
                    }
                    return answer.read(into, offset, length)
                }
            }
    }

    private val client =
        JellyfinClient(
            deviceId = "test",
            httpClient =
                OkHttpClient
                    .Builder()
                    .connectTimeout(30, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .socketFactory(
                        object : SocketFactory() {
                            override fun createSocket(): Socket = Wire(lines.getOrElse(connections++) { lines.last() })

                            override fun createSocket(
                                host: String,
                                port: Int,
                            ) = error("not used")

                            override fun createSocket(
                                host: String,
                                port: Int,
                                localHost: InetAddress,
                                localPort: Int,
                            ) = error("not used")

                            override fun createSocket(
                                host: InetAddress,
                                port: Int,
                            ) = error("not used")

                            override fun createSocket(
                                address: InetAddress,
                                port: Int,
                                localAddress: InetAddress,
                                localPort: Int,
                            ) = error("not used")
                        },
                    ).dns { listOf(InetAddress.getByName("2001:db8::1"), InetAddress.getByName("192.0.2.1")) }
                    .build(),
        ).also { it.configure("http://192.0.2.1:8096", "token", "u1") }

    /** On the wire, and between the tries. */
    private val TestScope.seconds get() = (waitedMs + currentTime) / 1000

    private suspend fun open(): Any = runCatching { client.getItem("x").id }.getOrElse { it }

    @Test
    fun `a page gives up on a server that never accepts after two tries of ten seconds`() =
        runTest {
            assertTrue(open() is JellyfinError.NetworkError)
            assertEquals(2, connections)
            assertEquals(21, seconds)
        }

    @Test
    fun `a server that accepts and answers after twenty seconds isn't cut off`() =
        runTest {
            lines = listOf(Line.SLOW)
            assertEquals("x", open())
            assertEquals(1, connections)
            assertEquals(20, seconds)
        }

    @Test
    fun `a server that is back at the second try opens the page`() =
        runTest {
            lines = listOf(Line.DEAD, Line.SLOW)
            assertEquals("x", open())
            assertEquals(2, connections)
            assertEquals(31, seconds)
        }

    @Test
    fun `a server that is still starting, and back after three seconds, opens the page`() =
        runTest {
            lines = listOf(Line.REFUSED, Line.REFUSED, Line.SLOW)
            assertEquals("x", open())
            assertEquals(3 + 20, seconds)
        }

    @Test
    fun `refused at every try ends after seven seconds, as before`() =
        runTest {
            lines = listOf(Line.REFUSED)
            assertTrue(open() is JellyfinError.NetworkError)
            assertEquals(4, connections)
            assertEquals(1 + 2 + 4, seconds)
        }

    @Test
    fun `no mix of refusals and silence takes longer than two tries of ten seconds`() =
        runTest {
            val ends =
                (0 until 16).map { mix ->
                    lines = List(4) { if (mix shr it and 1 == 0) Line.REFUSED else Line.DEAD }
                    connections = 0
                    waitedMs = 0
                    val began = currentTime
                    assertTrue(open() is JellyfinError.NetworkError)
                    lines.map { it.name.first() }.joinToString("") to (waitedMs + currentTime - began) / 1000
                }
            assertEquals(emptyList<Any>(), ends.filter { it.second > 21 })
        }

    @Test
    fun `a name with one address that refuses and one that is silent takes no longer`() =
        runTest {
            lines = listOf(Line.REFUSED)
            onIpv4 = Line.DEAD
            client.configure("http://media.test:8096", "token", "u1")
            assertTrue(open() is JellyfinError.NetworkError)
            assertEquals("both addresses, twice: connections and seconds", 4 to 21L, connections to seconds)
        }

    @Test
    fun `a server that did accept keeps its tries, whatever came before or comes after`() =
        runTest {
            for (mix in listOf(listOf(Line.SILENT, Line.REFUSED, Line.SLOW), listOf(Line.DEAD, Line.SILENT, Line.SLOW))) {
                lines = mix
                connections = 0
                assertEquals("$mix", "x", open())
            }
        }

    @Test
    fun `a server that accepts and says nothing keeps its four tries`() =
        runTest {
            lines = listOf(Line.SILENT)
            assertTrue(open() is JellyfinError.NetworkError)
            assertEquals(4, connections)
            assertEquals(4 * 30 + 1 + 2 + 4, seconds)
        }

    @Test
    fun `playback, downloads and background work keep trying as long as before`() =
        runTest {
            assertTrue(withContext(KeepsTrying) { open() } is JellyfinError.NetworkError)
            assertEquals(4, connections)
            assertEquals(4 * 30 + 1 + 2 + 4, seconds)
            assertTrue("what outlives any page", KeepsTrying.isIn(appCoroutineScope().coroutineContext))
        }

    @Test
    fun `a page doesn't wait in line behind background work`() =
        runTest(timeout = 20.seconds) {
            val untilTheEnd = CountDownLatch(1).also { backgroundWaits = it }
            val background = List(OKHTTP_LINE) { launch(KeepsTrying) { open() } }
            runCurrent()
            assertTrue("as many as go out at a time", waitingInBackground.await(10, TimeUnit.SECONDS))
            try {
                assertTrue(open() is JellyfinError.NetworkError)
                assertEquals("its own two tries", 21, seconds)
            } finally {
                background.forEach { it.cancel() }
                untilTheEnd.countDown()
            }
        }

    @Test
    fun `a removal isn't a page, and keeps its tries`() =
        runTest {
            assertTrue(runCatching { client.removeFavorite("x") }.exceptionOrNull() is JellyfinError.NetworkError)
            assertEquals(4, connections)
        }

    private companion object {
        const val ANSWERS_AFTER_MS = 20_000
        const val BACKGROUND_CONNECT_MS = 30_000

        /** How many requests OkHttp sends to one server at a time. */
        const val OKHTTP_LINE = 5
    }
}

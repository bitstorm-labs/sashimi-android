package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.util.appCoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
import java.util.Collections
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

        /** Answers at once and stays open for the next request, until [hasGoneSilent]. */
        KEPT,
    }

    /** One for each connection; the last goes on. */
    private var lines = listOf(Line.DEAD)
    private var connections = 0

    /** When set, IPv4 addresses do this, whatever [lines] says. */
    private var onIpv4: Line? = null
    private var waitedMs = 0L

    /** When set, connections wait for this to open, until [backgroundIsOut]. */
    private var backgroundWaits: CountDownLatch? = null

    @Volatile private var backgroundIsOut = false
    private val waitingInBackground = CountDownLatch(OKHTTP_LINE)

    @Volatile private var hasGoneSilent = false

    /** Opens once as many [Line.KEPT] requests are out as the test wants at the same time. */
    private var allAreOut = CountDownLatch(0)

    /** When set, an answer to a POST waits for it. */
    private var changeIsAnswered = CountDownLatch(0)

    @Volatile private var changeRunsOut = false
    private val changeIsOut = CountDownLatch(1)

    /** The first line of every request on a [Line.KEPT] connection. */
    private val sent = Collections.synchronizedList(mutableListOf<String>())

    /** Requests at the same time connect on threads of their own. */
    @Synchronized
    private fun nextWire() = Wire(lines.getOrElse(connections++) { lines.last() })

    @Synchronized
    private fun waited(ms: Int) {
        waitedMs += ms
    }

    private inner class Wire(
        private var line: Line,
    ) : Socket() {
        private var readTimeoutMs = 0
        private var isUp = false

        override fun connect(
            endpoint: SocketAddress,
            timeout: Int,
        ) {
            backgroundWaits?.takeIf { !backgroundIsOut }?.let {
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
            waited(timeoutMs)
            throw SocketTimeoutException("after $timeoutMs ms")
        }

        override fun isConnected() = isUp

        override fun setSoTimeout(timeout: Int) {
            readTimeoutMs = timeout
        }

        override fun getSoTimeout() = readTimeoutMs

        override fun getOutputStream() = if (line == Line.KEPT) kept.requests else ByteArrayOutputStream()

        override fun getInputStream(): InputStream = if (line == Line.KEPT) kept.answers else oneAnswer()

        private val kept by lazy { Kept() }

        private inner class Kept {
            private var isChange = false
            private var answer = ByteArrayInputStream(ByteArray(0))

            val requests =
                object : ByteArrayOutputStream() {
                    override fun flush() {
                        val request = toString()
                        reset()
                        if (request.isEmpty()) return
                        sent += request.lineSequence().first().substringBeforeLast(" ")
                        isChange = request.startsWith("POST")
                        val body = """{"Id":"x","Name":"n","Type":"Movie"}"""
                        answer = ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                        allAreOut.countDown()
                        if (isChange) changeIsOut.countDown()
                    }
                }

            val answers =
                object : InputStream() {
                    override fun read(): Int = error("read in blocks")

                    override fun read(
                        into: ByteArray,
                        offset: Int,
                        length: Int,
                    ): Int {
                        if (answer.available() == 0) throw SocketTimeoutException("nothing was asked")
                        if (if (isChange) changeRunsOut else hasGoneSilent) runsOut(readTimeoutMs)
                        if (isChange) changeIsAnswered.await()
                        allAreOut.await()
                        return answer.read(into, offset, length)
                    }
                }
        }

        private fun oneAnswer(): InputStream =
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
                        waited(ANSWERS_AFTER_MS)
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
                            override fun createSocket(): Socket = nextWire()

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
        ).also { it.configure(SERVER, "token", "u1") }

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

    /** Runs [body] while as much background work as goes out at a time waits for a connection. */
    private fun behindBackgroundWork(body: suspend TestScope.() -> Unit) =
        runTest(timeout = 20.seconds) {
            val untilTheEnd = CountDownLatch(1).also { backgroundWaits = it }
            val background = List(OKHTTP_LINE) { launch(KeepsTrying) { open() } }
            runCurrent()
            try {
                assertTrue("as many as go out at a time", waitingInBackground.await(10, TimeUnit.SECONDS))
                backgroundIsOut = true
                body()
            } finally {
                background.forEach { it.cancel() }
                untilTheEnd.countDown()
            }
        }

    @Test
    fun `a page doesn't wait in line behind background work`() =
        behindBackgroundWork {
            assertTrue(open() is JellyfinError.NetworkError)
            assertEquals("its own two tries", 21, seconds)
        }

    @Test
    fun `nor does any step of signing in`() =
        behindBackgroundWork {
            lines = listOf(Line.REFUSED)
            val steps =
                listOf<Pair<String, suspend () -> Any?>>(
                    "the server check" to { client.getPublicSystemInfo() },
                    "the server check of Add Server" to { client.forProbe(SERVER).getPublicSystemInfo() },
                    "a password" to { client.authenticate("maple", "made-up") },
                    "whether there are codes" to { client.isQuickConnectEnabled() },
                    "a new code" to { client.initiateQuickConnect() },
                    "whether it was approved" to { client.quickConnectState("made-up") },
                    "signing in with it" to { client.authenticateWithQuickConnect("made-up") },
                    "approving a code for a TV" to { client.authorizeQuickConnect("000000") },
                )
            for ((step, ask) in steps) {
                val before = connections
                runCatching { ask() }
                assertEquals("$step went out", true, connections > before)
            }
        }

    /** Leaves [count] connections open behind it, as a page with several requests does. */
    private suspend fun TestScope.leaveOpen(count: Int) {
        lines = List(count) { Line.KEPT } + Line.DEAD
        allAreOut = CountDownLatch(count)
        List(count) { async { open() } }.awaitAll().forEach { assertEquals("x", it) }
        assertEquals(count, connections)
    }

    @Test
    fun `when an old connection gives no answer, the next try is a new one`() =
        runTest {
            leaveOpen(3)
            hasGoneSilent = true
            val began = currentTime
            assertTrue(open() is JellyfinError.NetworkError)
            assertEquals("one new connection", 3 + 1, connections)
            assertEquals("the old one's time, then ten seconds", 30 + 1 + 10L, (waitedMs + currentTime - began) / 1000)
        }

    @Test
    fun `a server that only lost the old connections opens the page at the second try`() =
        runTest {
            leaveOpen(3)
            hasGoneSilent = true
            lines = List(3) { Line.KEPT } + Line.SLOW
            assertEquals("x", open())
            assertEquals(4, connections)
        }

    @Test
    fun `a change on its way is left alone when old connections are dropped, and is sent once`() =
        runTest(timeout = 20.seconds) {
            leaveOpen(3)
            changeIsAnswered = CountDownLatch(1)
            val change = async { runCatching { client.markPlayed("x") } }
            runCurrent()
            assertTrue(changeIsOut.await(10, TimeUnit.SECONDS))
            hasGoneSilent = true
            assertTrue(open() is JellyfinError.NetworkError)
            assertEquals("the page dropped the idle ones", 4, connections)
            changeIsAnswered.countDown()
            assertEquals(null, change.await().exceptionOrNull())
            assertEquals(sent.toString(), 1, sent.count { it.startsWith("POST") })
        }

    @Test
    fun `a change that gets no answer on an old connection isn't sent again`() =
        runTest {
            leaveOpen(3)
            changeRunsOut = true
            assertTrue(runCatching { client.markPlayed("x") }.exceptionOrNull() is JellyfinError.NetworkError)
            assertEquals(sent.toString(), 1, sent.count { it.startsWith("POST") })
            assertEquals("nor on a new one", 3, connections)
        }

    @Test
    fun `a removal isn't a page, and keeps its tries`() =
        runTest {
            assertTrue(runCatching { client.removeFavorite("x") }.exceptionOrNull() is JellyfinError.NetworkError)
            assertEquals(4, connections)
        }

    private companion object {
        const val ANSWERS_AFTER_MS = 20_000
        const val SERVER = "http://192.0.2.1:8096"

        /** How many requests OkHttp sends to one server at a time. */
        const val OKHTTP_LINE = 5
    }
}

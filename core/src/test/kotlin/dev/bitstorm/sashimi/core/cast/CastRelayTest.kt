package dev.bitstorm.sashimi.core.cast

import dev.bitstorm.sashimi.core.server.LocalNetwork
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class CastRelayTest {
    private val upstream = OkHttpClient()
    private val here = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    private val network = LocalNetwork(here as Inet4Address, 8, open = { error("Not for this") })
    private val piece = ByteArray(200_000) { (it % 251).toByte() }

    /** What the server says, by path. */
    private val answers = mutableMapOf<String, (RecordedRequest) -> MockResponse>()
    private val server =
        MockWebServer().apply {
            dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse =
                        answers[request.requestUrl!!.encodedPath]?.invoke(request) ?: MockResponse().setResponseCode(404)
                }
            start(here, 0)
        }

    /** Another one, that nobody is to be sent to. */
    private val elsewhere = MockWebServer().apply { start(here, 0) }
    private val tv = OkHttpClient.Builder().readTimeout(10, TimeUnit.SECONDS).build()
    private var relay = start()

    init {
        text("/v/master.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nmain.m3u8?$TOKEN\n")
        text("/v/main.m3u8", "#EXTM3U\n#EXTINF:6,\nseg/0.ts?$TOKEN\n#EXTINF:6,\nseg/1.ts?$TOKEN\n#EXT-X-ENDLIST\n")
        answers["/v/seg/0.ts"] = { bytes(piece).setHeader("Content-Type", "video/mp2t").setHeader("Server", "Media 1.2 $TOKEN") }
    }

    @After
    fun tearDown() {
        relay.close()
        server.shutdown()
        elsewhere.shutdown()
    }

    private fun start(
        tv: InetAddress = here,
        limits: CastRelay.Limits = CastRelay.Limits(),
    ) = CastRelay.start(tv, listOf(network), { upstream }, limits)!!

    private fun text(
        path: String,
        body: String,
    ) {
        answers[path] = { MockResponse().setBody(body).setHeader("Content-Type", "application/x-mpegURL") }
    }

    private fun bytes(content: ByteArray) = MockResponse().setBody(Buffer().write(content))

    private fun source(
        path: String = "/v/master.m3u8?$TOKEN",
        awaitAddress: (String) -> Unit = {},
    ) = CastSource(server.url(path).toString(), awaitAddress)

    private fun ask(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
    ): Response =
        tv
            .newCall(
                Request
                    .Builder()
                    .url(url)
                    .method(method, null)
                    .apply { headers.forEach { (name, value) -> header(name, value) } }
                    .build(),
            ).execute()

    private fun body(url: String): String = ask(url).use { it.body.string() }

    /** The last address in the playlist at [url]. */
    private fun last(url: String): String =
        url.substringBeforeLast('/') + "/" + body(url).lines().last { it.isNotEmpty() && !it.startsWith("#") }

    private fun first(url: String): String =
        url.substringBeforeLast('/') + "/" + body(url).lines().first { it.isNotEmpty() && !it.startsWith("#") }

    /** Sends [request] as it is, and reads until the relay closes. */
    private fun raw(
        request: String,
        url: String,
    ): String =
        Socket(here, port(url)).use { socket ->
            socket.soTimeout = 10_000
            socket.getOutputStream().write(request.encodeToByteArray())
            socket.shutdownOutput()
            socket.getInputStream().readBytes().decodeToString()
        }

    private fun port(url: String) = url.substringAfter("127.0.0.1:").substringBefore('/').toInt()

    @Test
    fun `the TV plays through the phone and never learns of the server or the sign-in`() {
        val start = relay.serve(source())!!
        val seen = StringBuilder(start)

        fun follow(url: String): Response = ask(url).also { seen.append(it.headers) }
        val variant = follow(start).use { it.body.string() }.also(seen::append).lines()[2]
        val pieces = follow(start.replaceAfterLast('/', variant)).use { it.body.string() }.also(seen::append).lines()
        follow(start.replaceAfterLast('/', pieces[2])).use {
            assertEquals("video/mp2t", it.header("Content-Type"))
            assertEquals("*", it.header("Access-Control-Allow-Origin"))
            assertTrue(piece.contentEquals(it.body.bytes()))
        }
        // The piece that isn't there.
        follow(start.replaceAfterLast('/', pieces[4])).use { assertEquals(404, it.code) }

        for (secret in listOf(TOKEN, "secret", ":${server.port}", "seg", "Media 1.2", "master")) assertFalse(secret, secret in seen)
        repeat(4) { assertTrue(server.takeRequest().path!!.endsWith(TOKEN)) }
    }

    @Test
    fun `a playlist asked for again names the same pieces the same`() {
        val main = last(relay.serve(source())!!)
        assertEquals(body(main), body(main))
    }

    @Test
    fun `a part of a piece is passed on as a part`() {
        val asked = mutableListOf<RecordedRequest>()
        answers["/v/seg/0.ts"] = { request ->
            asked += request
            bytes(piece.copyOfRange(100, 200)).setResponseCode(206).setHeader("Content-Range", "bytes 100-199/200000")
        }
        ask(first(last(relay.serve(source())!!)), headers = mapOf("Range" to "bytes=100-199")).use {
            assertEquals(206, it.code)
            assertEquals("bytes 100-199/200000", it.header("Content-Range"))
            assertEquals("bytes", it.header("Accept-Ranges"))
            assertTrue(piece.copyOfRange(100, 200).contentEquals(it.body.bytes()))
        }
        assertEquals("bytes=100-199", asked.last().getHeader("Range"))
        assertEquals(listOf("identity"), asked.map { it.getHeader("Accept-Encoding") }.distinct())
    }

    @Test
    fun `an answer without a length arrives whole`() {
        answers["/v/seg/0.ts"] = { MockResponse().setChunkedBody(Buffer().write(piece), 7_000) }
        val url = first(last(relay.serve(source())!!))
        ask(url).use { assertTrue(piece.contentEquals(it.body.bytes())) }
        val old = raw("GET ${url.substringAfter(port(url).toString())} HTTP/1.0\r\n\r\n", url)
        assertFalse("chunked" in old)
        assertTrue("Connection: close" in old)
    }

    @Test
    fun `half a piece is not passed off as a whole one`() {
        answers["/v/seg/0.ts"] = { bytes(piece).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) }
        val whole = first(last(relay.serve(source())!!))
        ask(whole).use { assertThrows(IOException::class.java) { it.body.bytes() } }

        answers["/v/seg/0.ts"] = {
            MockResponse().setChunkedBody(Buffer().write(piece), 7_000).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        }
        ask(whole).use { assertThrows(IOException::class.java) { it.body.bytes() } }
    }

    @Test
    fun `only the TV is answered`() {
        relay.close()
        relay = start(tv = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 9)))
        val url = relay.serve(source())!!
        assertThrows(IOException::class.java) { body(url) }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `it listens at the address on the TV's network and nowhere else`() {
        assertTrue(relay.serve(source())!!.startsWith("http://127.0.0.1:"))
        val home = LocalNetwork(InetAddress.getByName("192.168.5.7") as Inet4Address, 24, open = { error("Not for this") })
        assertNull(CastRelay.start(here, listOf(home), { upstream }))
        assertNull(CastRelay.start(here, emptyList(), { upstream }))
        // The home network's address isn't this machine's, so to try it is to fail: it doesn't fall back to all of them.
        assertThrows(
            IOException::class.java,
        ) { CastRelay.start(InetAddress.getByName("192.168.5.20"), listOf(network, home), { upstream }) }
    }

    @Test
    fun `only what the playlists named can be asked for`() {
        val url = relay.serve(source())!!
        val key = url.split('/')[3]
        val base = url.substringBefore("/$key")
        for (path in listOf(
            "/",
            "/$key",
            "/$key/",
            "/$key/1.m3u8",
            "/$key/99999.ts",
            "/$key/999999999999.ts",
            "/$key/-1.ts",
            "/$key/0.m3u8?x=1",
            "/$key/../$key/0.m3u8",
            "/$key/%30.m3u8",
            "//$key/0.m3u8",
            "/$key/0.m3u8/",
            "/$key/v/master.m3u8",
            "/$key/${elsewhere.url("/")}",
            elsewhere.url("/x").toString(),
            "/${"A".repeat(43)}/0.m3u8",
            "/${key.dropLast(1)}/0.m3u8",
        )) {
            val answer = raw("GET $path HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n", url)
            assertTrue("$path: $answer", answer.startsWith("HTTP/1.1 404 Not Found\r\n"))
            assertTrue(answer.endsWith("\r\n\r\n"))
        }
        assertEquals(0, server.requestCount)
        assertEquals(0, elsewhere.requestCount)
        assertEquals(200, ask("$base/$key/0.m3u8").use { it.code })
    }

    @Test
    fun `a playlist that leads to another server is refused whole`() {
        for (other in listOf(
            elsewhere.url("/x.m3u8").toString(),
            server.url("/x").toString().replace("http:", "https:"),
            "//other.example:${server.port}/x",
        )) {
            text("/v/master.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n$other\n")
            ask(relay.serve(source())!!).use {
                assertEquals(502, it.code)
                assertEquals("", it.body.string())
            }
        }
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun `a redirect is followed on the server only`() {
        answers["/v/old.m3u8"] = { MockResponse().setResponseCode(302).setHeader("Location", "/v/master.m3u8?$TOKEN") }
        assertTrue(body(relay.serve(source("/v/old.m3u8"))!!).startsWith("#EXTM3U"))

        answers["/v/old.m3u8"] = { MockResponse().setResponseCode(302).setHeader("Location", elsewhere.url("/x?$TOKEN").toString()) }
        ask(relay.serve(source("/v/old.m3u8"))!!).use {
            assertEquals(502, it.code)
            assertNull(it.header("Location"))
        }
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun `trouble with the server is told without its words`() {
        for ((status, told) in mapOf(401 to 502, 403 to 502, 404 to 404, 416 to 416, 500 to 502, 503 to 503)) {
            answers["/v/master.m3u8"] = {
                MockResponse()
                    .setResponseCode(status)
                    .setBody("no $TOKEN")
                    .setHeader("WWW-Authenticate", TOKEN)
            }
            ask(relay.serve(source())!!).use {
                assertEquals(told, it.code)
                assertEquals("", it.body.string())
                assertFalse(TOKEN in it.headers.toString())
            }
        }
        val url = relay.serve(source())!!
        server.shutdown()
        ask(url).use { assertEquals(502, it.code) }
    }

    @Test
    fun `a page in place of a playlist, or one without an end, goes no further`() {
        text("/v/master.m3u8", "<html>$TOKEN</html>")
        ask(relay.serve(source())!!).use { assertEquals(502, it.code) }

        relay.close()
        relay = start(limits = CastRelay.Limits(playlistBytes = 100))
        text("/v/master.m3u8", "#EXTM3U\n" + "#EXT-X-GAP\n".repeat(50))
        ask(relay.serve(source())!!).use { assertEquals(502, it.code) }
    }

    @Test
    fun `an address that is not who it should be is not asked`() {
        val asked = mutableListOf<String>()
        val refusing =
            source(awaitAddress = {
                asked += it
                throw IOException("Another server at $it")
            })
        ask(relay.serve(refusing)!!).use {
            assertEquals(502, it.code)
            assertEquals("", it.body.string())
        }
        assertEquals(listOf(refusing.url), asked)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `the next title ends the one before it`() {
        val waiting = CountDownLatch(1)
        answers["/v/seg/0.ts"] = {
            waiting.countDown()
            bytes(piece).throttleBody(1_000, 1, TimeUnit.SECONDS)
        }
        val old = relay.serve(source())!!
        val piece = first(last(old))
        val ended = CountDownLatch(1)
        thread {
            try {
                // Broken off, or nothing at all when it had not begun.
                if (body(piece).isEmpty()) ended.countDown()
            } catch (_: IOException) {
                ended.countDown()
            }
        }
        assertTrue(waiting.await(10, TimeUnit.SECONDS))

        val new = relay.serve(source())!!
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        assertNotEquals(old, new)
        assertEquals(404, ask(old).use { it.code })
        assertEquals(200, ask(new).use { it.code })

        relay.stopServing()
        assertEquals(404, ask(new).use { it.code })
    }

    @Test
    fun `closed, there is nothing left to connect to`() {
        val url = relay.serve(source())!!
        // A connection that is still open, for the next request.
        val open = Socket(here, port(url)).apply { soTimeout = 5_000 }
        open.getOutputStream().write("OPTIONS ${url.substringAfter(port(url).toString())} HTTP/1.1\r\n\r\n".encodeToByteArray())
        assertEquals('H'.code, open.getInputStream().read())

        relay.close()
        open.use { it.getInputStream().readBytes() }

        // Linux can take one more connection while the thread that waits for them is told.
        fun isRefused() = runCatching { Socket(here, port(url)).close() }.exceptionOrNull() is IOException
        assertTrue(
            (1..100).any {
                Thread.sleep(20)
                isRefused()
            },
        )
        assertNull(relay.serve(source()))
    }

    @Test
    fun `HEAD and OPTIONS are answered without a body, and nothing else is`() {
        val url = relay.serve(source())!!
        val piece = first(last(url))
        ask(piece, "HEAD").use {
            assertEquals(200, it.code)
            assertEquals("200000", it.header("Content-Length"))
        }
        val before = server.requestCount
        ask(piece, "OPTIONS", mapOf("Origin" to "https://receiver.example", "Access-Control-Request-Headers" to "range")).use {
            assertEquals(204, it.code)
            assertEquals("Range", it.header("Access-Control-Allow-Headers"))
            assertEquals("GET, HEAD, OPTIONS", it.header("Access-Control-Allow-Methods"))
        }
        for (method in listOf("DELETE", "TRACE", "PUT", "get")) {
            val answer = raw("$method ${url.substringAfter(port(url).toString())} HTTP/1.1\r\nConnection: close\r\n\r\n", url)
            assertTrue(answer, answer.startsWith("HTTP/1.1 405 "))
        }
        assertEquals(before, server.requestCount)
    }

    @Test
    fun `a request that is too long, broken or has a body is refused`() {
        val url = relay.serve(source())!!
        val path = url.substringAfter(port(url).toString())
        for ((request, status) in mapOf(
            "GET /${"a".repeat(2_000)} HTTP/1.1\r\n\r\n" to 431,
            "GET $path HTTP/1.1\r\n${"X: ${"y".repeat(500)}\r\n".repeat(20)}\r\n" to 431,
            "GET $path\r\n\r\n" to 400,
            "GET $path HTTP/2.0\r\n\r\n" to 400,
            "GET $path x HTTP/1.1\r\n\r\n" to 400,
            "GET $path HTTP/1.1\r\nHost: x" to 400,
            "GET $path HTTP/1.1\r\nContent-Length: 5\r\n\r\nGET /" to 400,
            "GET $path HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n" to 400,
        )) {
            val answer = raw(request, url)
            assertTrue("$request: $answer", answer.startsWith("HTTP/1.1 $status "))
            assertEquals(1, Regex("HTTP/1.1 ").findAll(answer).count())
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a request that never ends does not keep its connection`() {
        relay.close()
        relay = start(limits = CastRelay.Limits(requestMillis = 200, idleMillis = 400))
        val url = relay.serve(source())!!
        Socket(here, port(url)).use { slow ->
            slow.soTimeout = 5_000
            val drip =
                thread {
                    try {
                        repeat(100) {
                            slow.getOutputStream().write('G'.code)
                            Thread.sleep(50)
                        }
                    } catch (_: IOException) {
                        // As it should.
                    }
                }
            assertTrue(isEnded(slow))
            drip.join()
        }
        Socket(here, port(url)).use { silent ->
            silent.soTimeout = 5_000
            assertTrue(isEnded(silent))
        }
    }

    private fun isEnded(socket: Socket): Boolean =
        try {
            socket.getInputStream().read() < 0
        } catch (e: java.net.SocketTimeoutException) {
            throw AssertionError("Still open", e)
        } catch (_: IOException) {
            true
        }

    @Test
    fun `there is an end to how many connections it takes`() {
        relay.close()
        relay = start(limits = CastRelay.Limits(connections = 2))
        val url = relay.serve(source())!!
        val path = url.substringAfter(port(url).toString())
        val open =
            List(2) {
                Socket(here, port(url)).apply {
                    getOutputStream().write("OPTIONS $path HTTP/1.1\r\n\r\n".encodeToByteArray())
                    assertEquals('H'.code, getInputStream().read())
                }
            }
        Socket(here, port(url)).use {
            it.soTimeout = 5_000
            assertTrue(isEnded(it))
        }
        open.forEach { it.close() }
        // Theirs are free again, in a moment.
        val end = System.nanoTime() + 5_000_000_000
        var code = 0
        while (code != 200 && System.nanoTime() < end) {
            code = runCatchingIo { ask(url).use { it.code } } ?: 0
        }
        assertEquals(200, code)
    }

    private fun <T> runCatchingIo(block: () -> T): T? =
        try {
            block()
        } catch (_: IOException) {
            null
        }

    @Test
    fun `what is not on a server is not served`() {
        for (url in listOf("", "file:///data/x.m3u8", "content://x/1", "/v/master.m3u8")) assertNull(relay.serve(CastSource(url)))
    }

    @Test
    fun `a playlist that tells of the server or the sign-in goes no further`() {
        val path = "/v/master.m3u8?tok=long%2Bsecret&size=1920x1080&rate=12000000&short=h264"
        val byName = source(path)
        val byNumber = CastSource(byName.url.replace("localhost", "127.0.0.1"))
        val stream = "BANDWIDTH=12000000,CODECS=\"h264\",RESOLUTION=1920x1080"
        text("/v/master.m3u8", "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\"\n#EXT-X-STREAM-INF:$stream\nmain.m3u8\n")
        assertTrue("12000000,CODECS=\"h264\",RESOLUTION=1920x1080" in body(relay.serve(byName)!!))

        for ((told, source) in listOf(
            server.url("/").toString() to byName,
            "at localhost:${server.port}" to byName,
            "at 127.0.0.1" to byNumber,
            "long+secret" to byName,
            "x=LONG%2BSECRET" to byName,
        )) {
            for (attribute in listOf("NAME", "GROUP-ID")) {
                text("/v/master.m3u8", "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,$attribute=\"$told\"\n#EXT-X-STREAM-INF:$stream\nmain.m3u8\n")
                ask(relay.serve(source)!!).use {
                    assertEquals("$attribute $told", 502, it.code)
                    assertEquals("", it.body.string())
                }
            }
        }
    }

    @Test
    fun `a playlist named as a piece goes no further`() {
        val piece = first(last(relay.serve(source())!!))
        val list = "#EXTM3U\n#EXTINF:6,\nhttp://127.0.0.1/x?$TOKEN\n"
        for ((type, text) in listOf(
            "video/mp2t" to list,
            "application/octet-stream" to "\uFEFF$list",
            "application/vnd.apple.mpegurl" to "anything",
            "audio/MPEGURL" to "anything",
        )) {
            answers["/v/seg/0.ts"] = { MockResponse().setBody(text).setHeader("Content-Type", type) }
            ask(piece).use {
                assertEquals(type, 502, it.code)
                assertEquals("", it.body.string())
            }
        }
    }

    @Test
    fun `asking for a part of it, or space before it, doesn't hide a playlist named as a piece`() {
        val list = "#EXTM3U\n#EXTINF:6,\nhttp://127.0.0.1/x?$TOKEN\n".repeat(5)
        for (content in listOf(list, "\n".repeat(20) + list, " ".repeat(60) + list, " ".repeat(200) + list)) {
            answers["/v/seg/0.ts"] = { asked ->
                val part = asked.getHeader("Range")?.removePrefix("bytes=")?.split('-')
                if (part == null) {
                    bytes(content.encodeToByteArray())
                } else {
                    val from = part[0].toIntOrNull() ?: (content.length - part[1].toInt())
                    val to =
                        part[1].toIntOrNull()?.takeIf { part[0].isNotEmpty() }?.coerceAtMost(content.length - 1) ?: (content.length - 1)
                    bytes(content.substring(from, to + 1).encodeToByteArray())
                        .setResponseCode(206)
                        .setHeader("Content-Range", "bytes $from-$to/${content.length}")
                }
            }
            for (range in listOf(null, "bytes=0-2", "bytes=1-", "bytes=9-40", "bytes=-30")) {
                // A new title each time: nothing is known of its pieces.
                val piece = first(last(relay.serve(source())!!))
                repeat(2) {
                    ask(piece, headers = range?.let { mapOf("Range" to it) }.orEmpty()).use {
                        assertEquals("$range", 502, it.code)
                        assertEquals("", it.body.string())
                    }
                }
            }
        }
    }

    @Test
    fun `a piece asked for in parts is looked at once`() {
        val piece = first(last(relay.serve(source())!!))
        val asked = mutableListOf<String?>()
        answers["/v/seg/0.ts"] = {
            asked += it.getHeader("Range")
            bytes(this.piece.copyOf(70)).setResponseCode(206).setHeader("Content-Range", "bytes 5-74/200000")
        }
        repeat(3) { ask(piece, headers = mapOf("Range" to "bytes=5-74")).use { assertEquals(206, it.code) } }
        assertEquals(listOf("bytes=0-63", "bytes=5-74", "bytes=5-74", "bytes=5-74"), asked)
    }

    @Test
    fun `what a playlist or a redirect adds to the address isn't told either`() {
        fun master(told: String) =
            text("/v/master.m3u8", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,NAME=\"$told\"\n/v/child.m3u8?pass=child%2Bsecret\n")
        for (told in listOf("child+secret", "CHILD%2Bsecret")) {
            master(told)
            ask(relay.serve(source())!!).use { assertEquals(told, 502, it.code) }
        }
        master("fine")
        for (told in listOf("child+secret", "moved-secret", "fine")) {
            answers["/v/child.m3u8"] = {
                MockResponse().setResponseCode(302).setHeader("Location", server.url("/v/moved.m3u8?pass=moved-secret").toString())
            }
            text("/v/moved.m3u8", "#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"$told\"\n#EXTINF:6,\nseg/0.ts\n")
            ask(last(relay.serve(source())!!)).use { assertEquals(told, if (told == "fine") 200 else 502, it.code) }
        }
    }

    @Test
    fun `a TV that stops reading is let go with the title`() {
        relay.close()
        relay = start(limits = CastRelay.Limits(connections = 1))
        answers["/v/seg/0.ts"] = { bytes(ByteArray(30_000_000)) }
        tv.connectionPool.evictAll()
        val url = relay.serve(source())!!
        // One connection for all of it, as there is room for one only.
        val piece = first(last(url))
        tv.connectionPool.evictAll()
        val path = piece.substringAfter(port(url).toString())
        eventually { Socket(here, port(url)).takeIf { it.isAnswered("GET $path HTTP/1.1\r\n\r\n") } }.use {
            // It is sent more than anybody holds for it.
            Thread.sleep(500)
            relay.stopServing()
            val next = relay.serve(source())!!
            // At once: by itself such a connection lasts for seconds here, and for as long as it likes on a phone.
            eventually(2_000) { runCatchingIo { ask(next).use { it.code } }.takeIf { it == 200 } }
        }
    }

    private fun Socket.isAnswered(request: String): Boolean {
        soTimeout = 5_000
        val isAnswered =
            runCatchingIo {
                getOutputStream().write(request.encodeToByteArray())
                getInputStream().read() == 'H'.code
            } == true
        if (!isAnswered) close()
        return isAnswered
    }

    private fun <T : Any> eventually(
        withinMillis: Long = 5_000,
        find: () -> T?,
    ): T {
        val end = System.nanoTime() + withinMillis * 1_000_000
        while (System.nanoTime() < end) find()?.let { return it } ?: Thread.sleep(20)
        throw AssertionError("Never")
    }

    @Test
    fun `what the server calls a piece is passed on only when it is one`() {
        val piece = first(last(relay.serve(source())!!))
        for ((type, told) in mapOf(
            "video/mp4" to "video/mp4",
            "audio/aac; server=x" to "audio/aac",
            "text/vtt" to "text/vtt",
            "text/html" to "application/octet-stream",
            "application/x-secret" to "application/octet-stream",
        )) {
            answers["/v/seg/0.ts"] = { bytes(this.piece).setHeader("Content-Type", type) }
            ask(piece).use { assertEquals(told, it.header("Content-Type")) }
        }
    }

    @Test
    fun `a part is asked for and answered in numbers only`() {
        val piece = first(last(relay.serve(source())!!))
        var asked: String? = null
        answers["/v/seg/0.ts"] = {
            asked = it.getHeader("Range")
            bytes(this.piece)
        }
        for (range in listOf("bytes=x-1", "items=0-1", "bytes=0-1,5-6", "bytes=${"1".repeat(40)}-")) {
            ask(piece, headers = mapOf("Range" to range)).use { assertEquals(200, it.code) }
            assertNull(range, asked)
        }
        for (told in listOf("bytes 0-1/$TOKEN", "bytes */200000", "$TOKEN 0-1/2", null)) {
            answers["/v/seg/0.ts"] = {
                bytes(byteArrayOf(1, 2)).setResponseCode(206).apply { told?.let { setHeader("Content-Range", it) } }
            }
            ask(piece, headers = mapOf("Range" to "bytes=0-1")).use {
                assertEquals("$told", 502, it.code)
                assertNull(it.header("Content-Range"))
            }
        }
    }

    @Test
    fun `nobody can guess the key, and each title has its own`() {
        val keys = List(20) { relay.serve(source())!!.split('/')[3] }
        assertEquals(keys, keys.distinct())
        for (key in keys) {
            assertEquals(
                "256 bits",
                32,
                java.util.Base64
                    .getUrlDecoder()
                    .decode(key)
                    .size,
            )
        }
    }

    @Test
    fun `from http it may be sent on to https on the same host, and on from there`() {
        val certificate =
            HeldCertificate
                .Builder()
                .addSubjectAlternativeName("localhost")
                .addSubjectAlternativeName("127.0.0.1")
                .build()
        val secure = MockWebServer()
        secure.useHttps(
            HandshakeCertificates
                .Builder()
                .heldCertificate(certificate)
                .build()
                .sslSocketFactory(),
            false,
        )
        secure.dispatcher = server.dispatcher
        secure.start(here, 0)
        val trusts = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        relay.close()
        relay =
            OkHttpClient.Builder().sslSocketFactory(trusts.sslSocketFactory(), trusts.trustManager).build().let { trusting ->
                CastRelay.start(here, listOf(network), { trusting })!!
            }

        fun sentTo(url: String) {
            answers["/v/old.m3u8"] = { MockResponse().setResponseCode(302).setHeader("Location", url) }
        }
        secure.use {
            sentTo(secure.url("/v/master.m3u8?$TOKEN").toString())
            val start = relay.serve(source("/v/old.m3u8"))!!
            ask(first(last(start))).use { assertTrue(piece.contentEquals(it.body.bytes())) }
            assertEquals(3, secure.requestCount)

            // Not back again, and not to another host.
            answers["/v/master.m3u8"] = { MockResponse().setResponseCode(302).setHeader("Location", elsewhere.url("/x").toString()) }
            ask(relay.serve(source("/v/old.m3u8"))!!).use { assertEquals(502, it.code) }
            sentTo(secure.url("/x").toString().replace("localhost", "127.0.0.1"))
            ask(relay.serve(source("/v/old.m3u8"))!!).use { assertEquals(502, it.code) }
            assertEquals(4, secure.requestCount)
            assertEquals(0, elsewhere.requestCount)
        }
    }

    @Test
    fun `packed video is not passed off as video`() {
        answers["/v/seg/0.ts"] = { bytes(piece).setHeader("Content-Encoding", "gzip") }
        ask(first(last(relay.serve(source())!!))).use { assertEquals(502, it.code) }
    }

    @Test
    fun `one connection serves request after request`() {
        val url = relay.serve(source())!!
        val path = url.substringAfter(port(url).toString())
        val twice = "GET $path HTTP/1.1\r\n\r\n".repeat(2)
        assertEquals(2, Regex("HTTP/1.1 200 OK").findAll(raw(twice, url)).count())
        assertEquals(Protocol.HTTP_1_1, ask(url).use { it.protocol })
    }

    private companion object {
        const val TOKEN = "ApiKey=secret"
    }
}

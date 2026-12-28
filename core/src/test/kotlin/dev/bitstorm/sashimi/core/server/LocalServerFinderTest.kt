package dev.bitstorm.sashimi.core.server

import dev.bitstorm.sashimi.core.en
import dev.bitstorm.sashimi.core.server.LocalServerSearch.Status
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.ServerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Over real sockets, with made-up servers on this machine. */
class LocalServerFinderTest {
    private val scope = CoroutineScope(Dispatchers.Default)
    private val servers = mutableListOf<DatagramSocket>()

    @After
    fun tearDown() {
        scope.cancel()
        servers.forEach(DatagramSocket::close)
    }

    private val asked = CopyOnWriteArrayList<String>()

    /** Answers each question with [answers]. Its port. */
    private fun server(vararg answers: String): Int {
        val socket = DatagramSocket(0, inet("127.0.0.1")).also(servers::add)
        thread(isDaemon = true) {
            val packet = DatagramPacket(ByteArray(100), 100)
            while (!socket.isClosed) {
                runCatching {
                    packet.length = 100
                    socket.receive(packet)
                    asked += String(packet.data, 0, packet.length)
                    for (answer in answers.map { it.toByteArray() }) {
                        socket.send(DatagramPacket(answer, answer.size, packet.socketAddress))
                    }
                }
            }
        }
        return socket.localPort
    }

    private fun inet(address: String) = InetAddress.getByName(address)

    /** A network of this one machine: its broadcast address is 127.0.0.1 itself. */
    private fun home(
        port: Int,
        address: String = "127.0.0.1",
        prefixLength: Int = 32,
        open: () -> DatagramSocket = { DatagramSocket() },
    ) = LocalNetwork(inet(address) as Inet4Address, prefixLength, open, port)

    private fun finder(
        vararg networks: LocalNetwork,
        listensMs: Long = 500,
    ) = LocalServerFinder(scope, { networks.toList() }, listensMs = listensMs)

    private fun LocalServerFinder.finish(): LocalServerSearch =
        runBlocking {
            start()
            withTimeout(10_000) { search.first { it.status != Status.SEARCHING } }
        }

    private fun answer(
        name: String = "Attic",
        id: String = "1",
        address: String = "http://192.0.2.1:8096",
    ) = """{"Address":"$address","Id":"$id","Name":"$name","EndpointAddress":null}"""

    @Test
    fun `the servers that answer are listed once each, by where they are`() {
        val port =
            server(
                answer("Attic"),
                answer("Attic"),
                "not Jellyfin",
                answer("Cellar", address = "http://192.0.2.1:8097"),
            )
        val search = finder(home(port), home(port)).finish()
        assertEquals(Status.FINISHED, search.status)
        assertEquals(
            listOf(FoundServer("Attic", "http://127.0.0.1:8096", "1"), FoundServer("Cellar", "http://127.0.0.1:8097", "1")),
            search.servers.sortedBy { it.url },
        )
        assertEquals("127.0.0.1:8096", search.servers.minBy { it.url }.address)
    }

    @Test
    fun `the question says nothing but Jellyfin's own words, and is asked again`() {
        finder(home(server())).finish()
        assertEquals(setOf("Who is JellyfinServer?"), asked.toSet())
        assertEquals(3, asked.size)
    }

    @Test
    fun `a server is listed while the search goes on`() {
        val finder = finder(home(server(answer())), listensMs = 60_000)
        finder.start()
        val found = runBlocking { withTimeout(5_000) { finder.search.first { it.servers.isNotEmpty() } } }
        assertEquals(Status.SEARCHING, found.status)

        finder.stop()
        assertEquals(LocalServerSearch(Status.IDLE, found.servers), finder.search.value)
        finder.clear()
        assertEquals(LocalServerSearch(), finder.search.value)
    }

    @Test
    fun `nobody there, no network, and a network closed to the app are three different things`() {
        assertEquals(LocalServerSearch(Status.FINISHED), finder(home(server())).finish())
        assertEquals(LocalServerSearch(Status.NO_NETWORK), finder().finish())

        val noSocket = home(1, open = { throw IOException("EPERM") })
        assertEquals(LocalServerSearch(Status.BLOCKED), finder(noSocket).finish())
        val noSending =
            home(1, open = {
                object : DatagramSocket() {
                    override fun send(packet: DatagramPacket) = throw IOException("EPERM")
                }
            })
        assertEquals(LocalServerSearch(Status.BLOCKED), finder(noSending).finish())
        // One that is closed doesn't stop the other.
        assertEquals(listOf("Attic"), finder(noSocket, home(server(answer()))).finish().servers.map { it.name })
    }

    @Test
    fun `an answer from another network isn't listed`() {
        val port = server(answer())
        val elsewhere =
            object : Lan() {
                override fun receive(packet: DatagramPacket) {
                    super.receive(packet)
                    packet.address = inet("198.51.100.7")
                }
            }
        assertEquals(emptyList<FoundServer>(), finder(home(port, open = { elsewhere })).finish().servers)
    }

    @Test
    fun `somebody answering without end neither fills the list nor holds up its end`() {
        val flood = List(40) { answer("Server $it", address = "http://192.0.2.1:${1000 + it}/$it") }
        // The last answer is another machine's.
        val lan =
            object : Lan() {
                override fun receive(packet: DatagramPacket) {
                    super.receive(packet)
                    if ("Attic" in String(packet.data, 0, packet.length)) packet.address = inet("127.0.0.9")
                }
            }
        val search = finder(home(server(*flood.toTypedArray(), answer("Attic")), prefixLength = 24, open = { lan })).finish()
        assertEquals(listOf("Server 0", "Server 1", "Server 2", "Server 3", "Attic"), search.servers.map { it.name })
        assertEquals(Status.FINISHED, search.status)
    }

    /** Broadcasts reach the stand-in on this machine. */
    private open class Lan : DatagramSocket() {
        override fun send(packet: DatagramPacket) {
            packet.address = InetAddress.getByName("127.0.0.1")
            super.send(packet)
        }
    }

    @Test
    fun `however many answer, the list ends`() {
        val senders = AtomicInteger()
        val lan =
            object : Lan() {
                override fun receive(packet: DatagramPacket) {
                    super.receive(packet)
                    packet.address = inet("127.0.0.${senders.incrementAndGet().coerceAtMost(200)}")
                }
            }
        val answers = Array(60) { answer("Server $it") }
        assertEquals(20, finder(home(server(*answers), prefixLength = 24, open = { lan })).finish().servers.size)
    }

    @Test
    fun `a search that is stopped lets go of the network`() {
        val socket = DatagramSocket()
        val finder = finder(home(server(), open = { socket }), listensMs = 60_000)
        finder.start()
        until { asked.isNotEmpty() }
        assertFalse(socket.isClosed)
        finder.stop()
        until { socket.isClosed }
    }

    /** An answer that was already on its way: the next search is somebody else's, perhaps on another network. */
    @Test
    fun `an answer after a stop is listed nowhere, nor in the next search`() {
        val late = CountDownLatch(1)
        val isWaiting = CountDownLatch(1)
        val slow =
            object : DatagramSocket() {
                override fun receive(packet: DatagramPacket) {
                    super.receive(packet)
                    isWaiting.countDown()
                    late.await(10, TimeUnit.SECONDS)
                }
            }
        val networks = mutableListOf(home(server(answer()), open = { slow }))
        val finder = LocalServerFinder(scope, { networks.toList() }, listensMs = 60_000)
        finder.start()
        assertTrue(isWaiting.await(5, TimeUnit.SECONDS))
        finder.stop()
        networks[0] = home(server())
        finder.start()
        late.countDown()
        until { slow.isClosed }
        assertEquals(LocalServerSearch(Status.SEARCHING), finder.search.value)
        finder.stop()
    }

    private fun until(condition: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!condition()) delay(5) } }

    @Test
    fun `another search starts from nothing`() {
        val port = server(answer())
        val networks = mutableListOf(home(port))
        val finder = LocalServerFinder(scope, { networks }, listensMs = 300)
        assertEquals(1, finder.finish().servers.size)
        networks.clear()
        assertEquals(LocalServerSearch(Status.NO_NETWORK), finder.finish())
    }

    // region One answer

    private fun url(address: String) = foundServer(answer(address = address), "192.0.2.9")?.url

    @Test
    fun `the port and the path are taken from an answer, never its address`() {
        assertEquals("http://192.0.2.9:9096", url("http://192.0.2.1:9096"))
        assertEquals("http://192.0.2.9:9096", url("192.0.2.1:9096"))
        assertEquals("http://192.0.2.9:9096/path", url("http://somebody:secret@evil.example:9096/path?x=1#y"))
        assertEquals("http://192.0.2.9:8096/jellyfin", url("http://192.0.2.1:8096/jellyfin"))
        assertEquals("http://192.0.2.9:8096/media/jelly_fin-1.0", url("https://media.example.com/media/jelly_fin-1.0/"))
        assertEquals("http://192.0.2.9:9096", url("http://[2001:db8::1]:9096"))
    }

    @Test
    fun `a path that isn't plain is left out`() {
        val long = "/" + "a".repeat(200)
        for (path in listOf("/", "//", "/a//b", "/../x", "/a/./b", "/a%2Fb", "/a%20b", "/a@b", "/a:b", "/дом", "/a;b", "/a\\\\b", long)) {
            assertEquals(path, "http://192.0.2.9:8096", url("http://192.0.2.1:8096$path"))
        }
    }

    @Test
    fun `without a port for http, Jellyfin's usual one`() {
        for (address in listOf(
            "http://media.example.com",
            "https://media.example.com",
            "https://192.0.2.1:8920",
            "http://192.0.2.1:0",
            "http://192.0.2.1:70000",
            "ftp://192.0.2.1:21",
            "http://bad host:9",
            "",
        )) {
            assertEquals(address, "http://192.0.2.9:8096", url(address))
        }
        assertEquals("http://192.0.2.9:8096", foundServer("""{"Id":"1","Name":"Attic"}""", "192.0.2.9")?.url)
    }

    @Test
    fun `what isn't an answer of Jellyfin's is nothing`() {
        for (text in listOf(
            "",
            "hello",
            "[]",
            "null",
            """{"Id":"1"}""",
            """{"Name":"Attic"}""",
            """{"Id":" ","Name":"Attic"}""",
            """{"Id":"1","Name":null}""",
            """{"Id":"1","Name":"Attic","More":""" + "[".repeat(2_000),
        )) {
            assertNull(text.take(40), foundServer(text, "192.0.2.9"))
        }
    }

    @Test
    fun `a name is one plain line`() {
        fun name(json: String) = foundServer("""{"Id":"1","Name":"$json"}""", "192.0.2.9")?.name
        assertEquals("Attic 192.0.2.1", name("""  Attic\n\n192.0.2.1 \t """))
        assertEquals("Attic moc", name("""Attic‮moc"""))
        assertEquals("Дача 書庫", name("Дача 書庫"))
        assertEquals("Jellyfin", name("""​ """))
        assertTrue(name("x".repeat(1_000))!!.length <= 60)
        assertEquals("letters that show nothing", "Jellyfin", name("\u3164\u2800\u115F\u1160\uFFA0"))
        assertEquals("Attic 2", name("Attic\u3164\u2800 2"))
        assertEquals("hidden ones beyond the first 65536 too", "Attic", name("Attic\uDB40\uDC41"))
    }

    @Test
    fun `marks don't pile up in a name, and what is whole stays whole`() {
        fun name(name: String) = foundServer(answer(name), "192.0.2.9")?.name
        assertEquals("A\u0301\u0302\u0303ttic", name("A" + "\u0301\u0302\u0303".repeat(20) + "ttic"))
        assertEquals("Vie\u0323\u0302t", name("Vie\u0323\u0302t"))
        val house = "\uD83C\uDFE0"
        val family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(house, name(house))
        assertEquals(family, name(family))
        assertEquals("no hidden joiner in a word", "At tic", name("At\u200Dtic"))
        assertEquals("x".repeat(59), name("x".repeat(59) + house))
        assertEquals("x".repeat(58) + house, name("x".repeat(58) + house + "y"))
        assertEquals("x".repeat(55), name("x".repeat(55) + family))
        val flag = "\uD83C\uDDE8\uD83C\uDDE6"
        assertEquals("x".repeat(54) + flag, name("x".repeat(54) + flag + flag))
        assertEquals("x".repeat(59), name("x".repeat(59) + "e\u0301"))
        assertEquals("half of one is nothing", "Attic", name("Attic\uD83C"))
    }

    // endregion

    // region Names that don't tell servers apart

    private fun saved(
        url: String,
        jellyfinId: String? = "1",
        name: String = "Attic",
    ) = ServerConfig("saved", name, url, "alice", "u1", jellyfinId = jellyfinId)

    private val attic = FoundServer("Attic", "http://192.0.2.9:8096", "1")

    private fun notes(
        vararg saved: ServerConfig,
        found: List<FoundServer> = listOf(attic),
    ) = attic.notes(found, saved.toList()).map { it.en }

    @Test
    fun `a server on its own, or saved at this address, needs no word`() {
        assertEquals(emptyList<String>(), notes())
        assertEquals(emptyList<String>(), notes(saved("http://192.0.2.50:8096", name = "Cellar")))
        assertEquals(emptyList<String>(), notes(saved("http://192.0.2.9:8096/")))
        assertEquals(emptyList<String>(), notes(saved("http://192.0.2.9:8096", jellyfinId = null)))
        // A Plex server on the same machine is called after it too.
        assertEquals(emptyList<String>(), notes(saved("https://media.example.com").copy(kind = ServerKind.PLEX)))
        // Saved at both of its addresses.
        assertEquals(emptyList<String>(), notes(saved("https://media.example.com"), saved("http://192.0.2.9:8096")))
    }

    @Test
    fun `one named like a saved server says where that is, and whether it is another`() {
        val elsewhere = "Same name as your saved server at media.example.com"
        assertEquals(listOf(elsewhere), notes(saved("https://media.example.com")))
        assertEquals("saved before ids were", listOf(elsewhere), notes(saved("https://media.example.com/", jellyfinId = null)))
        assertEquals("however it is written", listOf(elsewhere), notes(saved("https://media.example.com", name = " ATTIC")))
        assertEquals(listOf("$elsewhere, but a different server"), notes(saved("https://media.example.com", jellyfinId = "2")))
        assertEquals(
            listOf("Same name and address as your saved server, but a different server"),
            notes(saved("http://192.0.2.9:8096", jellyfinId = "2")),
        )
    }

    @Test
    fun `two found with one name say so, whatever their ids`() {
        val twin = FoundServer("attic", "http://192.0.2.66:8096", "1")
        val other = FoundServer("Cellar", "http://192.0.2.67:8096", "1")
        assertEquals(emptyList<String>(), notes(found = listOf(attic, other)))
        assertEquals(listOf("Another server here has the same name"), notes(found = listOf(attic, twin, other)))
        assertEquals(2, notes(saved("https://media.example.com"), found = listOf(attic, twin)).size)
    }

    // endregion
}

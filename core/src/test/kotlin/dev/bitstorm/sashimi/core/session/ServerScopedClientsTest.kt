package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.server.ServerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ServerScopedClientsTest {
    /** Stand-in client: records which server and token it was built for. */
    private data class FakeClient(
        val url: String,
        val token: String,
    )

    private val shared = FakeClient("https://active.example", "active-token")
    private val a = ServerConfig("a", "Active", "https://active.example", "u", "ua")
    private val b = ServerConfig("b", "Other", "https://other.example", "u", "ub")
    private var active: String? = "a"
    private var servers = listOf(a, b)
    private val tokens = mutableMapOf("a" to "active-token", "b" to "other-token")

    private val clients =
        ServerScopedClients(
            shared = shared,
            activeServerId = { active },
            servers = { servers },
            credentialFor = { id -> tokens[id]?.let { Credential(it, "id-$id") } },
        ) { server, credential -> FakeClient(server.url, credential.token) }

    @Test
    fun `the active server and a null id use the shared client`() {
        assertSame(shared, clients.clientFor(null))
        assertSame(shared, clients.clientFor("a"))
    }

    @Test
    fun `another server gets its own client with its own url and token`() {
        val other = clients.clientFor("b")
        assertEquals(FakeClient("https://other.example", "other-token"), other)
        assertNotSame(shared, other)
        assertSame(other, clients.clientFor("b"))
    }

    @Test
    fun `switching servers moves the shared client, not a pinned one`() {
        val pinnedA = clients.dedicated("a")
        active = "b"
        assertSame(shared, clients.clientFor("b"))
        assertEquals(FakeClient("https://active.example", "active-token"), clients.clientFor("a"))
        assertSame(pinnedA, clients.dedicated("a"))
    }

    @Test
    fun `dedicated never returns the shared client, even for the active server`() {
        val pinned = clients.dedicated("a")
        assertNotSame(shared, pinned)
        assertEquals(FakeClient("https://active.example", "active-token"), pinned)
    }

    @Test
    fun `a removed or signed-out server resolves to nothing, not to the active server`() {
        tokens.remove("b")
        assertNull(clients.clientFor("b"))
        assertNull(clients.forRecord("b"))
        servers = listOf(a)
        assertNull(clients.clientFor("b"))
        assertNull(clients.dedicated("b"))
    }

    @Test
    fun `records resolve by their own server, legacy records by the shared client`() {
        assertSame(shared, clients.forRecord(null))
        // Migration 3 to 4 stamps a server-less row with "" when no server was saved.
        assertSame(shared, clients.forRecord(""))
        assertEquals(FakeClient("https://other.example", "other-token"), clients.forRecord("b"))
        // A record from the active server keeps its own client, so a later
        // switch cannot redirect it.
        assertNotSame(shared, clients.forRecord("a"))
    }

    @Test
    fun `a record that names no server is Jellyfin's, whatever is active`() {
        val jellyfin = FakeClient("https://jellyfin.test", "home-token")
        val clients = ServerScopedClients(shared, { "a" }, { servers }, { null }, unattributed = jellyfin) { _, _ -> null }
        assertSame(jellyfin, clients.forRecord(null))
        assertSame(jellyfin, clients.forRecord(""))
        assertSame(shared, clients.clientFor(null))
    }

    @Test
    fun `a server of a kind nothing can talk to has no client`() {
        val clients = ServerScopedClients(shared, { "a" }, { servers }, { Credential("t", "d") }) { _, _ -> null as FakeClient? }
        assertNull(clients.dedicated("b"))
        assertNull(clients.forRecord("b"))
    }

    @Test
    fun `a client is made again for other addresses, and not for the one that answered last`() {
        var made = 0
        val registry = ServerClientRegistry { _, _ -> ++made }
        val plex = PlexServerInfo("machine", addresses = listOf(PlexServerAddress("https://one.test")))
        val server = b.copy(kind = ServerKind.PLEX, plex = plex)
        val credential = Credential("t", "d")
        registry.clientFor(server, credential)
        registry.clientFor(server.copy(plex = plex.copy(lastGoodUri = "https://one.test")), credential)
        assertEquals(1, made)
        registry.clientFor(server.copy(plex = plex.copy(addresses = listOf(PlexServerAddress("https://two.test")))), credential)
        assertEquals(2, made)
    }
}

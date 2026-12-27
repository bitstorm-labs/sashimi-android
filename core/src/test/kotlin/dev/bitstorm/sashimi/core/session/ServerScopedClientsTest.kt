package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerScopedClientsTest {
    private fun client(
        url: String,
        token: String,
        user: String,
    ) = JellyfinClient("install").apply { configure(url, Credential(token, "id"), user) }

    /** Which server a client is for, and with which token. */
    private fun MediaServerClient?.isFor() = this?.connection()?.let { it.serverUrl to it.authorization.substringAfter("Token=").trim('"') }

    private val onActive = "https://active.example" to "active-token"
    private val onOther = "https://other.example" to "other-token"
    private val shared = client("https://active.example", "active-token", "ua")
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
        ) { server, credential -> client(server.url, credential.token, server.userId) }

    @Test
    fun `the active server and a null id use the shared client`() {
        var expired = 0
        shared.sessionExpiredHandler = { _, _ -> expired++ }
        for (client in listOf(clients.clientFor(null), clients.clientFor("a"))) {
            assertEquals(onActive, client.isFor())
            // It is the session's own: only that hears of a refused token.
            client?.jellyfin?.sessionExpiredHandler?.invoke("", null)
        }
        assertEquals(2, expired)
    }

    @Test
    fun `another server gets its own client with its own url and token`() {
        val other = clients.clientFor("b")
        assertEquals(onOther, other.isFor())
        assertNull(other?.jellyfin?.sessionExpiredHandler)
        assertNotSame(shared, other)
        assertSame(other, clients.clientFor("b"))
    }

    @Test
    fun `switching servers moves the shared client, not a pinned one`() {
        val pinnedA = clients.dedicated("a")
        val opened = clients.clientFor("a")
        shared.configure(b.url, Credential("other-token", "id"), b.userId)
        // The session doesn't say so yet.
        assertEquals(onActive, clients.clientFor("a").isFor())
        assertEquals(onOther, clients.clientFor("b").isFor())
        active = "b"
        assertEquals(onOther, clients.clientFor("b").isFor())
        assertEquals(onActive, clients.clientFor("a").isFor())
        assertEquals(onActive, opened.isFor())
        assertSame(pinnedA, clients.dedicated("a"))
    }

    @Test
    fun `dedicated never returns the shared client, even for the active server`() {
        val pinned = clients.dedicated("a")
        assertNotSame(shared, pinned)
        assertEquals(onActive, pinned.isFor())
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
    fun `signed in to nothing, the active server still has a client for what is on this device`() {
        tokens.clear()
        shared.clearCredentials()
        assertFalse(clients.clientFor("a")!!.isConfigured)
        assertNull(clients.clientFor("b"))
        // Signed in to somebody else's meanwhile, before the session says so.
        shared.configure(b.url, Credential("other-token", "id"), b.userId)
        assertNull(clients.clientFor("a"))
    }

    @Test
    fun `records resolve by their own server, legacy records by the shared client`() {
        assertSame(shared, clients.forRecord(null))
        // Migration 3 to 4 stamps a server-less row with "" when no server was saved.
        assertSame(shared, clients.forRecord(""))
        assertEquals(onOther, clients.forRecord("b").isFor())
        // A record from the active server keeps its own client, so a later
        // switch cannot redirect it.
        assertNotSame(shared, clients.forRecord("a"))
    }

    @Test
    fun `a record that names no server is Jellyfin's, whatever is active`() {
        val jellyfin = client("https://jellyfin.test", "home-token", "ada")
        val clients = ServerScopedClients(shared, { "a" }, { servers }, { null }, unattributed = jellyfin) { _, _ -> null }
        assertSame(jellyfin, clients.forRecord(null))
        assertSame(jellyfin, clients.forRecord(""))
        assertEquals(onActive, clients.clientFor(null).isFor())
    }

    @Test
    fun `a server of a kind nothing can talk to has no client`() {
        val clients = ServerScopedClients(shared, { "a" }, { servers }, { Credential("t", "d") }) { _, _ -> null }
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

    @Test
    fun `a download plays with the server it came from, and never with another that is active`() {
        val nobody = JellyfinClient("install")
        val old = client("https://jellyfin.example", "", "ua")
        val clients =
            ServerScopedClients(
                shared = shared,
                activeServerId = { active },
                servers = { servers },
                credentialFor = { id -> tokens[id]?.let { Credential(it, "id-$id") } },
                unattributed = old,
                nobody = { nobody },
            ) { server, credential -> client(server.url, credential.token, server.userId) }
        assertEquals(onOther, clients.forPlayback(serverId = null, downloadServerId = "b").isFor())
        assertEquals("the page's own server first", onActive, clients.forPlayback(serverId = "a", downloadServerId = "b").isFor())
        assertEquals("no download", onActive, clients.forPlayback(serverId = null, downloadServerId = null).isFor())
        assertSame("from before servers were noted", old, clients.forPlayback(serverId = null, downloadServerId = ""))
        servers = listOf(a)
        assertSame(
            "its server was removed: it plays, and tells nobody",
            nobody,
            clients.forPlayback(serverId = null, downloadServerId = "b"),
        )
    }

    @Test
    fun `a client is for the downloads of its own sign-in alone`() {
        val old = client("https://jellyfin.example", "t", "ua")
        val clients =
            ServerScopedClients(
                shared = shared,
                activeServerId = { active },
                servers = { servers },
                credentialFor = { id -> tokens[id]?.let { Credential(it, "id-$id") } },
                unattributed = old,
            ) { server, credential -> client(server.url, credential.token, server.userId) }
        val onB = clients.forPlayback(serverId = null, downloadServerId = "b")!!
        assertTrue(clients.isFor(onB, "b"))
        assertFalse("another server's", clients.isFor(onB, "a"))
        assertFalse("another person's on the same server", clients.isFor(client(b.url, "t", "somebody"), "b"))
        assertFalse("a server that is gone", clients.isFor(onB, "gone"))
        assertTrue("from before servers were noted", clients.isFor(old, ""))
        assertFalse(clients.isFor(onB, ""))
    }
}

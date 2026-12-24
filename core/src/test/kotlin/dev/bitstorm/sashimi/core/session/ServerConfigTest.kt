package dev.bitstorm.sashimi.core.session

import org.junit.Assert.assertEquals
import org.junit.Test

/** What a menu of saved servers adds to entries that would look the same. */
class ServerConfigTest {
    private fun server(
        url: String,
        username: String = "maple",
        name: String = "Fable House",
    ) = ServerConfig(url, name, url, username, username)

    private fun addresses(vararg servers: ServerConfig) = servers.map { it.addressAmong(servers.toList()) }

    @Test
    fun `an entry that looks like no other needs no address`() {
        assertEquals(
            listOf(null, null, null),
            addresses(server("http://a.local"), server("http://b.local", username = "birch"), server("http://c.local", name = "Den")),
        )
    }

    @Test
    fun `entries that look the same go by their address, without http`() {
        assertEquals(
            listOf("a.local:8096", "b.example/jellyfin", null),
            addresses(server("http://a.local:8096"), server("HTTPS://b.example/jellyfin/"), server("http://c.local", name = "Den")),
        )
    }

    @Test
    fun `http and https are there when nothing else is different`() {
        assertEquals(
            listOf("http://a.local", "https://a.local", "b.local"),
            addresses(server("http://a.local"), server("https://a.local/"), server("http://b.local")),
        )
    }

    @Test
    fun `a slash at the end is there when nothing else is different`() {
        assertEquals(listOf("http://a.local", "http://a.local/"), addresses(server("http://a.local"), server("http://a.local/")))
    }
}

package dev.bitstorm.sashimi.ui.tv.settings

import dev.bitstorm.sashimi.core.session.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Test

/** The name of a server's row in TV Settings, which is also how the row is told from the others. */
class ServerRowLabelTest {
    private fun labels(vararg servers: ServerConfig) = servers.map { serverRowLabel(it, servers.toList()) }

    private fun server(
        name: String,
        username: String,
        url: String = "http://saved.local",
    ) = ServerConfig(id = "$name-$username-$url", name = name, url = url, username = username, userId = username)

    @Test
    fun `a server on its own goes by its name, two users on one by name and username`() {
        assertEquals(
            listOf("Attic · maple", "Attic · birch", "Barn"),
            labels(server("Attic", "maple"), server("Attic", "birch"), server("Barn", "maple")),
        )
    }

    @Test
    fun `one user under two addresses still gets two names`() {
        assertEquals(
            listOf("Attic · maple · http://saved.local", "Attic · maple · http://other.local"),
            labels(server("Attic", "maple"), server("Attic", "maple", "http://other.local")),
        )
    }
}

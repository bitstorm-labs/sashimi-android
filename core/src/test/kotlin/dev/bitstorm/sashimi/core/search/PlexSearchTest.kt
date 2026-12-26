package dev.bitstorm.sashimi.core.search

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.server.ActiveServerClient
import dev.bitstorm.sashimi.core.server.FakePlexes
import dev.bitstorm.sashimi.core.server.RequestLog
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.PlexServerAddress
import dev.bitstorm.sashimi.core.session.ServerConfig
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlexSearchTest {
    private val log = RequestLog()
    private val jellyfin = log.client()
    private val plexes = FakePlexes().also { it.answer = { emptyList<Any>() } }
    private val client = ActiveServerClient(jellyfin, plexes)
    private val home = ServerConfig("home", "Home", "https://home.test", "Ada", "ada")
    private val away = ServerConfig("away", "Away", "https://away.test", "Ada", "ada")
    private val club = FakePlexes.server("club")
    private val other = FakePlexes.server("other")

    private fun search(active: ServerConfig) =
        runBlocking {
            ServerSearch(
                shared = client,
                servers = { listOf(home, away, club, other) },
                activeServerId = { active.id },
                credentialFor = { Credential("${it.id}-token", "device") },
                clientFor = { server, credential ->
                    when (server.kind) {
                        ServerKind.JELLYFIN -> jellyfin.forServer(server.url, credential, server.userId)
                        ServerKind.PLEX -> plexes.create(server, credential, null)
                    }
                },
            ).search("alien").last()
        }

    private fun searchedPlexes() = plexes.made.filter { it.asked.isNotEmpty() }.map { it.server.id }

    @Test
    fun `from Jellyfin, no Plex server is asked`() {
        jellyfin.configure(home.url, Credential("home-token", "device"), "ada")
        val found = search(home)
        assertEquals(2, found.asked)
        assertTrue(found.isComplete)
        assertEquals(setOf("home.test", "away.test"), log.requests.map { it.substringAfter(' ').substringBefore('/') }.toSet())
        assertEquals(emptyList<String>(), searchedPlexes())
    }

    @Test
    fun `from Plex, only it is asked, at whichever of its addresses`() {
        val moved = club.copy(url = "https://quick.plex.test")
        client.activatePlex(moved, Credential("club-token", "device")) { }
        val known = club.copy(plex = club.plex!!.copy(addresses = listOf(PlexServerAddress(moved.url))))
        val found =
            runBlocking {
                ServerSearch(client, { listOf(home, known, other) }, { "club" }, { Credential("t", "d") }, { _, _ -> error("not asked") })
                    .search("alien")
                    .last()
            }
        assertEquals(1, found.asked)
        assertTrue(found.hasActiveAnswer)
        assertEquals(emptyList<String>(), log.requests)
        assertEquals(listOf("club"), searchedPlexes())
    }

    /** The account is the same on all its servers: it doesn't say which one the client is on. */
    @Test
    fun `on the way from one Plex server to another, the new one is asked`() {
        client.activatePlex(other, Credential("other-token", "device")) { }
        search(club)
        assertEquals(listOf("club"), searchedPlexes())
    }
}

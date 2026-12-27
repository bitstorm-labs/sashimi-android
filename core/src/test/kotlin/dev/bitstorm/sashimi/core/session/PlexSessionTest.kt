package dev.bitstorm.sashimi.core.session

import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.server.ActiveServerClient
import dev.bitstorm.sashimi.core.server.FakePlexes
import dev.bitstorm.sashimi.core.server.RequestLog
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.core.server.ServerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** The session with Plex servers in it: the real client the screens hold, over a Jellyfin that logs and a Plex that is a fake. */
class PlexSessionTest {
    private class Servers : ServerStore {
        var saved = emptyList<ServerConfig>()
        var active: String? = null
        var onSave: () -> Unit = {}

        override fun loadServers() = saved

        override fun saveServers(servers: List<ServerConfig>) {
            onSave()
            saved = servers
        }

        override fun getActiveServerId() = active

        override fun setActiveServerId(id: String?) {
            active = id
        }
    }

    private class Tokens : TokenStore {
        val held = mutableMapOf<String, String>()
        var saves = true
        var refuses: String? = null

        override fun get(key: String) = held[key]

        override fun keys() = held.keys.toSet()

        override fun save(
            value: String,
            key: String,
        ): Boolean {
            if (!saves || value == refuses) return false
            held[key] = value
            return true
        }

        override fun delete(key: String) {
            held -= key
        }
    }

    private var status = 200
    private val log = RequestLog { status to """{"User":{"Id":"user-ada","Name":"Ada"},"AccessToken":"new-token","ServerName":"Home"}""" }
    private val jellyfin: JellyfinClient = log.client()
    private val plexes = FakePlexes()
    private val servers = Servers()
    private val tokens = Tokens()
    private var client = ActiveServerClient(jellyfin, plexes)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var ids = 0
    private val gone = mutableListOf<JellyfinAccount>()

    /** Called once the client has moved, and before the session says so. */
    private var inBetween: () -> Unit = {}
    private var main: CoroutineContext = EmptyCoroutineContext
    private val home = ServerConfig("home", "Home", "https://home.test", "Ada", "user-ada")
    private val club = FakePlexes.server("club")

    private fun start(client: ActiveServerClient = this.client): SessionManager {
        this.client = client
        return SessionManager(
            gateway = jellyfin,
            serverStore = servers,
            tokenStore = tokens,
            scope = scope,
            main = main,
            idGenerator = { "new-${++ids}" },
            onAccount = { inBetween() },
            onAccountGone = { account, _ -> gone += account },
            plex = client,
        ).also { runBlocking { it.restoreSession() } }
    }

    /** As an earlier run of the app left them. */
    private fun save(
        vararg list: ServerConfig,
        active: String = list.first().id,
        signedOut: Set<String> = emptySet(),
    ) {
        servers.saved = list.toList()
        servers.active = active
        for (server in list.filter { it.id !in signedOut }) {
            val keys = CredentialKeys.of(server.kind)
            tokens.held += mapOf(keys.token(server.id) to "${server.id}-token", keys.deviceId(server.id) to "${server.id}-device")
        }
    }

    private fun SessionManager.pick(
        machine: String = "machine",
        account: String = "plex-ada",
        url: String = "https://club.plex.test:32400",
        token: String = "plex-token",
    ) = runBlocking {
        addPlexServer("Club", url, "Ada", account, PlexServerInfo(machine), Credential(token, "plex-device"))
    }

    /** Until what goes on in the background is done. */
    private fun settle() =
        runBlocking {
            scope.coroutineContext.job.children
                .toList()
                .joinAll()
        }

    private fun askedOfPlex() = plexes.made.flatMap { it.asked }.map { it.method }

    @Test
    fun `a Plex server that is added is active, saved and has its token`() {
        save(home)
        val session = start()
        session.pick()

        val added = session.activeServer!!
        assertEquals(ServerKind.PLEX, added.kind)
        assertEquals(listOf("home", added.id), servers.saved.map { it.id })
        assertEquals(added.id, servers.active)
        assertEquals("plex-ada", session.currentUser.value?.id)
        assertEquals(added.url, session.serverUrl.value)
        assertEquals(Credential("plex-token", "plex-device"), session.credentialFor(added.id))
        assertEquals("plex-token", plexes.last.credential.token)
        assertSame(ServerKind.PLEX, client.kind)
        assertFalse("Jellyfin's client is signed in to nothing", jellyfin.isConfigured)
        assertEquals(emptyList<String>(), log.requests)
    }

    @Test
    fun `it is the first one there is, too`() {
        val session = start()
        session.pick()
        assertTrue(session.isAuthenticated.value)
        assertEquals(1, servers.saved.size)
    }

    @Test
    fun `switching goes both ways, and each server hears only its own`() =
        runBlocking {
            save(home, club)
            val session = start()
            session.switchServer("club")
            client.markPlayed("title")
            session.switchServer("home")
            client.markPlayed("film")

            assertEquals("home", servers.active)
            assertEquals(listOf("POST home.test/Users/user-ada/PlayedItems/film home-token"), log.requests)
            assertEquals(listOf("markPlayed"), askedOfPlex())
        }

    @Test
    fun `an active Plex server is active again after a restart`() {
        save(home, club, active = "club")
        val session = start()
        assertEquals("club", session.activeServerId.value)
        assertTrue(session.isAuthenticated.value)
        assertEquals("club-token", plexes.last.credential.token)
        assertFalse(jellyfin.isConfigured)
    }

    @Test
    fun `an app that can't talk to Plex keeps the entry and opens another server`() {
        save(club, home)
        val session = start(ActiveServerClient(jellyfin))
        assertEquals("home", session.activeServerId.value)
        session.switchServer("club")
        assertEquals("home", session.activeServerId.value)
        assertNull("no page to sign in to it either", session.reauthServer.value)
        assertEquals(listOf("club", "home"), servers.saved.map { it.id })
        assertEquals("club-token", session.credentialFor("club")?.token)
    }

    @Test
    fun `the start cleans up tokens without a server, of both kinds, and no others`() {
        save(home, club)
        tokens.held += mapOf("plexToken.lost" to "x", "plexClientId.lost" to "x", "accessToken.lost" to "x", "seerr.cookie" to "x")
        start()
        assertEquals(
            setOf("accessToken.home", "deviceId.home", "plexToken.club", "plexClientId.club", "seerr.cookie"),
            tokens.held.keys,
        )
    }

    @Test
    fun `removing the active Plex server goes on with Jellyfin, and ends no token`() =
        runBlocking {
            save(club, home)
            val session = start()
            session.removeServer("club")
            settle()
            assertEquals("home", session.activeServerId.value)
            assertSame(jellyfin, client.jellyfin)
            assertEquals("home-token", jellyfin.connection()?.authorization?.let { Regex("Token=\"(.*?)\"").find(it)!!.groupValues[1] })
            assertEquals(listOf(club.account), gone)
            assertEquals(setOf("accessToken.home", "deviceId.home"), tokens.held.keys)
            // The Plex token is the account's: nobody is told, least of all a Jellyfin.
            assertEquals(emptyList<String>(), log.requests)
            assertEquals(emptyList<String>(), askedOfPlex())
        }

    @Test
    fun `removing the active Jellyfin server goes on with Plex, and ends its session there`() {
        save(home, club)
        val session = start()
        session.removeServer("home")
        settle()
        assertEquals("club", session.activeServerId.value)
        assertEquals(ServerKind.PLEX, client.kind)
        assertEquals(listOf("POST home.test/Sessions/Logout home-token"), log.requests)
    }

    @Test
    fun `signing out of the only Plex server leaves nobody signed in`() {
        save(club)
        val session = start()
        session.logout()
        settle()
        assertFalse(session.isAuthenticated.value)
        assertEquals(ServerKind.JELLYFIN, client.kind)
        assertFalse(client.isConfigured)
        assertEquals(emptyList<ServerConfig>(), servers.saved)
        assertEquals(emptyList<String>(), log.requests)
    }

    @Test
    fun `a refused token ends the session and keeps the entry, which can be signed in to again`() {
        save(club)
        val session = start()
        plexes.last.onTokenRefused!!("club-token")
        assertFalse(session.isAuthenticated.value)
        assertEquals(LogoutReason.SESSION_EXPIRED, session.logoutReason.value)
        assertFalse(client.isConfigured)
        assertNull(session.credentialFor("club"))

        session.pick(machine = "machine-club", url = "https://moved.plex.test:32400", token = "fresh")
        assertEquals(listOf("club"), servers.saved.map { it.id })
        assertEquals("the address it has now", "https://moved.plex.test:32400", servers.saved.single().url)
        assertEquals("fresh", session.credentialFor("club")?.token)
        assertEquals("fresh", plexes.last.credential.token)
        assertTrue(session.isAuthenticated.value)
        assertNull(session.logoutReason.value)
    }

    @Test
    fun `a server that is no longer shared is asked about once, and stays until the answer`() {
        save(club, home)
        val session = start()
        session.reportUnshared(club)
        assertEquals("club", session.unsharedServer.value?.id)
        assertTrue(session.isAuthenticated.value)
        session.answerUnshared(removes = false)
        session.reportUnshared(club)
        assertNull("they said not now", session.unsharedServer.value)
        assertEquals(2, session.servers.value.size)
        session.switchServer("home")
        session.switchServer("club")
        session.reportUnshared(club)
        session.answerUnshared(removes = true)
        assertEquals("home", session.activeServerId.value)
        assertEquals(listOf(home), servers.saved)
    }

    /** Its token is refused right after plex.tv has said so. */
    @Test
    fun `a server that is no longer shared never also asks for a new sign-in`() {
        for (answersFirst in listOf(false, true)) {
            save(club)
            val session = start()
            session.reportUnshared(club)
            if (answersFirst) session.answerUnshared(removes = false)
            plexes.last.onTokenRefused!!("club-token")
            assertFalse(session.isAuthenticated.value)
            assertTrue("answered first: $answersFirst", session.logoutReason.value != LogoutReason.SESSION_EXPIRED)
            assertEquals("still asked", !answersFirst, session.unsharedServer.value != null)
        }
    }

    @Test
    fun `several are added at once, or none of them`() {
        save(home)
        val session = start()

        fun sign(name: String) =
            PlexSignIn(name, "https://$name.plex.test", "Ada", "plex-ada", PlexServerInfo(name), Credential("$name-token", "plex-device"))
        tokens.refuses = "b-token"
        val failed = runCatching { runBlocking { session.addPlexServers(listOf(sign("a"), sign("b"))) } }
        assertSame(SessionError.CredentialStorageFailed, failed.exceptionOrNull())
        assertEquals(listOf(home), servers.saved)
        assertEquals(setOf("accessToken.home", "deviceId.home"), tokens.held.keys)
        tokens.refuses = null
        runBlocking { session.addPlexServers(listOf(sign("a"), sign("b"), sign("a"))) }
        assertEquals(listOf("Home", "a", "b"), servers.saved.map { it.name })
        assertEquals("a", session.activeServer?.name)
        assertEquals("one client, for the one that is opened", 1, plexes.made.size)
    }

    @Test
    fun `a refusal of an old token, or of a server that was left, ends nothing`() {
        save(club, home)
        val session = start()
        val refuse = plexes.last.onTokenRefused!!
        refuse("an older token")
        assertTrue(session.isAuthenticated.value)
        session.switchServer("home")
        refuse("club-token")
        assertTrue(session.isAuthenticated.value)
        assertEquals("club-token", session.credentialFor("club")?.token)
    }

    @Test
    fun `a Jellyfin 401 ends no Plex session, even at the same address`() {
        save(club, home)
        val session = start()
        jellyfin.sessionExpiredHandler!!(club.url, "club-token")
        assertTrue(session.isAuthenticated.value)
        assertEquals("club", session.activeServerId.value)
    }

    @Test
    fun `one that was signed out asks to be signed in to again`() {
        save(home, club, signedOut = setOf("club"))
        val session = start()
        session.switchServer("club")
        assertEquals("club", session.reauthServer.value?.id)
        assertEquals("home", session.activeServerId.value)
        session.pick(machine = "machine-club")
        assertNull(session.reauthServer.value)
        assertEquals("club", session.activeServerId.value)
    }

    @Test
    fun `the same server and account in use is a duplicate, whatever its address`() {
        save(club)
        val session = start()
        val again = runCatching { session.pick(machine = "machine-club", url = "https://other.plex.test") }
        assertSame(SessionError.DuplicateServer, again.exceptionOrNull())
        assertEquals("club-token", session.credentialFor("club")?.token)
        // Another account there, and the account on another server, are something else.
        session.pick(machine = "machine-club", account = "plex-bo")
        session.pick(machine = "another")
        assertEquals(3, servers.saved.size)
    }

    @Test
    fun `a token that can't be saved adds nothing and leaves the session as it was`() {
        save(home)
        val session = start()
        tokens.saves = false
        val failed = runCatching { session.pick() }
        assertSame(SessionError.CredentialStorageFailed, failed.exceptionOrNull())
        assertEquals("home", session.activeServerId.value)
        assertEquals(listOf(home), session.servers.value)
        assertTrue(jellyfin.isConfigured)
    }

    @Test
    fun `signing in to a Jellyfin while Plex is active moves everything to it`() =
        runBlocking {
            save(club)
            val session = start()
            session.login("https://home.test", "Ada", "secret")
            assertEquals(ServerKind.JELLYFIN, client.kind)
            assertEquals("https://home.test", client.currentServerUrl)
            assertEquals(listOf("club", "new-1"), servers.saved.map { it.id })
            assertEquals("new-token", session.credentialFor("new-1")?.token)
            assertEquals("club-token", session.credentialFor("club")?.token)
        }

    @Test
    fun `a failed Jellyfin sign-in leaves Plex active`() =
        runBlocking {
            save(club)
            val session = start()
            status = 401
            val failed = runCatching { session.login("https://home.test", "Ada", "wrong") }
            assertSame(JellyfinError.InvalidCredentials, failed.exceptionOrNull())
            assertEquals(ServerKind.PLEX, client.kind)
            assertTrue(session.isAuthenticated.value)
        }

    @Test
    fun `the address that answered is remembered, and the client stays`() {
        save(club)
        val session = start()
        runBlocking { session.updatePlexServer("club") { it.copy(lastGoodUri = "https://quick.plex.test") } }
        assertEquals(
            "https://quick.plex.test",
            servers.saved
                .single()
                .plex
                ?.lastGoodUri,
        )
        assertEquals(1, plexes.made.size)
        assertTrue(session.isAuthenticated.value)
    }

    @Test
    fun `a Plex account keeps its key when the address changes`() {
        assertEquals("plex:machine-club|plex-ada", club.account.key)
        assertEquals(club.account.key, club.copy(url = "https://moved.plex.test").account.key)
        assertEquals("https://home.test|user-ada", home.account.key)
    }

    @Test
    fun `in the middle of a switch each server still has its own client`() {
        val away = ServerConfig("away", "Away", "https://away.test", "Ben", "user-ben")
        val rink = FakePlexes.server("rink")
        save(home, away, club, rink)
        val session = start()
        val clients =
            ServerScopedClients(
                client,
                { session.activeServerId.value },
                { session.servers.value },
                session::credentialFor,
            ) { server, credential ->
                when (server.kind) {
                    ServerKind.JELLYFIN -> jellyfin.forServer(server.url, credential, server.userId)
                    ServerKind.PLEX -> plexes.create(server, credential, null)
                }
            }
        val seen = mutableListOf<String>()
        inBetween = {
            val leaving = session.activeServerId.value
            seen += "$leaving: ${clients.clientFor(leaving)?.pinned()?.currentServerUrl}"
        }
        for (next in listOf("away", "club", "rink", "home")) session.switchServer(next)
        assertEquals(
            listOf(
                "home: https://home.test",
                "away: https://away.test",
                "club: https://club.plex.test:32400",
                "rink: https://rink.plex.test:32400",
            ),
            seen,
        )
    }

    @Test
    fun `whatever thread it is called from, a Plex server is added and updated on the main one`() {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "the main one") }
        main = executor.asCoroutineDispatcher()
        try {
            save(home)
            val session = start()
            val threads = mutableListOf<String>()
            inBetween = { threads += Thread.currentThread().name.substringBefore(" @") }
            servers.onSave = inBetween
            session.pick()
            runBlocking { session.updatePlexServer(session.activeServer!!.id) { it.copy(lastGoodUri = "https://quick.plex.test") } }
            assertEquals(List(3) { "the main one" }, threads)
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun `what the active server can do changes before its id does`() =
        runBlocking {
            save(home, club)
            val session = start()
            assertEquals(ServerCapabilities.JELLYFIN, session.capabilities.value)
            val seen = mutableListOf<Pair<String?, Boolean>>()
            val watching =
                scope.launch { session.activeServerId.collect { seen += it to session.capabilities.value.favorites } }
            session.switchServer("club")
            session.switchServer("home")
            watching.cancel()
            assertEquals(listOf("home" to true, "club" to false, "home" to true), seen)
        }

    @Test
    fun `a renewed token is kept, for a Plex server that is still signed in`() =
        runBlocking {
            save(home, club)
            val session = start()
            assertTrue(session.savePlexToken("club", "renewed"))
            assertEquals(Credential("renewed", "club-device"), session.credentialFor("club"))
            assertFalse("not Jellyfin's", session.savePlexToken("home", "renewed"))
            assertEquals("home-token", session.credentialFor("home")?.token)
            tokens.held -= CredentialKeys.PLEX.token("club")
            assertFalse("signed out meanwhile", session.savePlexToken("club", "late"))
            assertNull(session.credentialFor("club"))
        }

    @Test
    fun `keeping a server that is gone goes on with another one that is signed in`() {
        for (other in listOf(home, FakePlexes.server("attic", machine = "attic"))) {
            save(club, other)
            val session = start()
            session.reportUnshared(club)
            plexes.last.onTokenRefused!!("club-token")
            assertFalse("the question comes first", session.isAuthenticated.value)
            session.answerUnshared(removes = false)
            assertTrue(session.isAuthenticated.value)
            assertEquals(other.id, session.activeServerId.value)
            assertEquals(other.id, servers.active)
            assertEquals("kept", 2, session.servers.value.size)
        }
    }

    @Test
    fun `a server that was kept and refuses again hands over too, or says why it can't`() {
        save(club, home)
        val session = start()
        session.reportUnshared(club)
        session.answerUnshared(removes = false)
        plexes.last.onTokenRefused!!("club-token")
        assertEquals("home", session.activeServerId.value)
        assertTrue(session.isAuthenticated.value)

        save(club)
        val alone = start()
        alone.reportUnshared(club)
        alone.answerUnshared(removes = false)
        plexes.last.onTokenRefused!!("club-token")
        assertFalse(alone.isAuthenticated.value)
        assertEquals("NO_LONGER_SHARED", alone.logoutReason.value?.name)
    }

    @Test
    fun `says where it went by itself, and not where somebody sent it`() {
        save(club, home, FakePlexes.server("attic", machine = "attic"))
        val session = start()
        val moved = mutableListOf<String>()
        CoroutineScope(Dispatchers.Unconfined).launch { session.movedTo.collect { moved += it.id } }
        session.switchServer("home")
        session.switchServer("club")
        assertEquals(emptyList<String>(), moved)
        session.reportUnshared(session.servers.value.first { it.id == "attic" })
        session.answerUnshared(removes = true)
        assertEquals("it wasn't in use", emptyList<String>(), moved)
        session.reportUnshared(club)
        session.answerUnshared(removes = true)
        assertEquals(listOf("home"), moved)
    }

    @Test
    fun `taking servers away, as signing out of Plex does, isn't the app moving by itself`() {
        save(club, home)
        val session = start()
        val moved = mutableListOf<String>()
        CoroutineScope(Dispatchers.Unconfined).launch { session.movedTo.collect { moved += it.id } }
        session.removeServer("club")
        assertEquals("home", session.activeServerId.value)
        assertEquals(emptyList<String>(), moved)
    }
}

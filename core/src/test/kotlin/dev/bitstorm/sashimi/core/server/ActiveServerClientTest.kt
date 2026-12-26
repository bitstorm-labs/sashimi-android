package dev.bitstorm.sashimi.core.server

import dev.bitstorm.sashimi.core.model.ItemsResponse
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.session.ServerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext

class ActiveServerClientTest {
    /** What Jellyfin does with a request, on its own thread. */
    private var onRequest: () -> Pair<Int, String> = { 200 to RequestLog.EMPTY }
    private val log = RequestLog { onRequest() }
    private val jellyfin = log.client().also { it.configure("http://jellyfin.test", Credential("home-token", "device"), "ada") }
    private val plexes = FakePlexes()
    private val client = ActiveServerClient(jellyfin, plexes)

    /** As the session does it. */
    private fun toPlex(id: String = "one") {
        client.activatePlex(FakePlexes.server(id), Credential("plex-token", "plex-device")) { }
        jellyfin.clearCredentials()
    }

    private fun toJellyfin() {
        jellyfin.configure("http://jellyfin.test", Credential("home-token", "device"), "ada")
        client.leavePlex()
    }

    /** Something to give a method that takes a [type]. */
    private fun something(type: Class<*>): Any? =
        when (type) {
            Int::class.javaPrimitiveType -> 7
            Long::class.javaPrimitiveType -> 8L
            Boolean::class.javaPrimitiveType -> true
            String::class.java -> "text"
            else -> null
        }

    private fun <T> continuation() =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Continuation::class.java)) { _, method, _ ->
            if (method.name == "getContext") EmptyCoroutineContext else null
        }

    @Test
    fun `every call reaches the active server as it was made`() {
        toPlex()
        val own = setOf("forThisSession", "inThisSession", "checkSession", "pinned", "forThisAccount", "isOn")
        val calls: List<Method> =
            MediaServerClient::class.java.methods.filter {
                !it.isSynthetic &&
                    !java.lang.reflect.Modifier
                        .isStatic(it.modifiers) &&
                    it.name !in own &&
                    '$' !in it.name
            }
        assertTrue("found the interface", calls.size > 40)
        val answersItself = setOf("getKind", "getCapabilities", "getJellyfin", "getCurrentServerUrl", "getCurrentUserId", "getStorageKey")
        for (call in calls) {
            plexes.last.asked.clear()
            val with = call.parameterTypes.map { if (it == Continuation::class.java) continuation<Any?>() else something(it) }
            // The models have no defaults to hand out: a null is passed on just as well.
            val outcome = runCatching { call.invoke(client, *with.toTypedArray()) }
            val cause = outcome.exceptionOrNull()?.cause
            if (cause is NullPointerException) {
                // Kotlin refuses a null object at the door; these are called by name below.
                assertTrue(
                    "${call.name}: $cause",
                    call.name in setOf("getItemIds", "getGenres", "getRandomItem", "postPlaybackInfo", "imageURL"),
                )
                continue
            }
            if (call.name in answersItself) continue
            assertEquals(call.name, listOf(call.name), plexes.last.asked.map { it.method })
            assertEquals(
                call.name,
                with.filterNot { it is Continuation<*> },
                plexes.last.asked
                    .single()
                    .with,
            )
        }
        assertEquals(emptyList<String>(), log.requests)
    }

    @Test
    fun `the calls that take a list or a profile reach it too`() =
        runBlocking {
            plexes.answer = { if (it.method == "getItem") null else emptyList<Any>() }
            toPlex()
            client.getItemIds("p", emptyList(), "SortName", "Descending", true, false, listOf("Drama"))
            client.getGenres("p", emptyList())
            assertEquals(
                listOf(
                    Asked("getItemIds", listOf("p", emptyList<Any>(), "SortName", "Descending", true, false, listOf("Drama"))),
                    Asked("getGenres", listOf("p", emptyList<Any>())),
                ),
                plexes.last.asked.toList(),
            )
        }

    @Test
    fun `it says of itself what the active server is`() {
        assertEquals(ServerKind.JELLYFIN, client.kind)
        assertEquals(ServerCapabilities.JELLYFIN, client.capabilities)
        assertSame(jellyfin, client.jellyfin)
        assertEquals("http://jellyfin.test|ada", client.storageKey)
        toPlex()
        assertEquals(ServerKind.PLEX, client.kind)
        assertEquals(ServerCapabilities.PLEX, client.capabilities)
        assertNull(client.jellyfin)
        assertEquals("https://one.plex.test:32400", client.currentServerUrl)
        toJellyfin()
        assertSame(jellyfin, client.jellyfin)
        assertEquals("ada", client.currentUserId)
    }

    @Test
    fun `each server only hears what was asked while it was the active one`() =
        runBlocking {
            plexes.answer = { ItemsResponse() }
            client.getItems()
            toPlex()
            client.getItems()
            // Jellyfin's own services still hold its client.
            assertSame(JellyfinError.NotConfigured, runCatching { jellyfin.getUserViews() }.exceptionOrNull())
            assertNull(jellyfin.remoteTarget())
            assertSame(JellyfinError.NotConfigured, runCatching { client.requireJellyfin() }.exceptionOrNull())
            toJellyfin()
            client.getItems()
            assertEquals(
                listOf("GET jellyfin.test/Users/ada/Items home-token", "GET jellyfin.test/Users/ada/Items home-token"),
                log.requests,
            )
            assertEquals(listOf("getItems"), plexes.last.asked.map { it.method })
        }

    @Test
    fun `a request Jellyfin was about to repeat isn't, once Plex is active`() =
        runBlocking {
            var refused = 0
            jellyfin.sessionExpiredHandler = { _, _ -> refused++ }
            onRequest = {
                toPlex()
                503 to ""
            }
            val answer = runCatching { client.getItems() }
            assertTrue("$answer", answer.isFailure)
            assertEquals(1, log.requests.size)
            assertEquals(emptyList<Asked>(), plexes.last.asked)
            assertEquals(0, refused)
        }

    @Test
    fun `a late 401 from Jellyfin signs nobody out of Plex`() =
        runBlocking {
            var refused = 0
            jellyfin.sessionExpiredHandler = { _, _ -> refused++ }
            onRequest = {
                toPlex()
                401 to ""
            }
            assertTrue(runCatching { client.getItems() }.isFailure)
            assertEquals(0, refused)
            assertEquals(1, log.requests.size)
        }

    /** Runs [work] as a session on what is active now, with [between] after its first half, and says how it ended. */
    private fun halfway(
        between: () -> Unit,
        work: suspend () -> Unit,
    ): Throwable? =
        runBlocking {
            val session = client.forThisSession()
            between()
            runCatching { withContext(session) { work() } }.exceptionOrNull()
        }

    @Test
    fun `work for one server ends, quietly, when another kind is active`() {
        val fromJellyfin = halfway(::toPlex) { client.markPlayed("film") }
        assertTrue("$fromJellyfin", fromJellyfin is CancellationException)
        val fromPlex = halfway(::toJellyfin) { client.markPlayed("film") }
        assertTrue("$fromPlex", fromPlex is CancellationException)
        assertEquals(emptyList<Asked>(), plexes.last.asked)
        assertEquals(emptyList<String>(), log.requests)
    }

    @Test
    fun `it ends for another Plex server too, and goes on for the same one signed in to again`() {
        toPlex("one")
        val another = halfway({ toPlex("two") }) { client.markPlayed("film") }
        assertTrue("$another", another is CancellationException)
        assertEquals(emptyList<Asked>(), plexes.last.asked)

        val again = halfway({ toPlex("two") }) { client.markPlayed("film") }
        assertNull(again)
        assertEquals(listOf("markPlayed"), plexes.last.asked.map { it.method })
    }

    @Test
    fun `an answer that comes after the switch is not used`() =
        runBlocking {
            val asked = CompletableDeferred<Unit>()
            val answer = CompletableDeferred<Unit>()
            plexes.answer = {
                asked.complete(Unit)
                answer.await()
            }
            toPlex()
            var isWritten = false
            val work =
                CoroutineScope(Dispatchers.Default).async {
                    runCatching {
                        client.inThisSession {
                            client.markPlayed("film")
                            isWritten = true
                        }
                    }.exceptionOrNull()
                }
            asked.await()
            toJellyfin()
            answer.complete(Unit)
            val end = work.await()
            assertTrue("$end", end is CancellationException)
            assertFalse(isWritten)
        }

    @Test
    fun `before writing something down, work is told that its server is gone`() {
        toPlex()
        val end = halfway(::toJellyfin) { client.checkSession() }
        assertTrue("$end", end is CancellationException)
    }

    @Test
    fun `it says which entry it is on, also as a copy`() {
        val home = ServerConfig("home", "Home", "http://jellyfin.test/", "Ada", "ada")
        val rink = FakePlexes.server("rink")
        toJellyfin()
        assertEquals(listOf(true, false, false), listOf(home, home.copy(userId = "ben"), rink).map(client::isOn))
        val before = client.forThisAccount()
        client.activatePlex(rink, Credential("rink-token", "install")) {}
        assertEquals("plex:machine-rink|plex-ada", client.storageKey)
        // The same account on another server, and the same server somewhere else.
        assertEquals(
            listOf(false, true, false),
            listOf(home, rink.copy(url = "https://moved.plex.test"), FakePlexes.server("club")).map(client::isOn),
        )
        assertTrue(before.isOn(home))
    }

    @Test
    fun `a pinned one stays on its server`() =
        runBlocking {
            val home = client.pinned()
            toPlex()
            val plex = client.pinned()
            home.reportPlaybackStopped("film", 5)
            toJellyfin()
            plex.reportPlaybackStopped("title", 6)
            assertEquals(listOf("POST jellyfin.test/Sessions/Playing/Stopped home-token"), log.requests)
            assertEquals(listOf(Asked("reportPlaybackStopped", listOf("title", 6L, null))), plexes.last.asked.toList())
        }
}

package dev.bitstorm.sashimi.ui.search

import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.NoSeerrSettings
import dev.bitstorm.sashimi.NoTokens
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.search.RecentSearchPersistence
import dev.bitstorm.sashimi.core.search.RecentSearchStore
import dev.bitstorm.sashimi.core.search.ServerSearch
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrClient
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.session.JellyfinAccount
import dev.bitstorm.sashimi.core.session.ServerConfig
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What Seerr could add to a search. Its calls run on real IO threads, so each step waits for what it should show. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchElsewhereTest {
    @get:Rule val rule = ViewModelRule()

    private val asked = CopyOnWriteArrayList<String>()

    /** Seerr's status for the titles it finds: 2 is waiting for approval. */
    @Volatile private var status = 1

    @Volatile private var fails = false

    /** Seerr doesn't answer a search for this until [answered] opens. */
    private val slowQuery = "heat"
    private val answered = CountDownLatch(1)

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val url = chain.request().url
                val query = url.queryParameter("query")
                if (query != null) asked += query
                if (query == slowQuery) answered.await()
                val body =
                    when (url.encodedPath) {
                        "/api/v1/auth/local" -> """{"id":7,"displayName":"mom","permissions":2}"""
                        "/api/v1/search".takeUnless { fails } ->
                            """{"page":1,"totalPages":1,"results":[{"id":${query.hashCode()},"mediaType":"movie",""" +
                                """"title":"$query elsewhere","mediaInfo":{"id":1,"status":$status}}]}"""
                        else -> null
                    }
                Response
                    .Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (body == null) 404 else 200)
                    .message("stub")
                    .addHeader("Set-Cookie", "connect.sid=s%3Atest.sig; Path=/; HttpOnly")
                    .body((body ?: "{}").toResponseBody("application/json".toMediaType()))
                    .build()
            }.build()

    private suspend fun signedIn(): SeerrSession =
        SeerrSession(NoSeerrSettings, NoTokens, clientFactory = { url, cookie -> SeerrClient(url, cookie, http) }).also {
            it.useAccount(JellyfinAccount("https://jellyfin.test", "alice"))
            it.setServerAddress("https://seerr.test")
            it.signInLocal("mom@example.com", "pw")
            assertTrue(it.isActive)
        }

    /** Closes the page after [block], and waits for its IO calls to end: one that outlives the test has no Main to return to. */
    private suspend fun page(
        session: SeerrSession,
        servers: ServerSearch = ServerSearch(rule.server.client),
        block: suspend (SearchViewModel) -> Unit,
    ) {
        val history =
            object : RecentSearchPersistence {
                override fun load(): List<String> = emptyList()

                override fun save(searches: List<String>) = Unit
            }
        val vm = SearchViewModel(servers, RecentSearchStore(history), SeerrSearch(session))
        try {
            block(vm)
        } finally {
            answered.countDown()
            vm.viewModelScope.coroutineContext.job
                .cancelAndJoin()
        }
    }

    /** The server in use, and [other]. */
    private fun twoServers(other: HeldServer): ServerSearch {
        val here = ServerConfig(id = "here", name = "Here", url = "http://stub.local", username = "a", userId = StubJellyfin.USER)
        val there = here.copy(id = "there", name = "There")
        return ServerSearch(
            shared = rule.server.client,
            servers = { listOf(here, there) },
            activeServerId = { here.id },
            credentialFor = { Credential("token", "device") },
            clientFor = { _, _ -> other.client },
        )
    }

    /** Waits for Seerr's threads while the clock stands still, so that no server is given up on meanwhile. */
    private fun TestScope.until(
        what: String,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "never: $what" }
            Thread.sleep(2)
            runCurrent()
        }
    }

    private fun SearchViewModel.toRequest() =
        seerr.items.value
            .map { it.result.title }

    @Test
    fun `a silent server holds up what can be requested only briefly, and what it has goes once it answers`() =
        rule.test {
            libraryIsEmpty()
            val other = HeldServer()
            other.json("/Users/${StubJellyfin.USER}/Items", StubJellyfin.items("""{"Id":"1","Name":"alien elsewhere","Type":"Movie"}"""))
            val late = other.hold()
            val session = signedIn()
            page(session, twoServers(other)) { vm ->
                vm.onSearchTextChange("alien")
                advanceTimeBy(3_200)
                runCurrent()
                assertEquals("the libraries first", emptyList<String>(), asked.toList())
                advanceTimeBy(200)
                until("something to request") { vm.toRequest() == listOf("alien elsewhere") }
                assertEquals(1, vm.state.value.waitingServers)

                late.release()
                until("the other server's answer") { vm.state.value.waitingServers == 0 }
                assertEquals(emptyList<String>(), vm.toRequest())
                assertEquals("Seerr is asked only once", listOf("alien"), asked.toList())
            }
        }

    @Test
    fun `without an answer from the server in use nothing is offered, also after a request`() =
        rule.test {
            rule.server.fail("/Users/${StubJellyfin.USER}/Items", 500)
            val other = HeldServer()
            other.json("/Users/${StubJellyfin.USER}/Items", StubJellyfin.items("""{"Id":"1","Name":"Moth","Type":"Movie"}"""))
            val session = signedIn()
            page(session, twoServers(other)) { vm ->
                vm.onSearchTextChange("alien")
                vm.state.first { it.answeredQuery == "alien" && !it.isSearching }
                assertEquals(1, vm.state.value.titles.size)
                session.requestsChanged()
                runCurrent()
                // Seerr answers this one after whatever was asked before it.
                vm.seerr.search("probe", emptyList())
                assertEquals(listOf("probe"), asked.toList())
            }
        }

    private fun libraryIsEmpty() = rule.server.json("/Users/${StubJellyfin.USER}/Items", StubJellyfin.items())

    private suspend fun SearchViewModel.lists(title: String) = seerr.items.first { items -> items.map { it.result.title } == listOf(title) }

    @Test
    fun `what Seerr had for the last search doesn't stay under the next one's results`() =
        rule.test {
            libraryIsEmpty()
            page(signedIn()) { vm ->
                vm.onSearchTextChange("alien")
                vm.lists("alien elsewhere")

                vm.onSearchTextChange(slowQuery)
                vm.state.first { it.answeredQuery == slowQuery }
                assertEquals(
                    emptyList<String>(),
                    vm.seerr.items.value
                        .map { it.result.title },
                )
                assertFalse("still being asked", vm.hasSearched(slowQuery))

                answered.countDown()
                vm.lists("$slowQuery elsewhere")
                vm.seerr.answer.first { it?.query == slowQuery }
                assertTrue(vm.hasSearched(slowQuery))
            }
        }

    private fun SearchViewModel.hasSearched(query: String) = seerr.hasSearched(query, seerr.answer.value)

    @Test
    fun `a title stays when asking again fails, and goes with another search that fails`() =
        rule.test {
            libraryIsEmpty()
            val session = signedIn()
            page(session) { vm ->
                vm.onSearchTextChange("alien")
                vm.lists("alien elsewhere")
                vm.seerr.answer.first { it?.query == "alien" }

                fails = true
                vm.seerr.search("alien", emptyList())
                assertEquals(listOf("alien", "alien"), asked.toList())
                vm.lists("alien elsewhere")
                assertTrue(vm.hasSearched("alien"))

                vm.onSearchTextChange("moss")
                vm.seerr.answer.first { it?.query == "moss" }
                assertEquals(
                    emptyList<String>(),
                    vm.seerr.items.value
                        .map { it.result.title },
                )
                assertFalse("it didn't answer", vm.hasSearched("moss"))
            }
        }

    @Test
    fun `what one person found isn't kept when the next one's same search fails`() =
        rule.test {
            libraryIsEmpty()
            val session = signedIn()
            page(session) { vm ->
                vm.onSearchTextChange("alien")
                vm.lists("alien elsewhere")
                vm.seerr.answer.first { it?.query == "alien" }

                session.useAccount(JellyfinAccount("https://jellyfin.test", "bob"))
                session.setServerAddress("https://seerr.test")
                session.signInLocal("bob@example.com", "pw")
                assertTrue(session.isActive)
                fails = true
                vm.seerr.search("alien", emptyList())
                assertEquals(0, vm.seerr.items.value.size)
                assertFalse(vm.hasSearched("alien"))
            }
        }

    @Test
    fun `a title requested from a search says so afterwards`() =
        rule.test {
            libraryIsEmpty()
            val session = signedIn()
            page(session) { vm ->
                vm.onSearchTextChange("alien")
                assertEquals(SeerrBadge.REQUEST, vm.lists("alien elsewhere").single().badge)
                val searches = "GET /Users/${StubJellyfin.USER}/Items"
                val before = rule.server.asked(searches)

                status = 2
                session.requestsChanged()

                vm.seerr.items.first { items -> items.map { it.badge } == listOf(SeerrBadge.PENDING) }
                assertEquals("the library isn't asked again", before, rule.server.asked(searches))
                assertEquals(listOf("alien", "alien"), asked.toList())
            }
        }
}

package dev.bitstorm.sashimi.ui.search

import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.NoSeerrSettings
import dev.bitstorm.sashimi.NoTokens
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.search.RecentSearchPersistence
import dev.bitstorm.sashimi.core.search.RecentSearchStore
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrClient
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.session.JellyfinAccount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

/** What Seerr could add to a search. Its calls run on real IO threads, so each step waits for what it should show. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchElsewhereTest {
    @get:Rule val rule = ViewModelRule()

    private val asked = CopyOnWriteArrayList<String>()

    /** Seerr's status for the titles it finds: 2 is waiting for approval. */
    @Volatile private var status = 1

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
                        "/api/v1/search" ->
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
        block: suspend (SearchViewModel) -> Unit,
    ) {
        val history =
            object : RecentSearchPersistence {
                override fun load(): List<String> = emptyList()

                override fun save(searches: List<String>) = Unit
            }
        val vm = SearchViewModel(rule.server.client, RecentSearchStore(history), SeerrSearch(session))
        try {
            block(vm)
        } finally {
            answered.countDown()
            vm.viewModelScope.coroutineContext.job
                .cancelAndJoin()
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

                answered.countDown()
                vm.lists("$slowQuery elsewhere")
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

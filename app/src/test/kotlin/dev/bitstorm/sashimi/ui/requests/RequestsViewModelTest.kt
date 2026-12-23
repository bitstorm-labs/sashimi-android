package dev.bitstorm.sashimi.ui.requests

import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.NoSeerrSettings
import dev.bitstorm.sashimi.NoTokens
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.seerr.SeerrClient
import dev.bitstorm.sashimi.core.seerr.SeerrRequestFilter
import dev.bitstorm.sashimi.core.seerr.SeerrRequestList
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.session.JellyfinAccount
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import okhttp3.HttpUrl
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

/**
 * The Requests page follows the filter, the account and changes made
 * elsewhere. Seerr calls run on real IO threads, so each step waits for the
 * list to show its result.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RequestsViewModelTest {
    @get:Rule val rule = ViewModelRule()

    private val asked = CopyOnWriteArrayList<HttpUrl>()

    /** Request ids the server lists, per filter. */
    @Volatile private var requests: (filter: String?) -> List<Int> = { emptyList() }

    @Volatile private var found = ""

    @Volatile private var total: Int? = null

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val url = chain.request().url
                asked += url
                val body =
                    when (url.encodedPath) {
                        "/api/v1/auth/local" -> """{"id":7,"displayName":"mom","permissions":2}"""
                        "/api/v1/request" -> listing(requests(url.queryParameter("filter")))
                        "/api/v1/search" -> """{"page":1,"totalPages":1,"results":[$found]}"""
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

    private fun listing(ids: List<Int>) =
        ids.joinToString(prefix = """{"pageInfo":{"results":${total ?: ids.size}},"results":[""", postfix = "]}") {
            """{"id":$it,"status":1,"type":"movie","createdAt":"2026-11-01T10:00:00.000Z",""" +
                """"media":{"tmdbId":${100 + it},"mediaType":"movie","status":2},"requestedBy":{"id":7,"displayName":"mom"}}"""
        }

    private suspend fun signedIn(): SeerrSession =
        SeerrSession(
            NoSeerrSettings,
            NoTokens,
            clientFactory = { url, cookie -> SeerrClient(url, cookie, http) },
        ).also {
            it.useAccount(JellyfinAccount("https://jellyfin.test", "alice"))
            it.setServerAddress("https://seerr.test")
            it.signInLocal("mom@example.com", "pw")
            assertTrue(it.isActive)
        }

    /** Closes the page after [block], and waits for its IO calls to end: one that outlives the test has no Main to return to. */
    private suspend fun page(
        session: SeerrSession,
        block: suspend (RequestsViewModel) -> Unit,
    ) {
        val vm = RequestsViewModel(session)
        try {
            block(vm)
        } finally {
            vm.viewModelScope.coroutineContext.job
                .cancelAndJoin()
        }
    }

    private suspend fun RequestsViewModel.shows(vararg ids: Int): SeerrRequestList.State =
        list.state.first { s -> s.hasLoaded && !s.isLoading && s.rows.map { it.id } == ids.toList() }

    @Test
    fun `the list follows the filter picked, and a change made elsewhere`() =
        rule.test {
            requests = { if (it == "pending") listOf(2) else listOf(1, 2) }
            val session = signedIn()
            page(session) { vm ->
                vm.loadOnce()
                vm.shows(1, 2)

                vm.setFilter(SeerrRequestFilter.PENDING)
                vm.shows(2)

                // Approved on the title page, say.
                requests = { emptyList() }
                session.requestsChanged()
                vm.shows()
            }
        }

    @Test
    fun `a change on a long list asks for all that was shown`() =
        rule.test {
            requests = { (1..20).toList() }
            total = 50
            val session = signedIn()
            page(session) { vm ->
                vm.loadOnce()
                vm.shows(*(1..20).toList().toIntArray())
                requests = { (21..40).toList() }
                vm.loadMore(vm.list.rows.last())
                vm.shows(*(1..40).toList().toIntArray())

                requests = { (2..41).toList() }
                session.requestsChanged()
                vm.shows(*(2..41).toList().toIntArray())
                assertTrue("${asked.map { it.query }}", asked.any { it.queryParameter("take") == "40" })
            }
        }

    @Test
    fun `signing out empties the page`() =
        rule.test {
            requests = { listOf(1) }
            val session = signedIn()
            page(session) { vm ->
                vm.loadOnce()
                vm.shows(1)

                session.signOut()
                vm.shows()
            }
        }

    private fun TestScope.type(
        vm: RequestsViewModel,
        text: String,
    ) {
        vm.search(text)
        advanceTimeBy(200)
        runCurrent()
    }

    @Test
    fun `typing a title searches once, for what was typed last`() =
        rule.test {
            val vm = RequestsViewModel(signedIn())
            type(vm, "ali")
            type(vm, "alien")
            advanceTimeBy(200)
            assertEquals(
                "alien",
                vm.search.answer
                    .first { it != null }
                    ?.query,
            )

            assertEquals(listOf("alien"), asked.filter { it.encodedPath.endsWith("/search") }.map { it.queryParameter("query") })
        }

    @Test
    fun `what was found goes with the sign-in it was found for`() =
        rule.test {
            found = """{"id":1,"mediaType":"movie","title":"Salt and Thunder","mediaInfo":{"status":2}}"""
            val session = signedIn()
            page(session) { vm ->
                runCurrent()
                type(vm, "salt")
                advanceTimeBy(200)
                vm.search.items.first { it.size == 1 }

                session.useAccount(JellyfinAccount("https://jellyfin.test", "bob"))
                runCurrent()
                assertEquals(emptyList<Any>(), vm.search.items.value)

                session.setServerAddress("https://seerr.test")
                session.signInLocal("bob@example.com", "pw")
                runCurrent()
                advanceTimeBy(400)
                vm.search.items.first { it.size == 1 }
            }
        }
}

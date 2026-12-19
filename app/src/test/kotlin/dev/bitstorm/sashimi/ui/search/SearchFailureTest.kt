package dev.bitstorm.sashimi.ui.search

import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.core.search.RecentSearchPersistence
import dev.bitstorm.sashimi.core.search.RecentSearchStore
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.seerr.SeerrSettingsStore
import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

/** A search the server did not answer must not read as "No results found". */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchFailureTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val stub = StubJellyfin()
    private val itemsPath = "/Users/${StubJellyfin.USER}/Items"

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        Dispatchers.resetMain()
        main.close()
    }

    /** No Seerr account: the "Not in your library" row stays silent. */
    private fun noSeerr(): SeerrSearch {
        val settings =
            object : SeerrSettingsStore {
                override fun getString(key: String): String? = null

                override fun getInt(key: String): Int? = null

                override fun putString(
                    key: String,
                    value: String?,
                ) = Unit

                override fun putInt(
                    key: String,
                    value: Int?,
                ) = Unit
            }
        val cookies =
            object : TokenStore {
                override fun get(key: String): String? = null

                override fun save(
                    value: String,
                    key: String,
                ) = true

                override fun delete(key: String) = Unit
            }
        return SeerrSearch(SeerrSession(settings, cookies))
    }

    private fun viewModel() =
        SearchViewModel(
            stub.client(),
            RecentSearchStore(
                object : RecentSearchPersistence {
                    override fun load(): List<String> = emptyList()

                    override fun save(searches: List<String>) = Unit
                },
            ),
            noSeerr(),
        )

    @Test
    fun `a failed search is an error with a retry, not an empty answer`() {
        // 400: not retried by the client, so the test does not wait out backoff.
        stub.routes[itemsPath] = 400 to ""
        val vm = viewModel()

        runBlocking(main) { vm.onSearchTextChange("alien") }
        val failed = runBlocking { withTimeout(10_000) { vm.state.first { it.error != null } } }
        assertEquals(emptyList<Any>(), failed.results)

        stub.routes[itemsPath] = 200 to StubJellyfin.items("""{"Id":"a","Name":"Alien","Type":"Movie"}""")
        runBlocking(main) { vm.retry() }

        val answered = runBlocking { withTimeout(10_000) { vm.state.first { it.results.isNotEmpty() } } }
        assertNull(answered.error)
        assertEquals(listOf("a"), answered.results.map { it.id })
    }
}

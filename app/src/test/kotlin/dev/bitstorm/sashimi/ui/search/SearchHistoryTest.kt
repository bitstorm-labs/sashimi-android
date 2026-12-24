package dev.bitstorm.sashimi.ui.search

import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.search.RecentSearchPersistence
import dev.bitstorm.sashimi.core.search.RecentSearchStore
import dev.bitstorm.sashimi.core.search.ServerSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.seerr.SeerrSettingsStore
import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

/** The search history keeps queries by their own answer, however long the server takes over it. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchHistoryTest {
    private val main = StandardTestDispatcher()
    private val stub = StubJellyfin()

    /** While set, searches are sent but not answered; running them answers them. */
    private var held: MutableList<Runnable>? = null

    private val inline =
        object : AbstractExecutorService() {
            override fun execute(command: Runnable) {
                held?.add(command) ?: command.run()
            }

            override fun shutdown() = Unit

            override fun shutdownNow(): List<Runnable> = emptyList()

            override fun isShutdown() = false

            override fun isTerminated() = false

            override fun awaitTermination(
                timeout: Long,
                unit: TimeUnit,
            ) = true
        }

    private val client =
        JellyfinClient(
            deviceId = "test",
            httpClient =
                OkHttpClient
                    .Builder()
                    .dispatcher(Dispatcher(inline))
                    .addInterceptor(stub)
                    .build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = StubJellyfin.USER) }

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun finds(vararg ids: String) {
        val items = ids.map { """{"Id":"$it","Name":"$it","Type":"Movie"}""" }.toTypedArray()
        stub.routes["/Users/${StubJellyfin.USER}/Items"] = 200 to StubJellyfin.items(*items)
    }

    /** Lets everything held be answered. */
    private fun answer() {
        val waiting = held.orEmpty()
        held = null
        waiting.forEach(Runnable::run)
    }

    @Test
    fun `a slow query that finds nothing is not kept because of the results before it`() =
        runTest(main) {
            val vm = viewModel()
            finds("alien")
            vm.onSearchTextChange("alien")
            advanceUntilIdle()
            assertEquals(listOf("alien"), vm.recentSearches.value)

            held = mutableListOf()
            vm.onSearchTextChange("alienx")
            advanceTimeBy(5_000)
            finds()
            answer()
            advanceUntilIdle()

            assertEquals(listOf("alien"), vm.recentSearches.value)
        }

    @Test
    fun `a slow query that finds something is kept`() =
        runTest(main) {
            val vm = viewModel()
            held = mutableListOf()
            vm.onSearchTextChange("alien")
            advanceTimeBy(5_000)
            finds("alien")
            answer()
            advanceUntilIdle()

            assertEquals(listOf("alien"), vm.recentSearches.value)
        }

    private fun viewModel() =
        SearchViewModel(
            ServerSearch(client),
            RecentSearchStore(
                object : RecentSearchPersistence {
                    override fun load(): List<String> = emptyList()

                    override fun save(searches: List<String>) = Unit
                },
            ),
            SeerrSearch(
                SeerrSession(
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
                    },
                    object : TokenStore {
                        override fun get(key: String): String? = null

                        override fun save(
                            value: String,
                            key: String,
                        ) = true

                        override fun delete(key: String) = Unit
                    },
                ),
            ),
        )
}

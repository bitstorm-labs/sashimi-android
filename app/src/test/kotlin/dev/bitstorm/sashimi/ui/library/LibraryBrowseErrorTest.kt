package dev.bitstorm.sashimi.ui.library

import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.core.browse.LibrarySortPersistence
import dev.bitstorm.sashimi.core.browse.LibrarySortStore
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

/** A library whose pages fail must say so, not look like an empty library. */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryBrowseErrorTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val stub = StubJellyfin()
    private val itemsPath = "/Users/${StubJellyfin.USER}/Items"

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        Dispatchers.resetMain()
        main.close()
    }

    private fun viewModel(): LibraryBrowseViewModel {
        val noSavedSort =
            object : LibrarySortPersistence {
                override fun load(libraryId: String): String? = null

                override fun save(
                    libraryId: String,
                    value: String,
                ) = Unit
            }
        return LibraryBrowseViewModel(
            stub.client(),
            "lib1",
            "movies",
            sortStore = LibrarySortStore(noSavedSort),
            tvShuffleMode = { TvShuffleMode.entries.first() },
        )
    }

    private fun settle(vm: LibraryBrowseViewModel) = runBlocking { withTimeout(30_000) { vm.state.first { !it.isLoading } } }

    @Test
    fun `a failed load is an error with a retry, and the retry loads the items`() {
        // 400: not retried by the client, so the test does not wait out backoff.
        stub.routes[itemsPath] = 400 to ""
        val vm = viewModel()

        val failed = settle(vm)
        assertNotNull("the failure is shown", failed.error)
        assertEquals(emptyList<Any>(), failed.items)

        stub.routes[itemsPath] = 200 to StubJellyfin.items("""{"Id":"a","Name":"A","Type":"Movie"}""")
        runBlocking(main) { vm.retry() }

        val loaded = runBlocking { withTimeout(30_000) { vm.state.first { !it.isLoading && it.items.isNotEmpty() } } }
        assertNull(loaded.error)
        assertEquals(listOf("a"), loaded.items.map { it.id })
    }
}

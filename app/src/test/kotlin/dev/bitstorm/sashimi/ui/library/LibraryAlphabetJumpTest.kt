package dev.bitstorm.sashimi.ui.library

import dev.bitstorm.sashimi.core.browse.LibraryKey
import dev.bitstorm.sashimi.core.browse.LibraryLookStore
import dev.bitstorm.sashimi.core.browse.LibrarySortPersistence
import dev.bitstorm.sashimi.core.browse.LibrarySortStore
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors

/**
 * A name-sorted library of 1,000 items, paged by a fake server, so an
 * alphabet jump lands past what the background loader has fetched.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryAlphabetJumpTest {
    // 40 under "#", then about 40 per letter; no Q titles.
    private val sortNames: List<String> =
        (
            List(40) { "%010d film".format(it + 1) } +
                ('a'..'z').filter { it != 'q' }.flatMap { c -> List(40) { "$c film %03d".format(it) } }
        ).take(1000)
            .sorted()

    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    /** Item-page requests served (not counts or genres). */
    private val pageRequests =
        java.util.concurrent.atomic
            .AtomicInteger()

    private inner class FakeServer : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val url = chain.request().url
            val direction = url.queryParameter("SortOrder")
            // Every other title is a Drama, for the genre filter.
            val inGenre = sortNames.filterIndexed { i, _ -> url.queryParameter("Genres") == null || i % 2 == 0 }
            val ordered = if (direction == "Descending") inGenre.reversed() else inGenre
            val bound = url.queryParameter("NameLessThan")
            val body =
                if (url.encodedPath == "/Genres") {
                    """{"Items":[{"Id":"g","Name":"Drama"}],"TotalRecordCount":1}"""
                } else if (bound != null) {
                    """{"Items":[],"TotalRecordCount":${inGenre.count { it < bound }}}"""
                } else {
                    // Slow pages, so the background loader is still near the top.
                    Thread.sleep(30)
                    pageRequests.incrementAndGet()
                    val start = url.queryParameter("StartIndex")!!.toInt()
                    val limit = url.queryParameter("Limit")!!.toInt()
                    val page = ordered.drop(start).take(limit)
                    page.joinToString(prefix = """{"Items":[""", postfix = """],"TotalRecordCount":${inGenre.size}}""") {
                        """{"Id":"$it","Name":"$it","SortName":"$it","Type":"Movie"}"""
                    }
                }
            return Response
                .Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("ok")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private fun viewModel(): LibraryBrowseViewModel {
        val client =
            JellyfinClient(
                deviceId = "test",
                httpClient = OkHttpClient.Builder().addInterceptor(FakeServer()).build(),
            ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "u1") }
        val noSavedSort =
            object : LibrarySortPersistence {
                override fun load(key: String): String? = null

                override fun save(
                    key: String,
                    value: String,
                ) = Unit
            }
        return LibraryBrowseViewModel(
            client,
            LibraryKey("server", "lib1"),
            "movies",
            sortStore = LibrarySortStore(noSavedSort),
            lookStore = LibraryLookStore(SavedLooks()),
            tvShuffleMode = { TvShuffleMode.entries.first() },
        )
    }

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        Dispatchers.resetMain()
        main.close()
    }

    private fun jump(
        vm: LibraryBrowseViewModel,
        letter: Char,
    ): Int =
        runBlocking {
            withTimeout(10_000) {
                vm.state.first { it.items.isNotEmpty() }
                withContext(main) { vm.indexForLetter(letter, {}) }!!
            }
        }

    private fun settle(vm: LibraryBrowseViewModel) = runBlocking { withTimeout(20_000) { vm.state.first { !it.isLoading } } }

    @Test
    fun `a letter past the loaded pages is fetched and lands on its first item`() {
        val vm = viewModel()
        val index = jump(vm, 'M')
        val items = vm.state.value.items
        assertTrue("the target was loaded", index < items.size)
        assertEquals(sortNames.indexOfFirst { it.startsWith("m") }, index)
        assertTrue(items[index].sortName!!.startsWith("m"))
        assertTrue(items[index - 1].sortName!!.startsWith("l"))
        // M starts around item 520: paging 100 at a time would take six
        // requests. The pager stretched one to reach it instead.
        assertTrue("page requests: ${pageRequests.get()}", pageRequests.get() <= 4)

        // The background loader carries on from where the jump left it:
        // every item exactly once, in order.
        val done = settle(vm).items
        assertEquals(sortNames, done.map { it.sortName })
    }

    @Test
    fun `a letter with no items lands on the next one`() {
        val vm = viewModel()
        val index = jump(vm, 'Q')
        assertTrue(
            vm.state.value.items[index]
                .sortName!!
                .startsWith("r"),
        )
    }

    @Test
    fun `descending lands on the first item of the letter from the top`() {
        val vm = viewModel()
        runBlocking { withTimeout(10_000) { vm.state.first { it.items.isNotEmpty() } } }
        runBlocking { withContext(main) { vm.toggleDirection() } }
        val index = jump(vm, 'M')
        val items = vm.state.value.items
        assertTrue(items[index].sortName!!.startsWith("m"))
        assertTrue(items[index - 1].sortName!!.startsWith("n"))
        assertEquals(sortNames.reversed(), settle(vm).items.map { it.sortName })
    }

    @Test
    fun `hash is the top of an ascending grid`() {
        val vm = viewModel()
        assertEquals(0, jump(vm, '#'))
    }

    @Test
    fun `the jump counts within the genre filter`() {
        val vm = viewModel()
        runBlocking { withTimeout(10_000) { vm.state.first { it.items.isNotEmpty() } } }
        runBlocking { withContext(main) { vm.setGenre("Drama") } }
        val dramas = sortNames.filterIndexed { i, _ -> i % 2 == 0 }
        val index = jump(vm, 'M')
        assertEquals(dramas.indexOfFirst { it.startsWith("m") }, index)
        assertTrue(
            vm.state.value.items[index]
                .sortName!!
                .startsWith("m"),
        )
        assertEquals(dramas, settle(vm).items.map { it.sortName })
    }
}

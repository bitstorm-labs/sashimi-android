package dev.bitstorm.sashimi.ui.library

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
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * A long-press action on one poster (#316) refreshes that poster, not the
 * library: no spinner, no re-paging, the list (and so the scroll) intact.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryActionRefreshTest {
    private val names = List(250) { "film %03d".format(it) }
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val pageRequests = AtomicInteger()

    @Volatile private var playedNow = emptySet<String>()

    /** Delay per item page, so a test can act while paging is still going. */
    @Volatile private var pageDelayMs = 0L

    private inner class FakeServer : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val url = chain.request().url

            fun item(name: String) =
                """{"Id":"$name","Name":"$name","SortName":"$name","Type":"Movie","UserData":{"Played":${name in playedNow}}}"""
            val body =
                when {
                    url.encodedPath == "/Genres" -> """{"Items":[],"TotalRecordCount":0}"""
                    url.encodedPath == "/Users/u1/Items" -> {
                        pageRequests.incrementAndGet()
                        if (url.queryParameter("StartIndex") != "0") Thread.sleep(pageDelayMs)
                        val start = url.queryParameter("StartIndex")!!.toInt()
                        val limit = url.queryParameter("Limit")!!.toInt()
                        names.drop(start).take(limit).joinToString(
                            prefix = """{"Items":[""",
                            postfix = """],"TotalRecordCount":${names.size}}""",
                        ) { item(it) }
                    }
                    // getItem: the single-item refetch. No SortName, as the real call.
                    else -> {
                        val id = url.pathSegments.last().replace("%20", " ")
                        """{"Id":"$id","Name":"$id","Type":"Movie","UserData":{"Played":${id in playedNow}}}"""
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
                override fun load(libraryId: String): String? = null

                override fun save(
                    libraryId: String,
                    value: String,
                ) = Unit
            }
        return LibraryBrowseViewModel(
            client,
            "lib1",
            "movies",
            sortStore = LibrarySortStore(noSavedSort),
            tvShuffleMode = { TvShuffleMode.entries.first() },
        )
    }

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        Dispatchers.resetMain()
        main.close()
    }

    @Test
    fun `marking one item watched updates that card without reloading the library`() =
        runBlocking {
            val vm = viewModel()
            withTimeout(10_000) { vm.state.first { !it.isLoading && it.items.size == names.size } }
            val pagesBefore = pageRequests.get()
            val target = vm.state.value.items[200]

            playedNow = setOf(target.id)
            vm.refreshAfterAction(target)
            val after =
                withTimeout(10_000) {
                    vm.state.first { s ->
                        s.isLoading ||
                            s.items
                                .getOrNull(200)
                                ?.userData
                                ?.played == true
                    }
                }

            assertFalse("the grid must not fall back to the spinner", after.isLoading)
            assertEquals(names.size, after.items.size)
            assertEquals(pagesBefore, pageRequests.get())
            // Kept from the list item: the alphabet index reads it.
            assertEquals(target.sortName, after.items[200].sortName)
        }

    @Test
    fun `a card marked watched while later pages load stays marked`() =
        runBlocking {
            pageDelayMs = 400
            val vm = viewModel()
            // The first page is in; the rest are still coming.
            val first = withTimeout(10_000) { vm.state.first { it.items.isNotEmpty() } }
            val target = first.items[0]

            playedNow = setOf(target.id)
            vm.refreshAfterAction(target)
            withTimeout(10_000) {
                vm.state.first {
                    it.items
                        .firstOrNull()
                        ?.userData
                        ?.played == true
                }
            }

            // Every later page re-emits the whole list, page one as first fetched.
            val done = withTimeout(20_000) { vm.state.first { !it.isLoading && it.items.size == names.size } }
            assertEquals(true, done.items[0].userData?.played)
        }
}

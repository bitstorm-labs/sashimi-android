package dev.bitstorm.sashimi.ui.home

import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.home.HomeRowStore
import dev.bitstorm.sashimi.core.home.InMemoryHiddenSeriesStore
import dev.bitstorm.sashimi.core.lists.SharedListsService
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Home's reloads (#316): newest wins, rows refresh on return, no empty-state flash, lookups in parallel. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeReloadTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    /** Per-path answer; a null body is a 404. */
    @Volatile private var answer: (path: String, call: Int) -> String? = { _, _ -> null }
    private val calls = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
    private val peakInFlight = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()

    private inner class FakeServer : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val path = chain.request().url.encodedPath
            val call = calls.getOrPut(path) { AtomicInteger() }.getAndIncrement()
            val body = answer(path, call)
            return Response
                .Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(if (body == null) 404 else 200)
                .message("stub")
                .body((body ?: "").toResponseBody("application/json".toMediaType()))
                .build()
        }
    }

    private val client =
        JellyfinClient(
            deviceId = "test",
            httpClient = OkHttpClient.Builder().addInterceptor(FakeServer()).build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "u1") }

    private fun viewModel() =
        HomeViewModel(
            client,
            HomeRowSettings(
                object : HomeRowStore {
                    override fun load(): List<HomeRowConfig>? = null

                    override fun save(rows: List<HomeRowConfig>) = Unit
                },
            ),
            ContinueWatchingHides(InMemoryHiddenSeriesStore()),
            CoroutineScope(SupervisorJob()),
            sessionChanges = emptyFlow(),
            isOnline = MutableStateFlow(true),
            sharedLists = { SharedListsService(client) },
        )

    private fun views(vararg libs: Pair<String, String>) =
        libs.joinToString(prefix = """{"Items":[""", postfix = "]}") { (id, type) ->
            """{"Id":"$id","Name":"$id","CollectionType":"$type"}"""
        }

    private fun items(vararg json: String) =
        json.joinToString(prefix = """{"Items":[""", postfix = """],"TotalRecordCount":${json.size}}""")

    /** Counts concurrent requests of one [kind] while [block] runs. */
    private fun <T> measured(
        kind: String,
        block: () -> T,
    ): T {
        val now = inFlight.getOrPut(kind) { AtomicInteger() }.incrementAndGet()
        peakInFlight.getOrPut(kind) { AtomicInteger() }.accumulateAndGet(now, ::maxOf)
        Thread.sleep(150)
        return block().also { inFlight.getValue(kind).decrementAndGet() }
    }

    private fun peak(kind: String) = peakInFlight[kind]?.get() ?: 0

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        Dispatchers.resetMain()
        main.close()
    }

    @Test
    fun `Home starts out loading, so the empty-account message never flashes`() {
        assertTrue(viewModel().state.value.isLoading)
    }

    @Test
    fun `an older reload that answers last does not overwrite a newer one`() =
        runBlocking {
            val firstArrived = CountDownLatch(1)
            answer = { path, call ->
                when (path) {
                    "/Users/u1/Views" ->
                        if (call == 0) {
                            firstArrived.countDown()
                            Thread.sleep(800)
                            views("old" to "movies")
                        } else {
                            views("new" to "movies")
                        }
                    "/ContinueWatching", "/Users/u1/Items" -> items()
                    else -> null
                }
            }
            val vm = viewModel()
            withContext(main) { vm.loadContent() }
            assertTrue(firstArrived.await(5, TimeUnit.SECONDS))
            withContext(main) { vm.loadContent() }

            withTimeout(5_000) { vm.state.first { !it.isLoading && it.libraries.isNotEmpty() } }
            // Let the slow first answer land.
            Thread.sleep(1_200)
            val s = vm.state.value
            assertEquals(listOf("new"), s.libraries.map { it.id })
            assertNull(s.error)
        }

    @Test
    fun `returning to Home refreshes Recently Added and its new-episode badges`() =
        runBlocking {
            val latest =
                java.util.concurrent.atomic
                    .AtomicReference(items("""{"Id":"s1","Name":"s1","Type":"Series"}"""))
            answer = { path, _ ->
                when (path) {
                    "/Users/u1/Views" -> views("tv" to "tvshows")
                    "/ContinueWatching" -> items()
                    "/Users/u1/Items" -> latest.get()
                    else ->
                        if (path.startsWith("/Users/u1/Items/")) {
                            val id = path.substringAfterLast('/')
                            """{"Id":"$id","Name":"$id","Type":"Series","UserData":{"UnplayedItemCount":2}}"""
                        } else {
                            null
                        }
                }
            }
            val vm = viewModel()
            withContext(main) { vm.loadContent() }
            withTimeout(5_000) { vm.recentlyAdded.first { it["tv"]?.items?.size == 1 } }

            latest.set(items("""{"Id":"s2","Name":"s2","Type":"Series"}""", """{"Id":"s1","Name":"s1","Type":"Series"}"""))
            withContext(main) {
                vm.onScreenResumed() // the first resume is the initial load's
                vm.onScreenResumed() // back from playback
            }
            val row = withTimeoutOrNull(3_000) { vm.recentlyAdded.first { it["tv"]?.items?.size == 2 } }
            assertNotNull("the row kept its pre-playback content", row)
            assertEquals(mapOf("s2" to 2, "s1" to 2), row!!["tv"]!!.badgeCounts)
        }

    @Test
    fun `a failed refresh on return keeps the Recently Added row on screen`() =
        runBlocking {
            val latestFails =
                java.util.concurrent.atomic
                    .AtomicBoolean(false)
            answer = { path, _ ->
                when (path) {
                    "/Users/u1/Views" -> views("movies" to "movies")
                    "/ContinueWatching" -> items()
                    // null: a 404, the server failing this one call.
                    "/Users/u1/Items" -> if (latestFails.get()) null else items("""{"Id":"m1","Name":"m1","Type":"Movie"}""")
                    else -> null
                }
            }
            val vm = viewModel()
            withContext(main) { vm.loadContent() }
            withTimeout(5_000) { vm.recentlyAdded.first { it["movies"]?.items?.size == 1 } }
            val asked = { calls["/Users/u1/Items"]?.get() ?: 0 }
            val before = asked()

            latestFails.set(true)
            withContext(main) {
                vm.onScreenResumed() // the first resume is the initial load's
                vm.onScreenResumed() // back from playback
            }
            withTimeout(5_000) { while (asked() == before) kotlinx.coroutines.delay(10) }
            Thread.sleep(300)

            val row = withContext(main) { vm.recentlyAdded.value["movies"] }
            assertEquals(listOf("m1"), row?.items?.map { it.id })
            assertEquals(false, row?.failed)
        }

    @Test
    fun `badge counts and library names are looked up a few at a time, not one by one`() =
        runBlocking {
            val series = List(4) { "s$it" }
            answer = { path, _ ->
                when {
                    path == "/Users/u1/Views" -> views("tv" to "tvshows")
                    path == "/ContinueWatching" ->
                        items(*series.map { """{"Id":"e-$it","Name":"e","Type":"Episode","SeriesId":"$it"}""" }.toTypedArray())
                    path == "/Users/u1/Items" ->
                        items(*series.map { """{"Id":"$it","Name":"$it","Type":"Series"}""" }.toTypedArray())
                    path.endsWith("/Ancestors") ->
                        measured("ancestors") { """[{"Id":"tv","Name":"TV","Type":"CollectionFolder"}]""" }
                    path.startsWith("/Users/u1/Items/") ->
                        measured("getItem") { """{"Id":"x","Name":"x","Type":"Series","UserData":{"UnplayedItemCount":1}}""" }
                    else -> null
                }
            }
            val vm = viewModel()
            withContext(main) { vm.loadContent() }
            withTimeout(10_000) { vm.state.first { it.continueWatchingLibraryNames.size == series.size } }
            withTimeout(10_000) { vm.recentlyAdded.first { it["tv"]?.badgeCounts?.size == series.size } }
            assertTrue("peak concurrent ancestor lookups was ${peak("ancestors")}", peak("ancestors") > 1)
            assertTrue("peak concurrent badge lookups was ${peak("getItem")}", peak("getItem") > 1)
            assertEquals(series.associate { "e-$it" to "TV" }, vm.state.value.continueWatchingLibraryNames)
        }
}

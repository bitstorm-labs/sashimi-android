package dev.bitstorm.sashimi.ui.detail

import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executors

/** The detail page's failures: shown as failures, and never as another server's download. */
@OptIn(ExperimentalCoroutinesApi::class)
class DetailFailureTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val stub = StubJellyfin()
    private val user = StubJellyfin.USER

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() {
        Dispatchers.resetMain()
        main.close()
    }

    private fun movieDownload(server: String) =
        DownloadedItemEntity(
            itemId = "m1",
            name = "Downloaded Movie",
            itemType = "Movie",
            status = DownloadStatus.COMPLETED.wireName,
            serverId = server,
        )

    private fun viewModel(
        itemId: String,
        downloads: List<DownloadedItemEntity> = emptyList(),
        client: dev.bitstorm.sashimi.core.network.JellyfinClient = stub.client(),
    ) = runBlocking(main) { DetailViewModel(client, MutableStateFlow(downloads), itemId, serverId = "A") }

    private fun DetailViewModel.await(predicate: (DetailUiState) -> Boolean): DetailUiState =
        runBlocking { withTimeout(30_000) { state.first(predicate) } }

    private fun seriesRoutes() {
        stub.routes["/Users/$user/Items/s1"] = 200 to """{"Id":"s1","Name":"Show","Type":"Series"}"""
        stub.routes["/Shows/NextUp"] = 200 to StubJellyfin.items()
    }

    @Test
    fun `seasons that do not load are an error with a retry, not an empty show`() {
        seriesRoutes()
        stub.routes["/Shows/s1/Seasons"] = 400 to ""
        val vm = viewModel("s1")

        val failed = vm.await { it.contentError != null }
        assertEquals(emptyList<Any>(), failed.seasons)

        stub.routes["/Shows/s1/Seasons"] = 200 to StubJellyfin.items("""{"Id":"se1","Name":"Season 1","Type":"Season","IndexNumber":1}""")
        stub.routes["/Shows/s1/Episodes"] = 200 to StubJellyfin.items("""{"Id":"e1","Name":"Pilot","Type":"Episode","SeasonId":"se1"}""")
        runBlocking(main) { vm.retryContent() }

        val loaded = vm.await { it.episodes.isNotEmpty() }
        assertNull(loaded.contentError)
        assertEquals(listOf("e1"), loaded.episodes.map { it.id })
    }

    @Test
    fun `episodes that do not load are an error, not an empty season`() {
        seriesRoutes()
        stub.routes["/Shows/s1/Seasons"] = 200 to StubJellyfin.items("""{"Id":"se1","Name":"Season 1","Type":"Season","IndexNumber":1}""")
        stub.routes["/Shows/s1/Episodes"] = 400 to ""
        val vm = viewModel("s1")

        val failed = vm.await { it.contentError != null }
        assertEquals(emptyList<Any>(), failed.episodes)
    }

    @Test
    fun `a failed favorite toggle says so`() {
        stub.routes["/Users/$user/Items/m1"] = 200 to """{"Id":"m1","Name":"Movie","Type":"Movie"}"""
        stub.routes["POST /Users/$user/FavoriteItems/m1"] = 500 to ""
        val vm = viewModel("m1")
        vm.await { it.item != null }

        runBlocking(main) { vm.toggleFavorite() }

        assertNotNull(vm.await { it.error != null }.error)
    }

    @Test
    fun `a server error on first load is not answered with the download's offline page`() {
        // A 404 is an answer: the server is there. The download must not stand in.
        stub.routes["/Users/$user/Items/m1"] = 404 to ""
        val vm = viewModel("m1", downloads = listOf(movieDownload("A")))

        val failed = vm.await { !it.isLoading }
        assertNull(failed.item)
        assertNotNull(failed.error)
    }

    @Test
    fun `a failed refresh keeps the page without an error`() {
        stub.routes["/Users/$user/Items/m1"] = 200 to """{"Id":"m1","Name":"Movie","Type":"Movie"}"""
        val vm = viewModel("m1", downloads = listOf(movieDownload("A")))
        vm.await { it.item != null }
        val asks = { stub.requested.count { it == "GET /Users/$user/Items/m1" } }
        val before = asks()

        stub.routes["/Users/$user/Items/m1"] = 404 to ""
        runBlocking(main) { vm.reload() }
        runBlocking { withTimeout(10_000) { while (asks() == before) kotlinx.coroutines.delay(10) } }
        Thread.sleep(300)

        val after = runBlocking { withContext(main) { vm.state.value } }
        assertEquals("Movie", after.item?.name)
        assertNull(after.error)
    }

    /** No connection at all: what the offline fallback is for. */
    private fun unreachable() =
        dev.bitstorm.sashimi.core.network
            .JellyfinClient(
                deviceId = "test",
                httpClient =
                    okhttp3.OkHttpClient
                        .Builder()
                        .addInterceptor(Interceptor { throw IOException("no route") })
                        .build(),
            ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = user) }

    @Test
    fun `offline, the page is rebuilt from this server's download only`() {
        // Another server's download of the same item id is a different title.
        val other = viewModel("m1", downloads = listOf(movieDownload("B")), client = unreachable())
        val notOurs = other.await { !it.isLoading }
        assertNull(notOurs.item)

        val own = viewModel("m1", downloads = listOf(movieDownload("A")), client = unreachable())
        assertEquals("Downloaded Movie", own.await { !it.isLoading }.item?.name)
    }

    @Test
    fun `a proxy's 503 for a stopped server counts as unreachable`() {
        // Retried by the client first (about 7 s of backoff), then the download stands in.
        stub.routes["/Users/$user/Items/m1"] = 503 to ""
        val vm = viewModel("m1", downloads = listOf(movieDownload("A")))

        assertEquals("Downloaded Movie", vm.await { !it.isLoading }.item?.name)
    }
}

package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executors

/** "Keep next episodes" beside a real [DownloadManager], set up as the app does: what a sync queues after a removal. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeepNextRemovedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = KeepNextEpisodesStore(InMemoryKeepNextEpisodesPersistence())
    private lateinit var db: DownloadDatabase
    private lateinit var repository: DownloadRepository
    private lateinit var manager: DownloadManager
    private lateinit var client: JellyfinClient

    /** Of the show's four episodes. */
    @Volatile
    private var watched = emptySet<String>()

    @Before
    fun setUp() {
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        }
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    if (request.requestUrl!!.encodedPath == "/Shows/show/Episodes") {
                        MockResponse().setBody(episodesJson())
                    } else {
                        MockResponse().setResponseCode(404)
                    }
            }
        server.start()
        client = JellyfinClient("device-1").apply { configure(server.url("/").toString().trimEnd('/'), "token", "user") }
        db =
            Room
                .inMemoryDatabaseBuilder(context, DownloadDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = DownloadRepository(db.downloadDao())
        manager =
            DownloadManager(
                context = context,
                repository = repository,
                fileManager = DownloadFileManager(context),
                clientFor = { client },
                networkMonitor = NetworkMonitor(context),
                authenticated = MutableStateFlow(false),
                scope = scope,
                tierEncodes = InMemoryTierEncodeLedger(),
                keepNext = store,
            )
        // Waits for what a manager does as it starts.
        runBlocking { withTimeout(30_000) { manager.performDownload(key("no-such-row"), isStopped = { false }) } }
        store.set(3, SERVER, "show", DownloadQuality.LOW)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
        db.close()
    }

    private fun key(id: String) = DownloadKey(SERVER, id)

    private fun episode(id: String) = BaseItemDto(id = id, name = id, type = ItemType.EPISODE, seriesId = "show")

    private fun episodesJson() =
        (1..4).joinToString(",", """{"Items":[""", """],"TotalRecordCount":4}""") {
            val played = if ("e$it" in watched) """"Played":true,"LastPlayedDate":"2099-01-01T00:00:00Z"""" else """"Played":false"""
            """{"Id":"e$it","Name":"e$it","Type":"Episode","SeriesId":"show","ParentIndexNumber":1,"IndexNumber":$it,"UserData":{$played}}"""
        }

    /** One pass, until its deletions and new rows are there. What it queued. */
    private suspend fun sync(): List<String> {
        val rows = repository.all()
        val queued = mutableListOf<String>()
        val deletes = mutableListOf<Job>()
        KeepNextEpisodesSync(
            store = store,
            clientFor = { client },
            downloads = { rows },
            enqueue = { items, quality, serverId ->
                queued += items.map { it.id }
                manager.enqueueDownloads(items, quality, serverId, byKeepNext = true)
            },
            delete = { deletes += manager.deleteForKeepNext(it) },
            isOnline = { true },
            scope = scope,
        ).runSync()
        withTimeout(20_000) {
            deletes.joinAll()
            queued.forEach { awaitRow(it) }
        }
        return queued
    }

    private suspend fun awaitRow(id: String) = withTimeout(20_000) { while (repository.get(key(id)) == null) delay(10) }

    private suspend fun remove(id: String) = withTimeout(20_000) { manager.delete(key(id)).join() }

    @Test
    fun `an episode whose download the user deleted isn't queued again, and keeps its place`() =
        runBlocking {
            assertEquals(listOf("e1", "e2", "e3"), sync())
            remove("e2")

            assertEquals(emptyList<String>(), sync())

            watched = setOf("e1")
            assertEquals("the window moves on past it", listOf("e4"), sync())
        }

    @Test
    fun `one the user downloads again is looked after again`() =
        runBlocking {
            sync()
            remove("e2")
            manager.enqueueDownload(episode("e2"), DownloadQuality.LOW, SERVER)
            awaitRow("e2")
            // Gone without the user removing it.
            repository.delete(key("e2"))

            assertEquals(listOf("e2"), sync())
        }

    @Test
    fun `one it cleared itself isn't taken for removed by the user`() =
        runBlocking {
            sync()
            watched = setOf("e1")
            assertEquals(listOf("e4"), sync())
            assertEquals(null, repository.get(key("e1")))

            watched = emptySet()
            assertEquals("marked unwatched, it is next again", listOf("e1"), sync())
        }

    @Test
    fun `turning it off and on again starts afresh`() =
        runBlocking {
            sync()
            remove("e2")
            store.set(0, SERVER, "show")
            store.set(3, SERVER, "show")

            assertEquals(listOf("e2"), sync())
        }

    @Test
    fun `deleting every download turns it off`() =
        runBlocking {
            sync()
            withTimeout(20_000) { manager.deleteAll().join() }

            assertEquals(emptyList<String>(), sync())
            assertEquals(emptyList<KeepNextEpisodesSetting>(), store.active)
        }

    @Test
    fun `a server that is gone takes its shows along, and no other's`() =
        runBlocking {
            store.set(1, "server-b", "show")

            manager.serverRemoved(SERVER)

            assertEquals(listOf("server-b"), store.active.map { it.serverId })
        }

    private companion object {
        const val SERVER = "server-a"
    }
}

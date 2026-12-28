package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Data
import androidx.work.ListenableWorker.Result
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import androidx.work.workDataOf
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** The worker as WorkManager builds it: by class name, through [DownloadWorkerFactory]. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadWorkerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val key = DownloadKey("server-a", "item-1")
    private lateinit var db: DownloadDatabase
    private lateinit var repository: DownloadRepository
    private lateinit var manager: DownloadManager

    /** How long each question about the title may take to connect. */
    private val connectLimits = CopyOnWriteArrayList<Int>()

    @Before
    fun setUp() {
        // No scheduler runs: these tests run the worker themselves.
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.requestUrl!!.encodedPath == "/Items/item-1/Download") {
                        MockResponse().setBody("video")
                    } else {
                        MockResponse().setResponseCode(404)
                    }
            }
        server.start()
        val http =
            OkHttpClient
                .Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .addInterceptor {
                    connectLimits += it.connectTimeoutMillis()
                    it.proceed(it.request())
                }.build()
        val client =
            JellyfinClient(
                "device-1",
                httpClient = http,
            ).apply { configure(server.url("/").toString().trimEnd('/'), "token", "user") }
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
            )
        // FAILED, so recovery never promotes it.
        runBlocking {
            repository.upsert(
                DownloadedItemEntity(
                    itemId = key.itemId,
                    name = "Movie",
                    itemType = "Movie",
                    status = DownloadStatus.FAILED.wireName,
                    quality = DownloadQuality.ORIGINAL.wireName,
                    dateAdded = 1,
                    serverId = key.serverId,
                ),
            )
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
        // Joined: a job still reading the closed database fails whichever test runs next.
        runBlocking { withTimeout(10_000) { scope.coroutineContext.job.cancelAndJoin() } }
        db.close()
    }

    private fun run(
        input: Data,
        manager: DownloadManager? = this.manager,
    ): Result =
        runBlocking {
            TestListenableWorkerBuilder<DownloadWorker>(context)
                .setInputData(input)
                .setWorkerFactory(DownloadWorkerFactory(TestNotificationWords) { manager })
                .build()
                .doWork()
        }

    private val input = workDataOf(DownloadWorker.KEY_ITEM_ID to key.itemId, DownloadWorker.KEY_SERVER_ID to key.serverId)

    @Test
    fun `the worker downloads its row through the manager it was given`() {
        assertEquals(Result.success(), run(input))

        assertEquals(DownloadStatus.COMPLETED, runBlocking { repository.get(key) }!!.downloadStatus)
    }

    @Test
    fun `a download has longer to connect than a page that is waiting`() {
        run(input)
        assertEquals(setOf(30_000), connectLimits.toSet())
    }

    @Test
    fun `work that starts before the app has built its manager is tried again`() {
        assertEquals(Result.retry(), run(input, manager = null))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `work from before downloads named their server does nothing`() {
        assertEquals(Result.success(), run(workDataOf(DownloadWorker.KEY_ITEM_ID to key.itemId)))
        assertEquals(0, server.requestCount)
    }
}

internal object TestNotificationWords : DownloadNotificationWords {
    override fun channelName() = "channel"

    override fun preparing() = "preparing"

    override fun percent(percent: Int) = "$percent%"
}

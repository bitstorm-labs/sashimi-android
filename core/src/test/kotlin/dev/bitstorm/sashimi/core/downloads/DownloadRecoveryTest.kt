package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker.Result
import androidx.work.WorkManager
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * WorkManager can start the process and a download in it while the manager is
 * still recovering from the last run. Recovery reads the rows, then puts the
 * ones cut off mid-flight back in the queue; what a download does in between
 * must not be undone by that. The tests hold recovery at exactly that point.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadRecoveryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val downloadsAsked = AtomicInteger()
    private val key = DownloadKey("server-a", "item-1")
    private val root = File(context.filesDir, "downloads")

    /** Swallows what recovery throws, as the app's own scope does. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> })
    private lateinit var db: DownloadDatabase
    private lateinit var dao: HeldRecoveryDao
    private lateinit var repository: DownloadRepository

    /** What the server answers a request for the video with. */
    @Volatile private var video = MockResponse().setResponseCode(500)

    /** The real table, with recovery stopped between reading the rows and writing to them. */
    private class HeldRecoveryDao(
        private val dao: DownloadDao,
    ) : DownloadDao by dao {
        val recoveryHasRead = CompletableDeferred<Unit>()
        val letRecoveryWrite = CompletableDeferred<Unit>()
        val recoveryWrote = CompletableDeferred<Unit>()

        /** A download has looked its row up; only a download does. */
        val downloadBegan = AtomicBoolean()

        /** When set, the next read of the whole table (recovery's first step) throws. */
        val failNextRead = AtomicBoolean()
        val readFailed = CompletableDeferred<Unit>()

        override suspend fun get(
            serverId: String,
            itemId: String,
        ): DownloadedItemEntity? {
            downloadBegan.set(true)
            return dao.get(serverId, itemId)
        }

        override suspend fun getAll(): List<DownloadedItemEntity> {
            if (failNextRead.getAndSet(false)) {
                readFailed.complete(Unit)
                error("the database would not open")
            }
            return dao.getAll()
        }

        override suspend fun updateStatus(
            serverId: String,
            itemId: String,
            status: String,
            error: String?,
        ) {
            val isRecovery = status == DownloadStatus.QUEUED.wireName
            if (isRecovery) {
                recoveryHasRead.complete(Unit)
                letRecoveryWrite.await()
            }
            dao.updateStatus(serverId, itemId, status, error)
            if (isRecovery) recoveryWrote.complete(Unit)
        }
    }

    @Before
    fun setUp() {
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        }
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.requestUrl!!.encodedPath != "/Items/item-1/Download") return MockResponse().setResponseCode(404)
                    downloadsAsked.incrementAndGet()
                    return video
                }
            }
        server.start()
        db =
            Room
                .inMemoryDatabaseBuilder(context, DownloadDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = HeldRecoveryDao(db.downloadDao())
        repository = DownloadRepository(dao)
        root.deleteRecursively()
    }

    @After
    fun tearDown() {
        dao.letRecoveryWrite.complete(Unit)
        scope.cancel()
        server.shutdown()
        db.close()
        root.deleteRecursively()
    }

    /** The app starts with a download the last run left mid-flight. */
    private suspend fun startApp(): DownloadManager {
        repository.upsert(
            DownloadedItemEntity(
                itemId = key.itemId,
                name = "Movie",
                itemType = "Movie",
                status = DownloadStatus.DOWNLOADING.wireName,
                quality = DownloadQuality.ORIGINAL.wireName,
                dateAdded = 1,
                serverId = key.serverId,
            ),
        )
        val client = JellyfinClient("device-1").apply { configure(server.url("/").toString().trimEnd('/'), "token", "user") }
        return DownloadManager(
            context = context,
            repository = repository,
            fileManager = DownloadFileManager(context),
            clientFor = { client },
            networkMonitor = NetworkMonitor(context),
            authenticated = MutableStateFlow(false),
            scope = scope,
            tierEncodes = InMemoryTierEncodeLedger(),
        )
    }

    /**
     * WorkManager runs the download. Returns at the first point it waits, so
     * [HeldRecoveryDao.downloadBegan] then says whether it went ahead of recovery.
     */
    private fun CoroutineScope.runWorker(manager: DownloadManager): Deferred<Result> =
        async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { manager.performDownload(key, isStopped = { false }) }

    /** Runs the download while recovery is held, and returns the row once both are done. */
    private suspend fun CoroutineScope.rowAfterDownloadDuringRecovery(): DownloadedItemEntity {
        val manager = startApp()
        dao.recoveryHasRead.await()
        val download = runWorker(manager)
        // Went ahead of recovery: let it end first, which is the order that lost its result.
        if (dao.downloadBegan.get()) download.await()
        dao.letRecoveryWrite.complete(Unit)
        dao.recoveryWrote.await()
        download.await()
        return repository.get(key)!!
    }

    @Test
    fun `a download that fails while the app is still recovering stays failed`() =
        runBlocking {
            withTimeout(30_000) {
                val row = rowAfterDownloadDuringRecovery()

                assertEquals(DownloadStatus.FAILED, row.downloadStatus)
                assertEquals(DownloadError.ServerError(500).stored, row.errorMessage)
                assertEquals(1, downloadsAsked.get())
            }
        }

    @Test
    fun `a download that finishes while the app is still recovering stays finished`() =
        runBlocking {
            withTimeout(30_000) {
                video = MockResponse().setBody("the whole video")

                val row = rowAfterDownloadDuringRecovery()

                assertEquals(DownloadStatus.COMPLETED, row.downloadStatus)
                assertEquals(1, downloadsAsked.get())
            }
        }

    @Test
    fun `downloads still run when recovery fails`() =
        runBlocking {
            withTimeout(30_000) {
                video = MockResponse().setBody("the whole video")
                dao.failNextRead.set(true)
                val manager = startApp()
                dao.readFailed.await()

                assertEquals(Result.success(), runWorker(manager).await())

                assertEquals(DownloadStatus.COMPLETED, repository.get(key)!!.downloadStatus)
            }
        }

    /** [remove] must end while recovery is held and the download waits for it, and leave nothing to download. */
    private fun removedDuringRecovery(remove: DownloadManager.() -> Job) =
        runBlocking {
            withTimeout(30_000) {
                val manager = startApp()
                dao.recoveryHasRead.await()
                val download = runWorker(manager)

                manager.remove().join()
                dao.letRecoveryWrite.complete(Unit)

                assertEquals(Result.success(), download.await())
                assertNull(repository.get(key))
                assertEquals(0, downloadsAsked.get())
            }
        }

    @Test
    fun `a cancel does not wait for recovery, and the download it removed never starts`() = removedDuringRecovery { cancel(key) }

    @Test
    fun `Delete All does not wait for recovery, and the downloads it removed never start`() = removedDuringRecovery { deleteAll() }
}

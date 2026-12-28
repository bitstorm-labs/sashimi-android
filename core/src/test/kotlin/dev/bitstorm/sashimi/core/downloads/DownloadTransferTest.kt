package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import dev.bitstorm.sashimi.core.model.ChapterInfo
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.playerChapters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs [DownloadManager.performDownload] against a local server, with a real
 * Room table and real files, for the transfer edge cases a pure test cannot
 * reach: resume, auth failure, truncated artwork and a cancel mid-transfer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadTransferTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: DownloadDatabase
    private lateinit var repository: DownloadRepository
    private lateinit var files: DownloadFileManager
    private lateinit var manager: DownloadManager
    private val root = File(context.filesDir, "downloads")
    private val ledger = InMemoryTierEncodeLedger()
    private val key = DownloadKey("server-a", "item-1")

    private val authenticated = MutableStateFlow(false)

    /** Path to response, for everything the download touches. */
    private val routes = mutableMapOf<String, () -> MockResponse>()

    /** As [routes], for an answer that depends on the request; asked first. */
    private val ranged = mutableMapOf<String, (RecordedRequest) -> MockResponse>()

    private val network by lazy { NetworkMonitor(context) }

    @Before
    fun setUp() {
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        }
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    ranged[request.requestUrl!!.encodedPath]?.invoke(request)
                        ?: routes[request.requestUrl!!.encodedPath]?.invoke()
                        ?: MockResponse().setResponseCode(404)
            }
        server.start()
        val client = JellyfinClient("device-1").apply { configure(server.url("/").toString().trimEnd('/'), "token", "user") }
        db =
            Room
                .inMemoryDatabaseBuilder(context, DownloadDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = DownloadRepository(db.downloadDao())
        files = DownloadFileManager(context)
        root.deleteRecursively()
        manager =
            DownloadManager(
                context = context,
                repository = repository,
                fileManager = files,
                clientFor = { client },
                networkMonitor = network,
                authenticated = authenticated,
                scope = scope,
                tierEncodes = ledger,
            )
        runBlocking { manager.awaitRecovery() }
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
        db.close()
        root.deleteRecursively()
    }

    private fun setOnline(isOnline: Boolean) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wifi = ShadowNetworkCapabilities.newInstance()
        if (isOnline) shadowOf(wifi).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, wifi)
        network.refresh()
    }

    /**
     * Waits for the recovery a new manager starts with, which would otherwise
     * run beside the test: it fails a finished row whose file is not written
     * yet, and deletes a file whose row is not. A download waits for it first,
     * and one without a row then has nothing to do.
     */
    private suspend fun DownloadManager.awaitRecovery() =
        withTimeout(30_000) { performDownload(DownloadKey("server-a", "no-such-row"), isStopped = { false }) }

    /** A FAILED row is never promoted, so no WorkManager worker races the test's own call. */
    private suspend fun insertRow(quality: DownloadQuality) =
        repository.upsert(
            DownloadedItemEntity(
                itemId = key.itemId,
                name = "Movie",
                itemType = "Movie",
                status = DownloadStatus.FAILED.wireName,
                quality = quality.wireName,
                dateAdded = 1,
                serverId = key.serverId,
            ),
        )

    private suspend fun download(isStopped: () -> Boolean = { false }): ListenableWorker.Result =
        withTimeout(30_000) { manager.performDownload(key, isStopped) }

    @Test
    fun `a leftover partial that is already whole is finished, not failed with 416`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            files.partialFile(key).writeBytes(ByteArray(1000) { 7 })
            routes["/Items/item-1/Download"] = {
                MockResponse().setResponseCode(416).addHeader("Content-Range", "bytes */1000")
            }

            download()

            val row = repository.get(key)!!
            assertEquals(row.errorMessage, DownloadStatus.COMPLETED, row.downloadStatus)
            assertEquals(1000L, files.localFile(key, "video.mp4")?.length())
        }

    @Test
    fun `a 416 for a partial that does not match the file starts over instead of finishing`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            files.partialFile(key).writeBytes(ByteArray(1000))
            routes["/Items/item-1/Download"] = {
                MockResponse().setResponseCode(416).addHeader("Content-Range", "bytes */800")
            }

            download()

            assertEquals(DownloadStatus.FAILED, repository.get(key)!!.downloadStatus)
            assertNull(files.localFile(key, "video.mp4"))
            // Retry then starts from byte 0 rather than asking for the same bad range.
            assertFalse(files.partialFile(key).exists())
        }

    @Test
    fun `its chapters are saved with it, and it plays with them without the server`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            routes["/Items/item-1/Download"] = { MockResponse().setBody("video") }
            routes["/Users/user/Items/item-1"] = {
                MockResponse().setBody(
                    """{"Id":"item-1","Name":"Movie","Chapters":[{"StartPositionTicks":0,"Name":"Opening"},""" +
                        """{"StartPositionTicks":6000000000,"Name":"The Storm"}]}""",
                )
            }
            download()
            val offline = OfflineReconstruction.asBaseItemDto(repository.get(key)!!)
            assertEquals(listOf(PlayerChapter("Opening", 0), PlayerChapter("The Storm", 600_000)), offline.playerChapters())
        }

    @Test
    fun `a server that doesn't say its chapters doesn't fail the download`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            routes["/Items/item-1/Download"] = { MockResponse().setBody("video") }
            download()
            val row = repository.get(key)!!
            assertEquals(DownloadStatus.COMPLETED, row.downloadStatus)
            assertNull("so that they are saved when it says", row.chapters)
        }

    @Test
    fun `fetched again without an answer, it keeps the ones it has`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            manager.saveChapters(key, listOf(ChapterInfo(0, "Opening"), ChapterInfo(6_000_000_000, "The Storm")))
            routes["/Items/item-1/Download"] = { MockResponse().setBody("video") }
            download()
            assertEquals(listOf("Opening", "The Storm"), repository.get(key)!!.chapters?.map { it.name })
        }

    @Test
    fun `the player is opened on the server whose download plays`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)

            suspend fun plays(on: String) =
                withTimeout(10_000) {
                    while (manager.serverOfPlayable("item-1", activeServerId = "active") != on) delay(10)
                }
            assertEquals("nothing is finished", null, manager.serverOfPlayable("item-1", "active"))
            repository.updateStatus(key, DownloadStatus.COMPLETED)
            plays(on = key.serverId)
            repository.upsert(repository.get(key)!!.copy(serverId = "active", dateAdded = Long.MAX_VALUE))
            plays(on = "active")
        }

    @Test
    fun `a revoked session says to reconnect rather than showing a bare 401`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            routes["/Items/item-1/Download"] = { MockResponse().setResponseCode(401) }

            download()

            val message = repository.get(key)!!.errorMessage.orEmpty()
            assertEquals(DownloadError.Reason.SIGNED_OUT.stored, message)
        }

    @Test
    fun `a poster cut off mid-transfer is not kept`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            routes["/Items/item-1/Download"] = { MockResponse().setBody(Buffer().write(ByteArray(500))) }
            routes["/Items/item-1/Images/Primary"] = {
                MockResponse()
                    .setBody(Buffer().write(ByteArray(64 * 1024)))
                    .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
            }

            download()

            val row = repository.get(key)!!
            assertEquals(DownloadStatus.COMPLETED, row.downloadStatus)
            assertNull(row.posterFileName)
            assertNull(files.localFile(key, DownloadFileManager.POSTER_NAME))
        }

    @Test
    fun `a poster that didn't come with the download is fetched later, its show's too`() =
        runBlocking {
            repository.upsert(
                DownloadedItemEntity(
                    itemId = key.itemId,
                    name = "Episode",
                    itemType = "Episode",
                    seriesId = "show-1",
                    status = DownloadStatus.FAILED.wireName,
                    quality = DownloadQuality.ORIGINAL.wireName,
                    dateAdded = 1,
                    serverId = key.serverId,
                ),
            )
            routes["/Items/item-1/Download"] = { MockResponse().setBody("video") }
            download()
            assertNull(files.localFile(key, DownloadFileManager.POSTER_NAME))

            routes["/Items/item-1/Images/Primary"] = { MockResponse().setBody("episode") }
            routes["/Items/show-1/Images/Primary"] = { MockResponse().setBody("show") }
            authenticated.value = true

            withTimeout(10_000) { while (files.localFile(key, DownloadFileManager.SERIES_POSTER_NAME) == null) delay(10) }
            assertEquals("episode", files.localFile(key, DownloadFileManager.POSTER_NAME)!!.readText())
            assertEquals("show", files.localFile(key, DownloadFileManager.SERIES_POSTER_NAME)!!.readText())
        }

    @Test
    fun `a poster the server failed to give is asked for again, and doesn't cost the show its own`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            repository.upsert(repository.get(key)!!.copy(itemType = "Episode", seriesId = "show-1"))
            routes["/Items/item-1/Download"] = { MockResponse().setBody("video") }
            routes["/Items/item-1/Images/Primary"] = { MockResponse().setResponseCode(503) }
            download()

            routes["/Items/show-1/Images/Primary"] = { MockResponse().setBody("show") }
            val asked = AtomicInteger()
            routes["/Items/item-1/Images/Primary"] = {
                if (asked.getAndIncrement() == 0) MockResponse().setResponseCode(503) else MockResponse().setBody("episode")
            }
            authenticated.value = true
            withTimeout(10_000) { while (files.localFile(key, DownloadFileManager.SERIES_POSTER_NAME) == null) delay(10) }

            // Gone and back: the server can be reached again.
            withTimeout(10_000) {
                while (files.localFile(key, DownloadFileManager.POSTER_NAME) == null) {
                    setOnline(false)
                    delay(20)
                    setOnline(true)
                    delay(20)
                }
            }
            assertEquals("episode", files.localFile(key, DownloadFileManager.POSTER_NAME)!!.readText())
        }

    @Test
    fun `a cancel during the transfer leaves no files and no ledger entry behind`() =
        runBlocking {
            insertRow(DownloadQuality.HIGH)
            routes["/Videos/item-1/stream.mp4"] = {
                MockResponse().setBody(Buffer().write(ByteArray(256 * 1024))).throttleBody(16 * 1024, 50, TimeUnit.MILLISECONDS)
            }

            // The worker has not noticed the cancel yet (isStopped stays false):
            // the window in which it used to finish and write after the wipe.
            val transfer = scope.async { download() }
            val partial = File(File(context.filesDir, "downloads"), "${DownloadLayout.itemPath(key)}/${DownloadFileManager.PARTIAL_NAME}")
            withTimeout(10_000) { while (partial.length() == 0L) delay(10) }
            val cancelled = manager.cancel(key)
            transfer.await()
            withTimeout(10_000) { cancelled.join() }

            assertNull(repository.get(key))
            assertFalse(key in ledger.keys.value)
            assertFalse(File(File(context.filesDir, "downloads"), DownloadLayout.itemPath(key)).exists())
        }

    @Test
    fun `delete all while a download saves its artwork leaves no files behind`() =
        runBlocking {
            insertRow(DownloadQuality.HIGH)
            routes["/Videos/item-1/stream.mp4"] = { MockResponse().setBody(Buffer().write(ByteArray(500))) }
            // Held after the video is in place: the worker is past its last check for a cancel.
            val savingArtwork = CountDownLatch(1)
            val release = CountDownLatch(1)
            routes["/Items/item-1/Images/Primary"] = {
                savingArtwork.countDown()
                release.await(20, TimeUnit.SECONDS)
                MockResponse().setBody(Buffer().write(ByteArray(100)))
            }
            routes["/Items/item-1/Images/Backdrop"] = { MockResponse().setBody(Buffer().write(ByteArray(100))) }

            val transfer = scope.async { download() }
            assertTrue(savingArtwork.await(20, TimeUnit.SECONDS))
            val deleted = manager.deleteAll()
            // The list and the space are cleared without waiting for the worker.
            withTimeout(10_000) { while (repository.get(key) != null || files.totalSize() > 0) delay(10) }
            release.countDown()
            transfer.await()
            withTimeout(10_000) { deleted.join() }

            assertEquals(0L, files.totalSize())
            assertNull(repository.get(key))
            assertFalse(key in ledger.keys.value)
        }

    @Test
    fun `delete all takes finished downloads and directories no row owns`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            files.videoFile(key, "video.mp4").writeBytes(ByteArray(10))
            files.videoFile(DownloadKey("server-b", "orphan"), "video.mp4").writeBytes(ByteArray(10))
            File(root, "legacy-item").apply { mkdirs() }.resolve("video.mp4").writeBytes(ByteArray(10))

            withTimeout(10_000) { manager.deleteAll().join() }

            assertEquals(0L, files.totalSize())
            assertTrue(repository.all().isEmpty())
        }

    /** Holds a download at its first byte, cancels it, queues it again, then lets the old run go on with [answer]. */
    private suspend fun requeuedMidRun(answer: () -> MockResponse): DownloadedItemEntity {
        insertRow(DownloadQuality.ORIGINAL)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        routes["/Items/item-1/Download"] = {
            started.countDown()
            release.await(20, TimeUnit.SECONDS)
            answer()
        }
        val transfer = scope.async { download() }
        assertTrue(started.await(20, TimeUnit.SECONDS))
        val cancelled = manager.cancel(key)
        withTimeout(10_000) { while (repository.get(key) != null) delay(10) }
        repository.upsert(queuedAgain)

        release.countDown()
        transfer.await()
        val row = repository.get(key)!!
        withTimeout(10_000) { cancelled.join() }
        return row
    }

    /** The newer row. FAILED so that it is never promoted: nothing but the old run can change it. */
    private val queuedAgain =
        DownloadedItemEntity(
            itemId = key.itemId,
            name = "Movie",
            itemType = "Movie",
            status = DownloadStatus.FAILED.wireName,
            errorMessage = "the new run's own",
            quality = DownloadQuality.ORIGINAL.wireName,
            dateAdded = 2,
            serverId = key.serverId,
        )

    @Test
    fun `a cancelled run still going does not mark the download queued again as its own`() =
        runBlocking {
            assertEquals(queuedAgain, requeuedMidRun { MockResponse().setBody(Buffer().write(ByteArray(300_000))) })
            assertNull(files.localFile(key, "video.mp4"))
        }

    @Test
    fun `a cancelled run that fails does not fail the download queued again`() =
        runBlocking {
            assertEquals(queuedAgain, requeuedMidRun { MockResponse().setResponseCode(403) })
        }

    @Test
    fun `a title queued again at another quality does not resume onto the cancelled run's bytes`() =
        runBlocking {
            insertRow(DownloadQuality.HIGH)
            // Some bytes, then a pause: the old run is mid-read when it is cancelled.
            routes["/Videos/item-1/stream.mp4"] = {
                MockResponse().setBody(Buffer().write(ByteArray(256 * 1024) { 1 })).throttleBody(64 * 1024, 2, TimeUnit.SECONDS)
            }
            val transfer = scope.async { download() }
            val partial = File(root, "${DownloadLayout.itemPath(key)}/${DownloadFileManager.PARTIAL_NAME}")
            withTimeout(10_000) { while (partial.length() == 0L) delay(10) }
            val cancelled = manager.cancel(key)
            withTimeout(10_000) { while (repository.get(key) != null) delay(10) }
            repository.upsert(queuedAgain)
            transfer.await()
            withTimeout(10_000) { cancelled.join() }

            val original = ByteArray(200_000) { (it * 31 / 7).toByte() }
            var range: String? = null
            ranged["/Items/item-1/Download"] = { request ->
                range = request.getHeader("Range")
                val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
                MockResponse()
                    .setResponseCode(if (from > 0) 206 else 200)
                    .setBody(Buffer().write(original.copyOfRange(from, original.size)))
            }
            download()

            assertEquals(DownloadStatus.COMPLETED, repository.get(key)!!.downloadStatus)
            assertNull(range)
            assertArrayEquals(original, files.localFile(key, "video.mp4")!!.readBytes())
        }

    @Test
    fun `a cancelled run saving its artwork does not finish the download queued again`() =
        runBlocking {
            insertRow(DownloadQuality.ORIGINAL)
            routes["/Items/item-1/Download"] = { MockResponse().setBody(Buffer().write(ByteArray(500))) }
            val savingArtwork = CountDownLatch(1)
            val release = CountDownLatch(1)
            routes["/Items/item-1/Images/Primary"] = {
                savingArtwork.countDown()
                release.await(20, TimeUnit.SECONDS)
                MockResponse().setResponseCode(404)
            }
            val transfer = scope.async { download() }
            assertTrue(savingArtwork.await(20, TimeUnit.SECONDS))
            val cancelled = manager.cancel(key)
            withTimeout(10_000) { while (repository.get(key) != null) delay(10) }
            repository.upsert(queuedAgain)

            release.countDown()
            transfer.await()
            withTimeout(10_000) { cancelled.join() }

            assertEquals(queuedAgain, repository.get(key))
        }

    @Test
    fun `a cancelled run that cannot save its file does not fail the download queued again`() =
        runBlocking {
            insertRow(DownloadQuality.HIGH)
            routes["/Videos/item-1/stream.mp4"] = { MockResponse().setBody(Buffer().write(ByteArray(500))) }
            // A directory in the video's place: the finished file cannot be moved there.
            files.videoFile(key, "video.mp4").resolve("in-the-way").mkdirs()
            // Queued again between the run's last check and the move.
            val requeues =
                object : InMemoryTierEncodeLedger() {
                    override fun mark(key: DownloadKey) {
                        super.mark(key)
                        runBlocking { repository.upsert(queuedAgain) }
                    }
                }
            val old =
                DownloadManager(
                    context,
                    repository,
                    files,
                    { JellyfinClient("device-1").apply { configure(server.url("/").toString().trimEnd('/'), "token", "user") } },
                    NetworkMonitor(context),
                    MutableStateFlow(false),
                    scope,
                    requeues,
                )

            withTimeout(30_000) { old.performDownload(key, { false }) }

            assertEquals(queuedAgain, repository.get(key))
        }

    @Test
    fun `an empty answer is a failure, not a finished download with nothing in it`() =
        runBlocking {
            insertRow(DownloadQuality.HIGH)
            routes["/Videos/item-1/stream.mp4"] = { MockResponse() }

            download()

            assertEquals(DownloadStatus.FAILED, repository.get(key)!!.downloadStatus)
            assertNull(files.localFile(key, "video.mp4"))
        }

    private suspend fun pendingPosition(ticks: Long) =
        repository.upsert(
            DownloadedItemEntity(
                itemId = key.itemId,
                name = "Movie",
                status = DownloadStatus.COMPLETED.wireName,
                serverId = key.serverId,
                localPositionTicks = ticks,
                pendingProgressSync = true,
            ),
        )

    private var stoppedReports = 0

    private fun serverUserData(json: String) {
        routes["/Users/user/Items/item-1"] = { MockResponse().setBody("""{"Id":"item-1","Name":"Movie","UserData":$json}""") }
        routes["/Sessions/Playing/Stopped"] = {
            stoppedReports++
            MockResponse().setResponseCode(204)
        }
    }

    @Test
    fun `an offline position behind what another device reached is not posted`() =
        runBlocking {
            pendingPosition(1_000)
            serverUserData("""{"PlaybackPositionTicks":5000,"Played":false}""")

            manager.syncPendingProgress()

            assertEquals(0, stoppedReports)
            // Settled: the server is ahead, so nothing is left to send.
            assertFalse(repository.get(key)!!.pendingProgressSync)
        }

    @Test
    fun `an offline position on a title another device finished is not posted`() =
        runBlocking {
            pendingPosition(1_000)
            serverUserData("""{"PlaybackPositionTicks":0,"Played":true}""")

            manager.syncPendingProgress()

            assertEquals(0, stoppedReports)
            assertFalse(repository.get(key)!!.pendingProgressSync)
        }

    @Test
    fun `an offline position ahead of the server is posted`() =
        runBlocking {
            pendingPosition(9_000)
            serverUserData("""{"PlaybackPositionTicks":5000,"Played":false}""")

            manager.syncPendingProgress()

            assertEquals(1, stoppedReports)
            assertFalse(repository.get(key)!!.pendingProgressSync)
        }

    @Test
    fun `an offline position stays pending when the server's own state cannot be read`() =
        runBlocking {
            pendingPosition(9_000)
            serverUserData("{}")
            routes["/Users/user/Items/item-1"] = { MockResponse().setResponseCode(500) }

            manager.syncPendingProgress()

            assertEquals(0, stoppedReports)
            assertTrue(repository.get(key)!!.pendingProgressSync)
        }

    @Test
    fun `a finished download whose file is gone is offered for retry, and one with its file is left alone`() =
        runBlocking {
            val gone = DownloadKey("server-a", "restored")
            val kept = DownloadKey("server-a", "kept")
            for (k in listOf(gone, kept)) {
                repository.upsert(
                    DownloadedItemEntity(
                        itemId = k.itemId,
                        name = k.itemId,
                        status = DownloadStatus.COMPLETED.wireName,
                        videoFileName = "video.mp4",
                        serverId = k.serverId,
                    ),
                )
            }
            files.videoFile(kept, "video.mp4").writeBytes(ByteArray(10))

            // Recovery runs when the manager is built (each app start).
            DownloadManager(context, repository, files, { null }, NetworkMonitor(context), MutableStateFlow(false), scope, ledger)
                .awaitRecovery()

            assertEquals(DownloadStatus.FAILED, repository.get(gone)!!.downloadStatus)
            assertEquals(DownloadError.Reason.MISSING_FILE.stored, repository.get(gone)!!.errorMessage)
            assertEquals(DownloadStatus.COMPLETED, repository.get(kept)!!.downloadStatus)
            assertEquals(10L, files.localFile(kept, "video.mp4")?.length())
        }
}

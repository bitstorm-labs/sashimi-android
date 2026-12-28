package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker.Result
import androidx.work.WorkManager
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.session.InMemoryRemovedServers
import dev.bitstorm.sashimi.core.session.LogoutReason
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.ServerStore
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.EmptyCoroutineContext

/**
 * The life of one download through [DownloadManager.performDownload]: what a
 * row, its files and the answer to WorkManager look like after a resume, a
 * server that ignores Range, a stop, a dropped connection, a cancel and a
 * restart of the app. A real Room table, real files and a local server.
 *
 * [DownloadTransferTest] holds the single-response edge cases (416, 401,
 * truncated artwork) and the offline-position sync.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadStateMachineTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: DownloadDatabase
    private lateinit var repository: DownloadRepository
    private lateinit var files: DownloadFileManager
    private lateinit var manager: DownloadManager
    private lateinit var client: JellyfinClient
    private val key = DownloadKey("server-a", "item-1")
    private val removedServers = InMemoryRemovedServers()
    private val root = File(context.filesDir, "downloads")

    /** Path to response, for everything the download touches; anything else is a 404. */
    private val routes = Collections.synchronizedMap(mutableMapOf<String, (RecordedRequest) -> MockResponse>())
    private val requests = Collections.synchronizedList(mutableListOf<RecordedRequest>())

    /** A file whose every offset is recognisable, so a wrong resume shows. */
    private val video = ByteArray(200_000) { (it * 31 / 7).toByte() }

    @Before
    fun setUp() {
        runCatching {
            WorkManager.initialize(context, Configuration.Builder().setExecutor(Executors.newSingleThreadExecutor()).build())
        }
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    return routes[request.requestUrl!!.encodedPath]?.invoke(request) ?: MockResponse().setResponseCode(404)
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
        root.deleteRecursively()
        files = DownloadFileManager(context)
        manager = manager()
        runBlocking { manager.awaitRecovery() }
    }

    /** What a manager does as it starts would otherwise run beside the test; a download waits for it first. */
    private suspend fun DownloadManager.awaitRecovery() =
        withTimeout(30_000) { performDownload(DownloadKey(key.serverId, "no-such-row"), isStopped = { false }) }

    private fun manager(clientFor: (String?) -> JellyfinClient? = { client }) =
        DownloadManager(
            context = context,
            repository = repository,
            fileManager = files,
            clientFor = clientFor,
            networkMonitor = NetworkMonitor(context),
            authenticated = MutableStateFlow(false),
            scope = scope,
            tierEncodes = InMemoryTierEncodeLedger(),
            removedServers = removedServers,
        )

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
        db.close()
        root.deleteRecursively()
    }

    /** A FAILED row is never promoted, so no WorkManager worker races the test's own call. */
    private suspend fun insertRow(
        quality: DownloadQuality = DownloadQuality.ORIGINAL,
        status: DownloadStatus = DownloadStatus.FAILED,
        itemId: String = key.itemId,
        dateAdded: Long = 1,
    ) = repository.upsert(
        DownloadedItemEntity(
            itemId = itemId,
            name = "Movie",
            itemType = "Movie",
            status = status.wireName,
            quality = quality.wireName,
            dateAdded = dateAdded,
            serverId = key.serverId,
        ),
    )

    private suspend fun download(
        failures: Int = 0,
        isStopped: () -> Boolean = { false },
    ): Result {
        files.forgetFailures(key)
        repeat(failures) { files.addFailure(key) }
        return withTimeout(30_000) { manager.performDownload(key, isStopped) }
    }

    private suspend fun row() = repository.get(key)

    private fun serve(respond: (RecordedRequest) -> MockResponse) {
        routes["/Items/item-1/Download"] = respond
    }

    private fun body(bytes: ByteArray) = MockResponse().setBody(Buffer().write(bytes))

    /** A static file server: honours `Range: bytes=N-` with a 206. */
    private fun ranged(request: RecordedRequest): MockResponse {
        val from =
            request
                .getHeader("Range")
                ?.removePrefix("bytes=")
                ?.removeSuffix("-")
                ?.toInt() ?: return body(video)
        return body(video.copyOfRange(from, video.size))
            .setResponseCode(206)
            .addHeader("Content-Range", "bytes $from-${video.size - 1}/${video.size}")
    }

    private fun savedVideo() = files.localFile(key, "video.mp4")?.readBytes()

    private suspend fun awaitUntil(condition: suspend () -> Boolean) = withTimeout(20_000) { while (!condition()) delay(10) }

    @Test
    fun `a partial is resumed from its last byte and completes as the whole file`() =
        runBlocking {
            insertRow()
            files.partialFile(key).writeBytes(video.copyOf(70_000))
            serve(::ranged)

            assertEquals(Result.success(), download())

            assertEquals("bytes=70000-", requests.first().getHeader("Range"))
            assertArrayEquals(video, savedVideo())
            val row = row()!!
            assertEquals(DownloadStatus.COMPLETED, row.downloadStatus)
            assertEquals(video.size.toLong(), row.totalBytes)
            assertEquals(1.0, row.progress, 0.0)
            assertFalse(files.partialFile(key).exists())
        }

    @Test
    fun `a server that ignores Range and sends the whole file does not get it appended to the partial`() =
        runBlocking {
            insertRow()
            files.partialFile(key).writeBytes(video.copyOf(70_000))
            serve { body(video) }

            assertEquals(Result.success(), download())

            assertEquals("bytes=70000-", requests.first().getHeader("Range"))
            assertArrayEquals(video, savedVideo())
        }

    @Test
    fun `a converted download starts over instead of asking for a range the server ignores`() =
        runBlocking {
            insertRow(DownloadQuality.HIGH)
            files.partialFile(key).writeBytes(ByteArray(70_000))
            routes["/Videos/item-1/stream.mp4"] = { body(video) }

            assertEquals(Result.success(), download())

            val asked = requests.first { it.requestUrl!!.encodedPath == "/Videos/item-1/stream.mp4" }
            assertNull(asked.getHeader("Range"))
            assertArrayEquals(video, savedVideo())
        }

    @Test
    fun `a stopped worker keeps what it has and the next run carries on from there`() =
        runBlocking {
            insertRow()
            serve(::ranged)
            var polls = 0

            assertEquals(Result.retry(), download(isStopped = { polls++ > 0 }))

            val kept = files.partialFile(key).length()
            assertTrue("some, not all, of the file was kept: $kept", kept in 1 until video.size)
            assertNull(savedVideo())
            assertEquals(DownloadStatus.DOWNLOADING, row()!!.downloadStatus)

            assertEquals(Result.success(), download(failures = 1))

            assertEquals("bytes=$kept-", requests.last { it.requestUrl!!.encodedPath.endsWith("/Download") }.getHeader("Range"))
            assertArrayEquals(video, savedVideo())
        }

    @Test
    fun `a dropped connection is retried, keeps its slot, and fails only when the retries are spent`() =
        runBlocking {
            insertRow()
            serve { body(video).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY) }

            assertEquals(Result.retry(), download())

            assertEquals(DownloadStatus.PREPARING, row()!!.downloadStatus)
            assertEquals(DownloadPhase.RETRYING, manager.live.value[key]?.phase)

            serve { MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST) }
            assertEquals(Result.failure(), download(failures = 3))

            assertEquals(DownloadStatus.FAILED, row()!!.downloadStatus)
            assertNull(manager.live.value[key])
        }

    @Test
    fun `a server error fails the download at once`() =
        runBlocking {
            insertRow()
            serve { MockResponse().setResponseCode(500) }

            assertEquals(Result.failure(), download())

            assertEquals(DownloadStatus.FAILED, row()!!.downloadStatus)
            assertEquals(DownloadError.ServerError(500).stored, row()!!.errorMessage)
        }

    @Test
    fun `a download whose server is signed out says so and asks no server`() =
        runBlocking {
            insertRow()
            manager = manager(clientFor = { null })

            assertEquals(Result.failure(), download())

            assertEquals(DownloadError.Reason.SIGNED_OUT.stored, row()!!.errorMessage)
            assertTrue(requests.isEmpty())
        }

    @Test
    fun `work left over for a removed download does nothing`() =
        runBlocking {
            assertEquals(Result.success(), download())

            assertTrue(requests.isEmpty())
            assertNull(row())
        }

    /** Starts a download held at its poster: the video is in place, the row not yet finished. */
    private suspend fun whileSavingArtwork(block: suspend () -> Unit) {
        val savingArtwork = CountDownLatch(1)
        val release = CountDownLatch(1)
        routes["/Items/item-1/Images/Primary"] = {
            savingArtwork.countDown()
            release.await(20, TimeUnit.SECONDS)
            body(ByteArray(100))
        }
        routes["/Items/item-1/Images/Backdrop"] = { body(ByteArray(100)) }
        val transfer = scope.async { download() }
        assertTrue(savingArtwork.await(20, TimeUnit.SECONDS))
        block()
        release.countDown()
        transfer.await()
    }

    @Test
    fun `a cancel while the finished file is being saved leaves neither row nor files`() =
        runBlocking {
            insertRow()
            serve(::ranged)
            lateinit var cancelled: kotlinx.coroutines.Job

            whileSavingArtwork {
                cancelled = manager.cancel(key)
                awaitUntil { row() == null }
            }
            withTimeout(10_000) { cancelled.join() }

            assertNull(row())
            assertEquals(0L, files.totalSize())
        }

    @Test
    fun `two downloads run at once and the third starts when one ends`() =
        runBlocking {
            val movies = List(3) { BaseItemDto(id = "m$it", name = "m$it", type = ItemType.MOVIE) }

            suspend fun waiting() = repository.all().filter { it.downloadStatus == DownloadStatus.QUEUED }.map { it.itemId }
            // Nothing answers, so whatever starts stays in flight.
            val release = CountDownLatch(1)
            movies.forEach { m ->
                routes["/Items/${m.id}/Download"] = {
                    release.await(20, TimeUnit.SECONDS)
                    MockResponse().setResponseCode(500)
                }
            }
            try {
                manager.enqueueDownloads(movies, DownloadQuality.ORIGINAL, key.serverId)
                awaitUntil { repository.all().size == 3 && waiting().size == 1 }
                val third = waiting().single()

                val ended = repository.all().first { it.itemId != third }
                repository.updateStatus(ended.key, DownloadStatus.FAILED, "gone")
                manager.onWorkFinished()

                assertEquals(emptyList<String>(), waiting())
            } finally {
                release.countDown()
            }
        }

    @Test
    fun `a transfer cut off by the app being killed is put back in flight at the next start`() =
        runBlocking {
            insertRow(status = DownloadStatus.DOWNLOADING)
            repository.updateProgress(key, DownloadStatus.DOWNLOADING, 0.5, 500, 1000)
            files.partialFile(key).writeBytes(ByteArray(500))
            routes["/Items/item-1/Download"] = { MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) }

            manager()

            awaitUntil { row()!!.downloadStatus == DownloadStatus.PREPARING }
            assertEquals("the bytes already here are kept for the resume", 500L, files.partialFile(key).length())
        }

    /** Signed in to the downloads' server; [scope] runs what follows a sign-out. */
    private suspend fun session(scope: CoroutineScope): SessionManager {
        val url = client.currentServerUrl!!
        val servers =
            object : ServerStore {
                override fun loadServers() = listOf(ServerConfig(key.serverId, "Attic", url, "maple", "user"))

                override fun saveServers(servers: List<ServerConfig>) = Unit

                override fun getActiveServerId() = key.serverId

                override fun setActiveServerId(id: String?) = Unit
            }
        val tokens =
            object : TokenStore {
                private var token: String? = "token"

                override fun get(key: String) = token

                override fun save(
                    value: String,
                    key: String,
                ) = true

                override fun delete(key: String) {
                    token = null
                }
            }
        return SessionManager(
            gateway = JellyfinClient("device-1"),
            serverStore = servers,
            tokenStore = tokens,
            scope = scope,
            main = EmptyCoroutineContext,
            removedServers = removedServers,
            onServerRemoved = { server, _ -> manager.serverRemoved(server.id) },
        ).also { it.restoreSession() }
    }

    /** Waits for everything started in this scope. */
    private suspend fun CoroutineScope.settle() {
        val job = coroutineContext.job
        job.children.forEach { it.join() }
    }

    /** One download in every state, and a failed one from another server. */
    private suspend fun insertOneOfEach() {
        DownloadStatus.entries.forEach { insertRow(status = it, itemId = it.wireName) }
        repository.upsert(repository.get(DownloadKey(key.serverId, "failed"))!!.copy(serverId = "server-b"))
        val finished = DownloadKey(key.serverId, "completed")
        repository.upsert(repository.get(finished)!!.copy(videoFileName = "video.mp4"))
        files.videoFile(finished, "video.mp4").writeBytes(ByteArray(10))
        files.partialFile(DownloadKey(key.serverId, "downloading")).writeBytes(ByteArray(500))
    }

    private suspend fun saved() = repository.all().map { "${it.serverId}/${it.itemId}" }.toSet()

    private suspend fun assertOnlyFinishedOnesLeft() {
        assertEquals(setOf("server-a/completed", "server-b/failed"), saved())
        awaitUntil { files.totalSize() == 10L }
        assertTrue(removedServers.pending().isEmpty())
    }

    @Test
    fun `signing out mid-transfer drops the download before the server is told`() =
        runBlocking {
            insertRow()
            serve(::ranged)
            val session = session(scope)
            val savedAtLogout = CompletableDeferred<Set<String>>()
            routes["/Sessions/Logout"] = {
                savedAtLogout.complete(runBlocking { saved() })
                MockResponse().setResponseCode(204)
            }

            whileSavingArtwork {
                session.logout()
                withTimeout(20_000) { savedAtLogout.await() }
            }

            assertEquals("gone before its token is", emptySet<String>(), savedAtLogout.await())
            // It used to be saved as finished, its subtitles missing.
            assertNull(row())
            awaitUntil { files.totalSize() == 0L }
        }

    @Test
    fun `removing a server drops its unfinished downloads and keeps the finished ones`() =
        runBlocking {
            insertOneOfEach()
            val removal = CoroutineScope(SupervisorJob() + Dispatchers.IO)

            session(removal).removeServer(key.serverId)
            removal.settle()

            assertOnlyFinishedOnesLeft()
        }

    @Test
    fun `an expired session keeps every download, also at the next start`() =
        runBlocking {
            insertOneOfEach()
            val before = saved()
            val expiry = CoroutineScope(SupervisorJob() + Dispatchers.IO)

            session(expiry).logout(LogoutReason.SESSION_EXPIRED)
            expiry.settle()
            assertEquals(before, saved())

            manager(clientFor = { null }).awaitRecovery()
            assertEquals(before, saved())
        }

    @Test
    fun `an app killed right after the removal drops the downloads at its next start`() =
        runBlocking {
            insertOneOfEach()
            val killed = CoroutineScope(SupervisorJob() + Dispatchers.IO).apply { cancel() }
            session(killed).removeServer(key.serverId)
            assertEquals("nothing ran yet", 6, saved().size)

            manager().awaitRecovery()

            assertOnlyFinishedOnesLeft()
        }

    private val notPlainIds = listOf("..", "", ".", "a/b", "../databases", "servers", "a b", "a".repeat(129))

    @Test
    fun `removing a server deletes only its own downloads, whatever its item ids look like`() =
        runBlocking {
            insertOneOfEach()
            notPlainIds.forEach { insertRow(itemId = it) }
            val outside = File(context.filesDir, "databases/keep").apply { parentFile?.mkdirs() }
            outside.writeBytes(ByteArray(10))
            val removal = CoroutineScope(SupervisorJob() + Dispatchers.IO)

            session(removal).removeServer(key.serverId)
            removal.settle()

            // One at a time, so the last one's files are gone when this returns.
            notPlainIds.forEach { withTimeout(10_000) { manager.cancel(DownloadKey(key.serverId, it)).join() } }
            assertOnlyFinishedOnesLeft()
            assertTrue(outside.exists())
            assertTrue(outside.parentFile!!.deleteRecursively())
        }

    private val episode = BaseItemDto(id = key.itemId, name = "Pilot", type = ItemType.EPISODE, seriesId = "show")

    /** "Keep next episodes" as the app sets it up, for a show whose one episode was watched long after its download. */
    private suspend fun keepNextOnceWatched() {
        routes["/Shows/show/Episodes"] = {
            MockResponse().setBody(
                """{"Items":[{"Id":"item-1","Name":"Pilot","Type":"Episode","SeriesId":"show","ParentIndexNumber":1,
                "UserData":{"Played":true,"LastPlayedDate":"2099-01-01T00:00:00Z"}}],"TotalRecordCount":1}""",
            )
        }
        val store = KeepNextEpisodesStore(InMemoryKeepNextEpisodesPersistence())
        store.set(1, key.serverId, "show")
        val rows = repository.all()
        val deletes = mutableListOf<Job>()
        KeepNextEpisodesSync(
            store = store,
            clientFor = { client },
            downloads = { rows },
            enqueue = { _, _, _ -> },
            delete = { deletes += manager.deleteForKeepNext(it) },
            isOnline = { true },
            scope = scope,
        ).runSync()
        withTimeout(20_000) { deletes.joinAll() }
    }

    @Test
    fun `keep next leaves an episode the user downloaded, also after a retry`() =
        runBlocking {
            manager.enqueueDownload(episode, DownloadQuality.ORIGINAL, key.serverId)
            awaitUntil { row() != null }
            repository.updateStatus(key, DownloadStatus.FAILED, "gone")
            manager.retry(key)
            awaitUntil { row()!!.errorMessage != "gone" }

            keepNextOnceWatched()

            assertNotNull(row())
        }

    @Test
    fun `keep next clears what it queued itself, also after the user's own was deleted`() =
        runBlocking {
            manager.enqueueDownload(episode, DownloadQuality.ORIGINAL, key.serverId)
            awaitUntil { row() != null }
            withTimeout(20_000) { manager.delete(key).join() }
            manager.enqueueDownloads(listOf(episode), DownloadQuality.ORIGINAL, key.serverId, byKeepNext = true)
            awaitUntil { row() != null }

            keepNextOnceWatched()

            assertNull(row())
        }

    @Test
    fun `keep next clears a download from before it was noted who queued it`() =
        runBlocking {
            insertRow()
            repository.upsert(row()!!.copy(seriesId = "show"))

            keepNextOnceWatched()

            assertNull(row())
        }

    @Test
    fun `an episode keep next queued is the user's once they download it too`() =
        runBlocking {
            insertRow(status = DownloadStatus.COMPLETED)
            repository.upsert(row()!!.copy(seriesId = "show", queuedByKeepNext = true))
            manager.enqueueDownload(episode, DownloadQuality.ORIGINAL, key.serverId)
            awaitUntil { row()!!.queuedByKeepNext == false }

            keepNextOnceWatched()

            assertNotNull(row())
        }

    /** The episode is asked for in the menu, where only what isn't here yet is queued. */
    @Test
    fun `a download the user asks for just as keep next is to clear it stays`() =
        runBlocking {
            insertRow(status = DownloadStatus.COMPLETED)
            repository.upsert(row()!!.copy(queuedByKeepNext = true))
            manager.noteByHand(listOf(key))
            awaitUntil { row()!!.queuedByKeepNext == false }

            manager.deleteForKeepNext(key).join()

            assertNotNull(row())
        }

    @Test
    fun `keep next never queues over a download that came in meanwhile`() =
        runBlocking {
            insertRow(dateAdded = 7)
            repository.noteByHand(key)

            manager.enqueueDownloads(
                listOf(episode, episode.copy(id = "item-2")),
                DownloadQuality.ORIGINAL,
                key.serverId,
                byKeepNext = true,
            )
            awaitUntil { repository.get(DownloadKey(key.serverId, "item-2")) != null }

            assertEquals(7L, row()!!.dateAdded)
            assertEquals(false, row()!!.queuedByKeepNext)
        }

    @Test
    fun `a title whose id is not a plain one fails when queued, and again on retry`() =
        runBlocking {
            val titles = notPlainIds.map { BaseItemDto(id = it, name = "Movie", type = ItemType.MOVIE) }

            suspend fun statuses() = repository.all().map { it.downloadStatus }

            manager.enqueueDownloads(titles, DownloadQuality.ORIGINAL, key.serverId)
            awaitUntil { repository.all().size == titles.size }
            assertEquals(titles.map { DownloadStatus.FAILED }, statuses())
            assertTrue(repository.all().all { !it.errorMessage.isNullOrBlank() })

            val retried = DownloadKey(key.serverId, "..")
            val reason = repository.get(retried)!!.errorMessage
            repository.updateStatus(retried, DownloadStatus.FAILED, "before the retry")
            manager.retry(retried)
            awaitUntil { repository.get(retried)!!.errorMessage == reason }
            assertEquals(titles.map { DownloadStatus.FAILED }, statuses())
            assertTrue(requests.isEmpty())
        }

    @Test
    fun `an over-long id queued by an earlier version fails instead of holding a slot`() =
        runBlocking {
            val long = DownloadKey(key.serverId, "a".repeat(20_000))
            insertRow(status = DownloadStatus.QUEUED, itemId = long.itemId)

            val error = runCatching { manager.onWorkFinished() }.exceptionOrNull()

            assertNull("$error, row left ${repository.get(long)!!.status}", error)
            assertEquals(DownloadStatus.FAILED, repository.get(long)!!.downloadStatus)
        }

    @Test
    fun `refused titles do not use up the slots of the ones queued behind them`() =
        runBlocking {
            listOf("a b", "a:b").forEach { insertRow(status = DownloadStatus.QUEUED, itemId = it) }
            insertRow(status = DownloadStatus.QUEUED, dateAdded = 2)

            manager.onWorkFinished()

            // Started, or failed for want of space on the test machine: no longer waiting either way.
            assertTrue(row()!!.downloadStatus != DownloadStatus.QUEUED)
        }

    @Test
    fun `a title never touches the files of one whose id cleans to the same name`() =
        runBlocking {
            val plain = DownloadKey(key.serverId, "a_b")
            val refused = DownloadKey(key.serverId, "a b")
            insertRow(itemId = plain.itemId)
            insertRow(itemId = refused.itemId)
            files.videoFile(plain, "video.mp4").writeBytes(ByteArray(10))
            files.partialFile(plain).writeBytes(ByteArray(10))

            repository.updateStatus(refused, DownloadStatus.FAILED, "before the retry")
            manager.retry(refused)
            awaitUntil { repository.get(refused)!!.errorMessage != "before the retry" }
            assertTrue("the partial after a retry", files.partialFile(plain).exists())

            withTimeout(10_000) { manager.cancel(refused).join() }
            assertNull(repository.get(refused))
            assertTrue("the video after a removal", files.localFile(plain, "video.mp4") != null)
            assertTrue("the partial after a removal", files.partialFile(plain).exists())

            withTimeout(10_000) { manager.cancel(plain).join() }
            assertEquals(0L, files.totalSize())
        }

    @Test
    fun `a finished download made before ids were checked still opens and deletes`() =
        runBlocking {
            val old = DownloadKey(key.serverId, "a b")
            insertRow(status = DownloadStatus.COMPLETED, itemId = old.itemId)
            repository.upsert(repository.get(old)!!.copy(videoFileName = "video.mp4"))
            files.videoFile(old, "video.mp4").writeBytes(ByteArray(10))

            manager().awaitRecovery()
            assertEquals(DownloadStatus.COMPLETED, repository.get(old)!!.downloadStatus)
            assertEquals(10L, files.localFile(old, "video.mp4")?.length())

            withTimeout(10_000) { manager.cancel(old).join() }
            assertNull(repository.get(old))
            assertEquals(0L, files.totalSize())
        }
}

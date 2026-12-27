package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.plex.Devices
import dev.bitstorm.sashimi.core.plex.FakePlex
import dev.bitstorm.sashimi.core.plex.PlexFixture
import dev.bitstorm.sashimi.core.plex.PlexPass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

private const val FILM = "47673"
private const val FILE = "/library/parts/83566/1700000000/file.mkv"
private const val HOUR = 36_000_000_000L

/** "Download over Mobile Data" and "Delete Downloads After Watching", for downloads from both kinds of server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadSettingsTest {
    @get:Rule val plex = FakePlex(isSecure = true)

    private val context: Context = ApplicationProvider.getApplicationContext()
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val root = File(context.filesDir, "downloads")
    private val web = MockWebServer()
    private val asked = CopyOnWriteArrayList<RecordedRequest>()
    private val routes = mutableMapOf<String, (RecordedRequest) -> MockResponse>()
    private val overMobileData = MutableStateFlow(true)
    private val deletesWatched = MutableStateFlow(false)
    private val authenticated = MutableStateFlow(true)
    private val said = CopyOnWriteArrayList<String>()
    private val jellyfin = DownloadKey("server-j", FILM)
    private val film = DownloadKey("server-p", FILM)
    private lateinit var db: DownloadDatabase
    private lateinit var repository: DownloadRepository
    private lateinit var files: DownloadFileManager
    private lateinit var manager: DownloadManager
    private lateinit var network: NetworkMonitor

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        plex.lending()
        web.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    asked += request
                    return routes[request.requestUrl!!.encodedPath]?.invoke(request) ?: MockResponse().setResponseCode(404)
                }
            }
        web.start()
        db =
            Room
                .inMemoryDatabaseBuilder(context, DownloadDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = DownloadRepository(db.downloadDao())
        files = DownloadFileManager(context)
        root.deleteRecursively()
        network = NetworkMonitor(context)
        use(TestNetwork.WIFI)
        manager = manager()
        scope.launch { manager.deletedAfterWatching.collect { said += it } }
    }

    private fun manager(): DownloadManager {
        val clients =
            mapOf(
                "server-p" to plex.client(plexPass = { PlexPass.ACTIVE }),
                "server-j" to JellyfinClient("device").apply { configure(web.url("/").toString().trimEnd('/'), "token", "user") },
            )
        return DownloadManager(
            context = context,
            repository = repository,
            fileManager = files,
            clientFor = clients::get,
            networkMonitor = network,
            authenticated = authenticated,
            scope = scope,
            tierEncodes = InMemoryTierEncodeLedger(),
            offlineProfile = { Devices.television() },
            allowsMobileData = overMobileData,
            deletesWatched = deletesWatched,
        ).also { runBlocking { withTimeout(30_000) { it.performDownload(DownloadKey("server-p", "none"), { false }) } } }
    }

    private fun end() = runBlocking { withTimeout(10_000) { scope.coroutineContext.job.cancelAndJoin() } }

    /** The app is ended and starts again. Two at once would write the same files. */
    private fun restart() {
        end()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        manager = manager()
    }

    @After
    fun tearDown() {
        end()
        web.shutdown()
        db.close()
        root.deleteRecursively()
    }

    private fun use(kind: TestNetwork?) {
        TestNetwork.use(context, kind)
        network.refresh()
    }

    private fun insert(
        key: DownloadKey,
        quality: DownloadQuality = DownloadQuality.ORIGINAL,
    ) = runBlocking {
        repository.upsert(
            DownloadedItemEntity(
                itemId = key.itemId,
                name = "Film",
                itemType = "Movie",
                status = DownloadStatus.PREPARING.wireName,
                quality = quality.wireName,
                runTimeTicks = HOUR,
                dateAdded = 1,
                serverId = key.serverId,
            ),
        )
    }

    private fun row(key: DownloadKey) = runBlocking { repository.get(key) }

    private fun download(
        key: DownloadKey,
        attempt: Int = 0,
    ): Result = runBlocking { withTimeout(30_000) { manager.performDownload(key, { false }, attempt) } }

    private fun until(condition: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!condition()) delay(10) } }

    /** Long enough for what was started beside the test to have shown. */
    private fun settle() = Thread.sleep(300)

    private fun says(key: DownloadKey) = ActiveDownloadText.of(row(key)!!, manager.live.value[key], manager.waiting.value).status

    private fun work(key: DownloadKey): WorkInfo? =
        WorkManager
            .getInstance(context)
            .getWorkInfosForUniqueWork(DownloadWorker.uniqueName(key))
            .get()
            .singleOrNull { !it.state.isFinished }

    private fun WorkInfo?.needs(): NetworkType? = this?.constraints?.requiredNetworkType

    private fun served(vararg paths: Pair<String, String>) =
        paths.forEach { (path, body) -> routes[path] = { MockResponse().setBody(body) } }

    /** The file from where it is asked for, slowly at first. */
    private val video = ByteArray(400_000) { (it * 31 / 7).toByte() }

    private fun MockResponse.withVideo(
        range: String?,
        isSlow: Boolean,
    ): MockResponse {
        val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0
        setResponseCode(if (from > 0) 206 else 200).setBody(Buffer().write(video.copyOfRange(from, video.size)))
        return if (isSlow) throttleBody(16 * 1024, 100, TimeUnit.MILLISECONDS) else this
    }

    // Mobile data

    @Test
    fun `nothing changes for who doesn't change it`() {
        use(TestNetwork.ROAMING)
        plex.answer(FILE, MockResponse().setBody("the film"))
        insert(film)
        assertEquals(Result.success(), download(film))
        assertEquals(DownloadStatus.COMPLETED, row(film)!!.downloadStatus)

        insert(jellyfin)
        runBlocking { repository.updateStatus(jellyfin, DownloadStatus.QUEUED) }
        runBlocking { manager.onWorkFinished() }
        assertEquals(NetworkType.CONNECTED, work(jellyfin).needs())
    }

    @Test
    fun `switched off, nothing is fetched on mobile data, and Wi-Fi starts it`() {
        overMobileData.value = false
        served("/Items/$FILM/Download" to "a film")
        plex.answer(FILE, MockResponse().setBody("the film"))
        for (kind in listOf(TestNetwork.MOBILE, TestNetwork.UNLIMITED_MOBILE, TestNetwork.ROAMING, TestNetwork.HOTSPOT)) {
            use(kind)
            until { manager.waiting.value == DownloadWait.WIFI }
            for (key in listOf(jellyfin, film)) {
                insert(key)
                assertEquals("$kind", Result.retry(), download(key))
                assertEquals("Waiting for Wi-Fi", says(key))
            }
        }
        assertTrue(asked.isEmpty() && plex.sent.isEmpty())
        assertNull(work(film))

        use(TestNetwork.WIFI)
        until { work(film) != null && work(jellyfin) != null }
        assertEquals("a phone that is asleep waits for Wi-Fi too", NetworkType.UNMETERED, work(film).needs())
        for (key in listOf(jellyfin, film)) {
            download(key)
            assertEquals(DownloadStatus.COMPLETED, row(key)!!.downloadStatus)
        }
    }

    /** Stops [key] under way with [change], and has it go on over Wi-Fi. */
    private fun pausedBy(
        key: DownloadKey,
        ranges: () -> List<String?>,
        change: () -> Unit,
    ) {
        insert(key)
        val transfer = scope.async { manager.performDownload(key, { false }) }
        val partial = files.partialFile(key)
        until { partial.length() > 0 }
        change()
        assertEquals(Result.retry(), runBlocking { withTimeout(5_000) { transfer.await() } })
        val arrived = partial.length()
        assertTrue("$arrived", arrived in 1 until video.size)
        until { manager.waiting.value == DownloadWait.WIFI }
        assertTrue(says(key), says(key).startsWith("Waiting for Wi-Fi"))

        use(TestNetwork.WIFI)
        assertEquals(Result.success(), download(key))
        assertEquals(listOf(null, "bytes=$arrived-"), ranges())
        assertArrayEquals(video, files.localFile(key, row(key)!!.videoFileName!!)!!.readBytes())
    }

    @Test
    fun `switching it off pauses what is under way, and it goes on where it was`() {
        use(TestNetwork.MOBILE)
        val path = "/Items/$FILM/Download"
        var isSlow = true
        routes[path] = { MockResponse().withVideo(it.getHeader("Range"), isSlow).also { isSlow = false } }
        pausedBy(jellyfin, { asked.filter { it.requestUrl!!.encodedPath == path }.map { it.getHeader("Range") } }) {
            overMobileData.value = false
        }
    }

    @Test
    fun `leaving the Wi-Fi pauses it as well`() {
        overMobileData.value = false
        val ranges = CopyOnWriteArrayList<String?>()
        plex.answering(FILE) { asked ->
            val range =
                asked.headers.entries
                    .firstOrNull { it.key.equals("Range", ignoreCase = true) }
                    ?.value
            ranges += range
            MockResponse().withVideo(range, isSlow = ranges.size == 1)
        }
        pausedBy(film, { ranges }) { use(TestNetwork.MOBILE) }
    }

    @Test
    fun `work already planned follows the switch, both ways`() {
        insert(film)
        runBlocking { repository.updateStatus(film, DownloadStatus.QUEUED) }
        use(null)
        runBlocking { manager.onWorkFinished() }
        val planned = work(film)!!
        assertEquals(NetworkType.CONNECTED, planned.needs())
        overMobileData.value = false
        until { work(film).needs() == NetworkType.UNMETERED }
        assertEquals("the same work", planned.id, work(film)!!.id)
        overMobileData.value = true
        until { work(film).needs() == NetworkType.CONNECTED }
    }

    @Test
    fun `being held up isn't an attempt that failed`() {
        overMobileData.value = false
        insert(film)
        use(TestNetwork.MOBILE)
        repeat(4) { download(film, attempt = it) }
        use(TestNetwork.WIFI)
        plex.answer(
            FILE,
            MockResponse().setBody("part").setHeader("Content-Length", "99").setSocketPolicy(
                okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AT_END,
            ),
        )
        assertEquals("its first failure is tried again", Result.retry(), download(film, attempt = 4))
        assertEquals(DownloadStatus.PREPARING, row(film)!!.downloadStatus)
    }

    private val subtitles =
        """{"MediaSources":[{"Id":"$FILM","MediaStreams":[
            {"Type":"Subtitle","Index":2,"Codec":"subrip","Language":"eng","DisplayTitle":"English"}]}]}"""

    @Test
    fun `pictures and subtitles wait as well, and come over Wi-Fi without the video`() {
        overMobileData.value = false
        val path = "/Items/$FILM/Download"
        served(
            "/Items/$FILM/Images/Primary" to "poster",
            "/Items/$FILM/Images/Backdrop" to "backdrop",
            "/Items/$FILM/PlaybackInfo" to subtitles,
            "/Videos/$FILM/$FILM/Subtitles/2/0/Stream.vtt" to "WEBVTT",
            "/Videos/$FILM/$FILM/Subtitles/2/Stream.vtt" to "WEBVTT",
            path to "a film",
        )
        val key = jellyfin
        insert(key)
        download(key)
        assertEquals("over Wi-Fi all of it comes at once", 1, row(key)!!.subtitles.size)

        // As it is when the network changed between the video and the rest.
        files.setLeftOut(key, true)
        listOf("poster.jpg", "backdrop.jpg").forEach { files.imageFile(key, it).delete() }
        runBlocking { repository.saveSubtitles(key, emptyList()) }
        use(TestNetwork.MOBILE)
        asked.clear()
        // The app starts anew on mobile data.
        restart()
        settle()
        assertTrue(asked.isEmpty())
        assertEquals(setOf(key), manager.leftOut.value)

        use(TestNetwork.WIFI)
        until { manager.leftOut.value.isEmpty() }
        assertEquals("poster", files.localFile(key, "poster.jpg")!!.readText())
        assertEquals("backdrop", files.localFile(key, "backdrop.jpg")!!.readText())
        assertEquals(1, row(key)!!.subtitles.size)
        assertTrue(asked.none { it.requestUrl!!.encodedPath == path })
    }

    @Test
    fun `a video that is there when the Wi-Fi goes is kept, and says what it lacks`() {
        overMobileData.value = false
        insert(film)
        // The partial is the whole file: only its end is asked for, and nothing is left to read.
        files.keepPartialOnlyOf(film, FILE)
        files.partialFile(film).writeText("the film")
        plex.answering(FILE) {
            use(TestNetwork.MOBILE)
            MockResponse().setResponseCode(416).addHeader("Content-Range", "bytes */8")
        }
        assertEquals(Result.success(), download(film))
        assertEquals(DownloadStatus.COMPLETED, row(film)!!.downloadStatus)
        assertEquals(setOf(film), manager.leftOut.value)
        assertTrue(plex.sent.none { it.path.startsWith("/photo") || it.path.startsWith("/library/streams") })

        plex.answer("/photo/:/transcode", MockResponse().setBody("picture"))
        plex.answer("/library/streams/1442535", MockResponse().setBody("1\n00:00:01,000 --> 00:00:02,000\nHello\n"))
        use(TestNetwork.WIFI)
        until { manager.leftOut.value.isEmpty() }
        assertEquals("picture", files.localFile(film, "poster.jpg")!!.readText())
        assertEquals(1, row(film)!!.subtitles.count { !it.isInVideo })
    }

    @Test
    fun `missing posters aren't looked for on mobile data`() {
        plex.answer(FILE, MockResponse().setBody("the film"))
        insert(film)
        download(film)
        overMobileData.value = false
        use(TestNetwork.MOBILE)
        plex.answer("/photo/:/transcode", MockResponse().setBody("picture"))
        plex.forget()
        use(null)
        use(TestNetwork.MOBILE)
        settle()
        assertTrue(plex.sent.isEmpty())
        use(TestNetwork.WIFI)
        until { files.localFile(film, "poster.jpg") != null }
    }

    @Test
    fun `a Plex server that prepares a video isn't asked about it on mobile data`() {
        overMobileData.value = false
        insert(film, DownloadQuality.HIGH)
        download(film)
        assertEquals("The server is preparing the video…", says(film))
        use(TestNetwork.MOBILE)
        plex.statuses[1] = "available"
        plex.forget()
        assertTrue("it is still waited for", runBlocking { manager.checkWaiting(isEveryone = true) })
        assertTrue(plex.sent.isEmpty())
        until { says(film) == "Waiting for Wi-Fi" }
        use(TestNetwork.WIFI)
        until { row(film)!!.downloadStatus == DownloadStatus.PREPARING }
    }

    // Delete after watching

    private fun finished(vararg keys: DownloadKey) =
        keys.forEach { key ->
            insert(key)
            files.videoFile(key, "video.mkv").writeText("video")
            runBlocking {
                repository.upsert(row(key)!!.copy(status = DownloadStatus.COMPLETED.wireName, videoFileName = "video.mkv"))
            }
        }

    @Volatile private var isPlayed = false
    private val stops = CopyOnWriteArrayList<String>()

    /** [line]: from which part of a title on the server calls it watched. */
    private fun jellyfinKnows(line: Double = 0.9) {
        routes["/Users/user/Items/$FILM"] = {
            MockResponse().setBody("""{"Id":"$FILM","Name":"Film","UserData":{"PlaybackPositionTicks":0,"Played":$isPlayed}}""")
        }
        routes["/Sessions/Playing/Stopped"] = { request ->
            val body = request.body.readUtf8()
            stops += body
            val ticks = Regex("\"PositionTicks\":(\\d+)").find(body)!!.groupValues[1].toLong()
            if (ticks >= HOUR * line) isPlayed = true
            MockResponse().setResponseCode(204)
        }
    }

    private fun watch(
        key: DownloadKey,
        part: Double,
        player: Any = this,
    ) {
        manager.nowPlaying(player, key)
        manager.savePlaybackPosition(key, (HOUR * part / 2).toLong())
        manager.savePlaybackPositionAndSync(key, (HOUR * part).toLong())
        manager.nowPlaying(player, null)
    }

    @Test
    fun `a watched download stays while the setting is off, and when it is turned on later`() {
        jellyfinKnows()
        finished(jellyfin)
        watch(jellyfin, 1.0)
        until { isPlayed && !row(jellyfin)!!.pendingProgressSync }
        deletesWatched.value = true
        runBlocking { manager.syncPendingProgress() }
        assertNotNull(row(jellyfin))
        assertTrue(said.isEmpty())
    }

    @Test
    fun `one that was watched goes once its server knows, and only that server's`() {
        jellyfinKnows()
        deletesWatched.value = true
        finished(jellyfin, film)
        watch(jellyfin, 0.95)
        until { row(jellyfin) == null }
        until { !File(root, DownloadLayout.itemPath(jellyfin)).exists() }
        until { said.isNotEmpty() }
        assertEquals(listOf("Deleted Film after watching"), said)
        assertEquals("told once", 1, stops.size)
        assertNotNull(row(film))
        assertNotNull(files.localFile(film, "video.mkv"))
    }

    @Test
    fun `one on a Plex server goes too, marked as watched there`() {
        deletesWatched.value = true
        plex.answer("/:/timeline", MockResponse())
        plex.answer("/:/scrobble", MockResponse())
        plex.answer("/:/progress", MockResponse())
        val watched = "\"viewCount\": 1,"
        val title = PlexFixture.text("metadata-movie").replace("\"duration\": 8580000", "\"duration\": 3600000")
        assertTrue(watched in title)
        plex.answering("/library/metadata/$FILM") {
            MockResponse().setBody(if (plex.sent("/:/scrobble").isEmpty()) title.replace(watched, "") else title)
        }
        finished(jellyfin, film)
        watch(film, 0.95)
        until { row(film) == null }
        assertEquals("once", 1, plex.sent("/:/scrobble").size)
        assertNotNull(row(jellyfin))
    }

    @Test
    fun `half watched it stays, also when it had been further`() {
        jellyfinKnows()
        deletesWatched.value = true
        finished(jellyfin)
        manager.nowPlaying(this, jellyfin)
        manager.savePlaybackPosition(jellyfin, (HOUR * 0.97).toLong())
        manager.savePlaybackPositionAndSync(jellyfin, HOUR / 2)
        manager.nowPlaying(this, null)
        until { stops.isNotEmpty() && !row(jellyfin)!!.pendingProgressSync }
        settle()
        assertNotNull(row(jellyfin))
    }

    @Test
    fun `one that is playing stays until the last player lets go of it`() {
        jellyfinKnows()
        deletesWatched.value = true
        finished(jellyfin)
        val small = Any()
        manager.nowPlaying(small, jellyfin)
        watch(jellyfin, 0.95)
        until { !row(jellyfin)!!.pendingProgressSync }
        runBlocking { manager.syncPendingProgress() }
        assertNotNull(row(jellyfin))
        // On to the next episode.
        manager.nowPlaying(small, film)
        until { row(jellyfin) == null }
    }

    @Test
    fun `watched where the server can't be reached it stays until the server has been told`() {
        deletesWatched.value = true
        finished(jellyfin)
        use(null)
        watch(jellyfin, 1.0)
        settle()
        use(TestNetwork.WIFI)
        settle()
        assertTrue("it couldn't be told", row(jellyfin)!!.pendingProgressSync)

        jellyfinKnows()
        restart()
        until { row(jellyfin) == null }
        assertTrue(isPlayed)
    }

    @Test
    fun `where the server draws the line later it stays until that is passed`() {
        jellyfinKnows(line = 0.98)
        deletesWatched.value = true
        finished(jellyfin)
        watch(jellyfin, 0.92)
        until { stops.isNotEmpty() && !row(jellyfin)!!.pendingProgressSync }
        runBlocking { manager.syncPendingProgress() }
        assertNotNull(row(jellyfin))

        watch(jellyfin, 1.0)
        until { row(jellyfin) == null }
    }

    @Test
    fun `turning it off forgets what was still to go`() {
        deletesWatched.value = true
        finished(jellyfin)
        use(null)
        watch(jellyfin, 1.0)
        until { files.isWatched(jellyfin) }
        deletesWatched.value = false
        until { !files.isWatched(jellyfin) }
        deletesWatched.value = true
        jellyfinKnows()
        use(TestNetwork.WIFI)
        until { isPlayed }
        settle()
        assertNotNull(row(jellyfin))
    }

    @Test
    fun `one fetched again after it was watched is there to be watched again`() {
        plex.answer(FILE, MockResponse().setBody("the film"))
        deletesWatched.value = true
        finished(film)
        use(null)
        watch(film, 1.0)
        until { files.isWatched(film) }
        authenticated.value = false
        use(TestNetwork.WIFI)
        manager.retry(film)
        until { row(film)!!.downloadStatus == DownloadStatus.PREPARING }
        download(film)
        assertEquals(DownloadStatus.COMPLETED, row(film)!!.downloadStatus)
        plex.answer("/:/timeline", MockResponse())
        plex.answer("/:/scrobble", MockResponse())
        plex.answer("/:/progress", MockResponse())
        runBlocking { manager.syncPendingProgress() }
        assertFalse(row(film)!!.pendingProgressSync)
        assertNotNull(files.localFile(film, "video.mkv"))
    }
}

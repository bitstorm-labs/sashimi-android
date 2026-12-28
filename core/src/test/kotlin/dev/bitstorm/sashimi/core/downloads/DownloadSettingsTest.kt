package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.plex.Devices
import dev.bitstorm.sashimi.core.plex.FakePlex
import dev.bitstorm.sashimi.core.plex.PlexFixture
import dev.bitstorm.sashimi.core.plex.PlexPass
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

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

    /** Runs as a row is deleted. */
    @Volatile private var deleting: suspend () -> Unit = {}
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
        val dao = db.downloadDao()
        repository =
            DownloadRepository(
                object : DownloadDao by dao {
                    override suspend fun delete(
                        serverId: String,
                        itemId: String,
                    ) {
                        deleting()
                        dao.delete(serverId, itemId)
                    }
                },
            )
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
        isStopped: Boolean = false,
    ): Result = runBlocking { withTimeout(30_000) { manager.performDownload(key, { isStopped }) } }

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
                assertEquals(ActiveDownloadText.Status.Waiting(DownloadWait.WIFI), says(key))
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
        assertTrue("${says(key)}", (says(key) as? ActiveDownloadText.Status.Waiting)?.wait == DownloadWait.WIFI)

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

    private fun broken() =
        MockResponse()
            .setBody("part")
            .setHeader("Content-Length", "99")
            .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END)

    private fun failsOnce(key: DownloadKey = film) {
        assertEquals("its first failure is tried again", Result.retry(), download(key))
        assertEquals(DownloadStatus.PREPARING, row(key)!!.downloadStatus)
    }

    /** Before anything of the video. */
    private fun cutOff(meanwhile: () -> Unit = {}) {
        routes["/Items/$FILM/Download"] = {
            meanwhile()
            MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)
        }
    }

    @Test
    fun `being held up isn't an attempt that failed, also after a restart`() {
        overMobileData.value = false
        insert(film)
        use(TestNetwork.MOBILE)
        repeat(4) { download(film) }
        restart()
        use(TestNetwork.WIFI)
        plex.answer(FILE, broken())
        failsOnce()
    }

    @Test
    fun `nor is being stopped`() {
        cutOff()
        insert(jellyfin)
        repeat(4) { assertEquals(Result.retry(), download(jellyfin, isStopped = true)) }
        failsOnce(jellyfin)
    }

    @Test
    fun `failures count over a restart, and not when it is asked for again`() {
        plex.answer(FILE, broken())
        insert(film)
        repeat(3) {
            failsOnce()
            restart()
        }
        assertEquals(Result.failure(), download(film))
        assertEquals(DownloadStatus.FAILED, row(film)!!.downloadStatus)
        manager.retry(film)
        until { row(film)!!.downloadStatus == DownloadStatus.PREPARING }
        failsOnce()

        repeat(2) { files.addFailure(film) }
        assertEquals(Result.failure(), download(film))
        manager.enqueueDownload(BaseItemDto(id = FILM, name = "Film"), DownloadQuality.ORIGINAL, film.serverId)
        until { row(film)!!.downloadStatus == DownloadStatus.PREPARING }
        failsOnce()
    }

    @Test
    fun `a connection that breaks because the Wi-Fi went is no failure`() {
        overMobileData.value = false
        // Changing the setting begins again what was started.
        settle()
        insert(jellyfin)
        repeat(3) { files.addFailure(jellyfin) }
        cutOff { use(TestNetwork.MOBILE) }
        assertEquals(Result.retry(), download(jellyfin))
        assertEquals(DownloadStatus.PREPARING, row(jellyfin)!!.downloadStatus)
        assertEquals(3, files.failures(jellyfin))
    }

    @Test
    fun `the network is looked at before each picture and subtitle`() {
        overMobileData.value = false
        val video = "/Items/$FILM/Download"
        val poster = "/Items/$FILM/Images/Primary"
        val streams = """{"Type":"Subtitle","Index":2,"Codec":"subrip"},{"Type":"Subtitle","Index":3,"Codec":"subrip"}"""
        val all =
            listOf(
                poster,
                "/Items/$FILM/Images/Backdrop",
                "/Items/$FILM/PlaybackInfo",
                "/Videos/$FILM/$FILM/Subtitles/2/Stream.vtt",
                "/Videos/$FILM/$FILM/Subtitles/3/Stream.vtt",
                // For the chapters.
                "/Users/user/Items/$FILM",
            )
        for (last in all.indices) {
            use(TestNetwork.WIFI)
            all.forEachIndexed { index, path ->
                routes[path] = {
                    if (index == last) use(TestNetwork.MOBILE)
                    MockResponse().setBody(
                        if ("Playback" in
                            path
                        ) {
                            """{"MediaSources":[{"Id":"$FILM","MediaStreams":[$streams]}]}"""
                        } else {
                            "x"
                        },
                    )
                }
            }
            served(video to "a film")
            asked.clear()
            insert(jellyfin)
            assertEquals(Result.success(), download(jellyfin))
            assertEquals(all.take(last + 1), asked.map { it.requestUrl!!.encodedPath } - video)
            val isAll = last == all.lastIndex
            assertEquals("the rest is still to come", if (isAll) emptySet() else setOf(jellyfin), manager.leftOut.value)
            runBlocking { manager.cancel(jellyfin).join() }
        }
    }

    @Test
    fun `and before each from a Plex server`() {
        overMobileData.value = false
        val item = "/library/metadata/$FILM"
        val subtitle = "/library/streams/1442535"
        val title = PlexFixture.text("metadata-movie")
        // Two pictures, what there is to fetch, the subtitle and the chapters.
        val all = listOf("/photo/:/transcode", "/photo/:/transcode", item, subtitle, item)
        for (last in all.indices) {
            use(TestNetwork.WIFI)
            val extras = CopyOnWriteArrayList<String>()
            var hasVideo = false

            fun answer(
                path: String,
                body: String,
            ) = plex.answering(path) {
                if (hasVideo) {
                    extras += path
                    if (extras.size == last + 1) use(TestNetwork.MOBILE)
                }
                MockResponse().setBody(body)
            }
            answer("/photo/:/transcode", "picture")
            answer(item, title)
            answer(subtitle, "1\n00:00:01,000 --> 00:00:02,000\nHello\n")
            plex.answering(FILE) {
                hasVideo = true
                MockResponse().setBody("the film")
            }
            insert(film)
            assertEquals(Result.success(), download(film))
            assertEquals(all.take(last + 1), extras)
            assertEquals("the rest is still to come", if (last == all.lastIndex) emptySet() else setOf(film), manager.leftOut.value)
            runBlocking { manager.cancel(film).join() }
        }
    }

    @Test
    fun `a download is in the list at once, however long the server takes to answer another`() {
        plex.answer("/library/sections", MockResponse().setResponseCode(503).setHeadersDelay(6, TimeUnit.SECONDS))
        insert(film)
        val waiting = scope.async { manager.performDownload(film, { false }) }
        until { plex.sent("/library/sections").isNotEmpty() }
        val failed = listOf("1", "2").map { DownloadKey("server-p", it) }
        failed.forEach {
            insert(it)
            runBlocking { repository.updateStatus(it, DownloadStatus.FAILED, "No.") }
        }
        val one = DownloadKey("server-p", "3")
        val several = DownloadKey("server-p", "4")
        manager.enqueueDownload(BaseItemDto(id = one.itemId, name = "One"), DownloadQuality.ORIGINAL, one.serverId)
        manager.enqueueDownloads(listOf(BaseItemDto(id = several.itemId, name = "Several")), DownloadQuality.ORIGINAL, several.serverId)
        manager.retry(failed[0])
        until { row(one) != null && row(several) != null && row(failed[0])!!.isActive }
        manager.retryAllFailed()
        until { row(failed[1])!!.isActive }
        assertFalse("and it still waits", waiting.isCompleted)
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
        assertNull(row(key)!!.chapters)
        served("/Users/user/Items/$FILM" to """{"Id":"$FILM","Name":"Film","Chapters":[{"StartPositionTicks":0,"Name":"Opening"}]}""")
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
        assertEquals(listOf("Opening"), row(key)!!.chapters?.map { it.name })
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
    fun `the network is looked at before each of them, too`() {
        overMobileData.value = false
        use(TestNetwork.MOBILE)
        settle()
        val posters = CopyOnWriteArrayList<String>()
        for (id in listOf(FILM, "show")) {
            routes["/Items/$id/Images/Primary"] = {
                posters += id
                if (posters.size == 1) use(TestNetwork.MOBILE)
                MockResponse().setBody("picture")
            }
        }
        finished(jellyfin)
        runBlocking { repository.upsert(row(jellyfin)!!.copy(itemType = "Episode", seriesId = "show")) }
        use(TestNetwork.WIFI)
        until { posters.isNotEmpty() }
        settle()
        assertEquals(listOf(FILM), posters)
        use(TestNetwork.WIFI)
        until { posters.size == 2 }
        assertEquals("show", posters.last())
    }

    @Test
    fun `a Plex server that prepares a video isn't asked about it on mobile data`() {
        overMobileData.value = false
        insert(film, DownloadQuality.HIGH)
        download(film)
        assertEquals(ActiveDownloadText.Status.PreparingOnServer, says(film))
        use(TestNetwork.MOBILE)
        plex.statuses[1] = "available"
        plex.forget()
        assertTrue("it is still waited for", runBlocking { manager.checkWaiting(isEveryone = true) })
        assertTrue(plex.sent.isEmpty())
        until { says(film) == ActiveDownloadText.Status.Waiting(DownloadWait.WIFI) }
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
        assertEquals(listOf("Film"), said)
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
    fun `an end saved while an earlier position is on its way is told as well`() {
        jellyfinKnows()
        val stopped = routes["/Sessions/Playing/Stopped"]!!
        routes["/Sessions/Playing/Stopped"] = {
            if (stops.isEmpty()) {
                manager.savePlaybackPosition(jellyfin, HOUR)
                until { row(jellyfin)!!.localPositionTicks == HOUR }
            }
            stopped(it)
        }
        finished(jellyfin)
        manager.nowPlaying(this, jellyfin)
        manager.savePlaybackPosition(jellyfin, HOUR / 2)
        until { row(jellyfin)!!.pendingProgressSync }
        repeat(2) { runBlocking { manager.syncPendingProgress() } }
        assertTrue("$stops", isPlayed)
        assertFalse(row(jellyfin)!!.pendingProgressSync)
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
        // Still offline: with a connection its server would be told first, and then it is gone.
        manager.retry(film)
        until { row(film)!!.downloadStatus == DownloadStatus.PREPARING }
        download(film)
        assertEquals(DownloadStatus.COMPLETED, row(film)!!.downloadStatus)
        plex.answer("/:/timeline", MockResponse())
        plex.answer("/:/scrobble", MockResponse())
        plex.answer("/:/progress", MockResponse())
        use(TestNetwork.WIFI)
        runBlocking { manager.syncPendingProgress() }
        assertFalse(row(film)!!.pendingProgressSync)
        assertNotNull(files.localFile(film, "video.mkv"))
    }

    @Test
    fun `fetched again it starts from the beginning, unless it was left halfway`() {
        for ((part, start) in listOf(1.0 to 0L, 0.5 to HOUR / 2)) {
            finished(film)
            runBlocking { repository.upsert(row(film)!!.copy(localPositionTicks = (HOUR * part).toLong())) }
            manager.retry(film)
            until { row(film)!!.isActive }
            assertEquals(start, row(film)!!.localPositionTicks)
        }
    }

    /** Watched to its end where the server can't be reached, so that only the download knows. */
    private fun watchedOffline() {
        use(null)
        finished(jellyfin)
        watch(jellyfin, 1.0)
        until { row(jellyfin)!!.localPositionTicks == HOUR }
        assertTrue(row(jellyfin)!!.pendingProgressSync)
    }

    @Test
    fun `fetched again, its server is still told that it was watched`() {
        watchedOffline()
        manager.retry(jellyfin)
        until { row(jellyfin)!!.isActive }
        assertEquals(HOUR, row(jellyfin)!!.localPositionTicks)
        // It fails, and is asked for from its own page.
        runBlocking { repository.updateStatus(jellyfin, DownloadStatus.FAILED, "No.") }
        manager.enqueueDownload(BaseItemDto(id = FILM, name = "Film", runTimeTicks = HOUR), DownloadQuality.LOW, jellyfin.serverId)
        until { row(jellyfin)!!.isActive }
        jellyfinKnows()
        use(TestNetwork.WIFI)
        until { isPlayed }
    }

    /** Somebody opens it again from its start, and leaves it at [part]. */
    private fun watchAgain(part: Double) {
        manager.nowPlaying(this, jellyfin)
        manager.startedPlaying(jellyfin, 0)
        manager.savePlaybackPosition(jellyfin, 0)
        manager.savePlaybackPositionAndSync(jellyfin, (HOUR * part).toLong())
        manager.nowPlaying(this, null)
    }

    private fun told() = stops.map { Regex("\"PositionTicks\":(\\d+)").find(it)!!.groupValues[1].toLong() }

    private fun isSettled() = !row(jellyfin)!!.pendingProgressSync

    @Test
    fun `watched and opened again where nobody can be told, it goes on from there, and its server hears of both`() {
        deletesWatched.value = true
        watchedOffline()
        watchAgain(0.01)
        until { row(jellyfin)!!.localPositionTicks == HOUR / 100 }
        // Days later, on the same trip. What a new start tells by itself could else still be the place before this one.
        authenticated.value = false
        restart()
        watchAgain(0.5)
        until { row(jellyfin)!!.localPositionTicks == HOUR / 2 }
        jellyfinKnows()
        authenticated.value = true
        use(TestNetwork.WIFI)
        until { isSettled() }
        assertEquals("watched once, then where they are now", listOf(HOUR, HOUR / 2), told())
        assertTrue(isPlayed)
        settle()
        assertNotNull("somebody is watching it again, so it isn't deleted", row(jellyfin))

        // All of that has been told: from here on it is as ever.
        watchAgain(0.6)
        until { row(jellyfin)!!.localPositionTicks == (HOUR * 0.6).toLong() && isSettled() }
        assertFalse(files.isEndUntold(jellyfin))
    }

    @Test
    fun `opened by mistake and left at its start, there is only the end to tell`() {
        watchedOffline()
        watchAgain(0.0)
        until { row(jellyfin)!!.localPositionTicks == 0L }
        jellyfinKnows()
        use(TestNetwork.WIFI)
        until { isSettled() }
        assertEquals(listOf(HOUR), told())
    }

    @Test
    fun `watched to its end a second time, its server is told once`() {
        watchedOffline()
        watchAgain(0.3)
        until { row(jellyfin)!!.localPositionTicks == (HOUR * 0.3).toLong() }
        watchAgain(1.0)
        until { row(jellyfin)!!.localPositionTicks == HOUR }
        jellyfinKnows()
        use(TestNetwork.WIFI)
        until { isSettled() }
        assertEquals(listOf(HOUR), told())
        assertFalse(files.isEndUntold(jellyfin))
    }

    @Test
    fun `an end whose newer place isn't taken isn't told again, and the place is`() {
        watchedOffline()
        watchAgain(0.5)
        until { row(jellyfin)!!.localPositionTicks == HOUR / 2 }
        jellyfinKnows()
        val stopped = routes["/Sessions/Playing/Stopped"]!!
        routes["/Sessions/Playing/Stopped"] = { if (isPlayed) MockResponse().setResponseCode(400) else stopped(it) }
        authenticated.value = false
        use(TestNetwork.WIFI)
        runBlocking { manager.syncPendingProgress() }
        assertEquals(listOf(HOUR), told())
        assertFalse(isSettled())
        routes["/Sessions/Playing/Stopped"] = stopped
        runBlocking { manager.syncPendingProgress() }
        assertEquals(listOf(HOUR, HOUR / 2), told())
        assertTrue(isSettled())
    }

    @Test
    fun `a place saved while the end is on its way is told after it`() {
        watchedOffline()
        jellyfinKnows()
        val stopped = routes["/Sessions/Playing/Stopped"]!!
        routes["/Sessions/Playing/Stopped"] = {
            if (stops.isEmpty()) {
                manager.nowPlaying(this, jellyfin)
                manager.startedPlaying(jellyfin, 0)
                manager.savePlaybackPosition(jellyfin, HOUR / 2)
                until { row(jellyfin)!!.localPositionTicks == HOUR / 2 }
            }
            stopped(it)
        }
        authenticated.value = false
        use(TestNetwork.WIFI)
        repeat(2) { runBlocking { manager.syncPendingProgress() } }
        assertEquals(listOf(HOUR, HOUR / 2), told())
        assertTrue(isSettled())
    }

    /** Watched, and then again to its half, with [answer] for the title once there is a network. */
    private fun watchedTwice(answer: Int) {
        authenticated.value = false
        watchedOffline()
        watchAgain(0.5)
        until { row(jellyfin)!!.localPositionTicks == HOUR / 2 }
        routes["/Users/user/Items/$FILM"] = { MockResponse().setResponseCode(answer) }
        use(TestNetwork.WIFI)
        runBlocking { manager.syncPendingProgress() }
        assertFalse(isSettled())
    }

    private fun assertForgotten() {
        assertTrue(isSettled())
        assertFalse(files.isEndUntold(jellyfin))
        assertEquals("where they are stays", HOUR / 2, row(jellyfin)!!.localPositionTicks)
        assertTrue(stops.isEmpty())
    }

    @Test
    fun `a title that is gone from its server has nobody to tell`() {
        // Whatever answers here knows nothing at all, so it isn't the server.
        watchedTwice(answer = 404)
        served("/Users/user/Views" to """{"Items":[],"TotalRecordCount":0}""")
        runBlocking { manager.syncPendingProgress() }
        assertForgotten()
    }

    @Test
    fun `nor has one whose server is gone from here`() {
        watchedTwice(answer = 503)
        runBlocking { manager.serverRemoved(jellyfin.serverId) }
        assertForgotten()
    }

    @Test
    fun `played again from the start in the same player, its end is still to be told`() {
        use(null)
        finished(jellyfin)
        manager.nowPlaying(this, jellyfin)
        manager.startedPlaying(jellyfin, 0)
        manager.savePlaybackPosition(jellyfin, HOUR)
        manager.startedPlaying(jellyfin, 0)
        manager.savePlaybackPosition(jellyfin, HOUR / 100)
        until { row(jellyfin)!!.localPositionTicks == HOUR / 100 }
        assertTrue(files.isEndUntold(jellyfin))
    }

    @Test
    fun `wound back from its end it goes on from there`() {
        use(null)
        finished(jellyfin)
        manager.nowPlaying(this, jellyfin)
        manager.startedPlaying(jellyfin, 0)
        manager.savePlaybackPosition(jellyfin, (HOUR * 0.97).toLong())
        manager.savePlaybackPosition(jellyfin, HOUR / 2)
        until { row(jellyfin)!!.localPositionTicks == HOUR / 2 }
        assertFalse("nobody watched it to its end", files.isEndUntold(jellyfin))
    }

    @Test
    fun `opened at its end, a download hasn't been watched`() {
        jellyfinKnows()
        deletesWatched.value = true
        finished(jellyfin)
        manager.nowPlaying(this, jellyfin)
        manager.startedPlaying(jellyfin, (HOUR * 0.95).toLong())
        manager.savePlaybackPositionAndSync(jellyfin, HOUR)
        manager.nowPlaying(this, null)
        until { isPlayed && !row(jellyfin)!!.pendingProgressSync }
        runBlocking { manager.syncPendingProgress() }
        assertNotNull(row(jellyfin))
        assertFalse(files.isWatched(jellyfin))
        // Nor does an earlier time count that somebody watched some of it.
        manager.nowPlaying(this, jellyfin)
        manager.startedPlaying(jellyfin, 0)
        manager.nowPlaying(this, null)
        manager.nowPlaying(this, jellyfin)
        manager.savePlaybackPosition(jellyfin, HOUR)
        settle()
        assertFalse(files.isWatched(jellyfin))
    }

    @Test
    fun `whoever goes back in it hasn't watched it, and only its position decides`() {
        jellyfinKnows()
        isPlayed = true
        authenticated.value = false
        deletesWatched.value = true
        finished(jellyfin)
        manager.nowPlaying(this, jellyfin)
        manager.startedPlaying(jellyfin, 0)
        manager.savePlaybackPosition(jellyfin, HOUR)
        until { files.isWatched(jellyfin) }
        manager.savePlaybackPosition(jellyfin, HOUR / 2)
        manager.nowPlaying(this, null)
        until { !files.isWatched(jellyfin) }

        files.markWatched(files.videoFile(jellyfin, "video.mkv"))
        runBlocking { manager.syncPendingProgress() }
        assertFalse(row(jellyfin)!!.pendingProgressSync)
        assertNotNull(row(jellyfin))
    }

    @Test
    fun `it stays while its server hasn't taken the position, whatever else it says`() {
        jellyfinKnows()
        routes["/Sessions/Playing/Stopped"] = {
            isPlayed = true
            MockResponse().setResponseCode(400)
        }
        authenticated.value = false
        deletesWatched.value = true
        finished(jellyfin)
        watch(jellyfin, 1.0)
        until { files.isWatched(jellyfin) }
        runBlocking { manager.syncPendingProgress() }
        assertTrue(isPlayed && row(jellyfin)!!.pendingProgressSync)
    }

    /** Has the server say it was watched, and does [meanwhile] while that answer is on its way. */
    private fun asItIsDeleted(meanwhile: () -> Unit) {
        jellyfinKnows()
        val item = routes["/Users/user/Items/$FILM"]!!
        val questions = AtomicInteger()
        val answer = CountDownLatch(1)
        routes["/Users/user/Items/$FILM"] = {
            // The first is before the position is told.
            if (questions.incrementAndGet() == 2) answer.await(20, TimeUnit.SECONDS)
            item(it)
        }
        authenticated.value = false
        deletesWatched.value = true
        finished(jellyfin)
        watch(jellyfin, 1.0)
        until { files.isWatched(jellyfin) }
        val sync = scope.launch { manager.syncPendingProgress() }
        until { questions.get() == 2 }
        meanwhile()
        answer.countDown()
        runBlocking { withTimeout(10_000) { sync.join() } }
    }

    @Test
    fun `one opened just before it would be deleted stays`() {
        asItIsDeleted { manager.nowPlaying(this, jellyfin) }
        assertNotNull(row(jellyfin))
        assertNotNull(files.localFile(jellyfin, "video.mkv"))
    }

    @Test
    fun `and one that is gone by then isn't opened`() {
        asItIsDeleted { }
        assertNull(row(jellyfin))
        assertNull(runBlocking { manager.openVideo(this@DownloadSettingsTest, jellyfin) })
    }

    @Test
    fun `one that is being deleted is waited for, and then isn't opened`() {
        val isDeleting = CompletableDeferred<Unit>()
        val goOn = CompletableDeferred<Unit>()
        deleting = {
            isDeleting.complete(Unit)
            goOn.await()
        }
        var opening: Deferred<File?>? = null
        asItIsDeleted {
            opening =
                scope.async {
                    isDeleting.await()
                    manager.openVideo(this@DownloadSettingsTest, jellyfin)
                }
            scope.launch {
                isDeleting.await()
                delay(300)
                assertFalse("it waits", opening!!.isCompleted)
                goOn.complete(Unit)
            }
        }
        assertNull(runBlocking { withTimeout(10_000) { opening!!.await() } })
        assertNull(row(jellyfin))
    }
}

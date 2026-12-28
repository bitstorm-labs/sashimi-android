package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker.Result
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import dev.bitstorm.sashimi.core.model.ChapterInfo
import dev.bitstorm.sashimi.core.playback.AudioOutput
import dev.bitstorm.sashimi.core.playback.CodecCapabilities.MimeTypes
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.playback.FixedCodecCapabilities
import dev.bitstorm.sashimi.core.playback.VideoDecodeSupport
import dev.bitstorm.sashimi.core.playback.VideoRanges
import dev.bitstorm.sashimi.core.plex.Devices
import dev.bitstorm.sashimi.core.plex.FakePlex
import dev.bitstorm.sashimi.core.plex.PlexClient
import dev.bitstorm.sashimi.core.plex.PlexDownloadRefusal
import dev.bitstorm.sashimi.core.plex.PlexError
import dev.bitstorm.sashimi.core.plex.PlexFixture
import dev.bitstorm.sashimi.core.plex.PlexPass
import dev.bitstorm.sashimi.core.plex.TEST_TOKEN
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.After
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val FILM = "47673"
private const val FILE = "/library/parts/83566/1700000000/file.mkv"

/** Downloads from a Plex server, from the queue to the finished file, against a server of the test's own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlexDownloadTransferTest {
    @get:Rule val plex = FakePlex(isSecure = true)

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val root = File(context.filesDir, "downloads")
    private val ledger = InMemoryTierEncodeLedger()
    private val store = InMemoryPlexDownloadRecordStore()
    private val entries = PlexDownloadEntries(store)
    private val key = DownloadKey("server-p", FILM)
    private lateinit var db: DownloadDatabase
    private lateinit var repository: DownloadRepository
    private lateinit var files: DownloadFileManager
    private lateinit var manager: DownloadManager
    private lateinit var network: NetworkMonitor
    private val authenticated = MutableStateFlow(false)

    @Volatile private var pass: suspend () -> PlexPass = { PlexPass.ACTIVE }

    @Volatile private var profile: DeviceProfile = Devices.television()

    @Volatile private var now = 1_700_000_000_000L
    private lateinit var client: PlexClient

    /** Signed out, or removed. */
    @Volatile private var isSignedIn = true

    @Before
    fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        plex.lending()
        client = plex.client(plexPass = { pass() })
        db =
            Room
                .inMemoryDatabaseBuilder(context, DownloadDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = DownloadRepository(db.downloadDao())
        files = DownloadFileManager(context)
        root.deleteRecursively()
        network = NetworkMonitor(context)
        setOnline(true)
        manager =
            DownloadManager(
                context = context,
                repository = repository,
                fileManager = files,
                clientFor = { id -> client.takeIf { isSignedIn && id == "server-p" } },
                networkMonitor = network,
                authenticated = authenticated,
                scope = scope,
                tierEncodes = ledger,
                plexEntries = entries,
                offlineProfile = { profile },
                nowMillis = { now },
            )
        runBlocking { withTimeout(30_000) { manager.performDownload(DownloadKey("server-p", "none"), { false }) } }
    }

    @After
    fun tearDown() {
        runBlocking { withTimeout(10_000) { scope.coroutineContext.job.cancelAndJoin() } }
        db.close()
        root.deleteRecursively()
    }

    private fun film(
        quality: DownloadQuality,
        key: DownloadKey = this.key,
    ) = DownloadedItemEntity(
        itemId = key.itemId,
        name = "Film",
        itemType = "Movie",
        status = DownloadStatus.PREPARING.wireName,
        quality = quality.wireName,
        dateAdded = 1,
        serverId = key.serverId,
    )

    private fun row(key: DownloadKey = this.key) = runBlocking { repository.get(key) }

    private fun insert(
        quality: DownloadQuality,
        key: DownloadKey = this.key,
    ) = runBlocking { repository.upsert(film(quality, key)) }

    /** More than one attempt is over: what passes by itself isn't tried again here. */
    private fun download(
        key: DownloadKey = this.key,
        failures: Int = 3,
    ): Result {
        files.forgetFailures(key)
        repeat(failures) { files.addFailure(key) }
        return runBlocking { withTimeout(30_000) { manager.performDownload(key, { false }) } }
    }

    private fun until(condition: suspend () -> Boolean) = runBlocking { withTimeout(10_000) { while (!condition()) delay(10) } }

    private fun check() = runBlocking { withTimeout(30_000) { manager.checkWaiting(isEveryone = true) } }

    private fun prepared(
        item: Int,
        body: String = "prepared",
    ) {
        plex.statuses[item] = "available"
        plex.answer("/downloadQueue/7/item/$item/media", MockResponse().setBody(body))
    }

    private fun deleted(item: Int) = plex.sent("/downloadQueue/7/items/$item").any { it.method == "DELETE" }

    private fun fails(message: String) {
        val row = row()!!
        assertEquals(DownloadStatus.FAILED to message, row.downloadStatus to row.errorMessage)
    }

    // The file itself

    @Test
    fun `a film the device plays is saved as it is, with its pictures and subtitles`() {
        insert(DownloadQuality.ORIGINAL)
        plex.answer(FILE, MockResponse().setBody("the film"))
        plex.answer("/photo/:/transcode", MockResponse().setBody("picture"))
        plex.answer("/library/streams/1442535", MockResponse().setBody("1\n00:00:01,000 --> 00:00:02,000\nHello\n"))

        assertEquals(Result.success(), download())

        val row = row()!!
        assertEquals(row.errorMessage, DownloadStatus.COMPLETED, row.downloadStatus)
        assertEquals("the film", files.localFile(key, row.videoFileName!!)!!.readText())
        assertEquals("video.mkv", row.videoFileName)
        assertEquals("picture", files.localFile(key, row.posterFileName!!)!!.readText())
        val (inside, saved) = row.subtitles.partition { it.isInVideo }
        assertEquals("in the file's order, for the player to find them", listOf(442532, 442533, 1442534), inside.map { it.subtitleIndex })
        val text = files.localFile(key, "subtitles/${saved.single().fileName}")!!.readText()
        assertTrue(text, text.startsWith("WEBVTT") && "Hello" in text)
        assertTrue("nothing was converted", plex.sent.none { it.path.startsWith("/downloadQueue") })
    }

    @Test
    fun `its chapters are saved with it`() {
        val chapters = """"Chapter": [{"tag": "Harbour", "startTimeOffset": 0}, {"startTimeOffset": 600000}],"""
        plex.json("/library/metadata/$FILM", PlexFixture.text("metadata-movie").replace("\"viewCount\": 1,", chapters))
        insert(DownloadQuality.ORIGINAL)
        plex.answer(FILE, MockResponse().setBody("the film"))
        assertEquals(Result.success(), download())
        assertEquals(listOf(ChapterInfo(0, "Harbour"), ChapterInfo(6_000_000_000)), row()!!.chapters)
    }

    @Test
    fun `no address holds the sign-in, and nothing on this device does`() {
        insert(DownloadQuality.HIGH)
        download()
        prepared(1)
        check()
        download()
        assertEquals(DownloadStatus.COMPLETED, row()!!.downloadStatus)
        assertTrue(plex.sent.none { TEST_TOKEN in it.url.toString() })
        assertFalse(TEST_TOKEN in row().toString() + store.load())
        root.walkTopDown().filter { it.isFile }.forEach { assertFalse(it.name, TEST_TOKEN in it.readText()) }
    }

    @Test
    fun `a broken file goes on where it stopped, but not into another version of it`() {
        insert(DownloadQuality.ORIGINAL)
        files.keepPartialOnlyOf(key, FILE)
        files.partialFile(key).writeText("the ")
        plex.answering(FILE) { asked ->
            val range =
                asked.headers.entries
                    .firstOrNull { it.key.equals("Range", ignoreCase = true) }
                    ?.value
            if (range == "bytes=4-") MockResponse().setResponseCode(206).setBody("film") else MockResponse().setBody("a new film")
        }
        download()
        assertEquals("the film", files.localFile(key, "video.mkv")!!.readText())

        insert(DownloadQuality.ORIGINAL)
        files.keepPartialOnlyOf(key, "/library/parts/83566/1600000000/file.mkv")
        files.partialFile(key).writeText("old ")
        download()
        assertEquals("a new film", files.localFile(key, "video.mkv")!!.readText())
    }

    @Test
    fun `a refusal ends the download and says why`() {
        val refusals =
            listOf(
                { pass = { PlexPass.NONE } } to PlexDownloadRefusal.NEEDS_PLEX_PASS,
                { pass = { PlexPass.UNKNOWN } } to PlexDownloadRefusal.UNCLEAR,
                {
                    pass = { PlexPass.ACTIVE }
                    plex.json("/library/sections", """{"MediaContainer":{"Directory":[{"key":"1","allowSync":false}]}}""")
                } to PlexDownloadRefusal.OWNER_FORBIDS,
            )
        for ((change, reason) in refusals) {
            plex.now += 5 * 60_000
            change()
            insert(DownloadQuality.ORIGINAL)
            assertEquals(Result.failure(), download(failures = 0))
            fails(DownloadError.PlexRefused(reason).stored)
        }
        assertTrue(plex.sent(FILE).isEmpty())
    }

    @Test
    fun `a refusal is asked about again when the person retries, and not before`() {
        val sections = "/library/sections"
        plex.json(sections, """{"MediaContainer":{"Directory":[{"key":"1","allowSync":false}]}}""")
        insert(DownloadQuality.ORIGINAL)
        assertEquals("WorkManager isn't to try again", Result.failure(), download(failures = 0))
        assertFalse("nor is there anything to wait for", check())
        plex.now += 60 * 60_000
        check()
        fails(DownloadError.PlexRefused(PlexDownloadRefusal.OWNER_FORBIDS).stored)
        assertEquals(1, plex.sent(sections).size)
        assertEquals("no worker is left", emptyList<WorkInfo>(), work())

        // At once after another no: the owner may have changed it a moment ago.
        insert(DownloadQuality.ORIGINAL)
        download()
        fails(DownloadError.PlexRefused(PlexDownloadRefusal.OWNER_FORBIDS).stored)
        plex.fixture(sections, "sections")
        plex.answer(FILE, MockResponse().setBody("the film"))
        manager.retry(key)
        until { row()!!.downloadStatus != DownloadStatus.FAILED }
        download()
        assertEquals(row()!!.errorMessage, DownloadStatus.COMPLETED, row()!!.downloadStatus)
    }

    /** How often plex.tv was asked, for a season's episodes that are all refused. */
    @Test
    fun `a season that is refused asks once, and once more when the person retries all of it`() {
        val asked = AtomicInteger()
        pass = {
            asked.incrementAndGet()
            PlexPass.NONE
        }
        val episodes = (1..4).map { DownloadKey("server-p", if (it == 1) FILM else "4767$it") }
        episodes.drop(1).forEach { plex.film(it.itemId) }
        episodes.forEach { insert(DownloadQuality.ORIGINAL, it) }
        episodes.forEach { download(it) }
        episodes.forEach { assertEquals(DownloadError.PlexRefused(PlexDownloadRefusal.NEEDS_PLEX_PASS).stored, row(it)!!.errorMessage) }
        assertEquals(1, asked.get())

        plex.now += 10_000
        download()
        assertEquals("a no doesn't last", 2, asked.get())

        manager.retryAllFailed()
        until { episodes.none { row(it)!!.downloadStatus == DownloadStatus.FAILED } }
        episodes.forEach { download(it) }
        assertEquals(3, asked.get())
    }

    @Test
    fun `trouble on the way is tried again, then said without the address`() {
        insert(DownloadQuality.ORIGINAL)
        pass = { throw PlexError.Network }
        assertEquals(Result.retry(), download(failures = 0))
        assertEquals(DownloadStatus.PREPARING, row()!!.downloadStatus)
        assertEquals(Result.failure(), download(failures = 3))
        fails(DownloadError.Reason.PLEX_UNREACHABLE.stored)

        pass = { PlexPass.ACTIVE }
        plex.now += 5 * 60_000
        insert(DownloadQuality.ORIGINAL)
        plex.answer(
            FILE,
            MockResponse().setBody(Buffer().write(ByteArray(64))).setHeader("Content-Length", "9999").setSocketPolicy(
                okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AT_END,
            ),
        )
        assertEquals(Result.retry(), download(failures = 0))
        assertEquals("what came is kept", 64L, files.partialFile(key).length())
        download(failures = 3)
        fails(DownloadError.Reason.PLEX_UNREACHABLE.stored)
    }

    @Test
    fun `a server that is signed out says to reconnect it`() {
        insert(DownloadQuality.ORIGINAL)
        plex.status(FILE, 401)
        download(failures = 0)
        fails(DownloadError.Reason.SIGNED_OUT.stored)
    }

    // What the server prepares

    @Test
    fun `a video still being prepared holds up nothing, and is fetched when it is ready`() {
        insert(DownloadQuality.MEDIUM)
        assertEquals(Result.success(), download(failures = 0))

        val waiting = row()!!
        assertEquals(DownloadStatus.QUEUED, waiting.downloadStatus)
        assertEquals(
            ActiveDownloadText.Status.PreparingOnServer,
            ActiveDownloadText.of(waiting, manager.live.value[key], wait = null).status,
        )
        assertTrue("there is more to wait for", check())
        assertEquals("no worker runs meanwhile", emptyList<WorkInfo>(), work())

        prepared(1, "x".repeat(100))
        assertFalse(check())
        assertEquals("its worker is on its way", 1, work().size)
        download()

        assertEquals(DownloadStatus.COMPLETED, row()!!.downloadStatus)
        assertEquals("video.mp4", row()!!.videoFileName)
        assertEquals(100L, files.localFile(key, "video.mp4")!!.length())
        assertTrue("isn't taken for one of the old bad ones", key in ledger.keys.value)
        until { deleted(1) }
        until { store.load() == PlexDownloadRecord() }
        assertEquals("asked for once", 1, plex.sent("/downloadQueue/7/add").size)
        val asked = plex.sent("/downloadQueue/7/add").single()
        assertEquals("7808" to "1280x720", asked.query("videoBitrate") to asked.query("videoResolution"))
    }

    private fun work(): List<WorkInfo> = WorkManager.getInstance(context).getWorkInfosForUniqueWork(DownloadWorker.uniqueName(key)).get()

    private fun planned() =
        WorkManager
            .getInstance(context)
            .getWorkInfosForUniqueWork("sashimi-download-wake")
            .get()
            .map { it.state }

    private fun wake() =
        TestListenableWorkerBuilder<DownloadWakeWorker>(context)
            .setWorkerFactory(DownloadWorkerFactory(TestNotificationWords) { manager })
            .build()
            .let { runBlocking { withTimeout(30_000) { it.doWork() } } }

    @Test
    fun `an app that Android ended is woken to ask, until every download is over`() {
        insert(DownloadQuality.HIGH)
        download()
        assertEquals(listOf(WorkInfo.State.ENQUEUED), planned())

        assertEquals(Result.retry(), wake())
        prepared(1)
        assertEquals("it may have to wait again", Result.retry(), wake())
        assertEquals("the download goes on", 1, work().size)
        download()
        assertEquals(Result.success(), wake())
    }

    @Test
    fun `nothing is woken for a download that waits for no server`() {
        insert(DownloadQuality.ORIGINAL)
        assertEquals("it is only starting, and has its own worker", Result.success(), wake())
        runBlocking { repository.updateStatus(key, DownloadStatus.QUEUED) }
        assertEquals(Result.success(), wake())
    }

    @Test
    fun `one that waits while the last waking up is ending has another`() {
        assertEquals(Result.success(), wake())
        val work = WorkManager.getInstance(context)
        // As WorkManager sees it until the worker is gone: under way.
        val running =
            OneTimeWorkRequestBuilder<DownloadWakeWorker>().setInitialDelay(1, TimeUnit.HOURS).build()
        work.enqueueUniqueWork("sashimi-download-wake", ExistingWorkPolicy.REPLACE, running).result.get()
        insert(DownloadQuality.HIGH)
        download()
        assertEquals(listOf(WorkInfo.State.BLOCKED, WorkInfo.State.ENQUEUED), planned().sortedBy { it.name })
        check()
        assertEquals("and only one", 2, planned().size)
    }

    @Test
    fun `the chosen subtitle is in the video the server makes`() {
        plex.subtitle = 442533
        insert(DownloadQuality.HIGH)
        download()
        assertEquals("embedded", plex.sent("/downloadQueue/7/add").single().query("subtitles"))
        prepared(1)
        check()
        download()
        assertEquals(listOf(442533), row()!!.subtitles.filter { it.isInVideo }.map { it.subtitleIndex })
    }

    @Test
    fun `another choice of subtitle has it made again`() {
        insert(DownloadQuality.HIGH)
        download()
        plex.subtitle = 442533
        download()
        assertEquals(listOf("none", "embedded"), plex.sent("/downloadQueue/7/add").map { it.query("subtitles") })
        assertEquals(2, entries.of(key)!!.item)
    }

    @Test
    fun `sound this device can't play is converted, and the picture kept`() {
        profile = stereoWithoutDolby()
        insert(DownloadQuality.ORIGINAL)
        download()
        val asked = plex.sent("/downloadQueue/7/add").single()
        assertNull(asked.query("videoBitrate"))
        val extra = asked.headers.mapKeys { it.key.lowercase() }["x-plex-client-profile-extra"].orEmpty()
        assertTrue(extra, "videoCodec=h264,hevc&audioCodec=aac&" in extra)
        assertEquals(DownloadQuality.ORIGINAL, row()!!.downloadQuality)
    }

    @Test
    fun `a picture this device can't play comes as High, and says so`() {
        profile = Devices.phone()
        insert(DownloadQuality.ORIGINAL)
        download()
        assertEquals("1920x1080", plex.sent("/downloadQueue/7/add").single().query("videoResolution"))
        prepared(1)
        check()
        download()
        assertEquals(DownloadQuality.HIGH, row()!!.downloadQuality)
    }

    private fun stereoWithoutDolby(): DeviceProfile {
        val hdr = VideoRanges.playable(hdr10 = true, hdr10Plus = true, hlg = true, dolbyVision = false)
        val fourK = VideoDecodeSupport(maxWidth = 4096, maxHeight = 2304, tenBit = true, rangeTypes = hdr)
        return DeviceProfileBuilder(
            FixedCodecCapabilities(
                emptySet(),
                mapOf(MimeTypes.H264 to fourK, MimeTypes.HEVC to fourK),
                AudioOutput(passthrough = emptySet(), maxChannels = 2),
            ),
        ).build(100_000_000)
    }

    @Test
    fun `one the server lost is prepared again at once, then after 1, 5 and 30 minutes, and then no more`() {
        insert(DownloadQuality.HIGH)
        download()
        plex.statuses -= 1
        check()
        assertEquals("at once", 2, entries.of(key)!!.item)
        for ((times, minutes) in listOf(1L, 5L, 30L).withIndex()) {
            plex.statuses[times + 2] = "error"
            assertTrue(check())
            assertNull("the server is left alone", entries.of(key))
            val said = ActiveDownloadText.of(row()!!, manager.live.value[key], wait = null).status
            assertEquals(ActiveDownloadText.Status.PreparingAgain, said)
            now += minutes * 60_000 - 1
            check()
            assertNull("$minutes minutes aren't over", entries.of(key))
            now += 1
            check()
            assertEquals(times + 3, entries.of(key)!!.item)
        }
        plex.statuses[5] = "error"
        check()
        fails(DownloadError.PlexRefused(PlexDownloadRefusal.NOT_PREPARED).stored)
        until { deleted(5) }
        until { store.load() == PlexDownloadRecord() }
    }

    @Test
    fun `how often the server gave up is known after a restart`() {
        insert(DownloadQuality.HIGH)
        download()
        plex.statuses -= 1
        check()
        plex.statuses -= 2
        check()
        val later = PlexDownloadEntries(store)
        assertEquals(60_000L, later.restAfterLoss(key, now))
        assertEquals(5 * 60_000L, later.lose(key, now))
        later.startOver(key)
        assertEquals("the person asked", 0L, later.lose(key, now))
    }

    @Test
    fun `a server that says ready and has nothing isn't asked for ever`() {
        insert(DownloadQuality.HIGH)
        download()
        for (item in 1..4) {
            plex.statuses[item] = "available"
            plex.status("/downloadQueue/7/item/$item/media", 404)
            download()
            assertEquals("$item", DownloadStatus.QUEUED, row()!!.downloadStatus)
            now += 30 * 60_000
            download()
        }
        plex.statuses[5] = "available"
        plex.status("/downloadQueue/7/item/5/media", 404)
        download()
        fails(DownloadError.PlexRefused(PlexDownloadRefusal.NOT_PREPARED).stored)
    }

    @Test
    fun `one lost between the last look and the fetch is prepared again`() {
        insert(DownloadQuality.HIGH)
        download()
        plex.statuses[1] = "available"
        plex.status("/downloadQueue/7/item/1/media", 404)
        assertEquals(Result.success(), download(failures = 2))
        assertEquals(DownloadStatus.QUEUED, row()!!.downloadStatus)
        assertEquals("what the server prepares now has its own attempts", 0, files.failures(key))
    }

    @Test
    fun `twelve hours are enough, and the person can ask again`() {
        insert(DownloadQuality.HIGH)
        download()
        now += 11 * 60 * 60_000L
        assertTrue(check())
        now += 60 * 60_000L
        check()
        fails(DownloadError.PlexRefused(PlexDownloadRefusal.TOOK_TOO_LONG).stored)
        until { deleted(1) }
        until { store.load() == PlexDownloadRecord() }

        manager.retry(key)
        until { row()!!.downloadStatus != DownloadStatus.FAILED }
        download()
        assertEquals(now, entries.of(key)!!.added)
        assertEquals(DownloadStatus.QUEUED, row()!!.downloadStatus)
    }

    @Test
    fun `an entry that ran out while the phone was off for days begins again`() {
        insert(DownloadQuality.HIGH)
        download()
        plex.statuses[1] = "expired"
        now += 48 * 60 * 60_000L
        check()
        assertEquals(DownloadStatus.QUEUED, row()!!.downloadStatus)
        assertEquals(now, entries.of(key)!!.added)
    }

    @Test
    fun `a permission taken back while waiting ends it`() {
        insert(DownloadQuality.HIGH)
        download()
        pass = { PlexPass.NONE }
        assertTrue("asked again only after five minutes", check())
        plex.now += 5 * 60_000
        check()
        fails(DownloadError.PlexRefused(PlexDownloadRefusal.NEEDS_PLEX_PASS).stored)
        until { deleted(1) }
    }

    @Test
    fun `a server that doesn't answer meanwhile is waited for`() {
        insert(DownloadQuality.HIGH)
        download()
        plex.now += 5 * 60_000
        pass = { throw PlexError.Network }
        assertTrue(check())
        assertEquals(DownloadStatus.QUEUED, row()!!.downloadStatus)
        assertNotNull(entries.of(key))
    }

    @Test
    fun `not for ever, and it says that the server is away`() {
        insert(DownloadQuality.HIGH)
        download()
        plex.now += 5 * 60_000
        pass = { throw PlexError.Network }
        now += 12 * 60 * 60_000L - 1
        assertTrue(check())
        now += 1
        setOnline(false)
        assertTrue("this device being offline says nothing of the server", check())
        setOnline(true)
        assertEquals(DownloadStatus.QUEUED, row()!!.downloadStatus)
        check()
        fails(DownloadError.Reason.NOT_READY_UNREACHABLE.stored)
    }

    private fun setOnline(isOnline: Boolean) {
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wifi = ShadowNetworkCapabilities.newInstance()
        if (isOnline) shadowOf(wifi).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, wifi)
        network.refresh()
    }

    @Test
    fun `with nobody signed in to Plex it says to do that first`() {
        insert(DownloadQuality.ORIGINAL)
        pass = { throw PlexError.NotSignedIn }
        download(failures = 0)
        fails(DownloadError.Reason.PLEX_NOT_SIGNED_IN.stored)
    }

    @Test
    fun `a poster the server didn't have at first is saved later, and nothing else is asked for`() {
        insert(DownloadQuality.ORIGINAL)
        plex.answer(FILE, MockResponse().setBody("the film"))
        download()
        assertNull(files.localFile(key, "poster.jpg"))
        plex.answer("/photo/:/transcode", MockResponse().setBody("picture"))
        plex.forget()
        authenticated.value = true
        until { files.localFile(key, "poster.jpg") != null }
        assertEquals("picture", files.localFile(key, "poster.jpg")!!.readText())
        assertEquals(listOf("/photo/:/transcode"), plex.sent.map { it.path })
    }

    @Test
    fun `a poster the server failed to give is asked for again while the app runs`() {
        insert(DownloadQuality.ORIGINAL)
        plex.answer(FILE, MockResponse().setBody("the film"))
        download()
        plex.answer(
            "/photo/:/transcode",
            MockResponse().setResponseCode(503),
            MockResponse().setBody("picture"),
        )
        authenticated.value = true
        until {
            setOnline(false)
            Thread.sleep(20)
            setOnline(true)
            Thread.sleep(20)
            files.localFile(key, "poster.jpg") != null
        }
        assertEquals("picture", files.localFile(key, "poster.jpg")!!.readText())
    }

    @Test
    fun `a poster the server doesn't have is asked for once while the app runs`() {
        insert(DownloadQuality.ORIGINAL)
        plex.answer(FILE, MockResponse().setBody("the film"))
        download()
        plex.forget()
        authenticated.value = true
        until { plex.sent("/photo/:/transcode").isNotEmpty() }

        // Looked at after the first, so once it is asked for the first has been passed over.
        val later = DownloadKey("server-p", "47674")
        files.videoFile(later, "video.mkv").writeText("another film")
        runBlocking {
            repository.upsert(
                film(DownloadQuality.ORIGINAL, later).copy(
                    status = DownloadStatus.COMPLETED.wireName,
                    videoFileName = "video.mkv",
                    dateAdded = 0,
                ),
            )
        }
        until {
            // More than once: gone and back in a moment can look to the manager as if nothing had happened.
            setOnline(false)
            Thread.sleep(20)
            setOnline(true)
            Thread.sleep(20)
            plex.sent("/photo/:/transcode").any { "47674" in it.url.toString() }
        }
        assertEquals(1, plex.sent("/photo/:/transcode").count { "47674" !in it.url.toString() })
    }

    @Test
    fun `three at a time on one server, and one the server has needs no place`() {
        val keys = (1..4).map { DownloadKey("server-p", "film$it") }
        keys.forEach {
            plex.film(id = it.itemId)
            insert(DownloadQuality.HIGH, it)
            download(it)
        }
        assertEquals(3, plex.sent("/downloadQueue/7/add").size)
        assertEquals(DownloadStatus.QUEUED, row(keys[3])!!.downloadStatus)
        assertEquals(
            ActiveDownloadText.Status.Queued,
            ActiveDownloadText.of(row(keys[3])!!, manager.live.value[keys[3]], wait = null).status,
        )

        // The one without a place knows it needs one: the server isn't asked about it all the time.
        plex.forget()
        plex.now += 10 * 60_000
        check()
        assertTrue(plex.sent.none { it.path == "/library/metadata/film4" })

        // Lost, it gives its place up before it asks for one: else it would wait for itself.
        plex.statuses -= 1
        check()
        assertEquals("one of the two took the place", 1, plex.sent("/downloadQueue/7/add").size)
        assertTrue("and was allowed to just before", plex.sent("/library/sections").size == 1)

        // After an hour they no longer hold up the rest.
        now += 60 * 60_000L
        check()
        assertEquals(4, keys.count { entries.of(it) != null })
    }

    // The end of one

    @Test
    fun `what is cancelled is deleted on the server too`() {
        insert(DownloadQuality.HIGH)
        download()
        runBlocking { withTimeout(10_000) { manager.cancel(key).join() } }
        assertTrue(deleted(1))
        assertEquals(PlexDownloadRecord(), store.load())
        assertFalse("nobody waits for it", check())
    }

    @Test
    fun `cancelled while the server is being asked leaves nothing there`() {
        insert(DownloadQuality.HIGH)
        var cancelling: kotlinx.coroutines.Job? = null
        pass = {
            cancelling = manager.cancel(key)
            until { row() == null }
            PlexPass.ACTIVE
        }
        download()
        runBlocking { withTimeout(10_000) { cancelling!!.join() } }
        until { plex.sent("/downloadQueue/7/add").isEmpty() || deleted(1) }
        assertEquals(PlexDownloadRecord(), store.load())
        assertNull(row())
        assertFalse(File(root, DownloadLayout.itemPath(key)).exists())
    }

    @Test
    fun `delete all clears the server, and what it doesn't take now is tried later`() {
        insert(DownloadQuality.HIGH)
        download()
        isSignedIn = false
        runBlocking { withTimeout(10_000) { manager.deleteAll().join() } }
        assertFalse(deleted(1))
        assertEquals(listOf(PlexServerEntry("server-p", 7, 1)), store.load().done)
        isSignedIn = true
        runBlocking { withTimeout(10_000) { manager.deleteAll().join() } }
        assertTrue(deleted(1))
        assertEquals(PlexDownloadRecord(), store.load())
    }

    @Test
    fun `a server that is removed is cleared with the sign-in it had`() {
        insert(DownloadQuality.HIGH)
        download()
        isSignedIn = false
        runBlocking { manager.serverRemoved("server-p", client) }
        until { deleted(1) }
        until { store.load() == PlexDownloadRecord() }
        assertNull(row())
    }

    @Test
    fun `the same number on two servers is two downloads`() {
        val other = DownloadKey("server-j", FILM)
        insert(DownloadQuality.ORIGINAL)
        insert(DownloadQuality.ORIGINAL, other)
        plex.answer(FILE, MockResponse().setBody("the film"))
        download()
        assertEquals(DownloadStatus.COMPLETED, row()!!.downloadStatus)
        assertNull("the other's is untouched", files.localFile(other, "video.mkv"))
        assertEquals(DownloadStatus.PREPARING, row(other)!!.downloadStatus)
    }

    // Watched away from home

    @Test
    fun `where somebody stopped is told to its own server when it can be reached`() {
        fun film(place: String) =
            plex.json("/library/metadata/$FILM", PlexFixture.text("metadata-movie").replace("\"viewCount\": 1,", place))
        film("")
        // As Plex does: it has the place from then on.
        plex.answering("/:/timeline") { asked ->
            film("\"viewOffset\": ${asked.query("time")},")
            MockResponse().setBody("{}")
        }
        runBlocking {
            repository.upsert(film(DownloadQuality.ORIGINAL).copy(status = DownloadStatus.COMPLETED.wireName))
            repository.savePlaybackPosition(key, 20 * 60 * 10_000_000L)
            isSignedIn = false
            manager.syncPendingProgress()
            assertTrue("kept for later", repository.get(key)!!.pendingProgressSync)
            isSignedIn = true
            manager.syncPendingProgress()
        }
        val report = plex.sent("/:/timeline").single()
        assertEquals(listOf(FILM, "stopped", "1200000"), listOf("ratingKey", "state", "time").map(report::query))
        assertFalse(row()!!.pendingProgressSync)
    }

    @Test
    fun `subtitles saved by an earlier version are still files of their own`() {
        val json = """[{"subtitleIndex":3,"language":"eng","displayTitle":"English","fileName":"3_eng.vtt"}]"""
        val saved = film(DownloadQuality.ORIGINAL).copy(subtitlesJson = json).subtitles.single()
        assertEquals(DownloadedSubtitle(3, "eng", "English", "3_eng.vtt", isInVideo = false), saved)
    }

    @Test
    fun `what is kept of the server's queue outlives the app, without a sign-in in it`() {
        val prefs = PrefsPlexDownloadRecordStore(context)
        val video = PlexPreparedVideo(7, 1, "high", added = 5, subtitle = DownloadedSubtitle(3, "en", "English", "", isInVideo = true))
        PlexDownloadEntries(prefs).apply {
            keep(key, video)
            keep(DownloadKey("server-q", FILM), video.copy(item = 2))
            finish(DownloadKey("server-q", FILM))
        }
        val later = PlexDownloadEntries(PrefsPlexDownloadRecordStore(context))
        assertEquals(video, later.of(key))
        assertEquals(listOf(PlexServerEntry("server-q", 7, 2)), later.done())
    }
}

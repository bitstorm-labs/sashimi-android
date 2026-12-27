package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.playback.AudioOutput
import dev.bitstorm.sashimi.core.playback.CodecCapabilities.MimeTypes
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.playback.FixedCodecCapabilities
import dev.bitstorm.sashimi.core.playback.VideoDecodeSupport
import dev.bitstorm.sashimi.core.playback.VideoRanges
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.rules.ExternalResource
import kotlin.random.Random

/** Answers of a real server with the names, addresses and tokens taken out; the same files the Apple app tests with. */
object PlexFixture {
    fun text(name: String): String = checkNotNull(javaClass.getResource("/plex/$name.json")) { "no fixture $name" }.readText()

    internal fun container(name: String): PlexContainer = PlexJson.container(text(name))

    internal fun first(name: String): PlexMetadata = container(name).metadata.first()

    internal fun decision(name: String): PlexDecision = PlexJson.decision(text(name))

    internal fun metadata(json: String): PlexMetadata = PlexJson.container("""{"MediaContainer":{"Metadata":[$json]}}""").metadata.first()
}

val TEST_IDENTITY = PlexIdentity(clientIdentifier = "this-device", version = "1.2.3")
const val TEST_TOKEN = "secret-server-token"

class Sent(
    val method: String,
    val url: HttpUrl,
    val headers: Map<String, String>,
) {
    val path: String get() = url.encodedPath

    fun query(name: String): String? = url.queryParameter(name)

    /** Everything after the path, as it went out. */
    val rawQuery: String get() = url.encodedQuery.orEmpty()

    override fun toString(): String = "$method $path"
}

/** What `/identity` says, which is asked first over plain http. */
fun whoItIs(machine: String = "machine") = MockResponse().setBody("""{"MediaContainer":{"machineIdentifier":"$machine"}}""")

/** A server that answers what a test tells it to, by path, and remembers what it was asked. */
class FakePlex(
    /** With a certificate its own clients trust: downloads take no other. */
    isSecure: Boolean = false,
) : ExternalResource() {
    private val certificate = if (isSecure) HeldCertificate.Builder().addSubjectAlternativeName("localhost").build() else null
    private val trusting =
        certificate?.let {
            val trusted = HandshakeCertificates.Builder().addTrustedCertificate(it.certificate).build()
            OkHttpClient.Builder().sslSocketFactory(trusted.sslSocketFactory(), trusted.trustManager).build()
        }
    val web =
        MockWebServer().apply {
            certificate?.let {
                useHttps(
                    HandshakeCertificates
                        .Builder()
                        .heldCertificate(it)
                        .build()
                        .sslSocketFactory(),
                    false,
                )
            }
        }
    private val answers = mutableMapOf<String, ArrayDeque<MockResponse>>()
    private val making = mutableMapOf<String, (Sent) -> MockResponse>()
    private val received = mutableListOf<Sent>()

    val sent: List<Sent> get() = synchronized(received) { received.toList() }

    fun sent(path: String): List<Sent> = sent.filter { it.path == path }

    /** Which server it says it is, to anybody. Being asked that isn't in [sent]. */
    @Volatile var machine = "machine"
    private val identityAsked = mutableListOf<Sent>()

    val askedWhoItIs: List<Sent> get() = synchronized(received) { identityAsked.toList() }

    /** Several answers go out one after another, and the last one from then on. */
    fun answer(
        path: String,
        vararg responses: MockResponse,
    ) = synchronized(received) {
        making -= path
        answers[path] = ArrayDeque(responses.toList())
    }

    fun answering(
        path: String,
        make: (Sent) -> MockResponse,
    ) = synchronized(received) { making[path] = make }

    /** The subtitle the account has stored for [film]'s file; 0 for none. */
    @Volatile var subtitle = 0

    /** The film in the fixtures, on an account that keeps the subtitle it is told, as Plex does. */
    fun film(
        id: String = "47673",
        part: String = "83566",
    ) {
        val film = PlexFixture.text("metadata-movie")
        answering("/library/metadata/$id") {
            MockResponse().setBody(film.replace(""""id": $subtitle,""", """"id": $subtitle, "selected": true,"""))
        }
        answering("/library/parts/$part") { asked ->
            asked.query("subtitleStreamID")?.let { subtitle = it.toInt() }
            MockResponse()
        }
    }

    fun fixture(
        path: String,
        name: String,
    ) = answer(path, MockResponse().setBody(PlexFixture.text(name)))

    fun json(
        path: String,
        body: String,
    ) = answer(path, MockResponse().setBody(body))

    fun status(
        path: String,
        code: Int,
    ) = answer(path, MockResponse().setResponseCode(code))

    /** The headers and the beginning of a body, whose rest never comes. */
    fun stalled(body: String = "{") = MockResponse().setBody(body).setHeader("Content-Length", "1000")

    fun forget() = synchronized(received) { received.clear() }

    val url: String get() = web.url("/").toString()

    var now = 0L

    /** Another one of the same [storedSubtitles] is another client in the same app; of another, the app after a restart. */
    fun client(
        baseUrl: String = url,
        random: Random = Random(1),
        storedSubtitles: PlexStoredSubtitles? = null,
        plexPass: suspend () -> PlexPass = { PlexPass.UNKNOWN },
    ) = PlexClient(
        machineIdentifier = "machine",
        accountUuid = "account",
        baseUrl = baseUrl,
        token = TEST_TOKEN,
        identity = TEST_IDENTITY,
        random = random,
        now = { now },
        retryDelaysMillis = listOf(1, 1),
        storedSubtitles = storedSubtitles,
        http = trusting,
        plexPass = plexPass,
    )

    /** Lets everybody download [film], and prepares videos in queue 7: each gets the next number, and [statuses] says how far it is. */
    fun lending() {
        film()
        fixture("/library/sections", "sections")
        json("/downloadQueue", """{"MediaContainer":{"DownloadQueue":[{"id":7}]}}""")
        answering("/downloadQueue/7/add") {
            val item = ++added
            statuses[item] = "deciding"
            answering("/downloadQueue/7/items/$item") { asked ->
                if (asked.method == "DELETE") {
                    statuses -= item
                    MockResponse()
                } else {
                    statuses[item]?.let { status ->
                        MockResponse().setBody("""{"MediaContainer":{"DownloadQueueItem":[{"id":$item,"status":"$status"}]}}""")
                    } ?: MockResponse().setResponseCode(404)
                }
            }
            MockResponse().setBody("""{"MediaContainer":{"AddedQueueItems":[{"key":"/library/metadata/47673","id":$item}]}}""")
        }
    }

    @Volatile private var added = 0
    val statuses = java.util.concurrent.ConcurrentHashMap<Int, String>()

    override fun before() {
        web.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    synchronized(received) {
                        val url = checkNotNull(request.requestUrl)
                        val asked = Sent(request.method.orEmpty(), url, request.headers.toMap())
                        if (url.encodedPath.endsWith("/identity") && url.encodedPath !in answers) {
                            identityAsked += asked
                            return whoItIs(machine)
                        }
                        received += asked
                        making[url.encodedPath]?.let { return it(asked) }
                        val waiting = answers[url.encodedPath] ?: return MockResponse().setResponseCode(404)
                        (if (waiting.size > 1) waiting.removeFirst() else waiting.first()).clone()
                    }
            }
        web.start()
    }

    override fun after() = web.shutdown()
}

/** What a device keeps, for as long as the test runs. */
class MemoryPutBacks : PlexPutBackStore {
    val kept = java.util.concurrent.ConcurrentHashMap<String, List<PlexPutBack>>()

    override fun load(account: String) = kept[account].orEmpty()

    override fun save(
        account: String,
        putBacks: List<PlexPutBack>,
    ) {
        if (putBacks.isEmpty()) kept.remove(account) else kept[account] = putBacks
    }
}

internal inline fun <reified E : Throwable> thrownBy(crossinline block: suspend () -> Unit): E {
    val thrown =
        try {
            runBlocking { block() }
            null
        } catch (e: Throwable) {
            e
        }
    if (thrown !is E) throw AssertionError("expected ${E::class.simpleName}, got $thrown", thrown)
    return thrown
}

object Devices {
    private val hdr = VideoRanges.playable(hdr10 = true, hdr10Plus = true, hlg = true, dolbyVision = false)
    private val fourK = VideoDecodeSupport(maxWidth = 4096, maxHeight = 2304, tenBit = true, rangeTypes = hdr)

    /** A box on a 4K HDR television, whose receiver takes everything. */
    fun television(
        cap: Int = 100_000_000,
        maxWidth: Int? = null,
    ): DeviceProfile =
        DeviceProfileBuilder(
            FixedCodecCapabilities(
                setOf(MimeTypes.AC3, MimeTypes.EAC3),
                mapOf(MimeTypes.H264 to fourK.copy(tenBit = false, rangeTypes = setOf(VideoRanges.SDR)), MimeTypes.HEVC to fourK),
                AudioOutput(passthrough = setOf("ac3", "eac3", "dts", "truehd"), maxChannels = 8),
            ),
        ).build(cap, maxWidth)

    /** A television whose decoder for [slow] takes 4K at 30 frames a second and no more. */
    fun slowTelevision(
        slow: Set<String>,
        maxWidth: Int? = null,
    ): DeviceProfile {
        fun support(
            mime: String,
            full: VideoDecodeSupport,
        ) = mime to if (mime in slow) full.copy(max4KFrameRate = 30) else full
        return DeviceProfileBuilder(
            FixedCodecCapabilities(
                emptySet(),
                mapOf(
                    support(MimeTypes.H264, fourK.copy(tenBit = false, rangeTypes = setOf(VideoRanges.SDR))),
                    support(MimeTypes.HEVC, fourK),
                ),
                AudioOutput(passthrough = emptySet(), maxChannels = 2),
            ),
        ).build(100_000_000, maxWidth)
    }

    /** The same box straight on a television, without TrueHD or DTS. */
    fun televisionWithoutReceiver(cap: Int = 100_000_000): DeviceProfile =
        DeviceProfileBuilder(
            FixedCodecCapabilities(
                setOf(MimeTypes.AC3, MimeTypes.EAC3),
                mapOf(MimeTypes.H264 to fourK.copy(tenBit = false, rangeTypes = setOf(VideoRanges.SDR)), MimeTypes.HEVC to fourK),
                AudioOutput(passthrough = emptySet(), maxChannels = 6),
            ),
        ).build(cap)

    /** A phone with an SDR screen and two speakers. */
    fun phone(cap: Int = 100_000_000): DeviceProfile {
        val sdr = VideoDecodeSupport(maxWidth = 1920, maxHeight = 1088, tenBit = false, rangeTypes = setOf(VideoRanges.SDR))
        return DeviceProfileBuilder(
            FixedCodecCapabilities(
                emptySet(),
                mapOf(MimeTypes.H264 to sdr, MimeTypes.HEVC to sdr),
                AudioOutput(passthrough = emptySet(), maxChannels = 2),
            ),
        ).build(cap)
    }
}

/** Runs each step where it is asked for, and lets something else happen once, right before or after one of them. */
class Steps : kotlinx.coroutines.CoroutineDispatcher() {
    private var taken = 0
    private var before: Pair<Int, () -> Unit>? = null
    private var after: Pair<Int, () -> Unit>? = null

    fun before(
        step: Int,
        what: () -> Unit,
    ) {
        taken = 0
        before = step to what
    }

    fun after(
        step: Int,
        what: () -> Unit,
    ) {
        taken = 0
        after = step to what
    }

    override fun dispatch(
        context: kotlin.coroutines.CoroutineContext,
        block: Runnable,
    ) {
        val step = ++taken
        before?.takeIf { it.first == step }?.let {
            before = null
            it.second()
        }
        block.run()
        after?.takeIf { it.first == step }?.let {
            after = null
            it.second()
        }
    }
}

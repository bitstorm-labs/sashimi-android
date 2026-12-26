package dev.bitstorm.sashimi

import android.os.Looper
import dev.bitstorm.sashimi.core.plex.PlexClient
import dev.bitstorm.sashimi.core.plex.PlexIdentity
import okhttp3.HttpUrl
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** What a [PlexHouse] was asked. */
class AskedOfPlex(
    val method: String,
    val url: HttpUrl,
    val token: String?,
) {
    val path: String get() = url.encodedPath

    fun query(name: String): String? = url.queryParameter(name)
}

/** A Plex server for tests of the app, answering by path: the real client talks to it. Anything unlisted is a 404. */
class PlexHouse : ExternalResource() {
    private val web = MockWebServer()
    private val answers = ConcurrentHashMap<String, () -> MockResponse>()
    val asked = CopyOnWriteArrayList<AskedOfPlex>()

    fun asked(path: String): List<AskedOfPlex> = asked.filter { it.path == path }

    fun json(
        path: String,
        body: String,
    ) = answer(path) { MockResponse().setBody(body) }

    fun fixture(
        path: String,
        name: String,
        change: (String) -> String = { it },
    ) = json(path, change(text(name)))

    fun status(
        path: String,
        code: Int,
    ) = answer(path) { MockResponse().setResponseCode(code) }

    fun answer(
        path: String,
        response: () -> MockResponse,
    ) {
        answers[path] = response
    }

    val client: PlexClient by lazy {
        PlexClient(
            machineIdentifier = "machine",
            accountUuid = "account",
            baseUrl = web.url("/").toString(),
            token = TOKEN,
            identity = PlexIdentity(clientIdentifier = "this-device", version = "1.2.3"),
            retryDelaysMillis = listOf(1, 1),
        )
    }

    /** Which server it says it is. */
    @Volatile var machine = "machine"

    override fun before() {
        web.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = checkNotNull(request.requestUrl)
                    // Asked before anything else over plain http, by anybody and without a token.
                    if (url.encodedPath == "/identity") {
                        return MockResponse().setBody("""{"MediaContainer":{"machineIdentifier":"$machine"}}""")
                    }
                    asked += AskedOfPlex(request.method.orEmpty(), url, request.getHeader("X-Plex-Token"))
                    return answers[url.encodedPath]?.invoke() ?: MockResponse().setResponseCode(404)
                }
            }
        web.start()
    }

    override fun after() = web.shutdown()

    companion object {
        const val TOKEN = "plex-token"

        /** The film in the fixtures. */
        const val FILM = "47673"
        const val PART = "83566"
        const val DECISION = "/video/:/transcode/universal/decision"

        fun text(name: String): String =
            checkNotNull(PlexHouse::class.java.getResource("/plex/$name.json")) { "no fixture $name" }.readText()
    }
}

/** Runs the main thread (and its clock) until [condition] holds, for a test of real requests. */
fun untilOnMain(
    what: String,
    condition: () -> Boolean,
) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
    while (!condition()) {
        check(System.nanoTime() < deadline) { "never: $what" }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        Thread.sleep(2)
    }
}

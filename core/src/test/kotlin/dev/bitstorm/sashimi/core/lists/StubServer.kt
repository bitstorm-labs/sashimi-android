package dev.bitstorm.sashimi.core.lists

import dev.bitstorm.sashimi.core.network.JellyfinClient
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import java.util.Collections
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

/** A request the stub saw: "METHOD /path?query" plus its body. */
internal data class Seen(
    val call: String,
    val body: String?,
)

/** Answers "METHOD /path" from a table (404 when absent) and records every call. */
internal class StubServer : Interceptor {
    val routes = mutableMapOf<String, Pair<Int, String>>()

    /** Answers used once each, in order, before [routes]. */
    val queued = mutableMapOf<String, ArrayDeque<Pair<Int, String>>>()

    /** Paths that fail as if the network were down. */
    val unreachable = mutableSetOf<String>()
    val seen: MutableList<Seen> = Collections.synchronizedList(mutableListOf())

    /** Paths whose answer waits until the latch opens: a slow or hung Jellyfin. */
    val held = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CountDownLatch>()

    /** Runs while "METHOD /path" is being answered. */
    var meanwhile: (String) -> Unit = {}

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val key = "${request.method} ${request.url.encodedPath}"
        val body = request.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }
        seen += Seen(key + (request.url.encodedQuery?.let { "?$it" } ?: ""), body)
        held[key]?.await()
        meanwhile(key)
        if (key in unreachable) throw java.io.IOException("unreachable")
        val (status, json) = queued[key]?.removeFirstOrNull() ?: routes[key] ?: (404 to "")
        return Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("stub")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()
    }

    fun calls(prefix: String) = seen.filter { it.call.startsWith(prefix) }
}

/**
 * Signed in to [stub], which answers on the calling thread. OkHttp's own threads
 * are nothing virtual time waits for, so a test that counts on runCurrent() needs this.
 */
internal fun inlineClient(stub: StubServer): JellyfinClient {
    val inline =
        object : AbstractExecutorService() {
            override fun execute(command: Runnable) = command.run()

            override fun shutdown() = Unit

            override fun shutdownNow(): List<Runnable> = emptyList()

            override fun isShutdown() = false

            override fun isTerminated() = false

            override fun awaitTermination(
                timeout: Long,
                unit: TimeUnit,
            ) = true
        }
    val http =
        OkHttpClient
            .Builder()
            .dispatcher(Dispatcher(inline))
            .addInterceptor(stub)
            .build()
    return JellyfinClient(deviceId = "test", httpClient = http).also { it.configure("http://stub.local", "token", "me") }
}

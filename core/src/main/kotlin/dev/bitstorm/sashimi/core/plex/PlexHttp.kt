package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.seerr.PlexPinClient
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** How this app names itself to Plex: the same "Sashimi" device the PIN sign-in made. None of it is a secret. */
data class PlexIdentity(
    /** Stable per install: [dev.bitstorm.sashimi.core.seerr.PlexPinSignIn.clientIdentifier]. */
    val clientIdentifier: String,
    /** The app's version. */
    val version: String,
) {
    val headers: Map<String, String> =
        mapOf(
            "Accept" to "application/json",
            "X-Plex-Product" to PlexPinClient.PRODUCT,
            CLIENT_IDENTIFIER to clientIdentifier,
            "X-Plex-Version" to version,
            "X-Plex-Platform" to PLATFORM,
            "X-Plex-Device-Name" to "Sashimi (Android)",
        )

    companion object {
        const val PLATFORM = "Android"
        const val CLIENT_IDENTIFIER = "X-Plex-Client-Identifier"
    }
}

/** An answer, with any status but 401, and its body read whole. */
internal class PlexReply(
    val code: Int,
    val bytes: ByteArray,
) {
    val isSuccessful: Boolean get() = code in 200..299
    val text: String get() = bytes.decodeToString()
}

/**
 * One request to Plex and its answer. The token goes in a header, and only ever to the origin
 * it was given for: OkHttp takes just `Authorization` off when a redirect leads elsewhere, so
 * redirects are followed here, within the same scheme, host and port. One that leads away is a
 * failure.
 */
internal class PlexHttp(
    val identity: PlexIdentity,
    base: OkHttpClient = defaultClient,
    private val maxAnswerBytes: Long = MAX_ANSWER_BYTES,
) {
    val client: OkHttpClient =
        base
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    /** Sends nothing again by itself, and keeps no connection that could be dead by the next time. */
    val once: OkHttpClient =
        client
            .newBuilder()
            .retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .build()

    /** For asking who is there, which takes no time at all or means nobody. */
    private val brief: OkHttpClient by lazy { client.newBuilder().callTimeout(WHO_TIMEOUT_SECONDS, TimeUnit.SECONDS).build() }

    /**
     * Whether it is this server that answers at [base]. Asks `/identity`, which every server tells
     * anybody, so no token goes along. Throws an [IOException] when nothing answers.
     */
    suspend fun isAt(
        base: String,
        machineIdentifier: String,
    ): Boolean {
        val url = url(base, "/identity") ?: return false
        return try {
            val reply = send(request(url, token = null), brief)
            if (reply.code in SERVER_TROUBLE) throw IOException("Plex isn't ready")
            reply.isSuccessful && PlexJson.container(reply.text).machineIdentifier == machineIdentifier
        } catch (_: PlexError) {
            false
        }
    }

    /** Throws [PlexError.Unauthorized] for a token no header can hold: OkHttp's own error would have it in its text. */
    fun request(
        url: HttpUrl,
        token: String?,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
    ): Request {
        if (token != null && !isSendable(token)) throw PlexError.Unauthorized
        return Request
            .Builder()
            .url(url)
            .method(method, if (method == "GET") null else ByteArray(0).toRequestBody(null))
            .apply {
                (identity.headers + headers).forEach { (name, value) -> header(name, value) }
                token?.let { header(TOKEN, it) }
            }.build()
    }

    /**
     * Throws [PlexError.Unauthorized] for a 401, [PlexError.Decoding] for an answer longer than
     * any of Plex's, and an [IOException] when there is no answer.
     */
    suspend fun send(
        request: Request,
        client: OkHttpClient = this.client,
    ): PlexReply {
        var next = request
        repeat(MAX_REDIRECTS + 1) {
            when (val answer = client.newCall(next).await(::read)) {
                is PlexReply -> return answer
                is HttpUrl -> {
                    if (!sameOrigin(answer, request.url)) throw LeftServer()
                    next = next.newBuilder().url(answer).build()
                }
            }
        }
        throw LeftServer()
    }

    /**
     * As [send], for an answer too long to hold: with its body still to be read, and whatever its status. Blocks,
     * and the caller closes it.
     */
    fun open(
        request: Request,
        client: OkHttpClient,
    ): Response {
        var next = request
        repeat(MAX_REDIRECTS + 1) {
            val response = client.newCall(next).execute()
            val target = redirectTarget(response) ?: return response
            response.close()
            if (!sameOrigin(target, request.url)) throw LeftServer()
            next = next.newBuilder().url(target).build()
        }
        throw LeftServer()
    }

    /** The answer, or the address it sends us to. */
    private fun read(response: Response): Any {
        if (response.code == UNAUTHORIZED) throw PlexError.Unauthorized
        redirectTarget(response)?.let { return it }
        val body = response.body.source()
        if (body.request(maxAnswerBytes + 1)) throw PlexError.Decoding
        return PlexReply(response.code, body.readByteArray())
    }

    private fun redirectTarget(response: Response): HttpUrl? {
        if (response.code !in REDIRECTS) return null
        return response.header("Location")?.let { response.request.url.resolve(it) }
    }

    /** The answer sent us away. Says nothing of where to. */
    class LeftServer : IOException("Plex redirected to another server")

    companion object {
        const val TOKEN = "X-Plex-Token"
        private const val UNAUTHORIZED = 401
        private const val MAX_REDIRECTS = 5
        private const val WHO_TIMEOUT_SECONDS = 10L
        val SERVER_TROUBLE = setOf(500, 502, 503, 504)

        /** More than any list asked for here, and still what a small box has room for. */
        const val MAX_ANSWER_BYTES = 32L * 1024 * 1024
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)

        /** A server at home that is off should say so soon; a big library may take a while to list. */
        val defaultClient: OkHttpClient by lazy {
            OkHttpClient
                .Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(60, TimeUnit.SECONDS)
                .build()
        }

        fun isSendable(token: String): Boolean = token.all { it in ' '..'~' }

        fun sameOrigin(
            a: HttpUrl,
            b: HttpUrl,
        ): Boolean = a.scheme == b.scheme && a.host == b.host && a.port == b.port

        /**
         * [path] on [base], which may have a path of its own. Plex's paths can come with a query
         * already (`/services/iva/assets/1/video.mp4?fmt=4`); [query] is added to it. Null for
         * anything that isn't a path on the server.
         */
        fun url(
            base: String,
            path: String,
            query: List<Pair<String, String>> = emptyList(),
        ): HttpUrl? {
            if (!path.startsWith("/")) return null
            val own = encodedQuery(query)
            val joint =
                when {
                    own.isEmpty() -> ""
                    '?' in path -> "&"
                    else -> "?"
                }
            return (base.trimEnd('/') + path + joint + own).toHttpUrlOrNull()
        }

        fun encodedQuery(query: List<Pair<String, String>>): String =
            query.joinToString("&") { (name, value) -> encode(name) + "=" + encode(value) }

        /** Everything but RFC 3986's unreserved characters, so a path or a profile in a value arrives as it was. */
        fun encode(value: String): String =
            buildString {
                value.encodeToByteArray().forEach { byte ->
                    val c = byte.toInt().toChar()
                    if (byte >= 0 && (c.isLetterOrDigit() || c in "-._~")) {
                        append(c)
                    } else {
                        append('%').append("%02X".format(byte.toInt() and 0xFF))
                    }
                }
            }
    }
}

/**
 * What [read] makes of the answer. The body is read before this returns, on OkHttp's thread, so
 * that giving up also ends an answer that has begun and doesn't go on.
 */
internal suspend fun <T> Call.await(read: (Response) -> T): T =
    suspendCancellableCoroutine { waiting ->
        waiting.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) = waiting.resumeWithException(e)

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) {
                    val answer =
                        try {
                            response.use(read)
                        } catch (e: Exception) {
                            // Any at all: thrown on OkHttp's thread, it would end the app and leave the caller waiting.
                            return waiting.resumeWithException(e)
                        }
                    waiting.resume(answer)
                }
            },
        )
    }

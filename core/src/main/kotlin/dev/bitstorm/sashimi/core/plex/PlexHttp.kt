package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.seerr.PlexPinClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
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
) {
    val client: OkHttpClient =
        base
            .newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

    fun request(
        url: HttpUrl,
        token: String?,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
    ): Request =
        Request
            .Builder()
            .url(url)
            .method(method, if (method == "GET") null else ByteArray(0).toRequestBody(null))
            .apply {
                (identity.headers + headers).forEach { (name, value) -> header(name, value) }
                token?.let { header(TOKEN, it) }
            }.build()

    /** Throws [PlexError.Unauthorized] for a 401 and an [IOException] when there is no answer. */
    suspend fun send(
        request: Request,
        client: OkHttpClient = this.client,
    ): PlexReply =
        withContext(Dispatchers.IO) {
            var next = request
            repeat(MAX_REDIRECTS + 1) {
                val redirect =
                    client.newCall(next).await().use { response ->
                        val target = redirectTarget(response)
                        when {
                            response.code == UNAUTHORIZED -> throw PlexError.Unauthorized
                            target == null -> return@withContext PlexReply(response.code, response.body.bytes())
                            else -> target
                        }
                    }
                if (!sameOrigin(redirect, request.url)) throw LeftServer()
                next = next.newBuilder().url(redirect).build()
            }
            throw LeftServer()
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

private suspend fun Call.await(): Response =
    suspendCancellableCoroutine { waiting ->
        waiting.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) {
                    if (!waiting.isCancelled) waiting.resumeWithException(e)
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) = waiting.resume(response) { _, unread, _ -> unread.close() }
            },
        )
    }

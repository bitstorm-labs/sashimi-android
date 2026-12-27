package dev.bitstorm.sashimi.core.network

import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/**
 * Sends requests that carry a sign-in, in a header or in the address. OkHttp takes only `Authorization` off when a
 * redirect leads elsewhere, so redirects are followed here, within the same scheme, host and port.
 */
internal object SameOrigin {
    private const val MAX_REDIRECTS = 5
    private val REDIRECTS = setOf(301, 302, 303, 307, 308)

    fun isSame(
        a: HttpUrl,
        b: HttpUrl,
    ): Boolean = a.scheme == b.scheme && a.host == b.host && a.port == b.port

    /** Whether a request for [from] may go on to [to]: on the same server, or to the same host by https where it was http. */
    fun mayFollow(
        from: HttpUrl,
        to: HttpUrl,
    ): Boolean = isSame(from, to) || (!from.isHttps && to.isHttps && from.host == to.host)

    fun redirectTarget(response: Response): HttpUrl? {
        if (response.code !in REDIRECTS) return null
        return response.header("Location")?.let { response.request.url.resolve(it) }
    }

    /**
     * The answer, whatever its status, with its body still to be read. Blocks, and the caller closes it. [client] must
     * not follow redirects itself; [leftServer] makes the error for one that leads away, as [follows] tells.
     */
    fun open(
        request: Request,
        client: OkHttpClient,
        onCall: (Call) -> Unit = {},
        follows: (from: HttpUrl, to: HttpUrl) -> Boolean = ::isSame,
        leftServer: () -> IOException,
    ): Response {
        var next = request
        repeat(MAX_REDIRECTS + 1) {
            val response = client.newCall(next).also(onCall).execute()
            val target = redirectTarget(response) ?: return response
            response.close()
            if (!follows(next.url, target)) throw leftServer()
            next = next.newBuilder().url(target).build()
        }
        throw leftServer()
    }
}

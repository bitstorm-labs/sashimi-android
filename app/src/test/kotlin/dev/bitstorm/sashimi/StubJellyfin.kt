package dev.bitstorm.sashimi

import dev.bitstorm.sashimi.core.network.JellyfinClient
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.Collections

/**
 * A Jellyfin server answering from a "METHOD path" (or plain path) ->
 * (status, JSON) table; anything unlisted is a 404. Records what was asked.
 */
class StubJellyfin : Interceptor {
    val routes: MutableMap<String, Pair<Int, String>> = Collections.synchronizedMap(mutableMapOf())
    val requested: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** For answers that depend on the query: JSON for this request, or null to use [routes]. */
    @Volatile var answer: (Request) -> String? = { null }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val path = request.url.encodedPath
        requested += "${request.method} $path"
        val (status, body) = answer(request)?.let { 200 to it } ?: routes["${request.method} $path"] ?: routes[path] ?: (404 to "")
        return Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("stub")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    fun client(): JellyfinClient =
        JellyfinClient(
            deviceId = "test",
            httpClient = OkHttpClient.Builder().addInterceptor(this).build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = USER) }

    companion object {
        const val USER = "u1"

        fun items(vararg json: String): String =
            json.joinToString(prefix = """{"Items":[""", postfix = """],"TotalRecordCount":${json.size}}""")
    }
}

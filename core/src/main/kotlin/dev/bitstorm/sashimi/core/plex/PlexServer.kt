package dev.bitstorm.sashimi.core.plex

import kotlinx.coroutines.delay
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.ConcurrentHashMap

/** What a [PlexClient] tells its owner, who can find the server again ([PlexServerAccess]). */
enum class PlexClientFailure {
    /** No answer at this address. */
    NETWORK,

    /** The server refused its token. */
    UNAUTHORIZED,
}

/** What a lookup said about one file. */
internal class PlexPartInfo(
    val key: String?,
    val streams: List<PlexStream>,
)

/**
 * One Plex Media Server at the address in use, asked with its own token, and what the last
 * lookups of its titles said. The parts of [PlexClient] share it.
 */
internal class PlexServer(
    baseUrl: String,
    token: String,
    val http: PlexHttp,
    /** Between tries of a read; one try more than there are waits. */
    private val retryDelaysMillis: List<Long> = listOf(500, 1_000),
) {
    @Volatile
    var baseUrl: String = baseUrl.trimEnd('/')
        private set

    @Volatile
    var token: String = token
        private set

    /** Called for a request without an answer and for a refused token, before the error is thrown. */
    @Volatile
    var onFailure: (suspend (PlexClientFailure) -> Unit)? = null

    val parts = ConcurrentHashMap<String, PlexPartInfo>()

    /** Milliseconds; 0 when Plex gave none. */
    val durations = ConcurrentHashMap<String, Long>()
    val viewCounts = ConcurrentHashMap<String, Int>()

    fun repoint(baseUrl: String) {
        this.baseUrl = baseUrl.trimEnd('/')
    }

    fun refresh(token: String) {
        this.token = token
    }

    fun url(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
    ): HttpUrl? = PlexHttp.url(baseUrl, path, query)

    /**
     * For the player, which fetches by itself and can't send Plex's headers: the token is in
     * the address. Never log one.
     */
    fun urlWithToken(path: String): String? = url(path, listOf(PlexHttp.TOKEN to token))?.toString()

    // Reading

    /** A read: tried again when the server has trouble or the connection breaks. */
    suspend fun fetch(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        start: Int? = null,
        size: Int? = null,
    ): PlexContainer {
        val paging =
            buildMap {
                if (start != null || size != null) put("X-Plex-Container-Start", "${start ?: 0}")
                size?.let { put("X-Plex-Container-Size", "$it") }
            }
        for (wait in retryDelaysMillis) {
            try {
                return read(path, query, paging, isLastTry = false)
            } catch (_: WorthRetrying) {
                delay(wait)
            }
        }
        return read(path, query, paging, isLastTry = true)
    }

    private suspend fun read(
        path: String,
        query: List<Pair<String, String>>,
        paging: Map<String, String>,
        isLastTry: Boolean,
    ): PlexContainer {
        val reply = send(path, query, headers = paging, retriesBreaks = !isLastTry)
        if (!isLastTry && reply.code in TROUBLE) throw WorthRetrying()
        return PlexJson.container(succeeded(reply).text)
    }

    /** Not an error of its own: never leaves this class. */
    private class WorthRetrying : Exception()

    /** One title with its markers, chapters, ids and extras. */
    suspend fun metadata(itemId: String): PlexMetadata {
        val item =
            fetch(
                metadataPath(itemId),
                listOf("includeMarkers" to "1", "includeChapters" to "1", "includeGuids" to "1", "includeExtras" to "1"),
            ).let { container -> container.metadata.firstOrNull()?.inSectionOf(container) } ?: throw PlexError.HttpStatus(NOT_FOUND)
        item.media.flatMap { it.parts }.forEach { part ->
            part.id?.let { parts[it] = PlexPartInfo(part.key, part.streams) }
        }
        durations[itemId] = item.duration ?: 0
        viewCounts[itemId] = item.viewCount ?: 0
        return item
    }

    // Sending

    /**
     * Any request. A refusal comes back as it is, but for a 401. Nothing here asks again:
     * Plex may have done what it was asked when only the answer was lost.
     */
    suspend fun send(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient? = null,
        retriesBreaks: Boolean = false,
    ): PlexReply {
        val url = url(path, query) ?: throw PlexError.Unsupported
        val sentWith = token
        return try {
            try {
                request(url, sentWith, method, headers, client)
            } catch (e: PlexError.Unauthorized) {
                // plex.tv may have given out a new token since this request was made.
                val now = token
                if (now == sentWith) throw e
                request(url, now, method, headers, client)
            }
        } catch (e: PlexError.Unauthorized) {
            onFailure?.invoke(PlexClientFailure.UNAUTHORIZED)
            throw e
        } catch (e: IOException) {
            // Another wait as long as the first would only keep somebody waiting.
            if (retriesBreaks && e !is InterruptedIOException && e !is PlexHttp.LeftServer) throw WorthRetrying()
            onFailure?.invoke(PlexClientFailure.NETWORK)
            // OkHttp's message has the address in it.
            throw PlexError.Network
        }
    }

    private suspend fun request(
        url: HttpUrl,
        token: String,
        method: String,
        headers: Map<String, String>,
        client: OkHttpClient?,
    ): PlexReply = http.send(http.request(url, token, method, headers), client ?: http.client)

    /**
     * [send], where only a success is one. OkHttp may send it again by itself when a connection
     * breaks, so this is for what comes to the same when it arrives twice: a position, a report
     * of where the player is, a stop.
     */
    suspend fun write(
        path: String,
        query: List<Pair<String, String>>,
        headers: Map<String, String> = emptyMap(),
    ) {
        succeeded(send(path, query, headers = headers))
    }

    /**
     * As [write], and never twice: each "watched" that arrives counts a play. An old connection
     * is what mostly breaks, so it goes over a new one.
     */
    suspend fun writeOnce(
        path: String,
        query: List<Pair<String, String>>,
    ) {
        succeeded(send(path, query, client = http.once))
    }

    fun succeeded(reply: PlexReply): PlexReply =
        when {
            reply.isSuccessful -> reply
            reply.code == FORBIDDEN -> throw PlexError.Forbidden
            else -> throw PlexError.HttpStatus(reply.code)
        }

    companion object {
        private const val NOT_FOUND = 404
        private const val FORBIDDEN = 403
        private val TROUBLE = setOf(500, 502, 503, 504)

        /** A library is never an item: its id here has a prefix, and its key may be some item's. */
        fun metadataPath(
            itemId: String,
            suffix: String = "",
        ): String {
            if (itemId.isEmpty() || itemId.any { !it.isLetterOrDigit() }) throw PlexError.Unsupported
            return "/library/metadata/$itemId$suffix"
        }
    }
}

/** In a list the library is named once, around the items. */
internal fun PlexMetadata.inSectionOf(container: PlexContainer): PlexMetadata =
    copy(
        librarySectionId = librarySectionId ?: container.librarySectionId,
        librarySectionTitle = librarySectionTitle ?: container.librarySectionTitle,
    )

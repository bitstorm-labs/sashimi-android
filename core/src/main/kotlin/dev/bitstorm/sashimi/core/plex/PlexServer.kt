package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.server.MediaServerClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
    /** The server's id, by which it is known at any address. */
    private val machineIdentifier: String,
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

    /**
     * Called for a request without an answer and for a refused token, before the error is thrown. It may take a moment
     * and [repoint] or [refresh] this: a refused request then goes out again, and so does a read without an answer.
     */
    @Volatile
    var onFailure: (suspend (PlexClientFailure) -> Unit)? = null

    val parts = ConcurrentHashMap<String, PlexPartInfo>()

    /** Milliseconds; 0 when Plex gave none. */
    val durations = ConcurrentHashMap<String, Long>()
    val viewCounts = ConcurrentHashMap<String, Int>()

    /** Every address it has had, to know the pictures of a page made before a move: they come from [baseUrl] now. */
    @Volatile
    var addresses: Set<String> = setOf(this.baseUrl)
        private set

    /** Whether it is, or was before a move, at [host]. */
    fun isAt(host: String): Boolean = addresses.any { it.toHttpUrlOrNull()?.host?.trimEnd('.') == host }

    fun repoint(baseUrl: String) {
        val address = baseUrl.trimEnd('/')
        synchronized(this) {
            addresses += address
            if (address != this.baseUrl) known = null
            this.baseUrl = address
        }
    }

    // Which address gets the token

    /** The plain http address this server has answered at, on the network the device is on now. */
    @Volatile private var known: String? = null

    /** Counts what makes [known] a thing of the past. Guarded by this, with [known]. */
    private var changes = 0
    private val asking = Mutex()

    @Volatile private var failures = 0

    @Volatile private var lastFailure: IOException? = null

    /**
     * Whether the token may go to [address]: the one in use, and over plain http only once the server
     * has said there who it is. Over https the certificate says so with every connection.
     */
    fun isKnown(address: String): Boolean = address == baseUrl && (isHttps(address) || address == known)

    /** An address at home can be another machine's on another network. The next request asks who is there first. */
    fun forgetWhoIsThere() =
        synchronized(this) {
            changes++
            known = null
        }

    /**
     * The address in use, for a request with the token. Over plain http it waits until the server has said there who
     * it is, once for everybody who waits; throws an [IOException] when it is another one, or nobody.
     */
    suspend fun address(): String {
        val failuresBefore = failures
        while (true) {
            val address = baseUrl
            if (isKnown(address)) return address
            asking.withLock {
                if (address != baseUrl || isKnown(address)) return@withLock
                if (failures != failuresBefore) lastFailure?.let { throw it }
                val changesBefore = synchronized(this) { changes }
                try {
                    if (!http.isAt(address, machineIdentifier)) throw AnotherServer()
                } catch (e: IOException) {
                    lastFailure = e
                    failures++
                    throw e
                }
                synchronized(this) { if (address == baseUrl && changes == changesBefore) known = address }
            }
        }
    }

    /** Whether this server answers at the address in use. Throws an [IOException] when nobody does. */
    suspend fun isThere(): Boolean = http.isAt(baseUrl, machineIdentifier)

    /** Somebody else is at the address. Says nothing of where. */
    private class AnotherServer : IOException("Another server answers there")

    private fun isHttps(address: String) = address.startsWith("https://", ignoreCase = true)

    fun refresh(token: String) {
        this.token = token
    }

    fun url(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
    ): HttpUrl? = PlexHttp.url(baseUrl, path, query)

    /**
     * For the player, which fetches by itself and can't send Plex's headers: the token is in
     * the address. Never log one. Whoever fetches it asks [MediaServerClient.awaitAddress] first.
     */
    fun urlWithToken(path: String): String? = url(path, listOf(PlexHttp.TOKEN to token))?.toString()

    // Reading

    /** A read: tried again when the server has trouble, the connection breaks or it turns out to be at another address. */
    suspend fun fetch(
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        start: Int? = null,
        size: Int? = null,
    ): PlexContainer {
        val askedAt = baseUrl
        return try {
            readPatiently(path, query, start, size)
        } catch (e: PlexError.Network) {
            if (baseUrl == askedAt) throw e
            readPatiently(path, query, start, size)
        }
    }

    private suspend fun readPatiently(
        path: String,
        query: List<Pair<String, String>>,
        start: Int?,
        size: Int?,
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
        if (!isLastTry && reply.code in PlexHttp.SERVER_TROUBLE) throw WorthRetrying()
        succeeded(reply)
        // Screens ask on the main thread, and a big library's answer takes tens of milliseconds to read.
        return withContext(Dispatchers.Default) { PlexJson.container(reply.text) }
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
        url(path, query) ?: throw PlexError.Unsupported
        val sentTo = baseUrl
        val sentWith = token

        // At the address of the moment: the server may have been found at another one since the last try.
        suspend fun request(token: String): PlexReply {
            val url = PlexHttp.url(address(), path, query) ?: throw PlexError.Unsupported
            return http.send(http.request(url, token, method, headers), client ?: http.client)
        }
        return try {
            try {
                request(sentWith)
            } catch (e: PlexError.Unauthorized) {
                forgetWhoIsThere()
                // plex.tv may have given out a new token since this request was made.
                val now = token
                if (now == sentWith) throw e
                request(now)
            }
        } catch (e: PlexError.Unauthorized) {
            onFailure?.invoke(PlexClientFailure.UNAUTHORIZED)
            // A refused request did nothing, so any of them may go out again.
            if (token == sentWith && baseUrl == sentTo) throw e
            try {
                request(token)
            } catch (_: IOException) {
                throw PlexError.Network
            }
        } catch (e: IOException) {
            forgetWhoIsThere()
            // Another wait as long as the first would only keep somebody waiting.
            val isFinal = e is InterruptedIOException || e is PlexHttp.LeftServer || e is AnotherServer
            if (retriesBreaks && !isFinal) throw WorthRetrying()
            onFailure?.invoke(PlexClientFailure.NETWORK)
            // OkHttp's message has the address in it.
            throw PlexError.Network
        }
    }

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

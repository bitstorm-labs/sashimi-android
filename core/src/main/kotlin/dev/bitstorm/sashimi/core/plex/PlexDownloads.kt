package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.SubtitleCodecs
import dev.bitstorm.sashimi.core.plex.PlexServer.Companion.metadataPath
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Whether somebody pays for Plex. Downloads need it. */
enum class PlexPass { ACTIVE, NONE, UNKNOWN }

/** Why a title on a Plex server isn't downloaded. Asking again doesn't change it by itself. */
enum class PlexDownloadRefusal(
    val message: String,
) {
    OWNER_FORBIDS("The server's owner doesn't allow downloads from this library."),
    NEEDS_PLEX_PASS("Downloading from Plex needs a Plex Pass."),
    UNCLEAR("This Plex server didn't say whether downloads are allowed."),
    SEVERAL_FILES("This title is split over several files, so it can't be downloaded."),
    SENT_ELSEWHERE("This Plex server sends its files from another address, so they can't be downloaded."),
    NOT_SECURE("This Plex server has no secure connection, and downloads need one."),
    TOOK_TOO_LONG("The server took too long to prepare this video."),
    NOT_PREPARED("The server couldn't prepare this video."),
    NO_VIDEO("The server didn't send a video."),
}

/** Says nothing but [PlexDownloadRefusal.message]. */
class PlexDownloadRefused(
    val reason: PlexDownloadRefusal,
) : Exception(reason.message)

/** One video in the server's download queue. */
internal data class PlexQueueEntry(
    val queue: Int,
    val item: Int,
)

/** A video the server had prepared isn't there any more. */
internal class PlexPreparedVideoGone : Exception("The prepared video is gone")

internal enum class PlexQueueState { PREPARING, READY, GONE }

/** A title that may be downloaded. */
internal class PlexDownloadable(
    /** The path of the file itself. */
    val file: String,
    val source: MediaSourceInfo,
    /** The text subtitle inside the file that the person has picked for it, on any of their devices. */
    val chosenSubtitle: MediaStream?,
    /** When the oldest of the answers this rests on was asked for, by this device's clock that only goes forward. */
    val allowedAt: Long,
)

/**
 * Downloading from one Plex server, within its rules: the owner's permission for the library, and a Plex Pass of the
 * person's own. Only over https, and only from the server itself: the token goes nowhere else.
 */
internal class PlexDownloads(
    private val server: PlexServer,
    plexPass: suspend () -> PlexPass,
    private val now: () -> Long,
    /** What the account had stored for a file before this app stored a subtitle for a stream; see [PlexPlayback.storedByThisApp]. */
    private val storedBefore: suspend (partId: String) -> Int?,
) {
    /** An answer that counts for a while from when it was asked for. No answer is no answer: it isn't kept. */
    private inner class AskedOnce<T : Any>(
        private val ask: suspend () -> T,
    ) {
        private val lock = Mutex()
        private var last: Pair<T, Long>? = null
        private var isRefusal = false

        /** Goes up when somebody asks again: a no to a question from before that isn't theirs. */
        private val turn = AtomicInteger()
        private var lastTurn = 0

        suspend fun get(): Pair<T, Long> =
            lock.withLock {
                last
                    ?.takeUnless { isRefusal && lastTurn != turn.get() }
                    ?.takeIf { now() - it.second < if (isRefusal) REFUSAL_MS else PERMISSION_MS }
                    ?: now().let { askedAt ->
                        val asksIn = turn.get()
                        val answer = ask() to askedAt
                        isRefusal = false
                        lastTurn = asksIn
                        answer.also { last = it }
                    }
            }

        /** What it said was a no. */
        suspend fun refused() = lock.withLock { isRefusal = true }

        /** Never waits for a server that is being asked right now. */
        fun forgetRefusal() {
            turn.incrementAndGet()
        }
    }

    private val libraries = AskedOnce { server.fetch("/library/sections").directories }
    private val pass = AskedOnce(plexPass)

    /** The person tries again, and what said no may have been changed a moment ago. */
    fun forgetRefusals() {
        libraries.forgetRefusal()
        pass.forgetRefusal()
    }

    /** Whether something allowed at [allowedAt] has to be asked again. */
    fun isOutdated(allowedAt: Long): Boolean = now() - allowedAt >= PERMISSION_MS

    /** Throws [PlexDownloadRefused] for a title that may not be downloaded, and a [PlexError] when that can't be asked. */
    suspend fun title(itemId: String): PlexDownloadable {
        requireSecure()
        val metadata = server.metadata(itemId)
        val library = metadata.librarySectionId?.toString() ?: refuse(PlexDownloadRefusal.UNCLEAR)
        val (sections, sectionsAskedAt) = libraries.get()
        when (sections.firstOrNull { it.key == library }?.allowSync) {
            null -> refuse(PlexDownloadRefusal.UNCLEAR, libraries)
            false -> refuse(PlexDownloadRefusal.OWNER_FORBIDS, libraries)
            true -> Unit
        }
        val (plexPass, passAskedAt) = pass.get()
        when (plexPass) {
            PlexPass.UNKNOWN -> refuse(PlexDownloadRefusal.UNCLEAR, pass)
            PlexPass.NONE -> refuse(PlexDownloadRefusal.NEEDS_PLEX_PASS, pass)
            PlexPass.ACTIVE -> Unit
        }
        if (metadata.media.any { it.parts.size > 1 }) refuse(PlexDownloadRefusal.SEVERAL_FILES)
        val media = metadata.media.firstOrNull()
        val part = media?.parts?.firstOrNull()
        val source = part?.let { PlexTranslator.mediaSource(media, it) }
        val file = part?.key
        if (source == null || file == null) throw PlexError.HttpStatus(NOT_FOUND)
        return PlexDownloadable(file, source, chosenSubtitle(part), minOf(sectionsAskedAt, passAskedAt))
    }

    /** Null for one that is a picture, or a file of its own, which is fetched apart. */
    private suspend fun chosenSubtitle(part: PlexPart): MediaStream? {
        val chosen = part.streams.firstOrNull { it.isSubtitle && it.selected == true && isTextInside(it) } ?: return null
        // A subtitle this app has stored for a film that is playing somewhere isn't the person's choice.
        val before = part.id?.let { storedBefore(it) }
        return PlexTranslator.stream(chosen).takeIf { before == null || before == chosen.id }
    }

    private fun isTextInside(stream: PlexStream): Boolean = stream.key == null && SubtitleCodecs.isText(PlexTranslator.codec(stream.codec))

    /**
     * The text subtitles inside a title's file, when none is chosen: a video the server makes has room for the chosen
     * one only. With the file they are in, for [PlexClient.storeTrackPicks]. Null when there is nothing to choose.
     */
    suspend fun subtitlesToChoose(itemId: String): Pair<String, List<MediaStream>>? {
        val part =
            server
                .metadata(itemId)
                .media
                .firstOrNull()
                ?.parts
                ?.firstOrNull() ?: return null
        val id = part.id ?: return null
        val subtitles = part.streams.filter { it.isSubtitle }
        val isChosen = subtitles.any { it.selected == true && SubtitleCodecs.isText(PlexTranslator.codec(it.codec)) }
        val choices = subtitles.filter(::isTextInside).map(PlexTranslator::stream)
        return if (isChosen || choices.isEmpty()) null else id to choices
    }

    // The server's queue

    /** Has the server prepare a title. [maxWidth] and [videoBitrate], in bits, are a picked quality's; without them the picture is kept if it can be. */
    suspend fun add(
        itemId: String,
        profile: DeviceProfile,
        keepsHevc: Boolean,
        withSubtitle: Boolean,
        maxWidth: Int?,
        videoBitrate: Int?,
    ): PlexQueueEntry {
        requireSecure()
        val queue = PlexJson.downloadQueueId(server.succeeded(server.send(QUEUE, method = "POST", client = server.http.once)).text)
        val limits =
            listOfNotNull(
                videoBitrate?.let { "videoBitrate" to "${it / BITS_IN_KILOBIT}" },
                maxWidth?.let { "videoResolution" to PlexClientProfile.videoResolution(it) },
            )
        val reply =
            server.send(
                "$QUEUE/$queue/add",
                listOf(
                    "keys" to metadataPath(itemId),
                    "directPlay" to "0",
                    "directStream" to "1",
                    "directStreamAudio" to "1",
                    "protocol" to "http",
                    "hasMDE" to "1",
                    "mediaIndex" to "0",
                    "partIndex" to "0",
                    "subtitles" to if (withSubtitle) "embedded" else "none",
                    "location" to if (PlexAddress.isLocal(server.baseUrl)) "lan" else "wan",
                ) + limits,
                method = "POST",
                headers =
                    mapOf(
                        "X-Plex-Platform" to "Generic",
                        "X-Plex-Client-Profile-Name" to "Generic",
                        "X-Plex-Client-Profile-Extra" to PlexClientProfile(profile).downloadExtra(keepsHevc),
                    ),
                client = server.http.once,
            )
        return PlexQueueEntry(queue, PlexJson.addedQueueItemId(server.succeeded(reply).text))
    }

    suspend fun state(entry: PlexQueueEntry): PlexQueueState {
        requireSecure()
        val reply = server.send("$QUEUE/${entry.queue}/items/${entry.item}")
        if (reply.code == NOT_FOUND) return PlexQueueState.GONE
        return when (PlexJson.queueItemStatus(server.succeeded(reply).text)) {
            "available" -> PlexQueueState.READY
            "error", "expired", null -> PlexQueueState.GONE
            else -> PlexQueueState.PREPARING
        }
    }

    suspend fun remove(entry: PlexQueueEntry) {
        val reply = server.send("$QUEUE/${entry.queue}/items/${entry.item}", method = "DELETE")
        if (reply.code != NOT_FOUND) server.succeeded(reply)
    }

    fun preparedPath(entry: PlexQueueEntry): String = "$QUEUE/${entry.queue}/item/${entry.item}/media"

    // The files

    /** A video's first byte can wait for a slow disk to wake up, and the last one comes when it comes. */
    private val videoHttp: OkHttpClient by lazy {
        server.http.client
            .newBuilder()
            .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_MINUTES, TimeUnit.MINUTES)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    /**
     * The video at [path], from [resumeFrom] on. The caller closes it. It has a success, or a 416 for a range that
     * isn't in the file; for anything else this throws. [isPrepared] is for one the server has made.
     */
    suspend fun open(
        path: String,
        resumeFrom: Long,
        isPrepared: Boolean,
    ): Response {
        val response = answer(path, if (resumeFrom > 0) mapOf("Range" to "bytes=$resumeFrom-") else emptyMap())
        val isHtml = response.body.contentType()?.let { it.type == "text" && it.subtype == "html" } == true
        val problem =
            when {
                response.code == RANGE_NOT_IN_FILE -> null
                response.isSuccessful -> if (isHtml) PlexDownloadRefused(PlexDownloadRefusal.NO_VIDEO) else null
                response.code == NOT_FOUND && isPrepared -> PlexPreparedVideoGone()
                response.code == FORBIDDEN -> PlexError.Forbidden
                response.code in PlexHttp.SERVER_TROUBLE -> PlexError.Network
                else -> PlexError.HttpStatus(response.code)
            }
        if (problem != null) {
            response.close()
            throw problem
        }
        return response
    }

    /** With the token of the moment; a refused one may have a successor by the time that is known. */
    private suspend fun answer(
        path: String,
        headers: Map<String, String>,
    ): Response {
        val sentWith = server.token
        val first = request(path, headers, sentWith)
        if (first.code != UNAUTHORIZED) return first
        first.close()
        server.onFailure?.invoke(PlexClientFailure.UNAUTHORIZED)
        if (server.token == sentWith) throw PlexError.Unauthorized
        val second = request(path, headers, server.token)
        if (second.code != UNAUTHORIZED) return second
        second.close()
        throw PlexError.Unauthorized
    }

    private suspend fun request(
        path: String,
        headers: Map<String, String>,
        token: String,
    ): Response {
        requireSecure()
        val url = PlexHttp.url(server.address(), path) ?: throw PlexError.Unsupported
        if (!url.isHttps) refuse(PlexDownloadRefusal.NOT_SECURE)
        return try {
            server.http.open(server.http.request(url, token, headers = headers), videoHttp)
        } catch (_: PlexHttp.LeftServer) {
            refuse(PlexDownloadRefusal.SENT_ELSEWHERE)
        } catch (_: IOException) {
            server.onFailure?.invoke(PlexClientFailure.NETWORK)
            // OkHttp's message has the address in it.
            throw PlexError.Network
        }
    }

    /** One of the server's own pictures. [url] may be of [PlexClient.imageURL]; anything not on the server is left alone. */
    suspend fun picture(url: String): ByteArray? {
        val picture = url.toHttpUrlOrNull() ?: return null
        val origin = server.baseUrl.toHttpUrlOrNull() ?: return null
        if (!picture.isHttps || !PlexArtwork.isPicture(picture, origin)) return null
        val path = picture.encodedPath.removePrefix(origin.encodedPath.trimEnd('/')) + "?" + picture.encodedQuery.orEmpty()
        val reply = server.send(path)
        // Not finding it is an answer; any other refusal may pass.
        if (!reply.isSuccessful && reply.code != HttpURLConnection.HTTP_NOT_FOUND) throw PlexError.HttpStatus(reply.code)
        return reply.bytes.takeIf { reply.isSuccessful && it.isNotEmpty() }
    }

    /** Whether it is Plex that answers there now. An answer nobody could read may be a hotel's sign-in page. */
    suspend fun isPlexThere(): Boolean =
        try {
            server.isThere()
        } catch (_: IOException) {
            false
        }

    private fun requireSecure() {
        if (!server.baseUrl.startsWith("https://", ignoreCase = true)) refuse(PlexDownloadRefusal.NOT_SECURE)
    }

    private suspend fun refuse(
        reason: PlexDownloadRefusal,
        answer: AskedOnce<*>,
    ): Nothing {
        answer.refused()
        refuse(reason)
    }

    private fun refuse(reason: PlexDownloadRefusal): Nothing = throw PlexDownloadRefused(reason)

    private companion object {
        const val QUEUE = "/downloadQueue"
        const val PERMISSION_MS = 5 * 60_000L

        /** Long enough for a season that is refused, one episode after another. */
        const val REFUSAL_MS = 10_000L
        const val BITS_IN_KILOBIT = 1000
        const val CONNECT_SECONDS = 30L
        const val READ_MINUTES = 5L
        const val UNAUTHORIZED = 401
        const val FORBIDDEN = 403
        const val NOT_FOUND = 404
        const val RANGE_NOT_IN_FILE = 416
    }
}

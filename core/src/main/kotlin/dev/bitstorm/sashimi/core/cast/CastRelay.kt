package dev.bitstorm.sashimi.core.cast

import dev.bitstorm.sashimi.core.network.SameOrigin
import dev.bitstorm.sashimi.core.server.LocalNetwork
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A stream for the TV, as the server gave it to this device: with the sign-in in its address. */
class CastSource(
    /** Of an HLS playlist. */
    val url: String,
    /** [dev.bitstorm.sashimi.core.server.MediaServerClient.awaitAddress] of the server it is from. */
    val awaitAddress: (url: String) -> Unit = {},
)

/**
 * Passes a stream on to a Cast device. The TV asks this device and this device asks the server, so that the server's
 * address and the sign-in stay here: what a Cast device plays can be read by everybody on the same network.
 *
 * It is a web server on the person's phone, so it does as little as one can:
 *  - it is there only from [start] to [close], and only at this device's address on the TV's own network;
 *  - it answers the TV's address and closes on anybody else without a word;
 *  - it takes GET, HEAD and OPTIONS for the one title being played, at an address with a key nobody can guess;
 *  - what can be asked for is what the title's own playlists named, by a number: see [RelayTitle];
 *  - the TV is told nothing of the server, also when something goes wrong.
 */
class CastRelay private constructor(
    private val tv: InetAddress,
    private val server: ServerSocket,
    private val http: (here: InetAddress) -> OkHttpClient,
    private val limits: Limits,
) : Closeable {
    /** Milliseconds, but for the first. Others than these are for tests. */
    internal class Limits(
        val connections: Int = 16,
        /** From a request's first byte to its last. */
        val requestMillis: Long = 10_000,
        /** Between two requests on a connection. */
        val idleMillis: Int = 60_000,
        /** Jellyfin repeats its whole address, up to a thousand letters, for every few seconds of a film. */
        val playlistBytes: Long = 8L * 1024 * 1024,
    )

    // Guarded by this.
    private var upstream: Pair<OkHttpClient, OkHttpClient>? = null
    private val connections = mutableSetOf<Socket>()
    private var isClosed = false

    @Volatile private var title: RelayTitle? = null

    /** Asked for each time: the way to the server can change while this listens. */
    private fun upstream(): OkHttpClient {
        val given = http(server.inetAddress)
        return synchronized(this) {
            upstream?.takeIf { it.first === given }?.second ?: given
                .newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                // A piece can take the server as long as it takes to convert, and the TV as long as it is paused.
                .readTimeout(UPSTREAM_SECONDS, TimeUnit.SECONDS)
                .callTimeout(0, TimeUnit.SECONDS)
                .build()
                .also { upstream = given to it }
        }
    }

    private fun listen() {
        thread(name = "cast-relay", isDaemon = true) {
            while (!server.isClosed) {
                val socket =
                    try {
                        server.accept()
                    } catch (_: IOException) {
                        // Closed, or out of room for a moment.
                        if (!server.isClosed) Thread.sleep(ACCEPT_PAUSE_MS)
                        continue
                    }
                if (socket.inetAddress != tv || !admit(socket)) {
                    drop(socket)
                    continue
                }
                thread(name = "cast-relay-connection", isDaemon = true) { talk(socket) }
            }
        }
    }

    private fun admit(socket: Socket): Boolean =
        synchronized(this) { !isClosed && connections.size < limits.connections && connections.add(socket) }

    /**
     * The address for the TV to play [source] at, in place of the one before it, which stops working. Null for a source
     * that has no address on a server, or once this is closed.
     */
    fun serve(source: CastSource): String? {
        val url = source.url.toHttpUrlOrNull() ?: return null
        val next = RelayTitle(url, source.awaitAddress)
        val last =
            synchronized(this) {
                if (isClosed) return null
                title.also { title = next }
            }
        last?.end()
        return "http://${server.inetAddress.hostAddress}:${server.localPort}/${next.key}/${next.startName}"
    }

    /** Nothing is served any more, until [serve]. */
    fun stopServing() {
        val last = synchronized(this) { title.also { title = null } }
        last?.end()
    }

    override fun close() {
        val open =
            synchronized(this) {
                isClosed = true
                connections.toList()
            }
        stopServing()
        try {
            server.close()
        } catch (_: IOException) {
            // It is gone either way.
        }
        open.forEach(::drop)
    }

    private fun drop(socket: Socket) {
        try {
            socket.close()
        } catch (_: IOException) {
            // It is gone either way.
        }
    }

    private fun talk(socket: Socket) {
        try {
            socket.soTimeout = limits.idleMillis
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            while (true) {
                val request =
                    try {
                        RelayRequest.read(input, Deadline(limits.requestMillis)) ?: break
                    } catch (e: RelayRequest.Refused) {
                        RelayAnswer(output, keepsOpen = false).empty(e.status)
                        break
                    }
                if (!answer(request, socket, output)) break
            }
        } catch (_: IOException) {
            // The TV went away, or was too slow. It asks again if it still wants something.
        } finally {
            synchronized(this) { connections -= socket }
            drop(socket)
        }
    }

    /** Whether the connection can be used again. */
    private fun answer(
        request: RelayRequest,
        socket: Socket,
        output: OutputStream,
    ): Boolean {
        val answer = RelayAnswer(output, request.keepsOpen, isHead = request.method == "HEAD", isHttp10 = request.isHttp10)
        if (request.method !in METHODS) return answer.empty(METHOD_NOT_ALLOWED)
        val (key, number) = PATH.matchEntire(request.path)?.destructured ?: return answer.empty(NOT_FOUND)
        val title = title?.takeIf { it.hasKey(key) } ?: return answer.empty(NOT_FOUND)
        val entry = title.entry(number.toInt()) ?: return answer.empty(NOT_FOUND)
        if (request.method == "OPTIONS") return answer.empty(NO_CONTENT)
        // The TV may stop reading, and nothing but the end of the title would end that.
        if (!title.begin(socket)) return answer.empty(NOT_FOUND)

        return try {
            // A part doesn't show what the whole is.
            if (request.range != null && entry.kind == RelayKind.MEDIA && entry.isPlaylistInside == null) {
                fetch(title, entry, "bytes=0-${LOOK_BYTES - 1}") { if (it.code == OK || it.code == PARTIAL) look(entry, it) }
            }
            fetch(title, entry, request.range) { response ->
                if (response.code != OK && response.code != PARTIAL) {
                    answer.empty(if (response.code in TOLD) response.code else BAD_GATEWAY)
                } else if (entry.kind == RelayKind.PLAYLIST) {
                    title.arrivedAt(response.request.url)
                    val text = RelayPlaylist.rewrite(text(response), response.request.url, title::nameOf)
                    if (title.isToldIn(text)) throw UnusablePlaylist()
                    answer.whole(text.encodeToByteArray(), PLAYLIST_TYPE)
                } else if (isPlaylist(entry, response, isWhole = request.range == null)) {
                    // Named as a piece. Passed on as it is it would tell the TV the server's addresses.
                    throw UnusablePlaylist()
                } else {
                    answer.stream(response)
                }
            }
        } catch (e: Exception) {
            // An IOException for a server that is out of reach, any other for an answer that makes no sense. Half an
            // answer can only be broken off: the TV sees that it is short, and asks again.
            if (answer.hasBegun) throw e as? IOException ?: IOException("Broken off")
            answer.empty(BAD_GATEWAY)
        } finally {
            title.finish(socket)
        }
    }

    private fun <T> fetch(
        title: RelayTitle,
        entry: RelayEntry,
        range: String?,
        use: (Response) -> T,
    ): T {
        val url = entry.url
        title.awaitAddress(url.toString())
        val request =
            Request
                .Builder()
                .url(url)
                .apply {
                    if (entry.kind == RelayKind.MEDIA) {
                        // Or a length and a range would be of something else than what is passed on.
                        header("Accept-Encoding", "identity")
                        range?.let { header("Range", it) }
                    }
                }.build()
        val calls = mutableListOf<Call>()
        try {
            val response =
                SameOrigin.open(
                    request,
                    upstream(),
                    onCall = {
                        calls += it
                        title.begin(it)
                    },
                    // Not where a playlist leads by itself: those addresses have to be on the title's own server.
                    follows = SameOrigin::mayFollow,
                ) { IOException("The server sent us away") }
            return response.use(use)
        } finally {
            calls.forEach(title::finish)
        }
    }

    private fun isPlaylist(
        entry: RelayEntry,
        response: Response,
        isWhole: Boolean,
    ): Boolean {
        val type = response.body.contentType()
        if (type != null && "mpegurl" in type.subtype.lowercase()) return true
        if (isWhole) look(entry, response)
        // Not known is as good as yes.
        return entry.isPlaylistInside != false
    }

    /** Peeked at: the rest is passed on from its first byte. */
    private fun look(
        entry: RelayEntry,
        response: Response,
    ) {
        val bytes = response.peekBody(LOOK_BYTES).bytes()
        val start = bytes.decodeToString().trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        // No video, sound or subtitle begins with this much of nothing, or with all but the end of that word after it.
        entry.isPlaylistInside = start.startsWith(PLAYLIST_START) || (bytes.size.toLong() == LOOK_BYTES && PLAYLIST_START.startsWith(start))
    }

    private fun text(response: Response): String {
        val source = response.body.source()
        if (source.request(limits.playlistBytes + 1)) throw UnusablePlaylist()
        return source.readUtf8()
    }

    companion object {
        private const val UPSTREAM_SECONDS = 60L
        private const val ACCEPT_PAUSE_MS = 100L
        private const val BACKLOG = 16
        private val METHODS = setOf("GET", "HEAD", "OPTIONS")
        private val PATH = Regex("""/([A-Za-z0-9_-]{43})/(\d{1,5})\.[a-z0-9]{1,6}""")
        private const val LOOK_BYTES = 64L
        private const val PLAYLIST_START = "#EXTM3U"
        private const val PLAYLIST_TYPE = "application/vnd.apple.mpegurl"
        private const val OK = 200
        private const val NO_CONTENT = 204
        private const val PARTIAL = 206
        private const val NOT_FOUND = 404
        private const val METHOD_NOT_ALLOWED = 405
        private const val BAD_GATEWAY = 502

        /** What the TV can do something with. Any other trouble is the server's and this device's own. */
        private val TOLD = setOf(NOT_FOUND, 416, 503)

        /**
         * Starts one for [tv], at this device's address on the same network. Null when the TV is on none of [networks]
         * ([dev.bitstorm.sashimi.core.server.localNetworks]). [http] asks the server for the relay at that address of this
         * device: see [RelayRoute]. Throws an [IOException] when there is no port to be had.
         */
        fun start(
            tv: InetAddress,
            networks: List<LocalNetwork>,
            http: (here: InetAddress) -> OkHttpClient,
        ): CastRelay? = start(tv, networks, http, Limits())

        internal fun start(
            tv: InetAddress,
            networks: List<LocalNetwork>,
            http: (here: InetAddress) -> OkHttpClient,
            limits: Limits,
        ): CastRelay? {
            val here = networks.firstOrNull { it.contains(tv) } ?: return null
            return CastRelay(tv, ServerSocket(0, BACKLOG, here.address), http, limits).also { it.listen() }
        }
    }
}

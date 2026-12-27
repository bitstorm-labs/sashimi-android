package dev.bitstorm.sashimi.core.cast

import dev.bitstorm.sashimi.core.network.SameOrigin
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** Something the TV may ask for. */
internal class RelayEntry(
    private val address: String,
    val kind: RelayKind,
) {
    // Made anew each time: a film has thousands of these, and as text they are a good deal smaller.
    val url: HttpUrl get() = address.toHttpUrl()

    /** Whether it begins as a playlist does; null until somebody has looked. */
    @Volatile var isPlaylistInside: Boolean? = null
}

/**
 * One title on its way to the TV: the addresses its own playlists named, each known to the TV by a number only.
 * Nothing the TV sends is ever made into an address.
 */
internal class RelayTitle(
    private val start: HttpUrl,
    /** Before anything is asked of an address: [CastSource.awaitAddress]. */
    val awaitAddress: (String) -> Unit,
) {
    /** In the path of everything the TV asks for. */
    val key: String = newKey()
    private val keyBytes = key.encodeToByteArray()

    // All guarded by this.
    private val entries = mutableListOf<RelayEntry>()
    private val names = HashMap<Pair<String, RelayKind>, String>()
    private val calls = mutableSetOf<Call>()
    private val sockets = mutableSetOf<Socket>()
    private val origins = mutableListOf(start)
    private var isOver = false

    /** The servers, and what is long enough in their addresses to be a sign-in. */
    private val secrets = mutableSetOf<String>()

    init {
        keepSecret(start)
    }

    /** Where the TV begins. */
    val startName: String = nameOf(start, RelayKind.PLAYLIST)

    /** Takes as long whatever is wrong with [other]. */
    fun hasKey(other: String): Boolean = MessageDigest.isEqual(keyBytes, other.encodeToByteArray())

    /** What the TV knows [url] by. The same again for one it has already: a playlist can be asked for twice. */
    @Synchronized
    fun nameOf(
        url: HttpUrl,
        kind: RelayKind,
    ): String {
        if (origins.none { SameOrigin.isSame(url, it) }) throw UnusablePlaylist()
        val address =
            url
                .newBuilder()
                .fragment(null)
                .build()
                .toString()
        return names.getOrPut(address to kind) {
            if (entries.size >= MAX_ENTRIES) throw UnusablePlaylist()
            entries += RelayEntry(address, kind)
            if (kind == RelayKind.PLAYLIST) keepSecret(url)
            "${entries.lastIndex}.${ending(url, kind)}"
        }
    }

    /** The server sent us on to [url]. When that is by https, it names the rest from there. */
    @Synchronized
    fun arrivedAt(url: HttpUrl) {
        keepSecret(url)
        if (origins.none { SameOrigin.isSame(url, it) } && SameOrigin.mayFollow(start, url)) origins += url
    }

    @Synchronized
    fun entry(number: Int): RelayEntry? = entries.getOrNull(number)

    /** So that [end] also ends what is under way. */
    @Synchronized
    fun begin(call: Call) {
        if (isOver) throw IOException("The title is over")
        calls += call
    }

    @Synchronized
    fun finish(call: Call) {
        calls -= call
    }

    /** The TV's connection while this title is sent on it. False once it is over. */
    @Synchronized
    fun begin(socket: Socket): Boolean = !isOver && sockets.add(socket)

    @Synchronized
    fun finish(socket: Socket) {
        sockets -= socket
    }

    fun end() {
        val (running, open) =
            synchronized(this) {
                isOver = true
                (calls.toList() to sockets.toList()).also {
                    calls.clear()
                    sockets.clear()
                }
            }
        running.forEach { it.cancel() }
        for (socket in open) {
            try {
                socket.close()
            } catch (_: IOException) {
                // It is gone either way.
            }
        }
    }

    /** The server in [url] and the long values: as they are, and as they are written there. */
    private fun keepSecret(url: HttpUrl) {
        // A short name can be a word as well: "media" is in many a tag.
        secrets += if ('.' in url.host || ':' in url.host) listOf(url.host) else listOf("//${url.host}", "${url.host}:${url.port}")
        val values = (0 until url.querySize).mapNotNull(url::queryParameterValue)
        val written =
            url.encodedQuery
                .orEmpty()
                .split('&')
                .map { it.substringAfter('=', "") }
        (values + written).filterTo(secrets) { it.length >= SECRET_LENGTH && !SIZE.matches(it) }
    }

    /**
     * Whether [text] says where the title comes from, or anything long enough in its addresses to be a sign-in. Whatever
     * is kept of a playlist is the server's own words.
     */
    @Synchronized
    fun isToldIn(text: String): Boolean = secrets.any { text.contains(it, ignoreCase = true) }

    private companion object {
        /** Five hours in pieces of one second. */
        const val MAX_ENTRIES = 20_000
        const val KEY_BYTES = 32
        const val SECRET_LENGTH = 8

        /** A bit rate or a picture's size, which a playlist has every reason to repeat. */
        val SIZE = Regex("[0-9]+(x[0-9]+)?")
        val ENDINGS = setOf("ts", "mp4", "m4s", "aac", "ac3", "ec3", "mp3", "vtt", "webvtt", "key")

        fun newKey(): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) })

        /** Receivers go by it, so it has to be right, but only one of those known here is told. */
        fun ending(
            url: HttpUrl,
            kind: RelayKind,
        ): String {
            if (kind == RelayKind.PLAYLIST) return "m3u8"
            val own =
                url.pathSegments
                    .last()
                    .substringAfterLast('.', "")
                    .lowercase()
            return if (own in ENDINGS) own else "bin"
        }
    }
}

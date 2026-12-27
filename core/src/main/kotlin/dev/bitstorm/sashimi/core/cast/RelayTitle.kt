package dev.bitstorm.sashimi.core.cast

import dev.bitstorm.sashimi.core.network.SameOrigin
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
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
    private var isOver = false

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
        if (!SameOrigin.isSame(url, start)) throw UnusablePlaylist()
        val address =
            url
                .newBuilder()
                .fragment(null)
                .build()
                .toString()
        return names.getOrPut(address to kind) {
            if (entries.size >= MAX_ENTRIES) throw UnusablePlaylist()
            entries += RelayEntry(address, kind)
            "${entries.lastIndex}.${ending(url, kind)}"
        }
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

    fun end() {
        val running =
            synchronized(this) {
                isOver = true
                calls.toList().also { calls.clear() }
            }
        running.forEach { it.cancel() }
    }

    private companion object {
        /** Five hours in pieces of one second. */
        const val MAX_ENTRIES = 20_000
        const val KEY_BYTES = 32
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

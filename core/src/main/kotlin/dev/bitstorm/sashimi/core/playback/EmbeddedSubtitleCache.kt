package dev.bitstorm.sashimi.core.playback

import java.security.MessageDigest

/**
 * Where an extracted embedded subtitle (VTT) is cached, relative to the app's cache dir.
 *
 * The name covers the server, item, media source, track and the source file's size. Item
 * ids alone collide across servers, and a file replaced on the server (a re-mux with a
 * fixed subtitle track) keeps its item id: its size changes, so the stale copy is no
 * longer found and the track is extracted again.
 */
object EmbeddedSubtitleCache {
    const val DIR = "subtitles"

    fun path(
        serverId: String?,
        itemId: String,
        mediaSourceId: String,
        index: Int,
        sourceSize: Long?,
    ): String {
        val key = listOf(serverId.orEmpty(), itemId, mediaSourceId, index.toString(), sourceSize?.toString().orEmpty()).joinToString("|")
        val hash =
            MessageDigest
                .getInstance("SHA-256")
                .digest(key.toByteArray())
                .joinToString("") { "%02x".format(it) }
        return "$DIR/$hash.vtt"
    }
}

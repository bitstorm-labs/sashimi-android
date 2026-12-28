package dev.bitstorm.sashimi.core.cast

import okhttp3.HttpUrl

/** What an address in a playlist leads to. */
internal enum class RelayKind {
    PLAYLIST,

    /** A piece of the video, a subtitle, a key: passed on as it is. */
    MEDIA,
}

/** The playlist isn't one the relay can pass on whole. Says nothing of what was in it. */
internal class UnusablePlaylist : Exception("Not a playlist the relay can pass on")

/**
 * An HLS playlist as the TV gets it. Every address in it is replaced by what [addressOf] makes of it, and only what
 * is known to be harmless is kept: a server is free to put its own address, a name or a sign-in in a comment, a
 * title or a tag of its own.
 */
internal object RelayPlaylist {
    private val PLAIN_TAGS =
        setOf(
            "#EXTM3U",
            "#EXT-X-VERSION",
            "#EXT-X-INDEPENDENT-SEGMENTS",
            "#EXT-X-TARGETDURATION",
            "#EXT-X-MEDIA-SEQUENCE",
            "#EXT-X-DISCONTINUITY-SEQUENCE",
            "#EXT-X-DISCONTINUITY",
            "#EXT-X-PLAYLIST-TYPE",
            "#EXT-X-ENDLIST",
            "#EXT-X-BYTERANGE",
            "#EXT-X-PROGRAM-DATE-TIME",
            "#EXT-X-GAP",
        )
    private const val VARIANT = "#EXT-X-STREAM-INF"
    private const val RENDITION = "#EXT-X-MEDIA"
    private const val PIECE = "#EXTINF"
    private val TAGS_WITH_ATTRIBUTES = setOf(VARIANT, RENDITION, "#EXT-X-KEY", "#EXT-X-MAP", "#EXT-X-START")
    private val ATTRIBUTES =
        setOf(
            "TYPE",
            "GROUP-ID",
            "NAME",
            "LANGUAGE",
            "ASSOC-LANGUAGE",
            "DEFAULT",
            "AUTOSELECT",
            "FORCED",
            "CHANNELS",
            "CHARACTERISTICS",
            "INSTREAM-ID",
            "BANDWIDTH",
            "AVERAGE-BANDWIDTH",
            "CODECS",
            "SUPPLEMENTAL-CODECS",
            "RESOLUTION",
            "FRAME-RATE",
            "VIDEO-RANGE",
            "AUDIO",
            "SUBTITLES",
            "CLOSED-CAPTIONS",
            "METHOD",
            "IV",
            "KEYFORMAT",
            "KEYFORMATVERSIONS",
            "BYTERANGE",
            "TIME-OFFSET",
            "PRECISE",
        )
    private val ATTRIBUTE = Regex("""\s*([A-Za-z0-9-]+)=("[^"]*"|[^",]*)(?:,|$)""")
    private val PLAIN_VALUE = Regex("[A-Za-z0-9.:@+-]{0,40}")
    private val DURATION = Regex("""\d+(\.\d+)?""")

    /**
     * [text] was found at [base]. Throws [UnusablePlaylist] when it is no playlist, or when one of its addresses isn't
     * on the server the title comes from.
     */
    fun rewrite(
        text: String,
        base: HttpUrl,
        addressOf: (HttpUrl, RelayKind) -> String,
    ): String {
        val lines = text.removePrefix("\uFEFF").lineSequence().map { it.trim() }
        if (lines.firstOrNull() != "#EXTM3U") throw UnusablePlaylist()

        fun replace(
            address: String,
            kind: RelayKind,
        ): String {
            val url = base.resolve(address) ?: throw UnusablePlaylist()
            return addressOf(url, kind)
        }
        return buildString {
            // What the tag before an address said it is. An address on its own is left out.
            var next: RelayKind? = null
            for (line in lines) {
                val tag = line.substringBefore(':')
                val value = line.substring(tag.length).removePrefix(":")
                val kept =
                    when {
                        line.isEmpty() -> null
                        !line.startsWith("#") -> next?.let { replace(line, it) }.also { next = null }
                        tag in PLAIN_TAGS -> line.takeIf { PLAIN_VALUE.matches(value) }
                        tag == PIECE -> {
                            next = RelayKind.MEDIA
                            "$PIECE:${DURATION.matchAt(value, 0)?.value ?: throw UnusablePlaylist()},"
                        }
                        tag in TAGS_WITH_ATTRIBUTES -> {
                            if (tag == VARIANT) next = RelayKind.PLAYLIST
                            val kind = if (tag == RENDITION) RelayKind.PLAYLIST else RelayKind.MEDIA
                            "$tag:" + attributes(value) { replace(it, kind) }
                        }
                        else -> null
                    }
                if (kept != null) append(kept).append('\n')
            }
        }
    }

    private fun attributes(
        value: String,
        address: (String) -> String,
    ): String {
        val kept = mutableListOf<String>()
        var at = 0
        while (at < value.length) {
            val found = ATTRIBUTE.matchAt(value, at) ?: throw UnusablePlaylist()
            val (name, content) = found.destructured
            when (name) {
                "URI" -> kept += "URI=\"${address(content.trim('"'))}\""
                in ATTRIBUTES -> kept += "$name=$content"
            }
            at = found.range.last + 1
        }
        return kept.joinToString(",")
    }
}

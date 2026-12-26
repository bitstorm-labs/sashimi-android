package dev.bitstorm.sashimi.core.plex

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/**
 * Subtitle files as WebVTT, the one kind the player side-loads. Jellyfin converts them itself;
 * Plex hands them out as they are. Styles are dropped, as Jellyfin drops them.
 */
internal object PlexSubtitles {
    /** Null for what isn't a subtitle that can be read here. */
    fun toVtt(
        bytes: ByteArray,
        codec: String?,
    ): String? {
        val text = decode(bytes).removePrefix(BYTE_ORDER_MARK).replace("\r\n", "\n").replace('\r', '\n')
        if (text.startsWith("WEBVTT")) return text
        val cues = if (codec?.lowercase() in STYLED || "\n[Events]" in "\n$text") styled(text) else srt(text)
        if (cues.isEmpty()) return null
        return cues.joinToString("\n", prefix = "WEBVTT\n\n") { "${it.start} --> ${it.end}\n${it.text}\n" }
    }

    private class Cue(
        val start: String,
        val end: String,
        val text: String,
    )

    /** Old files are often in Windows' Western alphabet, and some are in UTF-16. */
    private fun decode(bytes: ByteArray): String =
        utf16(bytes)?.let { String(bytes, it) } ?: try {
            Charsets.UTF_8
                .newDecoder()
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }

    /** By its mark, or by the zero beside the first letter, which every one of these files begins with. */
    private fun utf16(bytes: ByteArray): Charset? {
        if (bytes.size < 2) return null
        val first = bytes[0].toInt() and 0xFF
        val second = bytes[1].toInt() and 0xFF
        return when {
            first == 0xFF && second == 0xFE || first != 0 && second == 0 -> Charsets.UTF_16LE
            first == 0xFE && second == 0xFF || first == 0 && second != 0 -> Charsets.UTF_16BE
            else -> null
        }
    }

    private fun srt(text: String): List<Cue> {
        val lines = text.split('\n')
        val timings = lines.indices.filter { SRT_TIMING.containsMatchIn(lines[it]) }
        return timings.mapIndexedNotNull { i, at ->
            val (start, end) = SRT_TIMING.find(lines[at])!!.destructured
            // The number above the next cue belongs to it.
            val next = timings.getOrNull(i + 1)?.let { if (lines[it - 1].trim().toIntOrNull() != null) it - 1 else it } ?: lines.size
            cue(start, end, lines.subList(at + 1, maxOf(at + 1, next)))
        }
    }

    /** `Dialogue: 0,0:00:01.00,0:00:03.50,Default,,0,0,0,,Text`. The format line says which field is which. */
    private fun styled(text: String): List<Cue> {
        var fields = listOf("layer", "start", "end", "style", "name", "marginl", "marginr", "marginv", "effect", "text")
        var isEvents = false
        val cues = mutableListOf<Cue>()
        for (line in text.lineSequence()) {
            when {
                line.startsWith("[") -> isEvents = line.trim() == "[Events]"
                isEvents && line.startsWith("Format:") -> fields = line.removePrefix("Format:").split(',').map { it.trim().lowercase() }
                isEvents && line.startsWith("Dialogue:") -> {
                    val values = line.removePrefix("Dialogue:").split(",", limit = fields.size)
                    val start = values.getOrNull(fields.indexOf("start")) ?: continue
                    val end = values.getOrNull(fields.indexOf("end")) ?: continue
                    val raw = values.getOrNull(fields.indexOf("text")) ?: continue
                    // `{\p1}` starts a drawing, whose "text" is coordinates.
                    if (DRAWING.containsMatchIn(raw)) continue
                    val plain =
                        raw
                            .replace(OVERRIDES, "")
                            .replace("\\N", "\n")
                            .replace("\\n", "\n")
                            .replace("\\h", " ")
                    cue(start.trim(), end.trim(), plain.split('\n'))?.let(cues::add)
                }
            }
        }
        return cues.sortedBy { it.start }
    }

    private fun cue(
        start: String,
        end: String,
        lines: List<String>,
    ): Cue? {
        // A blank line would end the cue, and "-->" would start another.
        val text = lines.filter { it.isNotBlank() }.joinToString("\n") { it.trim().replace("-->", "->").replace(FONT, "") }
        val from = time(start) ?: return null
        val to = time(end) ?: return null
        return if (text.isBlank()) null else Cue(from, to, text)
    }

    /** `1:02:03,4` to `01:02:03.400`. */
    private fun time(value: String): String? {
        val parts = value.replace(',', '.').split(':')
        if (parts.size != 3) return null
        val seconds = parts[2].substringBefore('.')
        val fraction = parts[2].substringAfter('.', "").padEnd(3, '0').take(3)
        return "${parts[0].padStart(2, '0')}:${parts[1].padStart(2, '0')}:${seconds.padStart(2, '0')}.$fraction"
    }

    private const val BYTE_ORDER_MARK = "\uFEFF"
    private val STYLED = setOf("ass", "ssa")
    private val SRT_TIMING = Regex("""(\d{1,3}:\d{1,2}:\d{1,2}(?:[,.]\d{1,3})?)\s*-->\s*(\d{1,3}:\d{1,2}:\d{1,2}(?:[,.]\d{1,3})?)""")
    private val OVERRIDES = Regex("""\{[^}]*\}""")
    private val DRAWING = Regex("""\{[^}]*\\p[1-9]""")
    private val FONT = Regex("""</?font[^>]*>|\{\\[^}]*\}""", RegexOption.IGNORE_CASE)
}

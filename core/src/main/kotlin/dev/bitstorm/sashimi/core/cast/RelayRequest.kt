package dev.bitstorm.sashimi.core.cast

import java.io.InputStream
import java.io.InterruptedIOException

/** What the relay understands of a request; anything else is refused before it gets this far. */
internal class RelayRequest(
    val method: String,
    val path: String,
    /** The connection can be used again. */
    val keepsOpen: Boolean,
    val isHttp10: Boolean,
    /** As sent; null when there is none, or one the relay doesn't know. */
    val range: String?,
) {
    /** Not a request the relay will answer with anything but [status]. The connection ends with it. */
    class Refused(
        val status: Int,
    ) : Exception()

    companion object {
        private const val MAX_LINE = 1024
        private const val MAX_HEAD = 8 * 1024
        private val RANGE = Regex("""bytes=(\d{1,15}-\d{0,15}|-\d{1,15})""")

        /**
         * Reads one from [input]; null when the other end has nothing more to ask. [deadline] is asked for each byte
         * once the first has come, and throws when the whole thing takes too long.
         */
        fun read(
            input: InputStream,
            deadline: Deadline,
        ): RelayRequest? {
            var left = MAX_HEAD

            fun line(isFirst: Boolean = false): String? {
                val line = StringBuilder()
                while (true) {
                    val byte = input.read()
                    if (byte < 0) return if (isFirst && line.isEmpty()) null else throw Refused(BAD_REQUEST)
                    deadline.check()
                    if (--left < 0) throw Refused(TOO_LONG)
                    when {
                        byte == '\n'.code -> return line.removeSuffix("\r").toString()
                        line.length >= MAX_LINE && isFirst -> throw Refused(TOO_LONG)
                        else -> line.append(byte.toChar())
                    }
                }
            }

            val parts = (line(isFirst = true) ?: return null).split(' ')
            if (parts.size != 3 || parts[2] !in setOf("HTTP/1.1", "HTTP/1.0")) throw Refused(BAD_REQUEST)
            val isHttp10 = parts[2] == "HTTP/1.0"
            var keepsOpen = !isHttp10
            var range: String? = null
            while (true) {
                val header = line().orEmpty()
                if (header.isEmpty()) break
                val value = header.substringAfter(':', "").trim()
                when (header.substringBefore(':').lowercase()) {
                    "connection" -> if (value.equals("close", ignoreCase = true)) keepsOpen = false
                    "range" -> range = value.takeIf { RANGE.matches(it) }
                    // Nothing that is asked for here has a body, and one left unread would be taken for the next request.
                    "transfer-encoding" -> throw Refused(BAD_REQUEST)
                    "content-length" -> if (value != "0") throw Refused(BAD_REQUEST)
                }
            }
            return RelayRequest(parts[0], parts[1], keepsOpen, isHttp10, range)
        }

        const val BAD_REQUEST = 400
        const val TOO_LONG = 431
    }
}

/** Starts when it is first asked. */
internal class Deadline(
    private val millis: Long,
) {
    private var end: Long? = null

    fun check() {
        val now = System.nanoTime()
        val end = end ?: (now + millis * 1_000_000).also { end = it }
        if (now - end > 0) throw InterruptedIOException("Too slow")
    }
}

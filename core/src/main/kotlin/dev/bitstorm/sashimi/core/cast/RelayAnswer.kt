package dev.bitstorm.sashimi.core.cast

import okhttp3.Response
import java.io.IOException
import java.io.OutputStream

/** One answer to the TV. Its headers are made here; none of the server's is passed on as it came. */
internal class RelayAnswer(
    private val output: OutputStream,
    private val keepsOpen: Boolean,
    private val isHead: Boolean = false,
    private val isHttp10: Boolean = false,
) {
    /** Too late for another answer. */
    var hasBegun = false
        private set

    /** All of these return whether the connection can be used again. */
    fun empty(status: Int): Boolean {
        head(status, if (status == NO_CONTENT) emptyMap() else mapOf("Content-Length" to "0"))
        output.flush()
        return keepsOpen
    }

    fun whole(
        body: ByteArray,
        type: String,
    ): Boolean {
        head(OK, mapOf("Content-Type" to type, "Content-Length" to "${body.size}"))
        if (!isHead) output.write(body)
        output.flush()
        return keepsOpen
    }

    /** [response]'s body as it comes, and an [IOException] when it ends too soon. */
    fun stream(response: Response): Boolean {
        val body = response.body
        val length = body.contentLength().takeIf { it >= 0 }
        val isChunked = length == null && !isHttp10
        val type = body.contentType()?.let { "${it.type}/${it.subtype}" }?.takeIf { TYPE.matches(it) } ?: "application/octet-stream"
        val range = response.header("Content-Range")?.takeIf { response.code == PARTIAL && RANGE.matches(it) }
        if (response.code == PARTIAL && range == null) throw IOException("A part of what?")
        // The TV would take it for the video itself.
        if (response.header("Content-Encoding", "identity") != "identity") throw IOException("Packed")
        head(
            response.code,
            buildMap {
                put("Content-Type", type)
                put("Accept-Ranges", "bytes")
                range?.let { put("Content-Range", it) }
                if (length != null) put("Content-Length", "$length")
                if (isChunked) put("Transfer-Encoding", "chunked")
            },
        )
        if (isHead) {
            output.flush()
            return keepsOpen
        }
        val input = body.byteStream()
        val buffer = ByteArray(BUFFER)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (isChunked) output.write("${count.toString(HEX)}\r\n".encodeToByteArray())
            output.write(buffer, 0, count)
            if (isChunked) output.write(LINE_END)
        }
        if (isChunked) output.write("0\r\n\r\n".encodeToByteArray())
        output.flush()
        // Without a length and without chunks, the end of the connection is the end of the answer.
        return keepsOpen && (length != null || isChunked)
    }

    private fun head(
        status: Int,
        headers: Map<String, String>,
    ) {
        hasBegun = true
        val text =
            buildString {
                append("HTTP/1.1 $status ${REASONS[status] ?: "Error"}\r\n")
                (headers + COMMON).forEach { (name, value) -> append("$name: $value\r\n") }
                append("Connection: ${if (keepsOpen) "keep-alive" else "close"}\r\n\r\n")
            }
        output.write(text.encodeToByteArray())
    }

    private companion object {
        const val OK = 200
        const val NO_CONTENT = 204
        const val PARTIAL = 206
        const val BUFFER = 64 * 1024
        const val HEX = 16
        val LINE_END = "\r\n".encodeToByteArray()
        val TYPE = Regex("""(video|audio)/[A-Za-z0-9.+-]{1,40}|text/vtt|application/octet-stream""")
        val RANGE = Regex("""bytes \d{1,15}-\d{1,15}/(\d{1,15}|\*)""")

        /** The receiver is a web page of Google's, which may read this only when told so. */
        val COMMON =
            mapOf(
                "Access-Control-Allow-Origin" to "*",
                "Access-Control-Allow-Methods" to "GET, HEAD, OPTIONS",
                "Access-Control-Allow-Headers" to "Range",
                "Access-Control-Expose-Headers" to "Content-Length, Content-Range",
                "Cache-Control" to "no-store",
                "X-Content-Type-Options" to "nosniff",
            )
        val REASONS =
            mapOf(
                OK to "OK",
                NO_CONTENT to "No Content",
                PARTIAL to "Partial Content",
                400 to "Bad Request",
                404 to "Not Found",
                405 to "Method Not Allowed",
                416 to "Range Not Satisfiable",
                431 to "Request Header Fields Too Large",
                502 to "Bad Gateway",
                503 to "Service Unavailable",
            )
    }
}

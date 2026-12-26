package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.playback.BandwidthProbeMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Measures the link to a Plex server. Plex has nothing made for that, so the beginning of a
 * film's own file is read. That starts no playback and marks nothing as watched.
 */
internal class PlexBandwidth(
    private val server: PlexServer,
) {
    class ProbePart(
        val key: String,
        val size: Long,
    )

    suspend fun measure(): Int? {
        val part =
            try {
                findPart()
            } catch (_: PlexError) {
                null
            } ?: return null
        val url = server.url(part.key) ?: return null
        val request = server.http.request(url, server.token, headers = mapOf("Range" to range(part.size)))
        val client =
            server.http.client
                .newBuilder()
                .readTimeout(BandwidthProbeMath.MAX_DURATION_MS, TimeUnit.MILLISECONDS)
                .callTimeout(BandwidthProbeMath.MAX_DURATION_MS + CONNECT_ALLOWANCE_MS, TimeUnit.MILLISECONDS)
                .build()
        return try {
            runInterruptible(Dispatchers.IO) { time(client.newCall(request)) }
        } catch (_: IOException) {
            null
        }
    }

    /** As [dev.bitstorm.sashimi.core.network.JellyfinClient.measureBandwidth] times it. */
    private fun time(call: okhttp3.Call): Int? =
        call.execute().use { response ->
            if (!response.isSuccessful) return null
            val input = response.body.byteStream()
            val buffer = ByteArray(BUFFER_BYTES)
            var total = 0L
            var steadyBytes = 0L
            var first = 0L
            var steadyStart = 0L
            var last = 0L
            while (total < BandwidthProbeMath.MAX_BYTES) {
                val read = input.read(buffer)
                if (read < 0) break
                last = System.nanoTime() / NANOS_PER_MS
                if (first == 0L) first = last
                total += read
                if (last - first >= BandwidthProbeMath.WARMUP_MS) {
                    if (steadyStart == 0L) steadyStart = last else steadyBytes += read
                }
                if (last - first >= BandwidthProbeMath.MAX_DURATION_MS) break
            }
            call.cancel()
            BandwidthProbeMath.bitsPerSecond(
                totalBytes = total,
                totalMs = last - first,
                steadyBytes = steadyBytes,
                steadyMs = if (steadyStart == 0L) 0 else last - steadyStart,
            )
        }

    /**
     * The first file big enough, in the film libraries and then the shows' episodes; or the
     * biggest there is, music last. A small file is over before the connection is up to speed,
     * which can only make the link look slower than it is.
     */
    suspend fun findPart(): ProbePart? {
        val sections = server.fetch("/library/sections").directories
        val listings =
            sections.mapNotNull { section -> VIDEO_TYPES[section.type]?.let { section.key to it } } +
                sections.filter { it.type == "artist" }.map { it.key to TYPE_TRACK }
        var fallback: ProbePart? = null
        for ((key, type) in listings) {
            if (key.isNullOrEmpty()) continue
            val listed =
                try {
                    server.fetch("/library/sections/$key/all", listOf("type" to type), 0, LISTING_SIZE)
                } catch (_: PlexError.HttpStatus) {
                    continue
                }
            val parts =
                listed.metadata.flatMap { it.media }.flatMap { it.parts }.mapNotNull { part ->
                    val path = part.key?.takeIf { it.startsWith("/") } ?: return@mapNotNull null
                    part.size?.takeIf { it > 0 }?.let { ProbePart(path, it) }
                }
            parts.firstOrNull { it.size >= ENOUGH_BYTES }?.let { return it }
            val biggest = parts.maxByOrNull { it.size }
            if (biggest != null && biggest.size > (fallback?.size ?: 0)) fallback = biggest
        }
        return fallback
    }

    companion object {
        const val ENOUGH_BYTES = 16_000_000L
        private const val MAX_REQUEST_BYTES = 50_000_000L
        private const val LISTING_SIZE = 20
        private const val CONNECT_ALLOWANCE_MS = 10_000L
        private const val BUFFER_BYTES = 16 * 1024
        private const val NANOS_PER_MS = 1_000_000
        private const val TYPE_TRACK = "10"
        private val VIDEO_TYPES = mapOf("movie" to "1", "show" to "4")

        fun range(size: Long): String = "bytes=0-${minOf(size, MAX_REQUEST_BYTES) - 1}"
    }
}

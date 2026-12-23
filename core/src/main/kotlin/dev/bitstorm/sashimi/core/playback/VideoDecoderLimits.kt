package dev.bitstorm.sashimi.core.playback

import kotlin.math.ceil

/**
 * One decoder of a video codec, reduced to what [VideoDecoderLimits] needs.
 *
 * @param framesPerSecond the most it says it manages at a size; null when it doesn't take the size, or doesn't say.
 * @param measuredFramesPerSecond the least the maker measured at a size on this device; null when nobody did.
 */
class VideoDecoder(
    val isSoftware: Boolean,
    val maxWidth: Int?,
    val maxHeight: Int?,
    val framesPerSecond: (width: Int, height: Int) -> Double? = { _, _ -> null },
    val measuredFramesPerSecond: (width: Int, height: Int) -> Double? = { _, _ -> null },
)

/**
 * The largest frame a device decodes in time for one codec; null when unknown.
 *
 * @param maxLargeFrameRate frames per second above 1080p, given only where it is
 *   less than the 60 any film stays within.
 */
data class VideoDecoderLimits(
    val maxWidth: Int?,
    val maxHeight: Int?,
    val maxLargeFrameRate: Int?,
) {
    companion object {
        private const val ANY_FILM = 60
        private val SOFTWARE_NAMES = listOf("omx.google.", "omx.ffmpeg.", "c2.android.", "c2.google.")

        /** For Android before 10, which doesn't tell software decoders apart. */
        fun isSoftwareName(name: String): Boolean =
            name.lowercase().let { lower -> SOFTWARE_NAMES.any(lower::startsWith) || (lower.startsWith("omx.sec.") && ".sw." in lower) }

        /**
         * Of the hardware decoders when there are any. Width and height come from
         * the same one: the widest of one and the tallest of another is a size
         * neither may take.
         */
        fun of(decoders: List<VideoDecoder>): VideoDecoderLimits {
            val preferred = decoders.filterNot { it.isSoftware }.ifEmpty { decoders }
            val largest =
                preferred.filter { it.maxWidth != null && it.maxHeight != null }.maxByOrNull {
                    it.maxWidth!!.toLong() *
                        it.maxHeight!!
                }
            val side = if (preferred.isNotEmpty() && preferred.all { it.isSoftware }) softwareSide(preferred) else Int.MAX_VALUE
            return VideoDecoderLimits(
                maxWidth = largest?.maxWidth?.coerceAtMost(side) ?: side.takeIf { it != Int.MAX_VALUE },
                maxHeight = largest?.maxHeight?.coerceAtMost(side) ?: side.takeIf { it != Int.MAX_VALUE },
                maxLargeFrameRate =
                    preferred
                        .mapNotNull { it.framesPerSecond(3840, 2160) }
                        .maxOrNull()
                        ?.let { ceil(it).toInt() }
                        ?.takeIf { it < ANY_FILM },
            )
        }

        /**
         * The longest side to give a software decoder. It takes 4K and then drops
         * frames, but phones without the hardware play 1080p well, so that stays
         * unless this device was measured to be slower, or fast enough for more.
         */
        private fun softwareSide(decoders: List<VideoDecoder>): Int {
            fun measured(
                width: Int,
                height: Int,
            ) = decoders.mapNotNull { it.measuredFramesPerSecond(width, height) }.maxOrNull()
            return when {
                (measured(3840, 2160) ?: 0.0) >= 30 -> 3840
                (measured(2560, 1440) ?: 0.0) >= 30 -> 2560
                (measured(1920, 1080) ?: 30.0) < 24 -> 1280
                else -> 1920
            }
        }
    }
}

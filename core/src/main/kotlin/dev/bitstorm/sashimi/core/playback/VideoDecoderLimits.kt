package dev.bitstorm.sashimi.core.playback

import kotlin.math.ceil

/**
 * One decoder of a video codec, reduced to what [VideoDecoderLimits] needs.
 *
 * @param framesPerSecond the most it says it manages at a size; null when it doesn't take the size, or doesn't say.
 * @param measuredFramesPerSecond the least and the most the maker measured at a size on this device; null when nobody did.
 */
class VideoDecoder(
    val isSoftware: Boolean,
    val maxWidth: Int?,
    val maxHeight: Int?,
    val framesPerSecond: (width: Int, height: Int) -> Double? = { _, _ -> null },
    val measuredFramesPerSecond: (width: Int, height: Int) -> ClosedRange<Double>? = { _, _ -> null },
)

/**
 * The largest frame a device decodes in time for one codec; null when unknown.
 *
 * @param isSoftware whether the size is what software keeps up with.
 * @param max4KFrameRate frames per second at 4K, for a TV device whose hardware does
 *   less than the 60 any film stays within. Phones often do more than their maker
 *   says, and must not lose a film they play today.
 */
data class VideoDecoderLimits(
    val maxWidth: Int?,
    val maxHeight: Int?,
    val isSoftware: Boolean,
    val max4KFrameRate: Int?,
) {
    companion object {
        private const val ANY_FILM = 60
        private const val SLOWEST_FILM = 23.9
        private val SOFTWARE_NAMES = listOf("omx.google.", "omx.ffmpeg.", "c2.android.", "c2.google.")

        /** For Android before 10, which doesn't tell software decoders apart. */
        fun isSoftwareName(name: String): Boolean =
            name.lowercase().let { lower -> SOFTWARE_NAMES.any(lower::startsWith) || (lower.startsWith("omx.sec.") && ".sw." in lower) }

        /**
         * Of the hardware decoders when there are any. Width and height come from
         * the same one: the widest of one and the tallest of another is a size
         * neither may take.
         */
        fun of(
            decoders: List<VideoDecoder>,
            isTelevision: Boolean,
        ): VideoDecoderLimits {
            val preferred = decoders.filterNot { it.isSoftware }.ifEmpty { decoders }
            val isSoftware = preferred.isNotEmpty() && preferred.all { it.isSoftware }
            val largest =
                preferred.filter { it.maxWidth != null && it.maxHeight != null }.maxByOrNull {
                    it.maxWidth!!.toLong() * it.maxHeight!!
                }
            val side = if (isSoftware) softwareSide(preferred) else Int.MAX_VALUE
            return VideoDecoderLimits(
                maxWidth = largest?.maxWidth?.coerceAtMost(side) ?: side.takeIf { it != Int.MAX_VALUE },
                maxHeight = largest?.maxHeight?.coerceAtMost(side) ?: side.takeIf { it != Int.MAX_VALUE },
                isSoftware = isSoftware,
                max4KFrameRate = if (isTelevision && !isSoftware) rateAt4K(preferred) else null,
            )
        }

        /** Nothing is slower than a film's 24: a decoder that takes 4K and says less has its numbers wrong. */
        private fun rateAt4K(hardware: List<VideoDecoder>): Int? =
            hardware
                .mapNotNull { it.framesPerSecond(3840, 2160) }
                .maxOrNull()
                ?.takeIf { it >= SLOWEST_FILM }
                ?.let { ceil(it).toInt() }
                ?.takeIf { it < ANY_FILM }

        /**
         * The longest side to give a software decoder. It takes 4K and then drops
         * frames, but phones without the hardware play 1080p well, so that stays
         * unless this device was measured to be slower, or fast enough for more.
         * What was measured is a range: only its worst allows more, and only its
         * best takes 1080p away.
         */
        private fun softwareSide(decoders: List<VideoDecoder>): Int {
            fun measured(
                width: Int,
                height: Int,
            ) = decoders.mapNotNull { it.measuredFramesPerSecond(width, height) }

            fun always(
                width: Int,
                height: Int,
            ) = measured(width, height).maxOfOrNull { it.start } ?: 0.0
            return when {
                always(3840, 2160) >= 30 -> 3840
                always(2560, 1440) >= 30 -> 2560
                (measured(1920, 1080).maxOfOrNull { it.endInclusive } ?: 30.0) < 24 -> 1280
                else -> 1920
            }
        }
    }
}

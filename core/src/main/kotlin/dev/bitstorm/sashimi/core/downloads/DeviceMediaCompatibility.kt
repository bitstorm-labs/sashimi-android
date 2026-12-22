package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.playback.CodecCapabilities

/**
 * Port of the Swift `DeviceMediaCompatibility.canDirectPlayOnDevice`. Decides
 * whether a media source can be played back from its raw file on this device —
 * the gate behind the "Original" download tier (fail-closed to [DownloadQuality.HIGH]
 * otherwise). Pure, so the gate is unit-testable across codec/container combos.
 *
 * Allowlists mirror the DirectPlayProfiles the client advertises for MP4-family
 * containers. Fails closed everywhere: nil/empty/unknown container, empty
 * streams, or an unrecognised codec all return false.
 */
object DeviceMediaCompatibility {
    private val directPlayContainers = setOf("mp4", "m4v", "mov")

    /**
     * PlaybackInfo names a container as ffprobe does, and for every MP4 that is
     * the whole family: "mov,mp4,m4a,3gp,3g2,mj2". One file format, so these
     * tokens beside an allowlisted one say nothing against it. Read as five
     * more containers, they kept Original from ever being offered.
     */
    private val mp4Family = directPlayContainers + setOf("m4a", "3gp", "3g2", "mj2")
    private val directPlayVideoCodecs = setOf("h264", "hevc")
    private val directPlayAudioCodecs = setOf("aac", "ac3", "eac3")

    /** Normalises common codec aliases to the canonical allowlist tokens. */
    fun canonicalCodec(codec: String): String =
        when (val c = codec.lowercase().trim()) {
            "h265" -> "hevc"
            "avc", "x264", "mpeg4/avc" -> "h264"
            else -> c
        }

    /** True only for bare Dolby Vision Profile 5 (no cross-compatible fallback layer). */
    private fun isDolbyVisionWithoutFallback(videoRangeType: String?): Boolean = videoRangeType?.lowercase()?.trim() == "dovi"

    /**
     * @param codecs queried for the audio codec. Defaults to null, which keeps
     *   the old static-allowlist behaviour for callers that cannot supply it
     *   (and for the pure tests); production passes real device capabilities.
     */
    fun canDirectPlayOnDevice(
        source: MediaSourceInfo,
        deviceSupportsDolbyVision: Boolean = false,
        codecs: CodecCapabilities? = null,
    ): Boolean {
        val rawContainer = source.container
        if (rawContainer.isNullOrEmpty()) return false
        val containers =
            rawContainer
                .lowercase()
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        // An allowlisted container, and nothing but its family beside it ("mkv,mp4" fails closed).
        if (containers.none { it in directPlayContainers } || !containers.all { it in mp4Family }) return false

        val streams = source.mediaStreams
        if (streams.isNullOrEmpty()) return false

        val hasCompatibleVideo =
            streams.filter { it.type == "Video" }.any { stream ->
                val codec = stream.codec
                if (codec.isNullOrEmpty()) {
                    false
                } else if (canonicalCodec(codec) !in directPlayVideoCodecs) {
                    false
                } else {
                    !(isDolbyVisionWithoutFallback(stream.videoRangeType) && !deviceSupportsDolbyVision)
                }
            }
        if (!hasCompatibleVideo) return false

        val hasCompatibleAudio =
            streams.filter { it.type == "Audio" }.any { stream ->
                val codec = stream.codec
                if (codec.isNullOrEmpty()) return@any false
                val canonical = canonicalCodec(codec)
                if (canonical !in directPlayAudioCodecs) return@any false
                // The allowlist says the FORMAT is acceptable; only the device
                // can say whether it has a decoder. ExoPlayer has no software
                // AC-3 decoder, so a device without audio/ac3 in its
                // MediaCodecList must not be offered an AC-3 "Original".
                codecs?.let { caps ->
                    CodecCapabilities.audioMimeFor(canonical)?.let(caps::canDecode) ?: false
                } ?: true
            }
        return hasCompatibleAudio
    }
}

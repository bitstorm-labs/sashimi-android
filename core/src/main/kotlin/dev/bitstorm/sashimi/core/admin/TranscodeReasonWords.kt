package dev.bitstorm.sashimi.core.admin

import java.util.Locale

/**
 * Jellyfin's `TranscodeReason` names in plain words. A cross-platform contract:
 * the English words are sashimi-roku's `AdminDash.reasonText` table, letter for letter.
 * A name added by a future server is split into words rather than shown raw.
 */
object TranscodeReasonWords {
    private val known =
        mapOf(
            "ContainerNotSupported" to words(AdminWord.REASON_CONTAINER),
            "VideoCodecNotSupported" to words(AdminWord.REASON_VIDEO_FORMAT),
            "AudioCodecNotSupported" to words(AdminWord.REASON_AUDIO_FORMAT),
            "SubtitleCodecNotSupported" to words(AdminWord.REASON_SUBTITLES),
            "AudioIsExternal" to words(AdminWord.REASON_EXTERNAL_AUDIO),
            "SecondaryAudioNotSupported" to words(AdminWord.REASON_EXTRA_AUDIO),
            "VideoProfileNotSupported" to words(AdminWord.REASON_VIDEO_PROFILE),
            "VideoLevelNotSupported" to words(AdminWord.REASON_VIDEO_LEVEL),
            "VideoResolutionNotSupported" to words(AdminWord.REASON_RESOLUTION),
            "VideoBitDepthNotSupported" to words(AdminWord.REASON_BIT_DEPTH),
            "VideoFramerateNotSupported" to words(AdminWord.REASON_FRAME_RATE),
            "RefFramesNotSupported" to words(AdminWord.REASON_REF_FRAMES),
            "AnamorphicVideoNotSupported" to words(AdminWord.REASON_ANAMORPHIC),
            "InterlacedVideoNotSupported" to words(AdminWord.REASON_INTERLACED),
            "AudioChannelsNotSupported" to words(AdminWord.REASON_AUDIO_CHANNELS),
            "AudioProfileNotSupported" to words(AdminWord.REASON_AUDIO_PROFILE),
            "AudioSampleRateNotSupported" to words(AdminWord.REASON_SAMPLE_RATE),
            "AudioBitDepthNotSupported" to words(AdminWord.REASON_AUDIO_BIT_DEPTH),
            "ContainerBitrateExceedsLimit" to words(AdminWord.REASON_BITRATE_CAP),
            "VideoBitrateNotSupported" to words(AdminWord.REASON_VIDEO_BITRATE),
            "AudioBitrateNotSupported" to words(AdminWord.REASON_AUDIO_BITRATE),
            "UnknownVideoStreamInfo" to words(AdminWord.REASON_UNKNOWN_VIDEO),
            "UnknownAudioStreamInfo" to words(AdminWord.REASON_UNKNOWN_AUDIO),
            "DirectPlayError" to words(AdminWord.REASON_DIRECT_PLAY_ERROR),
            "VideoRangeTypeNotSupported" to AdminText.Raw("HDR → SDR"),
            "VideoCodecTagNotSupported" to words(AdminWord.REASON_CODEC_TAG),
            "StreamCountExceedsLimit" to words(AdminWord.REASON_STREAM_COUNT),
        ).mapKeys { it.key.lowercase(Locale.US) }

    /** Roku's lookup is case-insensitive (BrightScript AA keys), so this is too. */
    fun of(reason: String): AdminText = known[reason.lowercase(Locale.US)] ?: AdminText.Raw(humanize(reason))

    /** "SpatialAudioNotSupported" → "Spatial audio not supported" (Roku's `humanize`). */
    private fun humanize(name: String): String =
        buildString {
            name.forEachIndexed { i, c ->
                if (i > 0 && c in 'A'..'Z') append(' ').append(c.lowercaseChar()) else append(c)
            }
        }

    /** Every reason, joined; null when there are none. */
    fun line(reasons: List<String>?): AdminText? = reasons?.takeIf { it.isNotEmpty() }?.let { AdminText.join(it.map(::of)) }
}

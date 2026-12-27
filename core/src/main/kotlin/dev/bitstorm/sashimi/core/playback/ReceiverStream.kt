package dev.bitstorm.sashimi.core.playback

/**
 * What a Cast device is sent: H.264 with stereo AAC in TS segments, without HDR, and with the subtitle in the picture,
 * made anew by the server whatever the film is in. It is the stream the Apple app sends to a TV it doesn't know, with
 * the same limits: what a TV can't play it often doesn't say, so it is asked for nothing it might not.
 */
data class ReceiverStream(
    /** Bits a second. */
    val maxBitrate: Int = 12_000_000,
    val maxWidth: Int = 1920,
    val maxHeight: Int = 1080,
    /** H.264's, times ten. */
    val maxLevel: Int = 42,
    /** Null for whatever the film has. */
    val maxFrameRate: Int? = null,
) {
    fun bitrate(wanted: Int): Int = minOf(wanted, maxBitrate)

    /** [bitrate] and [width] are what is asked for; more than this stream's own is never sent. */
    fun profile(
        bitrate: Int,
        width: Int?,
    ): DeviceProfile =
        DeviceProfile(
            maxStreamingBitrate = bitrate(bitrate),
            maxStaticBitrate = bitrate(bitrate),
            directPlayProfiles = emptyList(),
            transcodingProfiles =
                listOf(
                    TranscodingProfile(container = "ts", videoCodec = "h264", audioCodec = "aac", protocol = "hls", maxAudioChannels = "2"),
                ),
            // None that the TV shows by itself, so any the server is asked for goes into the picture.
            subtitleProfiles = emptyList(),
            codecProfiles =
                listOfNotNull(
                    CodecProfile(conditions = listOf(atMost("Width", minOf(width ?: maxWidth, maxWidth)))),
                    CodecProfile(
                        codec = "h264",
                        conditions =
                            listOfNotNull(
                                atMost("Width", maxWidth),
                                atMost("Height", maxHeight),
                                atMost("VideoLevel", maxLevel),
                                atMost("VideoBitDepth", 8),
                                maxFrameRate?.let { atMost("VideoFramerate", it) },
                                ProfileCondition("EqualsAny", "VideoProfile", "high|main|baseline|constrained baseline"),
                                ProfileCondition("EqualsAny", "VideoRangeType", VideoRanges.SDR),
                            ),
                    ),
                    CodecProfile(
                        type = "VideoAudio",
                        codec = "aac",
                        conditions =
                            listOfNotNull(
                                atMost("AudioChannels", 2),
                                atMost("AudioSampleRate", 48_000),
                                DeviceProfileBuilder.lowTierAudioBitrate(bitrate(bitrate))?.let { atMost("AudioBitrate", it) },
                            ),
                    ),
                ),
        )

    private fun atMost(
        property: String,
        value: Int,
    ) = ProfileCondition("LessThanEqual", property, "$value")

    companion object {
        /** A smart display: Google gives 720p at 30 frames a second for the bigger one. */
        private val SMALL = ReceiverStream(maxBitrate = 6_000_000, maxWidth = 1280, maxHeight = 720, maxLevel = 41, maxFrameRate = 30)

        /** For the Cast device that calls itself [model], as in "Google Nest Hub Max". */
        fun of(model: String?): ReceiverStream {
            val name = model.orEmpty().lowercase()
            return if ("nest hub" in name || "home hub" in name) SMALL else ReceiverStream()
        }
    }
}

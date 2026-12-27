package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.playback.CodecProfile
import dev.bitstorm.sashimi.core.playback.DeviceProfile
import dev.bitstorm.sashimi.core.playback.ProfileCondition

/**
 * What this device plays, for Plex, out of the same [DeviceProfile] Jellyfin is sent.
 *
 * Plex starts from a stock profile it has for the platform, and takes additions to it. It has
 * no word for "HDR10 but not Dolby Vision" or for a frame rate at 4K alone, so whether a file
 * plays as it is gets decided here, stream by stream, and Plex is only offered what does.
 */
internal class PlexClientProfile(
    private val profile: DeviceProfile,
) {
    /** The picture decodes, in its size, depth, range and rate, and is no wider than a picked quality. What Plex doesn't say of it doesn't count against it. */
    fun playsVideo(video: MediaStream): Boolean {
        val codec = video.codec ?: return true
        if (profile.directPlayProfiles.none { codec in it.videoCodec.csv() }) return false
        return profile.codecProfiles
            .filter { it.type == "Video" && (it.codec == null || codec in it.codec.csv()) }
            .filter { limit -> limit.applyConditions.all { meets(video, it) } }
            .all { limit -> limit.conditions.all { meets(video, it) } }
    }

    /** The whole file plays as it is, with this sound. */
    fun playsFile(
        container: String?,
        video: MediaStream?,
        audio: MediaStream?,
    ): Boolean {
        if (video != null && !playsVideo(video)) return false
        return profile.directPlayProfiles.any { direct ->
            (container == null || container.lowercase().csv().any { it in direct.container.csv() }) &&
                (audio?.codec == null || audio.codec in direct.audioCodec.csv())
        }
    }

    /**
     * The decoder takes 4K, but not at this film's rate, or wouldn't once it is H.264, which is
     * what Plex encodes to. Plex can't be told so, and would make 4K at the same rate again.
     */
    fun isTooFastIn4K(video: MediaStream): Boolean =
        listOf(video, video.copy(codec = "h264")).any { film ->
            profile.codecProfiles
                .filter { it.type == "Video" && it.codec != null && film.codec in it.codec.csv() }
                .filter { limit -> limit.conditions.any { it.property == "VideoFramerate" } }
                .filter { limit -> limit.applyConditions.all { meets(film, it) } }
                .any { limit -> limit.conditions.any { !meets(film, it) } }
        }

    private fun meets(
        video: MediaStream,
        condition: ProfileCondition,
    ): Boolean {
        val isH264 = video.codec == "h264"
        val actual =
            when (condition.property) {
                "Width" -> video.width?.toFloat()
                "Height" -> video.height?.toFloat()
                "VideoBitDepth" -> video.bitDepth?.toFloat()
                "VideoFramerate" -> video.realFrameRate
                "VideoRangeType" -> return video.videoRangeType?.let { it in condition.value.split('|') } != false
                "IsAvc" -> return if (condition.condition == "NotEquals") !isH264 else isH264
                else -> null
            } ?: return !condition.isRequired
        val limit = condition.value.toFloatOrNull() ?: return true
        return when (condition.condition) {
            "LessThanEqual" -> actual <= limit
            "GreaterThanEqual" -> actual >= limit
            else -> true
        }
    }

    /** The conversion may have more than two channels, and the output plays them. */
    private val takesSurround: Boolean =
        profile.transcodingProfiles.any { (it.maxAudioChannels.toIntOrNull() ?: 0) > 2 }

    /** HEVC can travel in a conversion whose sound alone changes. */
    val takesHevcInTranscode: Boolean = profile.transcodingProfiles.any { "hevc" in it.videoCodec.csv() }

    /**
     * `X-Plex-Client-Profile-Extra`. A conversion follows Plex's stock target, H.264 with
     * stereo, plus what is appended here:
     *
     * - AC-3 and E-AC-3, when the device plays them in more than stereo, or Plex would fold
     *   them down. Appended to the stock target, because Plex takes no second one.
     * - HEVC, with [keepsHevc] only. Appended for any other film, it made Plex encode to HEVC.
     * - WebVTT, with [segmentedSubtitles], for a text subtitle inside the playlist.
     */
    fun extra(
        keepsHevc: Boolean,
        segmentedSubtitles: Boolean,
    ): String {
        val direct =
            profile.directPlayProfiles.map { p ->
                "add-direct-play-profile(type=videoProfile&container=${plexContainers(p.container)}" +
                    "&videoCodec=${p.videoCodec}&audioCodec=${plexAudio(p.audioCodec)})"
            }
        val limits =
            profile.codecProfiles
                // One that counts for some films only can't be said to Plex.
                .filter { it.codec != null && it.applyConditions.isEmpty() }
                .flatMap(::limitations)
        val playable = profile.directPlayProfiles.flatMap { it.audioCodec.csv() }
        val surround = SURROUND.filter { takesSurround && it in playable }
        val appended =
            listOfNotNull(
                "videoCodec=hevc".takeIf { keepsHevc },
                "audioCodec=${surround.joinToString(",")}".takeIf { surround.isNotEmpty() },
            )
        val target =
            appended.ifEmpty { null }?.let {
                "append-transcode-target-codec(type=videoProfile&context=streaming&protocol=hls&${it.joinToString("&")})"
            }
        return (direct + limits + listOfNotNull(target, WEB_VTT.takeIf { segmentedSubtitles })).joinToString("+")
    }

    /**
     * As [extra], for a video the server makes into an MP4 to download: H.264, or HEVC too with [keepsHevc], for a
     * picture that may stay as it is. A phone without an AC-3 decoder gets AAC; nothing else would play it there.
     */
    fun downloadExtra(keepsHevc: Boolean): String {
        val video = listOfNotNull("h264", "hevc".takeIf { keepsHevc })
        val playable = profile.directPlayProfiles.flatMap { it.audioCodec.csv() }
        val audio = listOf("aac") + SURROUND.filter { it in playable }
        val target =
            "add-transcode-target(type=videoProfile&context=static&protocol=http&container=mp4" +
                "&videoCodec=${video.joinToString(",")}&audioCodec=${audio.joinToString(",")}&subtitleCodec=mov_text&replace=true)"
        val limits =
            profile.codecProfiles
                .filter { it.type == "Video" && it.codec in video && it.applyConditions.isEmpty() }
                .flatMap(::limitations)
        return (listOf(target) + limits).joinToString("+")
    }

    private fun limitations(limit: CodecProfile): List<String> {
        val scope = if (limit.type == "VideoAudio") "videoAudioCodec" else "videoCodec"
        return limit.conditions.mapNotNull { condition ->
            val name =
                when (condition.property) {
                    "AudioChannels" -> "audio.channels"
                    "VideoFramerate" -> "video.frameRate"
                    "VideoLevel" -> "video.level"
                    "Width" -> "video.width"
                    "Height" -> "video.height"
                    "VideoBitDepth" -> "video.bitDepth"
                    else -> return@mapNotNull null
                }
            "add-limitation(scope=$scope&scopeName=${limit.codec}&type=upperBound&name=$name&value=${condition.value})"
        }
    }

    companion object {
        private val SURROUND = listOf("ac3", "eac3")
        private const val WEB_VTT =
            "add-transcode-target(type=subtitleProfile&context=streaming&protocol=hls&container=webvtt&subtitleCodec=webvtt)"

        private fun String.csv(): List<String> = split(',')

        /** Plex has no container called m4v: it says mp4. */
        private fun plexContainers(containers: String): String = containers.csv().filter { it != "m4v" }.joinToString(",")

        private fun plexAudio(codecs: String): String = codecs.csv().joinToString(",") { if (it == "dts") "dca" else it }

        /** Plex's `videoResolution` for a picked quality's width. */
        fun videoResolution(maxWidth: Int): String =
            when {
                maxWidth >= 3840 -> "3840x2160"
                maxWidth >= 1920 -> "1920x1080"
                maxWidth >= 1280 -> "1280x720"
                maxWidth >= 854 -> "854x480"
                else -> "640x360"
            }

        /** The width a picked quality allows, which the profile says for all codecs at once. */
        fun maxWidth(profile: DeviceProfile): Int? =
            profile.codecProfiles
                .filter { it.type == "Video" && it.codec == null }
                .flatMap { it.conditions }
                .firstOrNull { it.property == "Width" }
                ?.value
                ?.toIntOrNull()
    }
}

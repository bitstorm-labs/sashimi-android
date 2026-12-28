package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.MediaStream

/** A high dynamic range, best first. The names are the brands' own and aren't translated. */
enum class PictureRange(
    val label: String,
) {
    DOLBY_VISION("Dolby Vision"),
    HDR10_PLUS("HDR10+"),
    HDR10("HDR10"),
    HLG("HLG"),
    ;

    companion object {
        /**
         * What a stream of Jellyfin's `VideoRangeType` can be shown as, best first: Dolby Vision falls back to its base
         * layer. Empty for SDR, null for what isn't said.
         */
        fun ofType(type: String?): List<PictureRange>? =
            when (type) {
                "DOVI", "DOVIWithSDR" -> listOf(DOLBY_VISION)
                "DOVIWithHDR10", "DOVIWithEL" -> listOf(DOLBY_VISION, HDR10)
                "DOVIWithHDR10Plus", "DOVIWithELHDR10Plus" -> listOf(DOLBY_VISION, HDR10_PLUS, HDR10)
                "DOVIWithHLG" -> listOf(DOLBY_VISION, HLG)
                "HDR10Plus" -> listOf(HDR10_PLUS, HDR10)
                "HDR10" -> listOf(HDR10)
                "HLG" -> listOf(HLG)
                "SDR" -> emptyList()
                else -> null
            }

        /** A screen's `Display.HdrCapabilities` types, inlined so they read on API 26. */
        fun ofDisplay(hdrTypes: IntArray): Set<PictureRange> =
            hdrTypes
                .toList()
                .mapNotNull {
                    when (it) {
                        1 -> DOLBY_VISION
                        2 -> HDR10
                        3 -> HLG
                        4 -> HDR10_PLUS
                        else -> null
                    }
                }.toSet()
    }
}

/** A picture's transfer function, as the player's format names it. */
enum class PictureTransfer { SDR, PQ, HLG }

/** How the sound leaves the app. */
enum class AudioPath {
    UNKNOWN,

    /** Turned into plain channels here. */
    DECODED,

    /** Sent on as it came, for the output to decode. */
    PASSTHROUGH,

    /** Sent on as Atmos (E-AC-3 JOC), which the output says it takes. */
    PASSTHROUGH_ATMOS,
}

/** What the player itself reports of the stream it is playing. Null: it doesn't say (yet). */
data class PlayerReading(
    val width: Int? = null,
    val height: Int? = null,
    val videoMimeType: String? = null,
    val videoCodecs: String? = null,
    val transfer: PictureTransfer? = null,
    /** The decoder at work is a Dolby Vision one; any other shows such a picture's base layer. */
    val isDolbyVisionDecoder: Boolean = false,
    val audioMimeType: String? = null,
    val audioPath: AudioPath = AudioPath.UNKNOWN,
    /** What the player hands to Android. */
    val channels: Int? = null,
    /** The output in use says it takes Atmos. */
    val outputTakesAtmos: Boolean = false,
)

/** Everything [PlayingBadges.make] decides from. */
data class PlayingFacts(
    val player: PlayerReading = PlayerReading(),
    /** The stream is the file's own: not converted by the server. */
    val isUntouched: Boolean = false,
    /** The file's own tracks; the audio one is the track being played. */
    val sourceVideo: MediaStream? = null,
    val sourceAudio: MediaStream? = null,
    /** The ranges the screen in use is able to show now. */
    val display: Set<PictureRange> = emptySet(),
    val speed: Float = 1f,
)

/** The words of the line that are translated. */
class BadgeWords(
    val mono: String,
    val stereo: String,
    /** "5.1 surround sound", of "5.1". */
    val surround: (String) -> String,
    /** "Speed 1.5", of "1.5". */
    val speed: (String) -> String,
)

/**
 * The short line in the player's controls: "4K · Dolby Vision · Atmos · 1.5×".
 *
 * The rules, the same in every Sashimi app. The line says what the viewer gets, never what the file holds, and leaves
 * out what isn't known:
 * 1. Resolution: the size the player decodes. Until it says, the file's if the stream is untouched.
 * 2. Range: the best one that both the stream carries and the screen shows. The stream's is what the player reports;
 *    until it says, the file's if untouched. Dolby Vision only with a Dolby Vision decoder at work. SDR says nothing.
 * 3. Sound: `Atmos` only if the Atmos track itself leaves the app, for an output that takes Atmos. Decoded here, it
 *    is its channels: what the player hands to Android.
 * 4. Speed: only when it isn't 1×.
 *
 * A sleep timer would come last; the app has none.
 */
data class PlayingBadges(
    val resolution: String? = null,
    val range: PictureRange? = null,
    val sound: Sound? = null,
    val speed: Float? = null,
) {
    sealed interface Sound {
        data object Atmos : Sound

        data class Channels(
            val count: Int,
        ) : Sound
    }

    /** How much of the line is shown: where it is too long, the sound goes first, then the range. */
    enum class Detail { FULL, WITHOUT_SOUND, WITHOUT_RANGE }

    /** "4K · HDR10 · 5.1"; null with nothing to say. */
    fun text(
        words: BadgeWords,
        detail: Detail = Detail.FULL,
    ): String? =
        listOfNotNull(
            resolution,
            range?.label?.takeIf { detail != Detail.WITHOUT_RANGE },
            sound?.takeIf { detail == Detail.FULL }?.let { name(it, words) },
            speed?.let { "${number(it)}×" },
        ).joinToString(" · ").ifEmpty { null }

    /** The whole line in words, for TalkBack. */
    fun spoken(words: BadgeWords): String =
        listOfNotNull(
            resolution,
            range?.label,
            sound?.let {
                when {
                    it == Sound.Atmos -> "Dolby Atmos"
                    it is Sound.Channels && it.count > 2 -> words.surround(name(it, words))
                    else -> name(it, words)
                }
            },
            speed?.let { words.speed(number(it)) },
        ).joinToString(", ")

    private fun name(
        sound: Sound,
        words: BadgeWords,
    ): String =
        when (sound) {
            Sound.Atmos -> "Atmos"
            is Sound.Channels ->
                when (sound.count) {
                    1 -> words.mono
                    2 -> words.stereo
                    6 -> "5.1"
                    7 -> "6.1"
                    else -> "7.1"
                }
        }

    private fun number(speed: Float): String = speed.toString().removeSuffix(".0")

    companion object {
        private const val DOLBY_VISION_MIME = "video/dolby-vision"
        private const val ATMOS_MIME = "audio/eac3-joc"

        /** Only layouts with a name people know. */
        private val NAMED_LAYOUTS = setOf(1, 2, 6, 7, 8)

        fun make(facts: PlayingFacts): PlayingBadges =
            PlayingBadges(
                resolution = resolution(facts),
                range = range(facts),
                sound = sound(facts),
                speed = facts.speed.takeIf { it > 0f && it != 1f },
            )

        private fun resolution(facts: PlayingFacts): String? =
            resolutionName(facts.player.width, facts.player.height)
                ?: facts.sourceVideo?.takeIf { facts.isUntouched }?.let { resolutionName(it.width, it.height) }

        private fun range(facts: PlayingFacts): PictureRange? {
            // Never Dolby Vision on the file's word: it takes the player to say which decoder it has.
            val file =
                PictureRange
                    .ofType(facts.sourceVideo?.videoRangeType)
                    ?.takeIf { facts.isUntouched }
                    ?.minus(PictureRange.DOLBY_VISION)
            val carried = carried(facts.player, file) ?: file
            return carried?.firstOrNull { it in facts.display }
        }

        /** What the player's own format can be shown as, best first; null when it doesn't say. */
        private fun carried(
            player: PlayerReading,
            file: List<PictureRange>?,
        ): List<PictureRange>? {
            val byTransfer =
                when (player.transfer) {
                    PictureTransfer.PQ -> listOf(PictureRange.HDR10)
                    PictureTransfer.HLG -> listOf(PictureRange.HLG)
                    PictureTransfer.SDR -> emptyList()
                    null -> null
                }
            val codecs = player.videoCodecs.orEmpty()
            val isDolbyVision = player.videoMimeType == DOLBY_VISION_MIME || codecs.startsWith("dvh") || codecs.startsWith("dva")
            if (!isDolbyVision) return byTransfer
            // "dvhe.08.06": profile 5 has no base layer anything else can show, profile 7's is HDR10.
            val base =
                when (codecs.split('.').getOrNull(1)?.toIntOrNull()) {
                    5 -> emptyList()
                    7 -> listOf(PictureRange.HDR10)
                    else -> byTransfer ?: file.orEmpty()
                }
            return listOfNotNull(PictureRange.DOLBY_VISION.takeIf { player.isDolbyVisionDecoder }) + base
        }

        private fun sound(facts: PlayingFacts): Sound? {
            val player = facts.player
            val source = facts.sourceAudio?.takeIf { facts.isUntouched }
            val isEac3 = player.audioMimeType?.startsWith("audio/eac3") ?: (source?.codec.equals("eac3", ignoreCase = true))
            val isAtmos =
                player.audioMimeType == ATMOS_MIME || (isEac3 && source?.profile?.contains("atmos", ignoreCase = true) == true)
            val arrives =
                player.audioPath == AudioPath.PASSTHROUGH_ATMOS ||
                    (player.audioPath == AudioPath.PASSTHROUGH && isAtmos && player.outputTakesAtmos)
            if (arrives) return Sound.Atmos
            return (player.channels ?: source?.channels)?.takeIf { it in NAMED_LAYOUTS }?.let(Sound::Channels)
        }

        /**
         * By the long side first: a wide film (3840×1600) is 4K. Portrait video is named as the same video lying down.
         */
        fun resolutionName(
            width: Int?,
            height: Int?,
        ): String? {
            if (width == null || height == null || width <= 0 || height <= 0) return null
            val long = maxOf(width, height)
            val short = minOf(width, height)
            return when {
                long >= 3200 || short >= 2160 -> "4K"
                long >= 2400 || short >= 1440 -> "1440p"
                long >= 1800 || short >= 1080 -> "1080p"
                long >= 1200 || short >= 720 -> "720p"
                else -> "${short}p"
            }
        }
    }
}

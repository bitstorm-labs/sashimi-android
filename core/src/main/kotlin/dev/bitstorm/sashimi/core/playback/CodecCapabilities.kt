package dev.bitstorm.sashimi.core.playback

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioFormat
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Display

/**
 * Runtime decoder capability query. Android hardware varies wildly: a device
 * that is offered a stream it cannot decode fails at the decoder (or shows a
 * green picture), while the server would happily have transcoded it. So the
 * DeviceProfile advertises only what this device's decoders report.
 *
 * Injected into [DeviceProfileBuilder] so the profile tests can exercise every
 * capability combination without a real device.
 */
interface CodecCapabilities {
    /** True when the device has a decoder for the given MIME (e.g. [MimeTypes.HEVC]). */
    fun canDecode(mimeType: String): Boolean

    /**
     * What the decoders for a video [mimeType] can handle, or null when there
     * is none. The default (used by fixed test capabilities) reports presence
     * only, with the conservative answers: no size limit known, 8-bit SDR.
     */
    fun videoSupport(mimeType: String): VideoDecodeSupport? = if (canDecode(mimeType)) VideoDecodeSupport.BASELINE else null

    /**
     * What the audio output in use right now can take. Read on every profile
     * build, since the route changes (a soundbar switched on, headphones
     * plugged in). [AudioOutput.UNKNOWN] keeps the decoder-only behaviour.
     */
    fun audioOutput(): AudioOutput = AudioOutput.UNKNOWN

    object MimeTypes {
        const val H264 = MediaFormat.MIMETYPE_VIDEO_AVC
        const val HEVC = MediaFormat.MIMETYPE_VIDEO_HEVC
        const val VP9 = MediaFormat.MIMETYPE_VIDEO_VP9
        const val AV1 = MediaFormat.MIMETYPE_VIDEO_AV1
        const val DOLBY_VISION = MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION

        // Audio matters for the same reason video does: ExoPlayer ships no
        // software AC-3/E-AC-3/DTS/TrueHD decoder, so on a device whose
        // MediaCodecList lacks the MIME, a source with that audio fails to play.
        const val AAC = MediaFormat.MIMETYPE_AUDIO_AAC
        const val AC3 = MediaFormat.MIMETYPE_AUDIO_AC3
        const val EAC3 = MediaFormat.MIMETYPE_AUDIO_EAC3
        const val MP3 = MediaFormat.MIMETYPE_AUDIO_MPEG
        const val OPUS = MediaFormat.MIMETYPE_AUDIO_OPUS
        const val FLAC = MediaFormat.MIMETYPE_AUDIO_FLAC
        const val VORBIS = MediaFormat.MIMETYPE_AUDIO_VORBIS
        const val DTS = "audio/vnd.dts"
        const val TRUEHD = "audio/true-hd"
    }

    companion object {
        /** Jellyfin codec token to the MIME type used to query the decoder. */
        fun audioMimeFor(codec: String): String? =
            when (codec) {
                "aac" -> MimeTypes.AAC
                "ac3" -> MimeTypes.AC3
                "eac3" -> MimeTypes.EAC3
                "mp3" -> MimeTypes.MP3
                "opus" -> MimeTypes.OPUS
                "flac" -> MimeTypes.FLAC
                "vorbis" -> MimeTypes.VORBIS
                "dts" -> MimeTypes.DTS
                "truehd" -> MimeTypes.TRUEHD
                else -> null
            }
    }
}

/**
 * One video codec's decode limits.
 *
 * @param maxWidth / [maxHeight] the largest frame any (preferably hardware)
 *   decoder for the codec accepts; null when unknown.
 * @param tenBit a 10-bit profile is supported (HEVC Main10, VP9 Profile 2, AV1 Main10).
 * @param rangeTypes the Jellyfin `VideoRangeType` values that can be both
 *   decoded and shown: always SDR; HDR10/HLG/HDR10+ only when the decoder has
 *   the HDR profile AND the display reports that HDR type; DOVI only with a
 *   Dolby Vision decoder and display.
 * @param isSoftware see [VideoDecoderLimits.isSoftware].
 * @param max4KFrameRate see [VideoDecoderLimits.max4KFrameRate].
 */
data class VideoDecodeSupport(
    val maxWidth: Int?,
    val maxHeight: Int?,
    val tenBit: Boolean,
    val rangeTypes: Set<String>,
    val isSoftware: Boolean = false,
    val max4KFrameRate: Int? = null,
) {
    companion object {
        val BASELINE = VideoDecodeSupport(maxWidth = null, maxHeight = null, tenBit = false, rangeTypes = setOf(VideoRanges.SDR))
    }
}

/** Jellyfin `VideoRangeType` names (Jellyfin.Data/Enums/VideoRangeType.cs). */
object VideoRanges {
    const val SDR = "SDR"
    const val HDR10 = "HDR10"
    const val HDR10_PLUS = "HDR10Plus"
    const val HLG = "HLG"
    const val DOVI = "DOVI"
    const val DOVI_WITH_HDR10 = "DOVIWithHDR10"
    const val DOVI_WITH_HLG = "DOVIWithHLG"
    const val DOVI_WITH_SDR = "DOVIWithSDR"
    const val DOVI_WITH_HDR10_PLUS = "DOVIWithHDR10Plus"
    const val DOVI_WITH_EL = "DOVIWithEL"
    const val DOVI_WITH_EL_HDR10_PLUS = "DOVIWithELHDR10Plus"

    /**
     * The range types playable given what the decoder and display support.
     *
     * Dolby Vision with a cross-compatible base layer (profile 8.x) plays as
     * its base layer: Media3 falls back to the HEVC/AV1 decoder for it. So
     * DOVIWithSDR rides on SDR, DOVIWithHDR10 on HDR10, and so on. Bare DV
     * (profile 5, no fallback) and profile 7 (enhancement layer) need a real
     * Dolby Vision decoder.
     */
    fun playable(
        hdr10: Boolean,
        hdr10Plus: Boolean,
        hlg: Boolean,
        dolbyVision: Boolean,
    ): Set<String> =
        buildSet {
            add(SDR)
            add(DOVI_WITH_SDR)
            if (hdr10) {
                add(HDR10)
                add(DOVI_WITH_HDR10)
            }
            // HDR10+ is HDR10 plus optional dynamic metadata; a player that
            // ignores the metadata shows the HDR10 base (Jellyfin itself
            // treats HDR10Plus as satisfying an HDR10 condition).
            if (hdr10 || hdr10Plus) {
                add(HDR10_PLUS)
                add(DOVI_WITH_HDR10_PLUS)
            }
            if (hlg) {
                add(HLG)
                add(DOVI_WITH_HLG)
            }
            if (dolbyVision) {
                add(DOVI)
                add(DOVI_WITH_EL)
                add(DOVI_WITH_EL_HDR10_PLUS)
            }
        }
}

/**
 * One audio output device, reduced to what the profile needs.
 *
 * @param digitalSink HDMI, HDMI ARC/eARC or S/PDIF: a receiver or TV that
 *   takes a compressed bitstream (passthrough) and can have more than two channels.
 * @param encodings the device's `AudioFormat.ENCODING_*` values.
 * @param channelCounts channel counts it reports; empty when it doesn't say.
 */
data class AudioOutputDevice(
    val digitalSink: Boolean,
    val encodings: Set<Int>,
    val channelCounts: Set<Int>,
)

/**
 * What the current audio output takes.
 *
 * @param passthrough Jellyfin audio codecs the output accepts as a bitstream,
 *   so Media3 can pass them through with no decoder on the device.
 * @param maxChannels the most channels it plays; null when unknown.
 */
data class AudioOutput(
    val passthrough: Set<String>,
    val maxChannels: Int?,
) {
    companion object {
        /** Couldn't be read: decide from decoders alone, as before. */
        val UNKNOWN = AudioOutput(emptySet(), null)

        /**
         * From the output devices. With no digital sink the sound comes out of
         * a speaker, headphones or Bluetooth: two channels and no passthrough
         * (a 5.1 stream would only be downmixed on the device). With one, its
         * encodings and channel counts are what the receiver or TV takes.
         */
        fun from(devices: List<AudioOutputDevice>): AudioOutput {
            val sinks = devices.filter { it.digitalSink }
            if (sinks.isEmpty()) return AudioOutput(emptySet(), 2)
            val codecs = sinks.flatMap { it.encodings }.mapNotNull(PASSTHROUGH_ENCODINGS::get).toSet()
            val channels = sinks.flatMap { it.channelCounts }.maxOrNull()
            return AudioOutput(codecs, channels)
        }

        /**
         * From the routed output, as Media3's AudioCapabilities describes it.
         * [isDefault]: Media3 found no bitstream-capable route and fell back to
         * its default (stereo PCM; also what it reports whenever Bluetooth is
         * connected, even with HDMI attached). [supportsEncoding] and
         * [maxChannelCount] are that route's answers.
         */
        fun fromRouted(
            isDefault: Boolean,
            supportsEncoding: (Int) -> Boolean,
            maxChannelCount: Int,
        ): AudioOutput =
            from(
                listOf(
                    AudioOutputDevice(
                        digitalSink = !isDefault,
                        encodings = PASSTHROUGH_ENCODINGS.keys.filter(supportsEncoding).toSet(),
                        channelCounts = setOf(maxChannelCount),
                    ),
                ),
            )

        /** `AudioFormat` encodings to the Jellyfin codec they carry. */
        private val PASSTHROUGH_ENCODINGS =
            mapOf(
                AudioFormat.ENCODING_AC3 to "ac3",
                AudioFormat.ENCODING_E_AC3 to "eac3",
                AudioFormat.ENCODING_E_AC3_JOC to "eac3",
                AudioFormat.ENCODING_DTS to "dts",
                AudioFormat.ENCODING_DTS_HD to "dts",
                AudioFormat.ENCODING_DOLBY_TRUEHD to "truehd",
            )
    }
}

/** Fixed capability set: used by tests and as a conservative fallback. */
class FixedCodecCapabilities(
    private val supported: Set<String>,
    private val video: Map<String, VideoDecodeSupport> = emptyMap(),
    private val output: AudioOutput = AudioOutput.UNKNOWN,
) : CodecCapabilities {
    override fun canDecode(mimeType: String): Boolean = mimeType in supported || mimeType in video

    override fun audioOutput(): AudioOutput = output

    override fun videoSupport(mimeType: String): VideoDecodeSupport? = video[mimeType] ?: super.videoSupport(mimeType)
}

/**
 * Real device capabilities via [MediaCodecList.REGULAR_CODECS] and, when a
 * [context] is given, the default display's HDR capabilities. The decoders
 * are enumerated once and cached; the display is read on every query, since
 * it can change under a running process (a foldable's other panel, an
 * external display).
 *
 * Where the capability API is known to be unreliable, this errs towards
 * "transcode": a size limit is taken from hardware decoders when any exist
 * (a software decoder will claim 4K and then drop every frame, see
 * [VideoDecoderLimits]), HDR needs the
 * display to say so (a phone without an HDR panel would show HDR10 washed
 * out), and 10-bit needs an explicit 10-bit profile in the decoder's list.
 */
class AndroidCodecCapabilities(
    private val context: Context? = null,
    private val isTelevision: Boolean = false,
    /**
     * The routed output's capabilities. Supplied by the app, which reads them
     * through Media3's AudioCapabilities: the output audio actually goes to
     * (not every attached device) and the system's surround setting. The
     * default knows nothing, which keeps the decoder-only rules.
     */
    private val readAudioOutput: () -> AudioOutput = { AudioOutput.UNKNOWN },
) : CodecCapabilities {
    private val decoders: List<MediaCodecInfo> by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
    }

    private val decodableMimeTypes: Set<String> by lazy {
        decoders.flatMap { info -> info.supportedTypes.map { it.lowercase() } }.toSet()
    }

    /** What the decoders alone can do for one MIME type: no display in it, so it is safe to cache. */
    private data class DecoderSupport(
        val limits: VideoDecoderLimits,
        val tenBit: Boolean,
        val hdr10: Boolean,
        val hdr10Plus: Boolean,
    )

    private val decoderCache = HashMap<String, DecoderSupport?>()

    override fun canDecode(mimeType: String): Boolean = mimeType.lowercase() in decodableMimeTypes

    override fun audioOutput(): AudioOutput = runCatching(readAudioOutput).getOrDefault(AudioOutput.UNKNOWN)

    /**
     * The display's HDR types are read per call, not once per process: cached,
     * a profile built after a foldable moved to its other panel (or onto an
     * external display) kept the first display's answer, so HDR went to a
     * panel that shows it washed out, or was needlessly tone-mapped.
     */
    override fun videoSupport(mimeType: String): VideoDecodeSupport? {
        val decoder = decoderSupport(mimeType) ?: return null
        val displayHdrTypes = readDisplayHdrTypes()
        // HLG is carried in a 10-bit stream with no special profile; the
        // decoder needs only 10-bit, the display needs to show HLG.
        val ranges =
            VideoRanges.playable(
                hdr10 = decoder.hdr10 && HDR_TYPE_HDR10 in displayHdrTypes,
                hdr10Plus = decoder.hdr10Plus && HDR_TYPE_HDR10_PLUS in displayHdrTypes,
                hlg = decoder.tenBit && HDR_TYPE_HLG in displayHdrTypes,
                dolbyVision = canDecode(CodecCapabilities.MimeTypes.DOLBY_VISION) && HDR_TYPE_DOLBY_VISION in displayHdrTypes,
            )
        return VideoDecodeSupport(
            maxWidth = decoder.limits.maxWidth,
            maxHeight = decoder.limits.maxHeight,
            tenBit = decoder.tenBit,
            rangeTypes = ranges,
            isSoftware = decoder.limits.isSoftware,
            max4KFrameRate = decoder.limits.max4KFrameRate,
        )
    }

    @Synchronized
    private fun decoderSupport(mimeType: String): DecoderSupport? = decoderCache.getOrPut(mimeType) { computeDecoderSupport(mimeType) }

    private fun computeDecoderSupport(mimeType: String): DecoderSupport? {
        val candidates = decoders.filter { info -> info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) } }
        if (candidates.isEmpty()) return null
        val preferred = candidates.filterNot { it.isSoftware }.ifEmpty { candidates }
        val caps = preferred.mapNotNull { info -> runCatching { info.getCapabilitiesForType(mimeType) }.getOrNull()?.let { info to it } }
        val limits = VideoDecoderLimits.of(caps.map { (info, c) -> reduced(info.isSoftware, c.videoCapabilities) }, isTelevision)
        val profiles = caps.flatMap { (_, c) -> c.profileLevels.orEmpty().map { it.profile } }.toSet()

        val tenBitProfiles = TEN_BIT_PROFILES[mimeType].orEmpty()
        val hdr10Profiles = HDR10_PROFILES[mimeType].orEmpty()
        val hdr10PlusProfiles = HDR10_PLUS_PROFILES[mimeType].orEmpty()
        val tenBit = profiles.any { it in tenBitProfiles }
        val decoderHdr10 = profiles.any { it in hdr10Profiles }
        val decoderHdr10Plus = profiles.any { it in hdr10PlusProfiles }
        return DecoderSupport(limits, tenBit, decoderHdr10, decoderHdr10Plus)
    }

    private val MediaCodecInfo.isSoftware: Boolean
        get() =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) !isHardwareAccelerated else VideoDecoderLimits.isSoftwareName(name)

    /** Android throws for a size a decoder doesn't take. */
    private fun reduced(
        isSoftware: Boolean,
        video: MediaCodecInfo.VideoCapabilities?,
    ) = VideoDecoder(
        isSoftware = isSoftware,
        maxWidth = runCatching { video?.supportedWidths?.upper }.getOrNull(),
        maxHeight = runCatching { video?.supportedHeights?.upper }.getOrNull(),
        framesPerSecond = { width, height -> runCatching { video?.getSupportedFrameRatesFor(width, height)?.upper }.getOrNull() },
        measuredFramesPerSecond = { width, height ->
            runCatching { video?.getAchievableFrameRatesFor(width, height)?.let { it.lower..it.upper } }.getOrNull()
        },
    )

    @Suppress("DEPRECATION")
    private fun readDisplayHdrTypes(): Set<Int> {
        val ctx = context ?: return emptySet()
        return runCatching {
            val display =
                (ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
                    ?: return emptySet()
            display.hdrCapabilities
                ?.supportedHdrTypes
                ?.toSet()
                .orEmpty()
        }.getOrDefault(emptySet())
    }

    private companion object {
        // Display.HdrCapabilities constants, inlined so they read on API 26.
        const val HDR_TYPE_DOLBY_VISION = 1
        const val HDR_TYPE_HDR10 = 2
        const val HDR_TYPE_HLG = 3
        const val HDR_TYPE_HDR10_PLUS = 4

        val TEN_BIT_PROFILES =
            mapOf(
                CodecCapabilities.MimeTypes.H264 to setOf(CodecProfileLevel.AVCProfileHigh10),
                CodecCapabilities.MimeTypes.HEVC to
                    setOf(
                        CodecProfileLevel.HEVCProfileMain10,
                        CodecProfileLevel.HEVCProfileMain10HDR10,
                        CodecProfileLevel.HEVCProfileMain10HDR10Plus,
                    ),
                CodecCapabilities.MimeTypes.VP9 to
                    setOf(
                        CodecProfileLevel.VP9Profile2,
                        CodecProfileLevel.VP9Profile2HDR,
                        CodecProfileLevel.VP9Profile2HDR10Plus,
                    ),
                CodecCapabilities.MimeTypes.AV1 to
                    setOf(
                        CodecProfileLevel.AV1ProfileMain10,
                        CodecProfileLevel.AV1ProfileMain10HDR10,
                        CodecProfileLevel.AV1ProfileMain10HDR10Plus,
                    ),
            )
        val HDR10_PROFILES =
            mapOf(
                CodecCapabilities.MimeTypes.HEVC to
                    setOf(CodecProfileLevel.HEVCProfileMain10HDR10, CodecProfileLevel.HEVCProfileMain10HDR10Plus),
                CodecCapabilities.MimeTypes.VP9 to
                    setOf(CodecProfileLevel.VP9Profile2HDR, CodecProfileLevel.VP9Profile2HDR10Plus),
                CodecCapabilities.MimeTypes.AV1 to
                    setOf(CodecProfileLevel.AV1ProfileMain10HDR10, CodecProfileLevel.AV1ProfileMain10HDR10Plus),
            )
        val HDR10_PLUS_PROFILES =
            mapOf(
                CodecCapabilities.MimeTypes.HEVC to setOf(CodecProfileLevel.HEVCProfileMain10HDR10Plus),
                CodecCapabilities.MimeTypes.VP9 to setOf(CodecProfileLevel.VP9Profile2HDR10Plus),
                CodecCapabilities.MimeTypes.AV1 to setOf(CodecProfileLevel.AV1ProfileMain10HDR10Plus),
            )
    }
}

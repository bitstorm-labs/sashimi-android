package dev.bitstorm.sashimi.ui.player

import android.media.MediaCodecList
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig
import dev.bitstorm.sashimi.core.playback.AudioPath
import dev.bitstorm.sashimi.core.playback.PictureTransfer
import dev.bitstorm.sashimi.core.playback.PlayerReading

/** Keeps what the player last said of the picture and the sound it is playing, and says when that changed. */
@OptIn(UnstableApi::class)
internal class PlayingStreamListener(
    private val takesAtmos: () -> Boolean,
    private val isDolbyVision: (decoderName: String) -> Boolean = ::isDolbyVisionDecoder,
    private val onChange: () -> Unit,
) : AnalyticsListener {
    private var size = VideoSize.UNKNOWN
    private var video: Format? = null
    private var audio: Format? = null
    private var isDolbyVisionDecoder = false
    private var outputTakesAtmos = false

    /**
     * The sound's tracks into Android, newest last. A new one can be opened before the one before it is reported gone,
     * and they may be alike.
     */
    private val outputs = mutableListOf<AudioTrackConfig>()

    fun reading(): PlayerReading {
        val output = outputs.lastOrNull()
        val path =
            when {
                output == null -> AudioPath.UNKNOWN
                Util.isEncodingLinearPcm(output.encoding) -> AudioPath.DECODED
                output.encoding == C.ENCODING_E_AC3_JOC -> AudioPath.PASSTHROUGH_ATMOS
                else -> AudioPath.PASSTHROUGH
            }
        // Decoded, it is what was opened for it: a decoder can have mixed it down.
        val channels =
            if (output != null && path == AudioPath.DECODED) {
                Integer.bitCount(output.channelConfig)
            } else {
                audio?.channelCount?.takeIf { it > 0 }
            }
        return PlayerReading(
            width = size.width.takeIf { it > 0 } ?: video?.width?.takeIf { it > 0 },
            height = size.height.takeIf { it > 0 } ?: video?.height?.takeIf { it > 0 },
            videoMimeType = video?.sampleMimeType,
            videoCodecs = video?.codecs,
            transfer =
                when (video?.colorInfo?.colorTransfer) {
                    C.COLOR_TRANSFER_ST2084 -> PictureTransfer.PQ
                    C.COLOR_TRANSFER_HLG -> PictureTransfer.HLG
                    C.COLOR_TRANSFER_SDR -> PictureTransfer.SDR
                    else -> null
                },
            isDolbyVisionDecoder = isDolbyVisionDecoder,
            audioMimeType = audio?.sampleMimeType,
            audioPath = path,
            channels = channels,
            outputTakesAtmos = outputTakesAtmos,
        )
    }

    override fun onVideoSizeChanged(
        eventTime: EventTime,
        videoSize: VideoSize,
    ) {
        size = videoSize
        onChange()
    }

    override fun onVideoInputFormatChanged(
        eventTime: EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        video = format
        onChange()
    }

    override fun onVideoDisabled(
        eventTime: EventTime,
        decoderCounters: DecoderCounters,
    ) {
        video = null
        size = VideoSize.UNKNOWN
        onChange()
    }

    override fun onVideoDecoderInitialized(
        eventTime: EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        isDolbyVisionDecoder = isDolbyVision(decoderName)
        onChange()
    }

    override fun onAudioInputFormatChanged(
        eventTime: EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        audio = format
        onChange()
    }

    override fun onAudioDisabled(
        eventTime: EventTime,
        decoderCounters: DecoderCounters,
    ) {
        audio = null
        onChange()
    }

    override fun onAudioTrackInitialized(
        eventTime: EventTime,
        audioTrackConfig: AudioTrackConfig,
    ) {
        outputs += audioTrackConfig
        outputTakesAtmos = takesAtmos()
        onChange()
    }

    override fun onAudioTrackReleased(
        eventTime: EventTime,
        audioTrackConfig: AudioTrackConfig,
    ) {
        val gone =
            outputs.indexOfFirst { it.encoding == audioTrackConfig.encoding && it.channelConfig == audioTrackConfig.channelConfig }
        if (gone >= 0) outputs.removeAt(gone)
        onChange()
    }
}

private fun isDolbyVisionDecoder(decoderName: String): Boolean =
    try {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
            codec.name == decoderName && codec.supportedTypes.any { it.equals(MimeTypes.VIDEO_DOLBY_VISION, ignoreCase = true) }
        }
    } catch (_: RuntimeException) {
        // The list can't be had while the media service is down.
        false
    }

package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.media.AudioFormat
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime
import androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig
import dev.bitstorm.sashimi.core.playback.AudioPath
import dev.bitstorm.sashimi.core.playback.PictureTransfer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayingStreamListenerTest {
    private val now = EventTime(0, Timeline.EMPTY, 0, null, 0, Timeline.EMPTY, 0, null, 0, 0)
    private var changes = 0
    private val listener =
        PlayingStreamListener(takesAtmos = { true }, isDolbyVision = { it == "dv" }, onChange = { changes++ })

    private fun output(
        encoding: Int,
        channels: Int = AudioFormat.CHANNEL_OUT_5POINT1,
    ) = AudioTrackConfig(encoding, 48_000, channels, false, false, 4096)

    private val joc =
        Format
            .Builder()
            .setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC)
            .setChannelCount(6)
            .build()

    @Test
    fun `it reads the picture's format and the decoder`() {
        val picture =
            Format
                .Builder()
                .setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION)
                .setCodecs("dvhe.08.06")
                .setWidth(3840)
                .setHeight(1600)
                .setColorInfo(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build())
                .build()
        listener.onVideoDecoderInitialized(now, "dv", 0, 0)
        listener.onVideoInputFormatChanged(now, picture, null)
        val reading = listener.reading()
        assertEquals(3840 to 1600, reading.width to reading.height)
        assertEquals(PictureTransfer.PQ, reading.transfer)
        assertEquals("dvhe.08.06", reading.videoCodecs)
        assertTrue(reading.isDolbyVisionDecoder)
        assertEquals(2, changes)
    }

    @Test
    fun `decoded sound is the channels opened for it`() {
        listener.onAudioInputFormatChanged(now, joc, null)
        assertEquals(AudioPath.UNKNOWN to 6, listener.reading().let { it.audioPath to it.channels })
        listener.onAudioTrackInitialized(now, output(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.CHANNEL_OUT_STEREO))
        assertEquals(AudioPath.DECODED to 2, listener.reading().let { it.audioPath to it.channels })
    }

    @Test
    fun `passed through it is the track's own, Atmos by how it was opened`() {
        listener.onAudioInputFormatChanged(now, joc, null)
        listener.onAudioTrackInitialized(now, output(C.ENCODING_E_AC3_JOC))
        assertEquals(AudioPath.PASSTHROUGH_ATMOS, listener.reading().audioPath)
        assertTrue(listener.reading().outputTakesAtmos)
        listener.onAudioTrackInitialized(now, output(C.ENCODING_E_AC3))
        // The one before is reported gone only now.
        listener.onAudioTrackReleased(now, output(C.ENCODING_E_AC3_JOC))
        assertEquals(AudioPath.PASSTHROUGH to 6, listener.reading().let { it.audioPath to it.channels })
    }

    @Test
    fun `a new output like the old one stays when the old one is gone`() {
        listener.onAudioTrackInitialized(now, output(C.ENCODING_E_AC3))
        listener.onAudioTrackInitialized(now, output(C.ENCODING_E_AC3))
        listener.onAudioTrackReleased(now, output(C.ENCODING_E_AC3))
        assertEquals(AudioPath.PASSTHROUGH, listener.reading().audioPath)
    }
}

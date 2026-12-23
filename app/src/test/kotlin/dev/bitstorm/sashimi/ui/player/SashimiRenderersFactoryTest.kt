package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.media.MediaCodecInfo.CodecCapabilities
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** The app's own video renderer is the one in use. */
@OptIn(UnstableApi::class)
internal fun ExoPlayer.assertKeepsASurface() =
    assertTrue((0 until rendererCount).map(::getRenderer).single { it.trackType == C.TRACK_TYPE_VIDEO } is SashimiVideoRenderer)

/** What a decoder is started with while there is no screen to draw on. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SashimiRenderersFactoryTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val started = mutableListOf<MediaCodecAdapter.Configuration>()

    /** Notes what it is asked for, and starts nothing. */
    private val decoders =
        MediaCodecAdapter.Factory { configuration ->
            started += configuration
            throw IOException("no decoder here")
        }

    @Test
    fun `without a screen the decoder still gets a surface to draw on`() {
        start(
            object : SashimiRenderersFactory(app) {
                override fun getCodecAdapterFactory() = decoders
            },
        )
        assertTrue(started.isNotEmpty())
        started.forEach { assertNotNull(it.surface) }
    }

    /** Fails when a Media3 update stops doing this: then [SashimiVideoRenderer] can go. */
    @Test
    fun `Media3 left to itself starts it with none`() {
        start(
            object : DefaultRenderersFactory(app) {
                override fun getCodecAdapterFactory() = decoders
            },
        )
        assertTrue(started.isNotEmpty())
        started.forEach { assertNull(it.surface) }
    }

    /** Gives the video renderer a film to decode and nowhere to show it. */
    private fun start(factory: DefaultRenderersFactory) {
        factory.setMediaCodecSelector(MediaCodecSelector { _, _, _ -> listOf(decoderThatNeedsNoSurface()) })
        val video =
            factory
                .createRenderers(
                    Handler(Looper.getMainLooper()),
                    object : VideoRendererEventListener {},
                    object : AudioRendererEventListener {},
                    { },
                    { },
                ).single { it.trackType == C.TRACK_TYPE_VIDEO }
        val film =
            Format
                .Builder()
                .setSampleMimeType(MimeTypes.VIDEO_H264)
                .setWidth(1280)
                .setHeight(720)
                .build()
        video.init(0, PlayerId.UNSET, Clock.DEFAULT)
        video.enable(RendererConfiguration.DEFAULT, arrayOf(film), FormatOnly(film), 0, false, true, 0, 0, MediaPeriodId(Any()))
        try {
            video.render(0, 0)
        } catch (_: ExoPlaybackException) {
            // From the decoder that never starts.
        } finally {
            video.disable()
            video.reset()
            video.release()
        }
    }

    /** Media3 offers no way to make one that supports it. */
    private fun decoderThatNeedsNoSurface(): MediaCodecInfo {
        val flags = Array(7) { Boolean::class.javaPrimitiveType!! }
        val text = String::class.java
        return MediaCodecInfo::class.java
            .getDeclaredConstructor(text, text, text, CodecCapabilities::class.java, *flags)
            .apply { isAccessible = true }
            .newInstance("c2.test.decoder", MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H264, null, true, false, true, true, false, false, true)
    }

    private class FormatOnly(
        private val format: Format,
    ) : SampleStream {
        override fun isReady() = true

        override fun maybeThrowError() = Unit

        override fun readData(
            formatHolder: FormatHolder,
            buffer: DecoderInputBuffer,
            readFlags: Int,
        ): Int {
            formatHolder.format = format
            return C.RESULT_FORMAT_READ
        }

        override fun skipData(positionUs: Long) = 0
    }
}

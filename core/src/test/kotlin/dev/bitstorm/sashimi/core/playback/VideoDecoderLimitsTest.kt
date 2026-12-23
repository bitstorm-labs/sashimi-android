package dev.bitstorm.sashimi.core.playback

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaFormat
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList

/** What a device is trusted to decode, and that nothing it handles is refused. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VideoDecoderLimitsTest {
    private fun decoder(
        width: Int = 4096,
        height: Int = 2304,
        isSoftware: Boolean = false,
        at4K: Double? = null,
        measured: Map<Int, ClosedRange<Double>> = emptyMap(),
    ) = VideoDecoder(isSoftware, width, height, { w, _ -> at4K.takeIf { w == 3840 } }, { w, _ -> measured[w] })

    private fun size(vararg decoders: VideoDecoder) =
        VideoDecoderLimits.of(decoders.toList(), isTelevision = true).let {
            it.maxWidth to
                it.maxHeight
        }

    @Test
    fun `without the hardware, 1080p still plays directly and 4K is converted`() {
        assertEquals(1920 to 1920, size(decoder(isSoftware = true)))
        assertEquals("its own limit counts too", 1280 to 720, size(decoder(1280, 720, isSoftware = true)))
    }

    @Test
    fun `a phone measured to be fast enough in software keeps its 4K`() {
        assertEquals(3840 to 2304, size(decoder(isSoftware = true, measured = mapOf(3840 to 34.0..50.0))))
        assertEquals(2560 to 2304, size(decoder(isSoftware = true, measured = mapOf(3840 to 14.0..35.0, 2560 to 31.0..60.0))))
    }

    @Test
    fun `a stick measured to be too slow for 1080p in software gets 720p`() {
        assertEquals(1280 to 1280, size(decoder(isSoftware = true, measured = mapOf(1920 to 11.0..20.0))))
        assertEquals("fast enough on a good day", 1920 to 1920, size(decoder(isSoftware = true, measured = mapOf(1920 to 11.0..45.0))))
    }

    @Test
    fun `hardware decides where there is any, whatever software says`() {
        assertEquals(1920 to 1088, size(decoder(1920, 1088), decoder(isSoftware = true)))
        assertEquals(4096 to 2304, size(decoder(), decoder(isSoftware = true, measured = mapOf(1920 to 11.0..20.0))))
    }

    @Test
    fun `width and height come from one decoder`() = assertEquals(3840 to 2160, size(decoder(4096, 1088), decoder(3840, 2160)))

    @Test
    fun `an unknown size stays unknown`() {
        val silent = VideoDecoder(isSoftware = false, maxWidth = null, maxHeight = null)
        assertEquals(null to null, size(silent))
        assertEquals(null to null, VideoDecoderLimits.of(emptyList(), isTelevision = true).let { it.maxWidth to it.maxHeight })
    }

    @Test
    fun `only a decoder that can't do 4K at 60 has a rate`() {
        fun rate(
            vararg at4K: Double?,
            isSoftware: Boolean = false,
            isTelevision: Boolean = true,
        ) = VideoDecoderLimits.of(at4K.map { decoder(at4K = it, isSoftware = isSoftware) }, isTelevision).max4KFrameRate
        assertEquals(30, rate(30.0))
        assertEquals("a little more is said than the round number", 32, rate(31.6))
        assertEquals("the better of two", null, rate(30.0, 60.0))
        assertNull(rate(120.0))
        assertNull("not said", rate(null))
        assertNull("slower than any film can't be right", rate(15.4))
        assertNull("software is given a size instead", rate(30.0, isSoftware = true))
        assertNull("a phone does more than its maker says", rate(30.3, isTelevision = false))
    }

    @Test
    fun `software decoders are known by name before Android 10`() {
        for (name in listOf("OMX.google.hevc.decoder", "c2.android.av1.decoder", "OMX.SEC.hevc.sw.dec")) {
            assertTrue(name, VideoDecoderLimits.isSoftwareName(name))
        }
        for (name in listOf("OMX.qcom.video.decoder.hevc", "c2.amlogic.hevc.decoder", "OMX.SEC.hevc.dec")) {
            assertFalse(name, VideoDecoderLimits.isSoftwareName(name))
        }
    }

    @After
    fun forgetDecoders() = ShadowMediaCodecList.reset()

    private fun hasDecoder(
        mime: String,
        isHardware: Boolean,
        profileLevel: MediaCodecInfo.CodecProfileLevel = MediaCodecInfo.CodecProfileLevel(),
    ) = ShadowMediaCodecList.addCodec(
        MediaCodecInfoBuilder
            .newBuilder()
            .setName("test.$mime")
            .setIsHardwareAccelerated(isHardware)
            .setIsSoftwareOnly(!isHardware)
            .setCapabilities(
                MediaCodecInfoBuilder.CodecCapabilitiesBuilder
                    .newBuilder()
                    .setMediaFormat(MediaFormat.createVideoFormat(mime, 3840, 2160))
                    .setProfileLevels(arrayOf(profileLevel))
                    .setColorFormats(intArrayOf(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible))
                    .build(),
            ).build(),
    )

    private fun device(isTelevision: Boolean = false) =
        AndroidCodecCapabilities(ApplicationProvider.getApplicationContext<Context>(), isTelevision)

    @Test
    fun `a device's own decoder list is read this way`() {
        ShadowMediaCodecList.reset()
        hasDecoder(MediaFormat.MIMETYPE_VIDEO_AV1, isHardware = false)
        hasDecoder(MediaFormat.MIMETYPE_VIDEO_HEVC, isHardware = true)
        val av1 = device().videoSupport(MediaFormat.MIMETYPE_VIDEO_AV1)!!
        assertEquals(1920 to true, av1.maxWidth to av1.isSoftware)
        val hevc = device().videoSupport(MediaFormat.MIMETYPE_VIDEO_HEVC)!!
        assertTrue(hevc.maxWidth!! >= 3840)
        assertFalse(hevc.isSoftware)
    }

    @Test
    fun `H264 at level 51 is held to 4K30 on a TV device, and not on a phone`() {
        ShadowMediaCodecList.reset()
        val level51 =
            MediaCodecInfo.CodecProfileLevel().apply {
                profile = MediaCodecInfo.CodecProfileLevel.AVCProfileHigh
                level = MediaCodecInfo.CodecProfileLevel.AVCLevel51
            }
        hasDecoder(MediaFormat.MIMETYPE_VIDEO_AVC, isHardware = true, level51)
        assertEquals(31, device(isTelevision = true).videoSupport(MediaFormat.MIMETYPE_VIDEO_AVC)!!.max4KFrameRate)
        assertNull(device(isTelevision = false).videoSupport(MediaFormat.MIMETYPE_VIDEO_AVC)!!.max4KFrameRate)
    }
}

package dev.bitstorm.sashimi.core.playback

import android.content.Context
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowDisplay
import org.robolectric.shadows.ShadowMediaCodecList

/** The HDR half of the profile follows the display the app is on now, not the first one it saw. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DisplayHdrCapabilitiesTest {
    @Before
    fun hevcHdr10Decoder() {
        ShadowMediaCodecList.reset()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder
                .newBuilder()
                .setName("test.hevc.decoder")
                .setIsHardwareAccelerated(true)
                .setCapabilities(
                    MediaCodecInfoBuilder.CodecCapabilitiesBuilder
                        .newBuilder()
                        .setMediaFormat(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, 3840, 2160))
                        .setProfileLevels(
                            arrayOf(
                                CodecProfileLevel().apply {
                                    profile = CodecProfileLevel.HEVCProfileMain10HDR10
                                    level = CodecProfileLevel.HEVCMainTierLevel51
                                },
                            ),
                        ).setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible))
                        .build(),
                ).build(),
        )
    }

    private fun displayShows(vararg hdrTypes: Int) {
        shadowOf(ShadowDisplay.getDefaultDisplay()).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.1f, *hdrTypes)
    }

    @Test
    fun `moving to an SDR panel drops HDR10, and back to the HDR panel brings it back`() {
        val caps = AndroidCodecCapabilities(ApplicationProvider.getApplicationContext<Context>())
        displayShows(Display.HdrCapabilities.HDR_TYPE_HDR10)
        assertTrue(VideoRanges.HDR10 in caps.videoSupport(MediaFormat.MIMETYPE_VIDEO_HEVC)!!.rangeTypes)

        // A foldable folded onto its cover screen, or the app moved to an SDR display.
        displayShows()
        assertFalse(VideoRanges.HDR10 in caps.videoSupport(MediaFormat.MIMETYPE_VIDEO_HEVC)!!.rangeTypes)

        displayShows(Display.HdrCapabilities.HDR_TYPE_HDR10)
        assertTrue(VideoRanges.HDR10 in caps.videoSupport(MediaFormat.MIMETYPE_VIDEO_HEVC)!!.rangeTypes)
    }
}

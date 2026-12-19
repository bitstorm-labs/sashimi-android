package dev.bitstorm.sashimi.playback

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.playback.AudioOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.AudioProfileBuilder

/** Passthrough follows the routed output, not every attached device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RoutedAudioOutputTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val audio = shadowOf(context.getSystemService(AudioManager::class.java))

    private fun profile(format: Int) =
        AudioProfileBuilder
            .newBuilder()
            .setFormat(format)
            .setSamplingRates(intArrayOf(48_000))
            .setChannelMasks(intArrayOf(AudioFormat.CHANNEL_OUT_5POINT1))
            .build()

    private fun hdmiReceiver(): AudioDeviceInfo =
        AudioDeviceInfoBuilder
            .newBuilder()
            .setType(AudioDeviceInfo.TYPE_HDMI)
            .setProfiles(listOf(profile(AudioFormat.ENCODING_AC3), profile(AudioFormat.ENCODING_E_AC3), profile(AudioFormat.ENCODING_DTS)))
            .build()

    /** What Android announces when an HDMI sink is plugged in (the path Media3 reads off a TV). */
    @Suppress("DEPRECATION")
    private fun plugHdmi() {
        audio.addOutputDevice(hdmiReceiver(), false)
        context.sendStickyBroadcast(
            android.content
                .Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG)
                .putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1)
                .putExtra(
                    AudioManager.EXTRA_ENCODINGS,
                    intArrayOf(AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_E_AC3, AudioFormat.ENCODING_DTS),
                ).putExtra(AudioManager.EXTRA_MAX_CHANNEL_COUNT, 6),
        )
    }

    @Test
    fun `an hdmi receiver on its own is offered its bitstream formats`() {
        plugHdmi()
        val output = RoutedAudioOutput.read(context)
        assertTrue(output.toString(), output.passthrough.containsAll(setOf("ac3", "eac3", "dts")))
        assertEquals(6, output.maxChannels)
    }

    @Test
    fun `hdmi with bluetooth connected is stereo with no passthrough`() {
        plugHdmi()
        audio.addOutputDevice(AudioDeviceInfoBuilder.newBuilder().setType(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP).build(), false)
        assertEquals(AudioOutput(emptySet(), 2), RoutedAudioOutput.read(context))
    }
}

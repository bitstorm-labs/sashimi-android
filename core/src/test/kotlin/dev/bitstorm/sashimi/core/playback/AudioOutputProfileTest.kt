package dev.bitstorm.sashimi.core.playback

import android.media.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The audio half of the profile follows the output in use, not only the decoders. */
class AudioOutputProfileTest {
    private val hdmi51 =
        AudioOutput.from(
            listOf(
                AudioOutputDevice(digitalSink = false, encodings = setOf(AudioFormat.ENCODING_PCM_16BIT), channelCounts = setOf(2)),
                AudioOutputDevice(
                    digitalSink = true,
                    encodings =
                        setOf(
                            AudioFormat.ENCODING_AC3,
                            AudioFormat.ENCODING_E_AC3,
                            AudioFormat.ENCODING_DTS,
                            AudioFormat.ENCODING_DOLBY_TRUEHD,
                        ),
                    channelCounts = setOf(2, 6),
                ),
            ),
        )
    private val phoneSpeaker =
        AudioOutput.from(listOf(AudioOutputDevice(digitalSink = false, encodings = emptySet(), channelCounts = setOf(2))))

    private fun profile(
        output: AudioOutput,
        bitrate: Int = 20_000_000,
        vararg decoders: String,
    ) = DeviceProfileBuilder(FixedCodecCapabilities(decoders.toSet(), output = output)).build(bitrate)

    @Test
    fun `an hdmi receiver's bitstream formats are offered without a decoder`() {
        val audio =
            profile(hdmi51)
                .directPlayProfiles
                .first()
                .audioCodec
                .split(",")
        assertTrue(audio.containsAll(listOf("aac", "ac3", "eac3", "dts", "truehd")))
    }

    @Test
    fun `without a receiver only decodable formats are offered`() {
        val audio =
            profile(phoneSpeaker, 20_000_000, CodecCapabilities.MimeTypes.AC3)
                .directPlayProfiles
                .first()
                .audioCodec
                .split(",")
        assertTrue("decoded on the device", "ac3" in audio)
        assertFalse("no decoder and no receiver", "dts" in audio)
    }

    @Test
    fun `a transcode gets no more channels than the output plays`() {
        assertEquals("2", profile(phoneSpeaker).transcodingProfiles.single().maxAudioChannels)
        assertEquals("6", profile(hdmi51).transcodingProfiles.single().maxAudioChannels)
        // Unknown output: as before, by tier.
        assertEquals("6", profile(AudioOutput.UNKNOWN).transcodingProfiles.single().maxAudioChannels)
        // Low tiers stay stereo for bandwidth even on a receiver.
        assertEquals("2", profile(hdmi51, 4_000_000).transcodingProfiles.single().maxAudioChannels)
    }

    @Test
    fun `devices map to passthrough codecs and channels`() {
        assertEquals(setOf("ac3", "eac3", "dts", "truehd"), hdmi51.passthrough)
        assertEquals(6, hdmi51.maxChannels)
        assertEquals(AudioOutput(emptySet(), 2), phoneSpeaker)
        // A receiver that doesn't report channels: unknown, so the tier decides.
        assertEquals(
            AudioOutput(setOf("ac3"), null),
            AudioOutput.from(listOf(AudioOutputDevice(true, setOf(AudioFormat.ENCODING_AC3), emptySet()))),
        )
    }

    @Test
    fun `the routed output decides, and Media3's default (bluetooth, speaker) is stereo`() {
        // Media3 falls back to its default whenever Bluetooth is connected, even with HDMI attached.
        assertEquals(AudioOutput(emptySet(), 2), AudioOutput.fromRouted(isDefault = true, supportsEncoding = { true }, maxChannelCount = 8))
        val hdmi =
            AudioOutput.fromRouted(
                isDefault = false,
                supportsEncoding = { it == AudioFormat.ENCODING_AC3 || it == AudioFormat.ENCODING_E_AC3 },
                maxChannelCount = 6,
            )
        assertEquals(AudioOutput(setOf("ac3", "eac3"), 6), hdmi)
    }
}

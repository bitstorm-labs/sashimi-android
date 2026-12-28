package dev.bitstorm.sashimi.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import dev.bitstorm.sashimi.core.playback.AudioOutput

/**
 * What the output audio is routed to right now can take, for the DeviceProfile.
 * Media3's AudioCapabilities is what the player's own audio sink decides
 * passthrough from, so the profile and the sink agree: it follows the routed
 * device (HDMI plus Bluetooth means Bluetooth), the HDMI sink's reported
 * formats and the system's surround-sound setting. Listing every attached
 * output instead offered Dolby/DTS while the sound went to headphones.
 */
object RoutedAudioOutput {
    /** The same attributes the player uses (PlayerViewModel). */
    private val MOVIE =
        AudioAttributes
            .Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

    /** Whether that output says it takes Atmos (E-AC-3 JOC) as it is. */
    @OptIn(UnstableApi::class)
    fun takesAtmos(context: Context): Boolean = capabilities(context).supportsEncoding(C.ENCODING_E_AC3_JOC)

    @OptIn(UnstableApi::class)
    private fun capabilities(context: Context) = AudioCapabilities.getCapabilities(context, MOVIE, null)

    @OptIn(UnstableApi::class)
    fun read(context: Context): AudioOutput {
        val caps = capabilities(context)
        return AudioOutput.fromRouted(
            isDefault = caps == AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES,
            supportsEncoding = caps::supportsEncoding,
            maxChannelCount = caps.maxChannelCount,
        )
    }
}

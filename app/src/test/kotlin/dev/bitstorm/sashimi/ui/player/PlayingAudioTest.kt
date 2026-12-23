package dev.bitstorm.sashimi.ui.player

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import dev.bitstorm.sashimi.core.playback.AudioTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayingAudioTest {
    private val listed = listOf(AudioTrack(1, "Commentary", "eng"), AudioTrack(3, "English", "eng"))

    private fun group(
        mimeType: String,
        isSelected: Boolean,
    ) = Tracks.Group(
        TrackGroup(Format.Builder().setSampleMimeType(mimeType).build()),
        false,
        intArrayOf(C.FORMAT_HANDLED),
        booleanArrayOf(isSelected),
    )

    private val video = group(MimeTypes.VIDEO_H264, true)

    @Test
    fun `it is the one the player selected`() {
        val second = Tracks(listOf(video, group(MimeTypes.AUDIO_AAC, false), group(MimeTypes.AUDIO_AAC, true)))
        assertEquals(3, playingAudio(second, listed))
    }

    @Test
    fun `a conversion carries one track, which doesn't say which it was`() {
        assertNull(playingAudio(Tracks(listOf(video, group(MimeTypes.AUDIO_AAC, true))), listed))
    }

    @Test
    fun `nothing is known before the tracks are`() = assertNull(playingAudio(Tracks.EMPTY, listed))
}

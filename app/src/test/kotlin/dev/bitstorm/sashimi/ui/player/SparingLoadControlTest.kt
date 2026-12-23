package dev.bitstorm.sashimi.ui.player

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SparingLoadControlTest {
    private val player = PlayerId("test")
    private val film = SinglePeriodTimeline(7_200_000_000, true, false, false, null, MediaItem.fromUri("https://media.example/film.mkv"))

    private fun buffered(
        us: Long,
        isAfterStall: Boolean = false,
    ) = LoadControl.Parameters(
        player,
        film,
        MediaPeriodId(film.getUidOfPeriod(0)),
        0,
        us,
        1f,
        true,
        isAfterStall,
        C.TIME_UNSET,
        C.TIME_UNSET,
    )

    /** How many megabytes of a film with picture and sound it loads before it waits, when it plays no faster than they come. */
    private fun megabytesLoaded(control: LoadControl): Int {
        control.onPrepared(player)
        val tracks =
            listOf(MimeTypes.VIDEO_H265, MimeTypes.AUDIO_E_AC3).map { TrackGroup(Format.Builder().setSampleMimeType(it).build()) }
        control.onTracksSelected(
            buffered(0),
            TrackGroupArray(*tracks.toTypedArray()),
            tracks.map { FixedTrackSelection(it, 0) }.toTypedArray(),
        )
        val allocator = control.getAllocator(player)
        var segments = 0
        while (control.shouldContinueLoading(buffered(0)) && segments < 4_000) {
            allocator.allocate()
            segments++
        }
        return segments * allocator.individualAllocationLength / (1024 * 1024)
    }

    @Test
    fun `it stops loading at the limit`() = assertEquals(32, megabytesLoaded(SparingLoadControl(32 * 1024 * 1024)))

    @Test
    fun `with room to spare it loads what Media3 would`() =
        assertEquals(megabytesLoaded(DefaultLoadControl()), megabytesLoaded(SparingLoadControl(400 * 1024 * 1024)))

    @Test
    fun `a full small buffer still starts, and starts again after a stall`() {
        val control = SparingLoadControl(32 * 1024 * 1024)
        megabytesLoaded(control)
        // 32 MB of a 100 Mbps film.
        assertTrue(control.shouldStartPlayback(buffered(2_600_000)))
        assertTrue(control.shouldStartPlayback(buffered(2_600_000, isAfterStall = true)))
    }
}

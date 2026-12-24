package dev.bitstorm.sashimi.ui.player

import android.app.Application
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import dev.bitstorm.sashimi.ui.player.PlayerTracks.Listed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Files whose tracks the player and the server count differently. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerTracksTest {
    private fun subtitle(
        id: String,
        language: String?,
        /** What it was before the player parsed it. */
        codecs: String = MimeTypes.APPLICATION_SUBRIP,
    ) = Tracks.Group(
        TrackGroup(
            Format
                .Builder()
                .setId(id)
                .setLanguage(language)
                .setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES)
                .setCodecs(codecs)
                .build(),
        ),
        false,
        intArrayOf(C.FORMAT_HANDLED),
        booleanArrayOf(false),
    )

    private fun played(
        listed: List<Listed>,
        vararg groups: Tracks.Group,
    ) = listed.map { PlayerTracks.inFile(Tracks(groups.toList()), C.TRACK_TYPE_TEXT, listed, it.index)?.getTrackFormat(0)?.id }

    @Test
    fun `a subtitle the player couldn't read doesn't move the others`() {
        val listed = listOf(Listed(2, "ger"), Listed(3, "eng"), Listed(4, "eng"), Listed(5, null))
        assertEquals(
            listOf(null, "4", "5", "6"),
            played(listed, subtitle("4", "en"), subtitle("5", "en"), subtitle("6", null)),
        )
    }

    @Test
    fun `captions hidden in the picture aren't one of the server's`() {
        val captions = subtitle("1/8219", null, codecs = MimeTypes.APPLICATION_CEA608)
        val listed = listOf(Listed(2, "eng"), Listed(3, "eng"), Listed(4, null))
        assertEquals(listOf("a", "b", "c"), played(listed, captions, subtitle("a", "en"), subtitle("b", "en"), subtitle("c", null)))
    }

    @Test
    fun `captions don't take the place of a subtitle the player couldn't read`() {
        val captions = subtitle("1/8219", null, codecs = MimeTypes.APPLICATION_CEA608)
        val listed = listOf(Listed(2, "ger"), Listed(3, "eng"))
        assertEquals(listOf(null, "a"), played(listed, captions, subtitle("a", "en")))
        assertEquals(
            "listed by the server too",
            listOf("1/8219", "a"),
            played(listOf(Listed(2, null), Listed(3, "eng")), captions, subtitle("a", "en")),
        )
    }

    @Test
    fun `which of two in one language is missing can't be told`() {
        assertEquals(listOf(null, null), played(listOf(Listed(2, "eng"), Listed(3, "eng")), subtitle("4", "en")))
    }

    @Test
    fun `an added subtitle is found by its whole number`() {
        val tracks = Tracks(listOf(subtitle("0:4", "en"), subtitle("1:sub-14", "en"), subtitle("2:sub-4", "en")))
        assertEquals("2:sub-4", PlayerTracks.addedSubtitle(tracks, 4)?.getTrackFormat(0)?.id)
        assertNull(PlayerTracks.addedSubtitle(tracks, 1))
        assertEquals("sub-1", PlayerTracks.addedSubtitle(Tracks(listOf(subtitle("sub-1", "en"))), 1)?.getTrackFormat(0)?.id)
    }
}

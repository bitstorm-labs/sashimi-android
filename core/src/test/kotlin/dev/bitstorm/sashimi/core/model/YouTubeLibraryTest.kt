package dev.bitstorm.sashimi.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeLibraryTest {
    @Test
    fun `a library named YouTube matches in any case`() {
        assertTrue(YouTubeLibrary.matches("YouTube"))
        assertTrue(YouTubeLibrary.matches("my youtube channels"))
    }

    @Test
    fun `a media path under a youtube folder matches whatever the library is called`() {
        assertTrue(YouTubeLibrary.matches("Creators", "/media/YouTube/Some Channel/video.mkv"))
    }

    @Test
    fun `ordinary libraries and missing names do not match`() {
        assertFalse(YouTubeLibrary.matches("TV Shows", "/media/tv/Show/S01E01.mkv"))
        assertFalse(YouTubeLibrary.matches(null))
        assertFalse(YouTubeLibrary.matches(null, null))
    }

    @Test
    fun `a grid with no library does not round a poster by its path alone`() {
        // Search: a movie stored under a "youtube" folder stays square.
        assertFalse(YouTubeLibrary.gridCardMatches(null, "/media/youtube-rips/Movie (2001).mkv"))
        assertTrue(YouTubeLibrary.gridCardMatches("Creators", "/media/YouTube/Channel/video.mkv"))
        assertTrue(YouTubeLibrary.gridCardMatches("YouTube", null))
    }
}

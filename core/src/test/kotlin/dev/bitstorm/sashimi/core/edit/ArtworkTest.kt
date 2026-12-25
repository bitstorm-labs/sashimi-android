package dev.bitstorm.sashimi.core.edit

import dev.bitstorm.sashimi.core.model.ItemType
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkTest {
    @Test
    fun `a title offers the kinds it is shown with`() {
        assertEquals(listOf(ArtworkKind.STILL), ArtworkKind.of(ItemType.EPISODE))
        assertEquals(ArtworkKind.entries - ArtworkKind.STILL, ArtworkKind.of(ItemType.MOVIE))
        assertEquals("a season has no logo", false, ArtworkKind.LOGO in ArtworkKind.of(ItemType.SEASON))
    }

    @Test
    fun `only what is known about a picture is said`() {
        val whole = OfferedArtwork(provider = "TheMovieDb", width = 2000, height = 3000, language = "en")
        assertEquals("TheMovieDb · 2000 × 3000 · English", whole.details)
        assertEquals("TheMovieDb", whole.copy(height = null, language = "").details)
        assertEquals("", OfferedArtwork().details)
    }
}

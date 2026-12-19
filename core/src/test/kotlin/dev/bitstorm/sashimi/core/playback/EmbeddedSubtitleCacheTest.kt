package dev.bitstorm.sashimi.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddedSubtitleCacheTest {
    private fun path(
        server: String? = "s1",
        item: String = "i1",
        source: String = "i1",
        index: Int = 3,
        size: Long? = 1_000L,
    ) = EmbeddedSubtitleCache.path(server, item, source, index, size)

    @Test
    fun `the same track of the same file is the same cache file`() {
        assertEquals(path(), path())
        assertTrue(path().startsWith("subtitles/") && path().endsWith(".vtt"))
    }

    @Test
    fun `the same item id on another server is another file`() {
        assertNotEquals(path(server = "s1"), path(server = "s2"))
    }

    @Test
    fun `a replaced file on the server is not served from the old copy`() {
        assertNotEquals(path(size = 1_000L), path(size = 1_024L))
    }

    @Test
    fun `tracks and versions of an item are kept apart`() {
        assertNotEquals(path(index = 3), path(index = 4))
        assertNotEquals(path(source = "i1"), path(source = "v2"))
    }
}

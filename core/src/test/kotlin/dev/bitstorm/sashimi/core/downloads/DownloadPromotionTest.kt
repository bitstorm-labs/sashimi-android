package dev.bitstorm.sashimi.core.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Moving a finished partial into place: a failure must be reported, never read as a finished download. */
class DownloadPromotionTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `a finished partial becomes the video`() {
        val partial = tmp.newFile("video.part").apply { writeText("movie") }
        val target = java.io.File(tmp.root, "video.mp4")
        assertTrue(DownloadFileManager.promote(partial, target))
        assertEquals("movie", target.readText())
        assertFalse(partial.exists())
    }

    @Test
    fun `an existing video is replaced`() {
        val partial = tmp.newFile("video.part").apply { writeText("new") }
        val target = tmp.newFile("video.mp4").apply { writeText("old") }
        assertTrue(DownloadFileManager.promote(partial, target))
        assertEquals("new", target.readText())
    }

    @Test
    fun `a move that can't happen is reported and leaves nothing half-written`() {
        val partial = tmp.newFile("video.part").apply { writeText("movie") }
        // A non-empty directory where the video should go: neither delete nor rename can succeed.
        val target = tmp.newFolder("video.mp4").also { java.io.File(it, "keep").writeText("x") }
        assertFalse(DownloadFileManager.promote(partial, target))
        assertFalse("a retry starts over", partial.exists())
        assertTrue(target.isDirectory)
    }
}

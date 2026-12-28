package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

/** Deleting and reading downloads never leaves the downloads directory. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadFileManagerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val files = DownloadFileManager(context)
    private val root = File(context.filesDir, "downloads")
    private val notPlainIds = listOf("..", "", ".", "a/b", "../databases", "servers", "a b", "a".repeat(129))

    private val other = DownloadKey("server-a", "0123abcd")
    private val beside = File(context.filesDir, "databases/video.mp4")
    private val above = File(context.filesDir, "video.mp4")
    private val inOldLayout = listOf("a/b", "a b", "a".repeat(129)).map { File(root, "$it/video.mp4") }

    @Test
    fun `a show's poster comes from another episode when the first has none`() {
        val episodes = listOf("e1", "e2", "e3").map { DownloadKey("server-a", it) }
        val still = files.imageFile(episodes[1], DownloadFileManager.POSTER_NAME).apply { write() }
        assertEquals(still, files.posterFile(episodes))

        // The show's own, whoever has it, over an episode's picture.
        val own = files.imageFile(episodes[2], DownloadFileManager.SERIES_POSTER_NAME).apply { write() }
        assertEquals(own, files.posterFile(episodes))
    }

    private fun File.write() = apply { parentFile?.mkdirs() }.writeBytes(ByteArray(10))

    /** Another finished download, and a file wherever one of [notPlainIds] would lead. */
    @Before
    fun setUp() {
        listOf(files.videoFile(other, "video.mp4"), beside, above, File(root, "video.mp4"), File(root, "servers/video.mp4"))
            .plus(inOldLayout)
            .forEach { it.write() }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
        beside.parentFile?.deleteRecursively()
        above.delete()
    }

    private fun assertAllThere(after: String) {
        assertTrue("another download after '$after'", files.localFile(other, "video.mp4")?.exists() == true)
        listOf(beside, above, File(root, "video.mp4"), File(root, "servers/video.mp4"))
            .plus(inOldLayout)
            .forEach { assertTrue("$it after '$after'", it.exists()) }
    }

    @Test
    fun `an old-layout delete takes only a plain item id`() {
        notPlainIds.forEach {
            files.deleteLegacyItemDirectory(it)
            assertAllThere(after = it)
        }

        val old = File(root, "4567cdef/video.mp4").apply { write() }
        files.deleteLegacyItemDirectory("4567cdef")
        assertFalse(old.parentFile!!.exists())
        assertAllThere(after = "4567cdef")
    }

    @Test
    fun `an old-layout read takes only a plain item id`() {
        notPlainIds.forEach {
            val key = DownloadKey("server-a", it)
            assertNull("'$it'", files.localFile(key, "video.mp4"))
            assertEquals("'$it'", 0L, files.itemSize(key))
        }

        File(root, "4567cdef/video.mp4").write()
        val old = DownloadKey("server-a", "4567cdef")
        assertTrue(files.localFile(old, "video.mp4")!!.exists())
        assertEquals(10L, files.itemSize(old))
    }

    @Test
    fun `the sweep and an item's own delete stay inside the downloads`() {
        listOf("..", "", ".", "../databases", "servers", "servers/..", "servers/../..", "servers/../../databases").forEach {
            files.deleteRelative(it)
            assertAllThere(after = it)
        }
        notPlainIds.forEach {
            files.deleteItemDirectory(DownloadKey("..", it))
            assertAllThere(after = it)
        }

        files.deleteRelative(DownloadLayout.itemPath(other))
        assertNull(files.localFile(other, "video.mp4"))
    }

    @Test
    fun `a delete never follows a link`() {
        val target = beside.parentFile!!.toPath()
        val linked = File(root, "89abcdef")
        Files.createSymbolicLink(linked.toPath(), target)
        files.deleteLegacyItemDirectory("89abcdef")
        files.deleteRelative("89abcdef")
        assertAllThere(after = "a link in place of a download")

        val inner = File(files.itemDirectory(other), "inner")
        Files.createSymbolicLink(inner.toPath(), target)
        files.deleteItemDirectory(other)
        assertFalse(files.localFile(other, "video.mp4")?.exists() == true)
        assertFalse(File(root, DownloadLayout.itemPath(other)).exists())
        assertTrue("what a link inside a download points to", beside.exists())
    }
}

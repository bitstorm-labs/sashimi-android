package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.model.UserItemDataDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class DownloadResponsesTest {
    @Test
    fun `401 means the session is gone`() {
        assertEquals(DownloadResponses.Failure.SIGNED_OUT, DownloadResponses.failure(401, null, 0))
    }

    @Test
    fun `403 is a download permission, not a sign-out`() {
        // Jellyfin answers 403 to a signed-in user without download rights.
        assertEquals(DownloadResponses.Failure.FORBIDDEN, DownloadResponses.failure(403, null, 500))
    }

    @Test
    fun `416 compares the partial with the file's length`() {
        assertEquals(DownloadResponses.Failure.ALREADY_COMPLETE, DownloadResponses.failure(416, "bytes */1000", 1000))
        assertEquals(DownloadResponses.Failure.BAD_RANGE, DownloadResponses.failure(416, "bytes */900", 1000))
        // No length to compare: a static file answers 416 only at or past its end.
        assertEquals(DownloadResponses.Failure.ALREADY_COMPLETE, DownloadResponses.failure(416, null, 1000))
        // Nothing was resumed: a 416 is just an error.
        assertEquals(DownloadResponses.Failure.OTHER, DownloadResponses.failure(416, "bytes */1000", 0))
        assertEquals(DownloadResponses.Failure.OTHER, DownloadResponses.failure(500, null, 1000))
    }
}

class AtomicWriteTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `a write that fails part-way leaves the old file and no temp`() {
        val target = File(folder.root, "poster.jpg").apply { writeText("old") }

        val ok =
            DownloadFileManager.writeAtomically(target) {
                it.write("ne".toByteArray())
                throw IOException("connection reset")
            }

        assertFalse(ok)
        assertEquals("old", target.readText())
        assertEquals(listOf("poster.jpg"), folder.root.list()!!.toList())
    }

    @Test
    fun `a write that completes replaces the file`() {
        val target = File(folder.root, "poster.jpg").apply { writeText("old") }
        assertTrue(DownloadFileManager.writeAtomically(target) { it.write("new".toByteArray()) })
        assertEquals("new", target.readText())
    }
}

class OfflineProgressReportTest {
    @Test
    fun `an end still to be told comes before the place, unless the server knows it`() {
        val row = DownloadedItemEntity(itemId = "m", name = "Movie", runTimeTicks = 1_000, localPositionTicks = 500)

        fun tells(
            server: UserItemDataDto?,
            of: DownloadedItemEntity = row,
        ) = PendingProgressSync.toTell(of, isEndUntold = true, server)
        assertEquals(listOf(1_000L, 500L), tells(null))
        assertEquals("its place goes with the end", listOf(1_000L, 500L), tells(UserItemDataDto(playbackPositionTicks = 600)))
        assertEquals("told before", listOf(500L), tells(UserItemDataDto(played = true)))
        assertEquals("further since", emptyList<Long>(), tells(UserItemDataDto(playbackPositionTicks = 600, played = true)))
        assertEquals("at its end once more", listOf(1_000L), tells(null, row.copy(localPositionTicks = 1_000)))
    }

    @Test
    fun `an offline position is posted only when the server is not ahead`() {
        assertTrue(PendingProgressSync.shouldReport(500, null))
        assertTrue(PendingProgressSync.shouldReport(500, UserItemDataDto(playbackPositionTicks = 100)))
        assertTrue(PendingProgressSync.shouldReport(500, UserItemDataDto(playbackPositionTicks = 500)))
        assertFalse(PendingProgressSync.shouldReport(500, UserItemDataDto(playbackPositionTicks = 900)))
        assertFalse(PendingProgressSync.shouldReport(500, UserItemDataDto(playbackPositionTicks = 0, played = true)))
    }
}

package dev.bitstorm.sashimi.ui.settings

import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.session.ServerConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What signing out says about downloads: only what will really happen to them. */
class SignOutTextTest {
    private fun download(
        status: DownloadStatus,
        serverId: String = "a",
    ) = DownloadedItemEntity(itemId = status.wireName, name = "Movie", status = status.wireName, serverId = serverId)

    @Test
    fun `only this server's unfinished downloads count`() {
        val kept = listOf(download(DownloadStatus.COMPLETED), download(DownloadStatus.QUEUED, serverId = "b"))
        assertFalse(hasUnfinishedDownloads(kept, "a"))
        (DownloadStatus.entries - DownloadStatus.COMPLETED).forEach {
            assertTrue(it.name, hasUnfinishedDownloads(kept + download(it), "a"))
        }
    }

    @Test
    fun `both dialogs say unfinished downloads go, and only then`() {
        val server = ServerConfig("a", "Attic", "http://saved.local", "maple", "user-a")
        val goes = "Finished downloads stay on your device. Unfinished ones are removed."
        assertEquals("Sign out of this server? $goes", signOutText(hasUnfinished = true))
        assertEquals("Sign out of this server? Downloaded content stays on your device.", signOutText(hasUnfinished = false))
        val removes = "You'll be signed out of Attic as maple on this device. "
        assertEquals(removes + goes, removeServerText(server, hasUnfinished = true))
        assertEquals(removes + "Downloads from it stay on your device.", removeServerText(server, hasUnfinished = false))
    }
}

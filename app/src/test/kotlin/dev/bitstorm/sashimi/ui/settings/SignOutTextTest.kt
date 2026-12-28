package dev.bitstorm.sashimi.ui.settings

import android.app.Application
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What signing out says about downloads: only what will really happen to them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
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
        assertEquals("Sign out of this server? $goes", signOutText(hasUnfinished = true).english())
        assertEquals("Sign out of this server? Downloaded content stays on your device.", signOutText(hasUnfinished = false).english())
        val removes = "You'll be signed out of Attic as maple on this device. "
        assertEquals(removes + goes, removeServerText(server, hasUnfinished = true).english())
        assertEquals(removes + "Downloads from it stay on your device.", removeServerText(server, hasUnfinished = false).english())
    }
}

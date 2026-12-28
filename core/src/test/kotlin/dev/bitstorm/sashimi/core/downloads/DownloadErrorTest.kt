package dev.bitstorm.sashimi.core.downloads

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadErrorTest {
    @Test
    fun `a code this version doesn't know is a failed download, not text to show`() {
        for (stored in listOf("download-error:SOMETHING_NEWER", "download-error:SERVER_ERROR:soon", "download-error:")) {
            assertEquals(stored, DownloadError.Reason.FAILED, DownloadError.of(stored))
        }
    }

    @Test
    fun `sentences stored by earlier versions are read back as what they meant`() {
        assertEquals(DownloadError.Reason.JELLYFIN_NETWORK, DownloadError.of("No internet connection. Check your network."))
        assertEquals(DownloadError.Reason.JELLYFIN_SESSION_EXPIRED, DownloadError.of("Session expired. Please sign in again."))
        assertEquals(DownloadError.PlexDecision(4005), DownloadError.of("Plex won't play this title (decision 4005)."))
        assertEquals(DownloadError.PlexDecision(null), DownloadError.of("Plex won't play this title (decision null)."))
    }

    @Test
    fun `what a server said is shown as it is`() {
        assertEquals(DownloadError.Said("The disk is asleep."), DownloadError.of("The disk is asleep."))
    }
}

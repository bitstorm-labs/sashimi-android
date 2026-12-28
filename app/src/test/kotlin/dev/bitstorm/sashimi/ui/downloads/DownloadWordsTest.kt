package dev.bitstorm.sashimi.ui.downloads

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.downloads.ActiveDownloadText
import dev.bitstorm.sashimi.core.downloads.BulkDownloadAction
import dev.bitstorm.sashimi.core.downloads.DownloadError
import dev.bitstorm.sashimi.core.downloads.DownloadPhase
import dev.bitstorm.sashimi.core.downloads.DownloadProgress
import dev.bitstorm.sashimi.core.downloads.DownloadQuality
import dev.bitstorm.sashimi.core.downloads.DownloadWait
import dev.bitstorm.sashimi.english
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DownloadWordsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun line(
        received: Long,
        total: Long?,
        reported: Long,
        rate: Long?,
    ) = DownloadProgress.line(received, DownloadProgress.snapshot(received, reported, total), rate).words.english()

    @Test
    fun `the row of a running download`() {
        Locale.setDefault(Locale.US)
        assertEquals("43% · 182 MB of ~420 MB · 3.1 MB/s · about 1 min left", line(182_000_000, 420_000_000, -1, 3_100_000))
        assertEquals("182 MB · 3.1 MB/s", line(182_000_000, null, -1, 3_100_000))
        assertEquals("50% · 500 MB of 1.0 GB", line(500_000_000, null, 1_000_000_000, null))
    }

    @Test
    fun `how long is left`() {
        fun left(seconds: Long) = DownloadProgress.timeLeft(seconds).words.english()
        assertEquals("less than a minute left", left(30))
        assertEquals("about 1 min left", left(77))
        assertEquals("about 12 min left", left(12 * 60 + 10))
        assertEquals("about 1 h 5 min left", left(3600 + 5 * 60))
    }

    @Test
    fun `every state of a download in flight`() {
        assertEquals(
            "Queued",
            ActiveDownloadText.Status.Queued.words
                .english(),
        )
        assertEquals(
            "Waiting for network",
            ActiveDownloadText.Status
                .Waiting(DownloadWait.NETWORK)
                .words
                .english(),
        )
        assertEquals(
            "Waiting for Wi-Fi",
            ActiveDownloadText.Status
                .Waiting(DownloadWait.WIFI)
                .words
                .english(),
        )
        assertEquals(
            "Preparing…",
            ActiveDownloadText.Status.Preparing.words
                .english(),
        )
        assertEquals(
            "Retrying…",
            ActiveDownloadText.Status.Retrying.words
                .english(),
        )
        assertEquals(
            "The server is preparing the video…",
            ActiveDownloadText.Status.PreparingOnServer.words
                .english(),
        )
        assertEquals(
            "The server couldn't prepare the video. Trying again soon.",
            ActiveDownloadText.Status.PreparingAgain.words
                .english(),
        )
        assertEquals("Retrying after the connection dropped.", DownloadPhase.RETRYING.noteWords?.english())
        assertEquals(
            "Restarting from the beginning: converted downloads can't resume.",
            DownloadPhase.RESTARTING.noteWords?.english(),
        )
    }

    @Test
    fun `sentences an earlier version stored are still read and shown`() {
        listOf(
            "This download's server is signed out. Reconnect it in Settings, then retry.",
            "This account isn't allowed to download from this server. Ask the server's admin to allow downloads.",
            "Couldn't save the download. Check free space and try again.",
            "The server sent an empty file. Try again, or pick another quality.",
            "This title can't be downloaded: the server gave it an unexpected id.",
            "The downloaded file is missing from this device. Retry to download it again.",
            "Not enough disk space.",
            "Empty response",
            "Could not build download URL",
            "Not signed in",
            "Download failed",
            "This video wasn't ready after 12 hours, and the server can't be reached.",
            "Sign in with Plex first.",
            "Couldn't reach Plex.",
            "Plex sent a response Sashimi couldn't read.",
            "Plex doesn't support this.",
            "The server's owner doesn't allow downloads from this library.",
            "Downloading from Plex needs a Plex Pass.",
            "This Plex server didn't say whether downloads are allowed.",
            "This title is split over several files, so it can't be downloaded.",
            "This Plex server sends its files from another address, so they can't be downloaded.",
            "This Plex server has no secure connection, and downloads need one.",
            "The server took too long to prepare this video.",
            "The server couldn't prepare this video.",
            "The server didn't send a video.",
            "Server error 500",
            "Plex answered with status 503.",
        ).forEach { sentence ->
            val error = DownloadError.of(sentence)
            assertEquals(sentence, false, error is DownloadError.Said)
            assertEquals(sentence, error.words.english())
            assertEquals("the code reads back", sentence, DownloadError.of(error.stored).words.english())
        }
        assertEquals("what a server said", DownloadError.of("what a server said").words.english())
    }

    @Test
    fun `qualities and bulk choices`() {
        assertEquals(
            listOf("Original", "High (1080p)", "Medium (720p)", "Low (480p)"),
            DownloadQuality.entries.map { context.getString(it.nameRes) },
        )
        // The label states the total the encode asks for.
        assertEquals(
            listOf("Largest file size", "Up to 20 Mbps", "Up to 8 Mbps", "Up to 4 Mbps"),
            DownloadQuality.entries.map { context.getString(it.detailRes) },
        )
        assertEquals(
            listOf("Download Season", "Download Unwatched in Season", "Download Unwatched", "Download Series"),
            BulkDownloadAction.entries.map { context.getString(it.labelRes) },
        )
    }

    @Test
    fun `keeping the next episodes, and what was deleted after watching`() {
        assertEquals("Keep Next Episodes Downloaded", keepNextTitle(0).english())
        assertEquals("Keep Next Episodes Downloaded: 3", keepNextTitle(3).english())
        assertEquals("Keeping the next episode downloaded", keepNextConfirmation(1).english())
        assertEquals("Deleted Film after watching", deletedAfterWatching(listOf("Film")).english())
    }
}

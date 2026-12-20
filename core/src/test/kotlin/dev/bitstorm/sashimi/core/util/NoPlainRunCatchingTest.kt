package dev.bitstorm.sashimi.core.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Plain `runCatching { }` also catches CancellationException, so around a suspend
 * call a cancelled coroutine carries on (see [runCatchingCancellable]). Rather than
 * trust every future author to remember, this fails on any plain use in a file that
 * is not on the list below, where the guarded code is synchronous (parsing, prefs,
 * view focus, system services) and nothing can be cancelled.
 */
class NoPlainRunCatchingTest {
    private val synchronousOnly =
        setOf(
            "AndroidStores.kt",
            "TokenStoreOpener.kt",
            "CodecCapabilities.kt",
            "PipController.kt",
            "DownloadFileManager.kt",
            "NetworkMonitor.kt",
            "DownloadedItemEntity.kt",
            "Formatting.kt",
            "SettingsSyncSchema.kt",
            "SettingsSyncLocal.kt",
            "RemoteProtocol.kt",
            "SeerrModels.kt",
            "PlaybackSource.kt",
            "SharedLists.kt",
            "ContinueWatchingMerger.kt",
            "SessionManager.kt",
            "PlayerScreen.kt",
            "PlexBrowser.kt",
            "UpNextScreen.kt",
            "WatchlistV2Screens.kt",
            "SashimiApplication.kt",
            "RunCatchingCancellable.kt",
        )

    @Test
    fun `no plain runCatching around suspend code`() {
        val roots = listOf(File("src/main"), File("../app/src/main"))
        val offenders =
            roots
                .filter { it.exists() }
                .flatMap { root -> root.walkTopDown().filter { it.extension == "kt" && it.name !in synchronousOnly }.toList() }
                .flatMap { f ->
                    f.readLines().mapIndexedNotNull { i, line ->
                        val code = line.substringBefore("//")
                        if (Regex("""\brunCatching\b""").containsMatchIn(code)) "${f.name}:${i + 1}" else null
                    }
                }
        assertTrue("plain runCatching (use runCatchingCancellable): $offenders", offenders.isEmpty())
    }
}

package dev.bitstorm.sashimi.ui.downloads

import dev.bitstorm.sashimi.core.downloads.DownloadFileManager
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.di.ServiceLocator
import java.io.File

/**
 * Resolves Coil image models for downloaded content, preferring locally-cached
 * files (so posters render offline) and falling back to a server URL when
 * online. Mirrors the Swift `OfflineImageHelper` resolution order.
 */
object OfflineImages {
    private val files: DownloadFileManager get() = ServiceLocator.downloadFileManager

    /** Local poster for a downloaded item (series poster wins for episodes), or null. */
    fun localPoster(key: DownloadKey): File? = files.posterFile(listOf(key))

    /** A show's, from any of its downloaded episodes. */
    fun localShowPoster(keys: List<DownloadKey>): File? = files.posterFile(keys)

    /** The item's own landscape art (an episode's still), for the Up Next card; else its backdrop. */
    fun localThumbnail(key: DownloadKey): File? =
        files.localFile(key, DownloadFileManager.POSTER_NAME)
            ?: files.localFile(key, DownloadFileManager.BACKDROP_NAME)

    fun localBackdrop(key: DownloadKey): File? =
        files.localFile(key, DownloadFileManager.BACKDROP_NAME)
            ?: files.localFile(key, DownloadFileManager.POSTER_NAME)

    /**
     * Coil model: the local poster file when present, else the image URL on
     * the server the download came from.
     */
    fun posterModel(
        key: DownloadKey,
        fallbackImageItemId: String = key.itemId,
    ): Any? =
        localPoster(key)
            ?: ServiceLocator.serverClients.forRecord(key.serverId)?.imageURL(fallbackImageItemId, "Primary", 400)
}

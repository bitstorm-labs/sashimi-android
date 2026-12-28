package dev.bitstorm.sashimi.core.downloads

import android.content.Context
import android.os.storage.StorageManager
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * On-disk layout + storage accounting for downloads, ported from the Swift
 * `DownloadFileManager`. Files live under app-private storage so they never
 * touch shared storage and are cleaned up on uninstall. The layout itself
 * (`filesDir/downloads/servers/{serverId}/{itemId}/`, formerly
 * `filesDir/downloads/{itemId}/`) is defined by [DownloadLayout].
 *
 * Writes always go to the current layout. Reads ([localFile], [itemSize]) fall
 * back to the legacy directory, so a download whose move failed still plays.
 */
class DownloadFileManager(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val root: File = File(appContext.filesDir, "downloads")

    /** The current-layout directory for [key], created on demand. */
    fun itemDirectory(key: DownloadKey): File = File(root, DownloadLayout.itemPath(key)).apply { mkdirs() }

    fun videoFile(
        key: DownloadKey,
        fileName: String,
    ): File = File(itemDirectory(key), fileName)

    /** The in-progress partial file a resumable download streams into. */
    fun partialFile(key: DownloadKey): File = File(itemDirectory(key), PARTIAL_NAME)

    /** What [partialFile] is a part of, for a server whose file can change between two tries. */
    private fun partialOriginFile(key: DownloadKey): File = File(itemDirectory(key), PARTIAL_ORIGIN_NAME)

    /** Drops a partial that isn't of [origin], and notes that the next one is. */
    fun keepPartialOnlyOf(
        key: DownloadKey,
        origin: String,
    ) {
        val note = partialOriginFile(key)
        if (note.exists() && note.readText() == origin) return
        partialFile(key).delete()
        note.writeText(origin)
    }

    fun forgetPartialOrigin(key: DownloadKey) {
        partialOriginFile(key).delete()
    }

    /** Whether a finished download's pictures and subtitles are still to be fetched; see [DownloadManager]. */
    fun isLeftOut(key: DownloadKey): Boolean = localFile(key, LEFT_OUT_NAME) != null

    fun setLeftOut(
        key: DownloadKey,
        isLeftOut: Boolean,
    ) {
        if (isLeftOut) File(itemDirectory(key), LEFT_OUT_NAME).createNewFile() else localFile(key, LEFT_OUT_NAME)?.delete()
    }

    /** How often a download's connection failed since it was asked for, also over a restart of the app. */
    fun failures(key: DownloadKey): Int = localFile(key, FAILURES_NAME)?.length()?.toInt() ?: 0

    fun addFailure(key: DownloadKey) = File(itemDirectory(key), FAILURES_NAME).appendText(".")

    fun forgetFailures(key: DownloadKey) {
        localFile(key, FAILURES_NAME)?.delete()
    }

    /** Whether a finished download was watched to its end, to be deleted once its server knows. */
    fun isWatched(key: DownloadKey): Boolean = localFile(key, WATCHED_NAME) != null

    /** Beside [video], which an older version may have left in another directory: a new one would keep it from being moved. */
    fun markWatched(video: File) {
        File(video.parentFile, WATCHED_NAME).createNewFile()
    }

    fun unmarkWatched(key: DownloadKey) {
        localFile(key, WATCHED_NAME)?.delete()
    }

    /**
     * Whether a download was watched to its end, its server doesn't know yet, and somebody has been in it since: its
     * position is theirs, and this is all there is left of that end.
     */
    fun isEndUntold(key: DownloadKey): Boolean = localFile(key, END_UNTOLD_NAME) != null

    /** Beside the video, as for [markWatched]. */
    fun markEndUntold(video: File) {
        File(video.parentFile, END_UNTOLD_NAME).createNewFile()
    }

    fun forgetEndUntold(key: DownloadKey) {
        localFile(key, END_UNTOLD_NAME)?.delete()
    }

    fun imageFile(
        key: DownloadKey,
        fileName: String,
    ): File = File(itemDirectory(key), fileName)

    /**
     * The poster for [keys], one title or a show's episodes: the show's own from whichever of them
     * has it, else any picture of an episode.
     */
    fun posterFile(keys: List<DownloadKey>): File? =
        keys.firstNotNullOfOrNull { localFile(it, SERIES_POSTER_NAME) }
            ?: keys.firstNotNullOfOrNull { localFile(it, POSTER_NAME) }

    /** The per-item `subtitles/` directory (created on demand). */
    fun subtitlesDirectory(key: DownloadKey): File = File(itemDirectory(key), SUBTITLES_DIR).apply { mkdirs() }

    fun subtitleFile(
        key: DownloadKey,
        fileName: String,
    ): File = File(subtitlesDirectory(key), fileName)

    /**
     * An existing file of [key]'s download at [relativePath] (e.g. `video.mp4`,
     * `subtitles/2_eng.vtt`), from the current layout or, failing that, the
     * legacy one. Null when neither has it. Creates nothing.
     */
    fun localFile(
        key: DownloadKey,
        relativePath: String,
    ): File? =
        File(File(root, DownloadLayout.itemPath(key)), relativePath).takeIf { it.exists() }
            ?: legacyItemDirectory(key.itemId)?.let { File(it, relativePath) }?.takeIf { it.exists() }

    private fun legacyItemDirectory(itemId: String): File? = DownloadLayout.legacyItemPath(itemId)?.let { File(root, it) }

    fun deleteItemDirectory(key: DownloadKey) = deleteInsideRoot(DownloadLayout.itemPath(key))

    /**
     * Deletes the legacy `{itemId}/` directory. Only for a caller that knows no
     * remaining row has [itemId]: the directory is not tied to a server.
     */
    fun deleteLegacyItemDirectory(itemId: String) {
        DownloadLayout.legacyItemPath(itemId)?.let(::deleteInsideRoot)
    }

    /** Recursive size of everything downloaded for one item (Swift itemSize). */
    fun itemSize(key: DownloadKey): Long {
        val current = File(root, DownloadLayout.itemPath(key))
        return if (current.exists()) directorySize(current) else legacyItemDirectory(key.itemId)?.let(::directorySize) ?: 0L
    }

    fun totalSize(): Long = directorySize(root)

    /** Names of legacy `{itemId}/` directories still at the top of the root. */
    fun legacyDirectoriesOnDisk(): Set<String> =
        root
            .listFiles()
            ?.filter { it.isDirectory && it.name != DownloadLayout.SERVERS_DIR }
            ?.map { it.name }
            ?.toSet()
            .orEmpty()

    /** Every current-layout item directory, as `servers/{server}/{item}` paths. */
    fun itemPathsOnDisk(): Set<String> {
        val servers = File(root, DownloadLayout.SERVERS_DIR).listFiles()?.filter { it.isDirectory }.orEmpty()
        return servers
            .flatMap { server ->
                server
                    .listFiles()
                    ?.filter { it.isDirectory }
                    ?.map { "${DownloadLayout.SERVERS_DIR}/${server.name}/${it.name}" }
                    .orEmpty()
            }.toSet()
    }

    /**
     * Applies [moves] with a same-volume rename, so a file is never copied or
     * half-written, and returns the ones that succeeded. A move whose target
     * already exists is skipped: nothing is overwritten.
     */
    fun relocate(moves: List<DownloadLayout.Move>): List<DownloadLayout.Move> =
        moves.filter { move ->
            val from = File(root, move.from)
            val to = File(root, move.to)
            if (!from.isDirectory || to.exists()) return@filter false
            to.parentFile?.mkdirs()
            from.renameTo(to)
        }

    /** Deletes a directory at [relativePath] under the root (the orphan sweep). */
    fun deleteRelative(relativePath: String) = deleteInsideRoot(relativePath)

    /**
     * Every directory delete goes through here. Refused unless [relativePath], with
     * links and `..` resolved, is still exactly that place below the root: never
     * the root itself, `servers/`, or anything outside.
     */
    private fun deleteInsideRoot(relativePath: String) {
        if (relativePath.isEmpty() || relativePath == DownloadLayout.SERVERS_DIR) return
        val target = File(root, relativePath)
        val isWhereItSays =
            try {
                val realRoot = root.canonicalFile
                target.canonicalFile == File(realRoot, relativePath) && target.canonicalPath.startsWith(realRoot.path + File.separator)
            } catch (e: IOException) {
                false
            }
        if (isWhereItSays) deleteTree(target)
    }

    /** Unlike `File.deleteRecursively`, removes a link itself and leaves what it points to. */
    private fun deleteTree(file: File) {
        if (!Files.isSymbolicLink(file.toPath())) file.listFiles()?.forEach(::deleteTree)
        file.delete()
    }

    /** Not `walkTopDown`, which can throw when a directory is deleted meanwhile. */
    private fun directorySize(file: File): Long = if (file.isFile) file.length() else file.listFiles()?.sumOf(::directorySize) ?: 0L

    /**
     * Free space available to the app, using the API 26+ allocatable-bytes API
     * (the closest analogue to iOS `volumeAvailableCapacityForImportantUsage`),
     * falling back to raw usable space.
     */
    fun availableDiskSpace(): Long =
        runCatching {
            val storageManager = appContext.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            val uuid = storageManager.getUuidForPath(appContext.filesDir)
            storageManager.getAllocatableBytes(uuid)
        }.getOrElse { appContext.filesDir.usableSpace }

    companion object {
        /**
         * Moves a finished [partial] into place at [target]. False when it
         * couldn't be (disk full, a name clash, a directory in the way); the
         * partial is then deleted, since a retry starts over. Never leaves a
         * half-written [target] behind.
         */
        fun promote(
            partial: File,
            target: File,
        ): Boolean {
            if (target.exists() && !target.delete()) {
                partial.delete()
                return false
            }
            if (partial.renameTo(target)) return true
            val copied = runCatching { partial.copyTo(target, overwrite = true) }.isSuccess && target.length() == partial.length()
            if (!copied) target.delete()
            partial.delete()
            return copied
        }

        /**
         * Writes [target] through a sibling temp file renamed into place, so
         * [target] is either the whole new content or untouched: a write that
         * throws or returns false leaves no half file behind. Returns [write]'s
         * result, false when it threw or the rename failed.
         */
        fun writeAtomically(
            target: File,
            write: (java.io.OutputStream) -> Unit,
        ): Boolean {
            val temp = File(target.parentFile, "${target.name}.tmp")
            val ok =
                runCatching { temp.outputStream().use(write) }.isSuccess &&
                    (!target.exists() || target.delete()) &&
                    temp.renameTo(target)
            if (!ok) temp.delete()
            return ok
        }

        const val PARTIAL_NAME = "video.part"
        const val PARTIAL_ORIGIN_NAME = "video.part.origin"
        private const val LEFT_OUT_NAME = "extras.pending"
        private const val WATCHED_NAME = "watched"
        private const val END_UNTOLD_NAME = "watched.untold"
        private const val FAILURES_NAME = "failures"
        const val POSTER_NAME = "poster.jpg"
        const val BACKDROP_NAME = "backdrop.jpg"
        const val SERIES_POSTER_NAME = "series_poster.jpg"
        const val SUBTITLES_DIR = "subtitles"
    }
}

package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.model.ChapterInfo
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.File
import java.util.concurrent.TimeUnit

/** What there is to do now for a download. */
internal sealed interface DownloadStep {
    /** Fetch the video. */
    class Fetch(
        val videoName: String,
        /** What the server gives, where it isn't what was asked for. */
        val quality: DownloadQuality,
        /** A file, of which the rest can be asked for later. A conversion made while it is sent has to begin again. */
        val canResume: Boolean,
        /** Names the file without saying where it is, so that no part of another is added to. Null when that can't happen. */
        val origin: String? = null,
        val estimatedTotal: suspend () -> Long? = { null },
        val open: suspend (resumeFrom: Long) -> Response,
    ) : DownloadStep

    /** The server isn't ready. Nothing runs meanwhile. */
    class Later(
        val waitMs: Long,
        /** Null when it is only waiting for its turn. */
        val phase: DownloadPhase?,
    ) : DownloadStep
}

internal sealed interface DownloadFailure {
    /** Trouble that passes. [error] is for when it doesn't. */
    class Passing(
        val error: DownloadError,
    ) : DownloadFailure

    /** Asking again changes nothing. */
    class Lasting(
        val error: DownloadError,
    ) : DownloadFailure

    /** What was to be fetched is gone, and there is another way to it. */
    object AskAgain : DownloadFailure
}

/** One download's server: what it is asked for, and what its errors mean. One implementation for each kind of server. */
internal interface DownloadSource {
    /** Throws what [failure] explains. [isCheck] is for one already waiting: only whether it is ready is asked. */
    suspend fun next(
        row: DownloadedItemEntity,
        isCheck: Boolean = false,
    ): DownloadStep

    suspend fun failure(e: Exception): DownloadFailure

    /** For one waiting for a server that doesn't answer: what to say if that has been long enough. */
    fun outOfPatience(key: DownloadKey): DownloadError? = null

    /**
     * Best effort: a download without its pictures plays. True when it was saved or the server has none;
     * false when it is worth asking for again.
     */
    suspend fun savePicture(
        itemId: String,
        type: String,
        maxWidth: Int,
        target: File,
    ): Boolean

    /** Null when the server didn't say. */
    suspend fun chapters(itemId: String): List<ChapterInfo>?

    /**
     * The subtitles there are for the video, each saved where [target] says or in the video itself. Null when the server
     * didn't answer, or [mayFetch], asked before each file, said no.
     */
    suspend fun saveSubtitles(
        row: DownloadedItemEntity,
        videoName: String,
        mayFetch: () -> Boolean,
        target: (fileName: String) -> File,
    ): List<DownloadedSubtitle>?

    /** Those known to be in the video without asking the server. */
    fun knownSubtitles(key: DownloadKey): List<DownloadedSubtitle> = emptyList()
}

/** The clients every source fetches with. */
internal class DownloadHttp {
    val small: OkHttpClient =
        OkHttpClient
            .Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()

    /**
     * The video body itself gets a much longer read timeout. A transcoded
     * download's first byte waits for the server's ffmpeg to start, and a
     * software 4K HEVC encode on a loaded server can take over a minute to get
     * going (and can run slower than the network afterwards), so the 60 s
     * timeout failed downloads that would have completed.
     */
    val video: OkHttpClient = small.newBuilder().readTimeout(VIDEO_READ_TIMEOUT_MINUTES, TimeUnit.MINUTES).build()

    private companion object {
        const val VIDEO_READ_TIMEOUT_MINUTES = 5L
    }
}

/** Poster, backdrop and an episode's series poster (Swift OfflineImageHelper). [mayFetch] is asked before each. */
internal suspend fun DownloadSource.savePictures(
    row: DownloadedItemEntity,
    files: DownloadFileManager,
    mayFetch: () -> Boolean,
) {
    for (poster in posters(row)) {
        if (mayFetch()) savePicture(poster.itemId, "Primary", POSTER_WIDTH, files.imageFile(row.key, poster.name))
    }
    if (mayFetch()) savePicture(row.itemId, "Backdrop", BACKDROP_WIDTH, files.imageFile(row.key, DownloadFileManager.BACKDROP_NAME))
}

/**
 * Those a finished download has no file of. False when one is worth asking for again, or [mayFetch] said no.
 * Each is asked for, so that one that keeps failing doesn't cost the show its poster.
 */
internal suspend fun DownloadSource.saveMissingPosters(
    row: DownloadedItemEntity,
    files: DownloadFileManager,
    mayFetch: () -> Boolean,
): Boolean =
    missingPosters(row, files)
        .map { mayFetch() && savePicture(it.itemId, "Primary", POSTER_WIDTH, files.imageFile(row.key, it.name)) }
        .all { it }

internal class Poster(
    val itemId: String,
    val name: String,
)

internal fun missingPosters(
    row: DownloadedItemEntity,
    files: DownloadFileManager,
): List<Poster> = posters(row).filter { files.localFile(row.key, it.name) == null }

/** The title's own and, for an episode, its show's. */
private fun posters(row: DownloadedItemEntity): List<Poster> =
    listOfNotNull(
        Poster(row.itemId, DownloadFileManager.POSTER_NAME),
        row.seriesId
            ?.takeIf { row.downloadItemType == ItemType.EPISODE }
            ?.let { Poster(it, DownloadFileManager.SERIES_POSTER_NAME) },
    )

private const val POSTER_WIDTH = 400
private const val BACKDROP_WIDTH = 1280

/** As [DownloadSource.chapters], for either server. */
internal suspend fun MediaServerClient.chapters(itemId: String): List<ChapterInfo>? =
    runCatchingCancellable { getItem(itemId) }.getOrNull()?.let { it.chapters.orEmpty() }

/** Thrown for a client that has nothing to be asked with. */
internal class DownloadNotPossible(
    val error: DownloadError,
) : Exception(error.stored)

/** This device couldn't write the file. The server has nothing to do with it. */
internal class DownloadNotWritten(
    cause: java.io.IOException,
) : java.io.IOException(cause.message, cause)

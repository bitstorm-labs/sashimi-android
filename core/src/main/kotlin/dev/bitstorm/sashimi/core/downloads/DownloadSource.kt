package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.model.ItemType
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
        val isPreparing: Boolean,
    ) : DownloadStep
}

internal sealed interface DownloadFailure {
    /** Trouble that passes. [message] is for when it doesn't. */
    class Passing(
        val message: String,
    ) : DownloadFailure

    /** Asking again changes nothing. */
    class Lasting(
        val message: String,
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

    /** Best effort: a download without its pictures plays. */
    suspend fun savePicture(
        itemId: String,
        type: String,
        maxWidth: Int,
        target: File,
    )

    /** The subtitles there are for the video, each saved where [target] says or in the video itself. */
    suspend fun saveSubtitles(
        row: DownloadedItemEntity,
        videoName: String,
        target: (fileName: String) -> File,
    ): List<DownloadedSubtitle>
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

/** Poster, backdrop and an episode's series poster (Swift OfflineImageHelper). */
internal suspend fun DownloadSource.savePictures(
    row: DownloadedItemEntity,
    files: DownloadFileManager,
) {
    val key = row.key
    savePicture(row.itemId, "Primary", POSTER_WIDTH, files.imageFile(key, DownloadFileManager.POSTER_NAME))
    savePicture(row.itemId, "Backdrop", BACKDROP_WIDTH, files.imageFile(key, DownloadFileManager.BACKDROP_NAME))
    if (row.downloadItemType != ItemType.EPISODE) return
    row.seriesId?.let { savePicture(it, "Primary", POSTER_WIDTH, files.imageFile(key, DownloadFileManager.SERIES_POSTER_NAME)) }
}

private const val POSTER_WIDTH = 400
private const val BACKDROP_WIDTH = 1280

/** Thrown for a client that has nothing to be asked with. */
internal class DownloadNotPossible(
    message: String,
) : Exception(message)

/** This device couldn't write the file. The server has nothing to do with it. */
internal class DownloadNotWritten(
    cause: java.io.IOException,
) : java.io.IOException(cause.message, cause)

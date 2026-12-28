package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.model.ChapterInfo
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.playback.SubtitleCodecs
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection

/** Downloads from a Jellyfin server: its file, or a conversion it makes while sending it. */
internal class JellyfinDownloadSource(
    private val client: MediaServerClient,
    private val http: DownloadHttp,
) : DownloadSource {
    override suspend fun next(
        row: DownloadedItemEntity,
        isCheck: Boolean,
    ): DownloadStep {
        val quality = row.downloadQuality
        val spec =
            DownloadUrlBuilder.requestFor(client, row.itemId, quality)
                ?: throw DownloadNotPossible(if (client.isConfigured) DownloadError.Reason.NO_URL else DownloadError.Reason.NOT_SIGNED_IN)
        return DownloadStep.Fetch(
            // Always mp4: the tiers transcode to it, and Original is only admitted
            // for mp4/m4v/mov sources (DeviceMediaCompatibility), never mkv.
            videoName = "video.mp4",
            quality = quality,
            // A live transcode cannot be resumed by byte range: Jellyfin answers
            // a Range request on it with a fresh 200 from byte 0. Say so instead
            // of letting the bar silently jump back, and do not send a Range the
            // server ignores. Originals (a static file) do resume.
            canResume = quality.encode == null,
            estimatedTotal = { estimatedTotal(row, quality) },
        ) { resumeFrom ->
            http.video.newCall(DownloadRequests.get(spec.url, spec.authorization, resumeFrom)).execute()
        }
    }

    private suspend fun estimatedTotal(
        row: DownloadedItemEntity,
        quality: DownloadQuality,
    ): Long? {
        if (quality.encode == null) return null
        val sourceVideoBitrate =
            runCatchingCancellable { client.getPlaybackInfo(row.itemId) }
                .getOrNull()
                ?.mediaSources
                ?.firstOrNull()
                ?.mediaStreams
                ?.firstOrNull { it.type == "Video" }
                ?.bitRate
                ?.toLong()
        return DownloadProgress.estimatedTotalBytes(quality, row.runTimeTicks, sourceVideoBitrate)
    }

    override suspend fun failure(e: Exception): DownloadFailure {
        val error =
            (e as? DownloadNotPossible)?.error
                ?: (e as? JellyfinError)?.downloadError
                ?: e.message?.let(DownloadError::Said)
                ?: DownloadError.Reason.FAILED
        return if (e is IOException) DownloadFailure.Passing(error) else DownloadFailure.Lasting(error)
    }

    override suspend fun savePicture(
        itemId: String,
        type: String,
        maxWidth: Int,
        target: File,
    ): Boolean {
        val connection = client.connection() ?: return false
        return runCatchingCancellable {
            fetch(connection.imageURL(itemId, type, maxWidth), connection.authorization, target, isNoneAnAnswer = true)
        }.getOrDefault(false)
    }

    override suspend fun chapters(itemId: String): List<ChapterInfo>? = client.chapters(itemId)

    /**
     * Fetches every external-deliverable **text** subtitle stream as WebVTT
     * alongside the video (Swift `downloadSubtitles`), storing each under the
     * item's `subtitles/` directory. Image-based tracks (PGS/VOBSUB/DVD) are
     * skipped — they can't be rendered as text and the VTT endpoint can't extract
     * them. Returns the persisted descriptors for the completed row.
     */
    override suspend fun saveSubtitles(
        row: DownloadedItemEntity,
        videoName: String,
        mayFetch: () -> Boolean,
        target: (fileName: String) -> File,
    ): List<DownloadedSubtitle>? {
        val connection = client.connection()?.takeIf { mayFetch() } ?: return null
        val info = runCatchingCancellable { client.getPlaybackInfo(row.itemId) }.getOrNull() ?: return null
        val source = info.mediaSources?.firstOrNull() ?: return emptyList()

        val results = mutableListOf<DownloadedSubtitle>()
        for (stream in source.subtitleStreams) {
            val index = stream.index ?: continue
            if (!SubtitleCodecs.isText(stream.codec)) continue
            val language = stream.language ?: stream.displayTitle ?: "und"
            val url = DownloadUrlBuilder.subtitleUrl(connection.serverUrl, row.itemId, index) ?: continue
            val fileName = DownloadLayout.subtitleFileName(index, language)
            if (!mayFetch()) return null
            val file = target(fileName)
            if (save(url, connection.authorization, file) && file.length() > 0) {
                results.add(
                    DownloadedSubtitle(
                        subtitleIndex = index,
                        language = language,
                        displayTitle = stream.displayTitle ?: language,
                        fileName = fileName,
                    ),
                )
            }
        }
        return results
    }

    private fun save(
        url: String,
        authorization: String,
        target: File,
    ): Boolean = runCatchingCancellable { fetch(url, authorization, target) }.getOrDefault(false)

    private fun fetch(
        url: String,
        authorization: String,
        target: File,
        isNoneAnAnswer: Boolean = false,
    ): Boolean =
        http.small.newCall(DownloadRequests.get(url, authorization)).execute().use { response ->
            // Via a temp file: a transfer cut off mid-way used to leave a
            // truncated poster or subtitle that finalize accepted.
            if (isNoneAnAnswer && response.code == HttpURLConnection.HTTP_NOT_FOUND) {
                true
            } else {
                response.isSuccessful &&
                    response.body.byteStream().use { input -> DownloadFileManager.writeAtomically(target) { input.copyTo(it) } }
            }
        }
}

/** The app has words for these; their messages are English. */
private val JellyfinError.downloadError: DownloadError
    get() =
        when (this) {
            JellyfinError.NotConfigured -> DownloadError.Reason.JELLYFIN_NOT_CONFIGURED
            JellyfinError.InvalidResponse -> DownloadError.Reason.JELLYFIN_INVALID_RESPONSE
            // Signing in isn't part of a download; these two can't reach here, and are named so none is missed.
            JellyfinError.InvalidCredentials, JellyfinError.SignInRefused, JellyfinError.SessionExpired ->
                DownloadError.Reason.JELLYFIN_SESSION_EXPIRED
            JellyfinError.Forbidden -> DownloadError.Reason.JELLYFIN_FORBIDDEN
            JellyfinError.DecodingError -> DownloadError.Reason.JELLYFIN_DECODING
            is JellyfinError.HttpError -> DownloadError.JellyfinStatus(statusCode)
            is JellyfinError.NetworkError -> DownloadError.Reason.JELLYFIN_NETWORK
        }

package dev.bitstorm.sashimi.core.downloads

import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.server.MediaServerClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/** Where a download fetches from, and the `Authorization` header value it authenticates with. */
data class DownloadRequestSpec(
    val url: String,
    val authorization: String,
)

/**
 * Builds the downloads engine's HTTP requests. Pure, so what goes on the wire
 * (the auth header above all) is unit-testable.
 */
object DownloadRequests {
    /**
     * A GET of [url] authenticated with the client's `Authorization:
     * MediaBrowser ...` value, optionally resuming from [resumeFrom] bytes.
     *
     * Not `X-Emby-Token`: a server with legacy authorization off answers that
     * with 401 wherever auth is required, which is every Original download.
     */
    fun get(
        url: String,
        authorization: String,
        resumeFrom: Long = 0,
    ): Request =
        Request
            .Builder()
            .url(url)
            .header(JellyfinClient.AUTHORIZATION_HEADER, authorization)
            .apply { if (resumeFrom > 0) header("Range", "bytes=$resumeFrom-") }
            .build()
}

/** What a non-2xx answer to a download request means. Pure, so each case is testable. */
object DownloadResponses {
    enum class Failure {
        /** 416 for a partial that already holds the whole file: finish it. */
        ALREADY_COMPLETE,

        /** 416 for a partial that does not match the file: drop it and start over. */
        BAD_RANGE,

        /** 401: the session was revoked; the user must reconnect the server. */
        SIGNED_OUT,

        /** 403: signed in, but this user may not download (a server permission). */
        FORBIDDEN,
        OTHER,
    }

    /**
     * [contentRange] is the 416's `Content-Range`, which ends in the file's
     * length after a slash, and
     * [resumedFrom] the partial's size the request asked to resume from.
     * Without a length to compare, a non-empty partial is taken as whole: a
     * static file only answers 416 when the range starts at or past its end.
     */
    fun failure(
        code: Int,
        contentRange: String?,
        resumedFrom: Long,
    ): Failure =
        when {
            code == 401 -> Failure.SIGNED_OUT
            code == 403 -> Failure.FORBIDDEN
            code == 416 && resumedFrom > 0 -> {
                val length = contentRange?.substringAfterLast('/', "")?.trim()?.toLongOrNull()
                if (length == null || length == resumedFrom) Failure.ALREADY_COMPLETE else Failure.BAD_RANGE
            }
            else -> Failure.OTHER
        }
}

/**
 * Builds the download stream URL for a given quality, ported from the Swift
 * `DownloadURLBuilder`. Pure (server base + ids in, URL out) so the
 * quality→param mapping is unit-testable without a client.
 *
 * - [DownloadQuality.ORIGINAL] → `/Items/{id}/Download` (raw file, no params).
 * - transcoded tiers → `/Videos/{id}/stream.mp4` with a fixed h264/aac/mp4
 *   target and the tier's video bitrate, audio bitrate, frame size and channel
 *   count (see [DownloadQuality.TranscodeTarget]).
 *
 * The access token is NOT in the URL: it rides in the `Authorization` header
 * of the request (see [DownloadRequests]).
 */
object DownloadUrlBuilder {
    /**
     * The request for [itemId] against whatever server [client] is bound to:
     * its URL, its token, its device id. Null when the client has no
     * server or token.
     */
    fun requestFor(
        client: MediaServerClient,
        itemId: String,
        quality: DownloadQuality,
    ): DownloadRequestSpec? {
        val connection = client.connection() ?: return null
        val url = downloadUrl(connection.serverUrl, itemId, connection.deviceId, quality) ?: return null
        return DownloadRequestSpec(url, connection.authorization)
    }

    fun downloadUrl(
        serverUrl: String,
        itemId: String,
        deviceId: String,
        quality: DownloadQuality,
    ): String? {
        val encode = quality.encode
        return if (encode == null) {
            originalUrl(serverUrl, itemId)
        } else {
            transcodedUrl(serverUrl, itemId, deviceId, encode)
        }
    }

    /**
     * External WebVTT subtitle stream URL for a given subtitle stream index,
     * ported from the Swift `DownloadURLBuilder.subtitleURL` (note the itemId
     * appears twice in the path). Authenticated like the video download, by
     * header.
     */
    fun subtitleUrl(
        serverUrl: String,
        itemId: String,
        subtitleIndex: Int,
    ): String? {
        val base = serverUrl.trimEnd('/').toHttpUrlOrNull() ?: return null
        return base
            .newBuilder()
            .addPathSegments("Videos/$itemId/$itemId/Subtitles/$subtitleIndex/Stream.vtt")
            .build()
            .toString()
    }

    private fun originalUrl(
        serverUrl: String,
        itemId: String,
    ): String? {
        val base = serverUrl.trimEnd('/').toHttpUrlOrNull() ?: return null
        return base
            .newBuilder()
            .addPathSegments("Items/$itemId/Download")
            .build()
            .toString()
    }

    /**
     * Every encoder input is spelled out with the progressive endpoint's own
     * parameter names (Jellyfin `VideosController.GetVideoStream`):
     * VideoBitRate/AudioBitRate set the encode, MaxWidth/MaxHeight the frame,
     * AudioChannels/MaxAudioChannels the downmix.
     *
     * `MaxStreamingBitrate` is NOT one of them. It belongs to PlaybackInfo
     * negotiation; this endpoint ignores it. Sending only that left the server
     * with no video bitrate, so it either encoded at about 1 kbps (h264_qsv with
     * `-b:v 0`) or stream-copied the full-size video, whatever tier was picked.
     */
    private fun transcodedUrl(
        serverUrl: String,
        itemId: String,
        deviceId: String,
        encode: DownloadQuality.TranscodeTarget,
    ): String? {
        val base = serverUrl.trimEnd('/').toHttpUrlOrNull() ?: return null
        return base
            .newBuilder()
            .addPathSegments("Videos/$itemId/stream.mp4")
            .addQueryParameter("MediaSourceId", itemId)
            .addQueryParameter("VideoCodec", "h264")
            .addQueryParameter("AudioCodec", "aac")
            .addQueryParameter("Container", "mp4")
            .addQueryParameter("VideoBitRate", encode.videoBitrate.toString())
            .addQueryParameter("AudioBitRate", encode.audioBitrate.toString())
            .addQueryParameter("MaxWidth", encode.maxWidth.toString())
            .addQueryParameter("MaxHeight", encode.maxHeight.toString())
            .addQueryParameter("AudioChannels", encode.audioChannels.toString())
            .addQueryParameter("MaxAudioChannels", encode.audioChannels.toString())
            .addQueryParameter("DeviceId", deviceId)
            .build()
            .toString()
    }
}

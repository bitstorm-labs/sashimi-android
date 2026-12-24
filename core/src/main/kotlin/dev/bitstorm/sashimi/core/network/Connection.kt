package dev.bitstorm.sashimi.core.network

import okhttp3.HttpUrl

/**
 * Where a client's requests go and as whom, at one moment, for requests made
 * outside it: the downloads engine's own, and Coil's of the trickplay sheets. Taken
 * together, because the client may be moved to another entry at any time, and a token
 * stays with its own address.
 */
class Connection internal constructor(
    private val server: HttpUrl,
    /**
     * The `Authorization` header value. Send it under [JellyfinClient.AUTHORIZATION_HEADER].
     *
     * This is the one form every endpoint accepts. The legacy `X-Emby-Token`
     * header is refused with 401 by a server whose legacy authorization is
     * off, on every endpoint that needs auth (`/Items/{id}/Download`,
     * `/Videos/{id}/Trickplay/...`).
     */
    val authorization: String,
    val deviceId: String,
) {
    val serverUrl: String get() = server.toString().trimEnd('/')

    /** See [JellyfinClient.imageURL]. */
    fun imageURL(
        itemId: String,
        imageType: String,
        maxWidth: Int,
    ): String = server.imageURL(itemId, imageType, maxWidth, tag = null)

    /**
     * One trickplay tile sheet (a JPEG grid of scrub thumbnails). Unlike the
     * artwork endpoints this one requires auth, and the token is deliberately
     * NOT in the URL: callers send [authorization] (Coil supports request
     * headers), keeping it out of image-cache keys.
     */
    fun trickplayTileURL(
        itemId: String,
        width: Int,
        sheetIndex: Int,
        mediaSourceId: String?,
    ): String =
        server
            .newBuilder()
            .addPathSegments("Videos/$itemId/Trickplay/$width/$sheetIndex.jpg")
            .apply { mediaSourceId?.let { addQueryParameter("MediaSourceId", it) } }
            .build()
            .toString()
}

internal fun HttpUrl.imageURL(
    itemId: String,
    imageType: String,
    maxWidth: Int,
    tag: String?,
): String =
    newBuilder()
        .addPathSegments("Items/$itemId/Images/$imageType")
        .addQueryParameter("maxWidth", "$maxWidth")
        .apply { if (!tag.isNullOrEmpty()) addQueryParameter("tag", tag) }
        .build()
        .toString()

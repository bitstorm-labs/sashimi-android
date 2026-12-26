package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.ItemImages
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Pictures, sized by the server. Plex wants the token for them too, and it is not in these
 * addresses, which end up as keys in the image cache: [PlexImageAuthInterceptor] adds it.
 */
internal object PlexArtwork {
    fun url(
        base: String,
        itemId: String,
        imageType: String,
        maxWidth: Int,
        tag: String?,
    ): String? {
        // Somebody's picture has its whole address for a tag, wherever the screen puts it.
        externalUrl(tag)?.let { return it }
        val (kind, height) =
            when (imageType) {
                ItemImages.PRIMARY -> "thumb" to maxWidth * 3 / 2
                ItemImages.BACKDROP, ItemImages.THUMB, ItemImages.BANNER -> "art" to maxWidth * 9 / 16
                ItemImages.LOGO -> "clearLogo" to maxWidth / 2
                else -> return null
            }
        val picture = "/library/metadata/$itemId/$kind" + if (tag.isNullOrEmpty()) "" else "/$tag"
        return PlexHttp
            .url(
                base,
                "/photo/:/transcode",
                listOf("width" to "$maxWidth", "height" to "$height", "minSize" to "1", "upscale" to "1", "url" to picture),
            )?.toString()
    }

    /** Plex has no pictures of people under an id of its own; the cast comes with whole plex.tv addresses. */
    fun externalUrl(tag: String?): String? = tag?.takeIf { it.toHttpUrlOrNull() != null }
}

/** Where a Plex server is and what it is asked with, for requests made outside its client. */
class PlexCredential internal constructor(
    internal val origin: HttpUrl,
    internal val token: String,
)

/**
 * Gives the image loader's requests the token of the Plex server they go to, and no others.
 *
 * Add it with `addNetworkInterceptor`: it then sees every hop of a redirect, and one that leads
 * to another host goes without. As an ordinary interceptor it would see only the first, and
 * OkHttp would take the header along.
 */
class PlexImageAuthInterceptor(
    private val servers: () -> List<PlexCredential>,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val token = servers().firstOrNull { PlexHttp.sameOrigin(it.origin, request.url) }?.token
        return chain.proceed(if (token == null) request else request.newBuilder().header(PlexHttp.TOKEN, token).build())
    }
}

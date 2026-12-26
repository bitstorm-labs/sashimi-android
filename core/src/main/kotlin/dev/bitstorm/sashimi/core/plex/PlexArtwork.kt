package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.ItemImages
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.security.MessageDigest

/**
 * Pictures, sized by the server. Plex wants the token for them too, and it is not in these
 * addresses, which end up as keys in the image cache: [PlexImageAuthInterceptor] adds it.
 */
internal object PlexArtwork {
    private const val SIZED = "/photo/:/transcode"
    private val SIZED_QUERY = setOf("width", "height", "minSize", "upscale", "url")
    private val ID = Regex("[A-Za-z0-9]+")
    private val TAG = Regex("[A-Za-z0-9_-]+")

    /** All the server is ever asked to size: a title's own picture. It would fetch any address it is given. */
    private val PICTURE = Regex("/library/metadata/[A-Za-z0-9]+/(thumb|art|clearLogo)(/[A-Za-z0-9_-]+)?")
    private val SCRUBBING = Regex("/library/parts/[A-Za-z0-9]+/indexes/sd/[0-9]+")

    /**
     * Whose picture address it is. Two people can have the same server saved, each with a token
     * of their own, and the address is all the image loader has. What follows a `#` is never
     * sent; and it is a digest, since addresses end up in logs.
     */
    fun mark(accountUuid: String): String =
        MessageDigest
            .getInstance("SHA-256")
            .digest(accountUuid.encodeToByteArray())
            .take(4)
            .joinToString("") { "%02x".format(it) }

    fun url(
        base: String,
        itemId: String,
        imageType: String,
        maxWidth: Int,
        tag: String?,
        mark: String,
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
        if (!ID.matches(itemId)) return null
        val version = tag?.takeIf(TAG::matches)?.let { "/$it" }.orEmpty()
        return PlexHttp
            .url(
                base,
                SIZED,
                listOf(
                    "width" to "$maxWidth",
                    "height" to "$height",
                    "minSize" to "1",
                    "upscale" to "1",
                    "url" to "/library/metadata/$itemId/$kind$version",
                ),
            )?.let { "$it#$mark" }
    }

    fun scrubbingUrl(
        base: String,
        partId: String,
        momentMs: Long,
        mark: String,
    ): String? = if (ID.matches(partId)) PlexHttp.url(base, "/library/parts/$partId/indexes/sd/$momentMs")?.let { "$it#$mark" } else null

    /**
     * Plex has no pictures of people under an id of its own; the cast comes with whole
     * addresses, all of them on plex.tv. The server names them, and it may be somebody else's,
     * so one anywhere else is no picture.
     */
    fun externalUrl(tag: String?): String? {
        val url = tag?.toHttpUrlOrNull() ?: return null
        val isPlexTv = url.host == "plex.tv" || url.host.endsWith(".plex.tv")
        return tag.takeIf { isPlexTv && url.isHttps && url.port == HTTPS_PORT && url.username.isEmpty() && url.password.isEmpty() }
    }

    /**
     * Whether [url] is a picture's as [url] and [scrubbingUrl] make them for the server at
     * [origin], to the letter: a path written another way isn't one, nor one that asks the
     * server to size anything but its own picture.
     */
    fun isPicture(
        url: HttpUrl,
        origin: HttpUrl,
    ): Boolean {
        if (!PlexHttp.sameOrigin(url, origin)) return false
        val base = origin.encodedPath.trimEnd('/')
        if (!url.encodedPath.startsWith("$base/")) return false
        val path = url.encodedPath.removePrefix(base)
        if (url.encodedQuery == null) return SCRUBBING.matches(path)
        val isOurQuery = url.querySize == SIZED_QUERY.size && url.queryParameterNames == SIZED_QUERY
        return path == SIZED && isOurQuery && PICTURE.matches(url.queryParameter("url").orEmpty())
    }

    private const val HTTPS_PORT = 443
}

/** Where a Plex server is and what it is asked with, for requests made outside its client. */
class PlexCredential internal constructor(
    internal val origin: HttpUrl,
    internal val token: String,
    /** At the end of this account's picture addresses, after a `#`: see [PlexArtwork.mark]. */
    internal val mark: String,
)

/**
 * Gives the image loader's requests for a Plex server's own pictures that server's token, and
 * no other request.
 *
 * Plex changes things on a plain GET, so being on the server isn't enough: the address has to
 * be one [PlexClient.imageURL] or [PlexClient.trickplayTileURL] makes, and has to have been so
 * from the start, not after a redirect from somewhere else.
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
        val asked = chain.call().request()
        val server =
            servers().firstOrNull {
                request.method == "GET" &&
                    asked.url.fragment == it.mark &&
                    PlexHttp.isSendable(it.token) &&
                    PlexArtwork.isPicture(request.url, it.origin) &&
                    PlexArtwork.isPicture(asked.url, it.origin)
            }
        return chain.proceed(if (server == null) request else request.newBuilder().header(PlexHttp.TOKEN, server.token).build())
    }
}

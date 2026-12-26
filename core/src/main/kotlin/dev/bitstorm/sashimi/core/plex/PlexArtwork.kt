package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.ItemImages
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.InterruptedIOException
import java.security.MessageDigest

/**
 * Pictures, sized by the server. Plex wants the token for them too, and it is not in these
 * addresses, which end up as keys in the image cache: [PlexImageAuthInterceptor] adds it.
 */
internal object PlexArtwork {
    /** After the `#` of an address a Plex server gave for a picture elsewhere: no account's [mark]. */
    const val ELSEWHERE = "elsewhere"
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
        isServer: (host: String) -> Boolean,
    ): String? {
        // Somebody's picture has its whole address for a tag, wherever the screen puts it.
        externalUrl(tag, isServer)?.let { return it }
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
     * Plex has no pictures of people under an id of its own; the cast comes with whole addresses, on plex.tv or
     * wherever the server found them. The server names them, and it may be somebody else's: only one on the
     * internet is taken, not one at home nor on a server saved here ([isServer]). It ends in [ELSEWHERE] and
     * not in an account's [mark], so it is never asked for with a sign-in.
     */
    fun externalUrl(
        tag: String?,
        isServer: (host: String) -> Boolean,
    ): String? {
        val url = tag?.toHttpUrlOrNull() ?: return null
        return if (isElsewhere(url, isServer)) tag.substringBefore('#') + "#$ELSEWHERE" else null
    }

    /**
     * Whether [url] is somewhere on the internet and not on a saved server.
     * No DNS check: it is https, so a machine at home would need a valid certificate for that name.
     */
    fun isElsewhere(
        url: HttpUrl,
        isServer: (host: String) -> Boolean,
    ): Boolean {
        val host = url.host.trimEnd('.')
        val isPlain = url.username.isEmpty() && url.password.isEmpty()
        return url.isHttps && isPlain && PlexAddress.isPublic(host) && !isServer(host)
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
}

/** Where a Plex server is and what it is asked with, for requests made outside its client. */
class PlexCredential internal constructor(
    internal val server: PlexServer,
    /** At the end of this account's picture addresses, after a `#`: see [PlexArtwork.mark]. */
    internal val mark: String,
) {
    /** The address of the server that [url] is a picture's at, now or before it moved; null for any other. */
    internal fun addressOf(url: HttpUrl): String? = if (url.fragment != mark) null else server.addresses.firstOrNull { isPicture(url, it) }

    internal fun isPicture(
        url: HttpUrl,
        address: String,
    ): Boolean = address.toHttpUrlOrNull()?.let { PlexArtwork.isPicture(url, it) } == true
}

/**
 * Lets an image loader have a Plex server's own pictures: from where the server is now, and with its token. And one
 * the server names elsewhere on the internet ends as no picture when a redirect leads it home, or to a server saved
 * here. Other pictures, a Jellyfin server's among them, are left as they are.
 */
fun OkHttpClient.Builder.addPlexPictures(
    isSavedServer: (host: String) -> Boolean = { false },
    servers: () -> List<PlexCredential>,
): OkHttpClient.Builder =
    addInterceptor(PlexPictureAddressInterceptor(servers))
        .addNetworkInterceptor(PlexImageAuthInterceptor(servers))
        .addNetworkInterceptor(PictureRedirectInterceptor { host -> isSavedServer(host) || servers().any { it.server.isAt(host) } })

/**
 * A redirect of a picture marked [PlexArtwork.ELSEWHERE] has to stay [PlexArtwork.isElsewhere], at every step. One
 * that doesn't is answered without its address, so OkHttp can't follow it: nothing is sent there.
 */
internal class PictureRedirectInterceptor(
    private val isServer: (host: String) -> Boolean,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        val asked = chain.call().request().url
        if (asked.fragment != PlexArtwork.ELSEWHERE) return response
        val leadsTo = response.header(LOCATION)?.let { response.request.url.resolve(it) } ?: return response
        return if (PlexArtwork.isElsewhere(leadsTo, isServer)) response else response.newBuilder().removeHeader(LOCATION).build()
    }

    private companion object {
        const val LOCATION = "Location"
    }
}

/**
 * A page made before the server moved has pictures at the old address: they are asked for at the
 * one in use. Waits, as any request does, until that one is known to be the server's.
 */
internal class PlexPictureAddressInterceptor(
    private val servers: () -> List<PlexCredential>,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.method != "GET") return chain.proceed(request)
        val (server, made) =
            servers().firstNotNullOfOrNull { held -> held.addressOf(request.url)?.let { held.server to it } }
                ?: return chain.proceed(request)
        val address = awaitBlocking { server.address() }
        if (address == made) return chain.proceed(request)
        val path =
            request.url
                .toString()
                .substringBefore('#')
                .drop(
                    made
                        .toHttpUrl()
                        .toString()
                        .trimEnd('/')
                        .length,
                )
        val url = PlexHttp.url(address, path) ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().url(url).build())
    }
}

/**
 * Gives the image loader's requests for a Plex server's own pictures that server's token, and
 * no other request.
 *
 * Plex changes things on a plain GET, so being on the server isn't enough: the address has to
 * be one [PlexClient.imageURL] or [PlexClient.trickplayTileURL] makes, and has to have been so
 * from the start, not after a redirect from somewhere else.
 *
 * As a network interceptor it sees every hop of a redirect, and one that leads to another host
 * goes without. As an ordinary one it would see only the first, and OkHttp would take the
 * header along.
 */
internal class PlexImageAuthInterceptor(
    private val servers: () -> List<PlexCredential>,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val asked = chain.call().request()
        val server =
            servers()
                .firstOrNull { held ->
                    val address = held.server.baseUrl
                    request.method == "GET" &&
                        held.addressOf(asked.url) != null &&
                        held.isPicture(request.url, address) &&
                        held.server.isKnown(address)
                }?.server
        val token = server?.token?.takeIf(PlexHttp::isSendable) ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header(PlexHttp.TOKEN, token).build())
    }
}

/** For the threads of OkHttp and the player, which wait for their answers. Their being stopped is an [IOException] there. */
internal fun <T> awaitBlocking(work: suspend () -> T): T =
    try {
        runBlocking { work() }
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException()
    }

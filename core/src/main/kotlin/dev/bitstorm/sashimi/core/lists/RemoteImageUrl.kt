package dev.bitstorm.sashimi.core.lists

import dev.bitstorm.sashimi.core.plex.PlexAddress
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Pictures the Lists plugin points at (TMDB posters, Plex thumbnails) are
 * fetched straight from the URL it sends. Only an https URL with a host on the
 * internet and no user info is fetched: plain http would go in the clear, and
 * nothing here is for an address on the phone's own network. The image loader
 * holds its redirects to the same. What follows a `#` is left off: with
 * it the app marks the pictures of a server that takes its sign-in.
 */
object RemoteImageUrl {
    fun sanitized(url: String?): String? {
        val text = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (text.any { it.isWhitespace() || it.isISOControl() }) return null
        val parsed = text.toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps || !PlexAddress.isPublic(parsed.host.trimEnd('.'))) return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        return text.substringBefore('#')
    }
}

/** Decodes a picture URL through [RemoteImageUrl.sanitized]; an unsafe one reads as none. */
object RemoteImageUrlSerializer : KSerializer<String?> {
    private val delegate = String.serializer().nullable

    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun deserialize(decoder: Decoder): String? = RemoteImageUrl.sanitized(delegate.deserialize(decoder))

    override fun serialize(
        encoder: Encoder,
        value: String?,
    ) = delegate.serialize(encoder, value)
}

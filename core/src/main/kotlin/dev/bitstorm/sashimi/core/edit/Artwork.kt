package dev.bitstorm.sashimi.core.edit

import dev.bitstorm.sashimi.core.model.ItemImages
import dev.bitstorm.sashimi.core.model.ItemType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale

/** The pictures of a title an administrator can choose. [wire] is Jellyfin's name for the kind. */
enum class ArtworkKind(
    val wire: String,
    val label: String,
    /** Width by height, as most of them are. */
    val aspect: Float,
) {
    POSTER(ItemImages.PRIMARY, "Poster", 2f / 3),
    STILL(ItemImages.PRIMARY, "Picture", 16f / 9),
    BACKDROP(ItemImages.BACKDROP, "Backdrop", 16f / 9),
    LOGO(ItemImages.LOGO, "Logo", 2.6f),
    THUMB(ItemImages.THUMB, "Thumbnail", 16f / 9),
    BANNER(ItemImages.BANNER, "Banner", 5.4f),
    ;

    /** A title can have several of these; of the others a new one takes the old one's place. */
    val isAdded get() = this == BACKDROP

    companion object {
        fun of(type: ItemType): List<ArtworkKind> =
            when (type) {
                ItemType.EPISODE -> listOf(STILL)
                ItemType.VIDEO -> listOf(STILL, BACKDROP)
                ItemType.SEASON -> listOf(POSTER, BACKDROP, THUMB, BANNER)
                else -> listOf(POSTER, BACKDROP, LOGO, THUMB, BANNER)
            }
    }
}

/** A picture a title has: one entry of `GET /Items/{id}/Images`. */
@Serializable
data class ItemArtwork(
    @SerialName("ImageType") val type: String,
    /** Its place among several of a kind. */
    @SerialName("ImageIndex") val index: Int? = null,
    @SerialName("ImageTag") val tag: String? = null,
)

/** A picture from one of the server's providers. */
@Serializable
data class OfferedArtwork(
    @SerialName("Url") val url: String? = null,
    @SerialName("ThumbnailUrl") val thumbnailUrl: String? = null,
    @SerialName("ProviderName") val provider: String? = null,
    @SerialName("Width") val width: Int? = null,
    @SerialName("Height") val height: Int? = null,
    @SerialName("Language") val language: String? = null,
) {
    /** "TheMovieDb · 2000 × 3000 · English", of what is known. */
    val details: String
        get() =
            listOfNotNull(
                provider,
                if (width != null && height != null) "$width × $height" else null,
                language?.takeIf { it.isNotBlank() }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH) },
            ).joinToString(" · ")
}

@Serializable
internal data class OfferedArtworkPage(
    @SerialName("Images") val images: List<OfferedArtwork>? = null,
)

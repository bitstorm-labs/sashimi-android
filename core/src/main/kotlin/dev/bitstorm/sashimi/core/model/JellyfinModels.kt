package dev.bitstorm.sashimi.core.model

import dev.bitstorm.sashimi.core.time.Ticks
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

// Port of Shared/Models/JellyfinModels.swift. Jellyfin returns PascalCase JSON;
// every field is mapped with @SerialName. The Json instance in :core is
// configured with ignoreUnknownKeys = true so partial Field lists decode.

/**
 * Cleans up YouTube channel titles by removing the common " - Videos" suffix
 * that Pinchflat appends. Case-insensitive and tolerant of surrounding spaces
 * (e.g. "Foo - Videos", "Foo - videos", "Foo -videos "). Ported from the Swift
 * `String.cleanedYouTubeTitle` extension.
 */
private val youTubeVideosSuffix = Regex("""\s*-\s*videos\s*$""", RegexOption.IGNORE_CASE)

fun String.cleanedYouTubeTitle(): String = youTubeVideosSuffix.replace(this, "")

@Serializable
data class AuthenticationResult(
    @SerialName("User") val user: UserDto,
    @SerialName("AccessToken") val accessToken: String,
    @SerialName("ServerId") val serverId: String? = null,
)

@Serializable
data class UserDto(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String,
    @SerialName("ServerId") val serverId: String? = null,
    @SerialName("PrimaryImageTag") val primaryImageTag: String? = null,
)

@Serializable
data class MediaUrl(
    @SerialName("Name") val name: String? = null,
    @SerialName("Url") val url: String? = null,
)

/**
 * Media item type. Unknown raw values decode to [UNKNOWN] rather than throwing —
 * mirrors the Swift custom `init(from:)` that defaults to `.unknown`. A custom
 * serializer (rather than @Serializable enum) is required because the default
 * enum serializer throws on unrecognized wire values.
 */
@Serializable(with = ItemTypeSerializer::class)
enum class ItemType(
    val wireName: String,
) {
    MOVIE("Movie"),
    SERIES("Series"),
    SEASON("Season"),
    EPISODE("Episode"),
    VIDEO("Video"),
    BOX_SET("BoxSet"),
    FOLDER("Folder"),
    COLLECTION_FOLDER("CollectionFolder"),
    PLAYLIST("Playlist"),
    UNKNOWN("Unknown"),
    ;

    companion object {
        fun fromWire(value: String): ItemType = entries.firstOrNull { it.wireName == value } ?: UNKNOWN
    }
}

object ItemTypeSerializer : KSerializer<ItemType> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("ItemType", PrimitiveKind.STRING)

    override fun deserialize(decoder: Decoder): ItemType = ItemType.fromWire(decoder.decodeString())

    override fun serialize(
        encoder: Encoder,
        value: ItemType,
    ) = encoder.encodeString(value.wireName)
}

@Serializable
data class UserItemDataDto(
    @SerialName("PlaybackPositionTicks") val playbackPositionTicks: Long? = null,
    @SerialName("PlayCount") val playCount: Int? = null,
    @SerialName("IsFavorite") val isFavorite: Boolean? = null,
    @SerialName("Played") val played: Boolean? = null,
    @SerialName("LastPlayedDate") val lastPlayedDate: String? = null,
    @SerialName("UnplayedItemCount") val unplayedItemCount: Int? = null,
)

@Serializable
data class MediaStream(
    @SerialName("Type") val type: String? = null,
    @SerialName("Codec") val codec: String? = null,
    @SerialName("Language") val language: String? = null,
    @SerialName("DisplayTitle") val displayTitle: String? = null,
    @SerialName("Title") val title: String? = null,
    @SerialName("Height") val height: Int? = null,
    @SerialName("Width") val width: Int? = null,
    @SerialName("Channels") val channels: Int? = null,
    @SerialName("Index") val index: Int? = null,
    @SerialName("IsDefault") val isDefault: Boolean? = null,
    @SerialName("IsExternal") val isExternal: Boolean? = null,
    @SerialName("VideoRangeType") val videoRangeType: String? = null,
    /** "SDR" / "HDR" (the coarse range; [videoRangeType] carries the flavour). */
    @SerialName("VideoRange") val videoRange: String? = null,
    @SerialName("BitDepth") val bitDepth: Int? = null,
    @SerialName("BitRate") val bitRate: Int? = null,
    @SerialName("RealFrameRate") val realFrameRate: Float? = null,
    @SerialName("AverageFrameRate") val averageFrameRate: Float? = null,
    /** "Dolby Digital Plus + Dolby Atmos": what the server makes of the track. */
    @SerialName("Profile") val profile: String? = null,
)

@Serializable
data class PersonInfo(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String,
    @SerialName("Role") val role: String? = null,
    @SerialName("Type") val type: String? = null,
    @SerialName("PrimaryImageTag") val primaryImageTag: String? = null,
)

@Serializable
data class ChapterInfo(
    @SerialName("StartPositionTicks") val startPositionTicks: Long,
    @SerialName("Name") val name: String? = null,
    @SerialName("ImageTag") val imageTag: String? = null,
) {
    val startSeconds: Double
        get() = startPositionTicks / Ticks.PER_SECOND.toDouble()
}

/**
 * One trickplay resolution for one media source: [width]x[height] thumbnails
 * packed row-major into [tileWidth]x[tileHeight] JPEG sheets, one thumbnail
 * every [interval] ms. See core.trickplay.TrickplayMath.
 */
@Serializable
data class TrickplayInfo(
    @SerialName("Width") val width: Int = 0,
    @SerialName("Height") val height: Int = 0,
    @SerialName("TileWidth") val tileWidth: Int = 0,
    @SerialName("TileHeight") val tileHeight: Int = 0,
    @SerialName("ThumbnailCount") val thumbnailCount: Int = 0,
    @SerialName("Interval") val interval: Int = 0,
    @SerialName("Bandwidth") val bandwidth: Int = 0,
)

@Serializable
data class Studio(
    @SerialName("Name") val name: String = "",
)

@Serializable
data class BaseItemDto(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String = "",
    @SerialName("Type") val type: ItemType? = null,
    // Only with Fields=SortName: the server's sort key ("matrix" for "The Matrix").
    @SerialName("SortName") val sortName: String? = null,
    @SerialName("SeriesName") val seriesName: String? = null,
    @SerialName("SeriesId") val seriesId: String? = null,
    @SerialName("SeasonId") val seasonId: String? = null,
    @SerialName("ParentId") val parentId: String? = null,
    @SerialName("IndexNumber") val indexNumber: Int? = null,
    @SerialName("ParentIndexNumber") val parentIndexNumber: Int? = null,
    // Only on /Playlists/{id}/Items: this entry's id within the list (remove/move take it).
    @SerialName("PlaylistItemId") val playlistItemId: String? = null,
    @SerialName("Overview") val overview: String? = null,
    @SerialName("RunTimeTicks") val runTimeTicks: Long? = null,
    @SerialName("UserData") val userData: UserItemDataDto? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String>? = null,
    @SerialName("BackdropImageTags") val backdropImageTags: List<String>? = null,
    @SerialName("ParentBackdropImageTags") val parentBackdropImageTags: List<String>? = null,
    // Image tags change when the server's picture changes; they go on image URLs
    // (tag=) so the URL-keyed image cache can't keep serving a replaced picture.
    @SerialName("SeriesPrimaryImageTag") val seriesPrimaryImageTag: String? = null,
    @SerialName("ParentLogoImageTag") val parentLogoImageTag: String? = null,
    @SerialName("PrimaryImageAspectRatio") val primaryImageAspectRatio: Double? = null,
    @SerialName("MediaType") val mediaType: String? = null,
    @SerialName("ProductionYear") val productionYear: Int? = null,
    // Only with Fields=ProviderIds (search, getItem): "Tmdb" matches a Seerr title.
    @SerialName("ProviderIds") val providerIds: Map<String, String>? = null,
    @SerialName("CommunityRating") val communityRating: Double? = null,
    @SerialName("OfficialRating") val officialRating: String? = null,
    // Series air status ("Continuing" / "Ended" / "Unreleased"). Jellyfin sends it
    // on series items without any Fields entry; see SeriesStatusBadge.
    @SerialName("Status") val status: String? = null,
    @SerialName("Genres") val genres: List<String>? = null,
    // Only with Fields=Studios (a library's titles, getItem).
    @SerialName("Studios") val studios: List<Studio>? = null,
    // A series' number of seasons on the single-item endpoint (Fields=ChildCount elsewhere).
    @SerialName("ChildCount") val childCount: Int? = null,
    @SerialName("Taglines") val taglines: List<String>? = null,
    @SerialName("People") val people: List<PersonInfo>? = null,
    @SerialName("CriticRating") val criticRating: Int? = null,
    @SerialName("PremiereDate") val premiereDate: String? = null,
    @SerialName("Chapters") val chapters: List<ChapterInfo>? = null,
    @SerialName("Path") val path: String? = null,
    @SerialName("RemoteTrailers") val remoteTrailers: List<MediaUrl>? = null,
    // Present when the query requests Fields=LocalTrailerCount. Drives the
    // local-first Trailer button (LocalTrailerCount > 0 → play inline).
    @SerialName("LocalTrailerCount") val localTrailerCount: Int? = null,
    // Only with Fields=CanDelete: whether the server lets THIS user delete the item.
    @SerialName("CanDelete") val canDelete: Boolean? = null,
    // Present only when the item query requests Fields=MediaStreams.
    @SerialName("MediaStreams") val mediaStreams: List<MediaStream>? = null,
    // Present when the query requests Fields=Trickplay: mediaSourceId -> width -> tile-sheet geometry.
    @SerialName("Trickplay") val trickplay: Map<String, Map<String, TrickplayInfo>>? = null,
) {
    /**
     * Resolution chip for cover art: "4K", "HD", or "SD"; null when the item has
     * no video stream (series/season) or dimensions are unknown.
     */
    val qualityBadge: String?
        get() {
            val stream = mediaStreams?.firstOrNull { it.type == "Video" } ?: return null
            val width = stream.width ?: 0
            val height = stream.height ?: 0
            if (width <= 0 && height <= 0) return null
            return when {
                width >= 3200 || height >= 2160 -> "4K"
                width >= 1280 || height >= 720 -> "HD"
                else -> "SD"
            }
        }

    /**
     * Release year for display and title matching. Jellyfin normally sends
     * ProductionYear; some libraries only carry the full PremiereDate, so fall
     * back to its leading year (sashimi-apple parity).
     */
    val displayYear: Int?
        get() = productionYear ?: premiereDate?.takeIf { it.length >= 4 }?.take(4)?.toIntOrNull()

    /** Series + SxEy title for episodes; the plain name otherwise. */
    val displayTitle: String
        get() {
            if (type == ItemType.EPISODE && seriesName != null) {
                val parts =
                    buildList {
                        parentIndexNumber?.let { add("S$it") }
                        indexNumber?.let { add("E$it") }
                    }
                return "$seriesName ${parts.joinToString("")}".trim()
            }
            return name
        }

    /** Playback progress as a fraction 0.0–1.0. */
    val progressPercent: Double
        get() {
            val playbackTicks = userData?.playbackPositionTicks ?: return 0.0
            val totalTicks = runTimeTicks ?: return 0.0
            if (totalTicks <= 0) return 0.0
            return playbackTicks.toDouble() / totalTicks.toDouble()
        }
}

@Serializable
data class ItemsResponse(
    @SerialName("Items") val items: List<BaseItemDto> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0,
)

@Serializable
data class JellyfinLibrary(
    @SerialName("Id") val id: String,
    @SerialName("Name") val name: String,
    @SerialName("CollectionType") val collectionType: String? = null,
    @SerialName("ImageTags") val imageTags: Map<String, String>? = null,
)

@Serializable
data class LibraryViewsResponse(
    @SerialName("Items") val items: List<JellyfinLibrary> = emptyList(),
)

@Serializable
data class MediaSourceInfo(
    @SerialName("Id") val id: String,
    @SerialName("Path") val path: String? = null,
    @SerialName("Container") val container: String? = null,
    @SerialName("SupportsDirectPlay") val supportsDirectPlay: Boolean? = null,
    @SerialName("SupportsDirectStream") val supportsDirectStream: Boolean? = null,
    @SerialName("SupportsTranscoding") val supportsTranscoding: Boolean? = null,
    @SerialName("TranscodingUrl") val transcodingUrl: String? = null,
    @SerialName("DirectStreamUrl") val directStreamUrl: String? = null,
    @SerialName("MediaStreams") val mediaStreams: List<MediaStream>? = null,
    /** The audio the server picks when nobody has: by the viewer's settings there, then the file's own default. */
    @SerialName("DefaultAudioStreamIndex") val defaultAudioStreamIndex: Int? = null,
    @SerialName("Bitrate") val bitrate: Int? = null,
    /** The source file's size in bytes; changes when the file is replaced. */
    @SerialName("Size") val size: Long? = null,
    // Present on a negotiated PlaybackInfo POST response when the server chose to
    // transcode — surfaced on the OSD chip ("video codec", "bitrate limit", …).
    @SerialName("TranscodeReasons") val transcodeReasons: List<String>? = null,
) {
    val videoCodec: String?
        get() = mediaStreams?.firstOrNull { it.type == "Video" }?.codec

    val videoResolution: String?
        get() {
            val stream = mediaStreams?.firstOrNull { it.type == "Video" } ?: return null
            return resolutionLabel(stream.width, stream.height)
        }

    val audioCodec: String?
        get() = mediaStreams?.firstOrNull { it.type == "Audio" }?.codec

    val audioChannels: Int?
        get() = mediaStreams?.firstOrNull { it.type == "Audio" }?.channels

    val audioStreams: List<MediaStream>
        get() = mediaStreams?.filter { it.type == "Audio" } ?: emptyList()

    val subtitleStreams: List<MediaStream>
        get() = mediaStreams?.filter { it.type == "Subtitle" } ?: emptyList()
}

/** "1080p" for a picture of that size, or null when it isn't known. */
fun resolutionLabel(
    width: Int?,
    height: Int?,
): String? {
    val w = width ?: 0
    val h = height ?: 0
    // Classify by width first: wide-aspect releases have sub-2160 heights
    // and would otherwise mislabel as 1080p.
    return when {
        w <= 0 && h <= 0 -> null
        w >= 3200 || h >= 2160 -> "4K"
        w >= 1800 || h >= 1080 -> "1080p"
        w >= 1200 || h >= 720 -> "720p"
        h > 0 -> "${h}p"
        else -> "SD"
    }
}

@Serializable
data class PlaybackInfoResponse(
    @SerialName("MediaSources") val mediaSources: List<MediaSourceInfo>? = null,
    @SerialName("PlaySessionId") val playSessionId: String? = null,
)

/** Unauthenticated server info — used to label saved servers. */
@Serializable
data class PublicSystemInfo(
    @SerialName("ServerName") val serverName: String? = null,
    @SerialName("Version") val version: String? = null,
)

// MARK: - Media Segments (skip intro/credits via the intro-skipper plugin)

enum class MediaSegmentType(
    val displayName: String,
) {
    INTRO("Intro"),
    OUTRO("Credits"),
    PREVIEW("Preview"),
    RECAP("Recap"),
    UNKNOWN("Segment"),
    ;

    companion object {
        /** Maps the plugin's PascalCase keys ("Introduction", "Credits", …). */
        fun fromKey(key: String): MediaSegmentType =
            when (key) {
                "Introduction" -> INTRO
                "Credits" -> OUTRO
                "Preview" -> PREVIEW
                "Recap" -> RECAP
                else -> UNKNOWN
            }

        /**
         * Maps Jellyfin's own MediaSegmentType names. "Commercial" and "Unknown"
         * land on UNKNOWN, which SegmentSkipTracker never offers to skip.
         */
        fun fromNativeType(type: String): MediaSegmentType =
            when (type) {
                "Intro" -> INTRO
                "Outro" -> OUTRO
                "Preview" -> PREVIEW
                "Recap" -> RECAP
                else -> UNKNOWN
            }
    }
}

/** `GET /MediaSegments/{itemId}` (Jellyfin 10.10+): ticks, 10,000,000 per second. */
@Serializable
data class MediaSegmentsResponse(
    @SerialName("Items") val items: List<MediaSegmentItem> = emptyList(),
    @SerialName("TotalRecordCount") val totalRecordCount: Int = 0,
)

@Serializable
data class MediaSegmentItem(
    @SerialName("Id") val id: String,
    @SerialName("ItemId") val itemId: String? = null,
    @SerialName("Type") val type: String,
    @SerialName("StartTicks") val startTicks: Long,
    @SerialName("EndTicks") val endTicks: Long,
)

data class MediaSegmentDto(
    val id: String,
    val type: MediaSegmentType,
    val startSeconds: Double,
    val endSeconds: Double,
)

/** Intro-skipper plugin response entry: {"Start": 0, "End": 90}. */
@Serializable
data class IntroSkipperSegment(
    @SerialName("Start") val start: Double,
    @SerialName("End") val end: Double,
)

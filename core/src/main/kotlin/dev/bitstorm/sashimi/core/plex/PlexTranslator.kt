package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ChapterInfo
import dev.bitstorm.sashimi.core.model.ItemImages
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.model.MediaSegmentDto
import dev.bitstorm.sashimi.core.model.MediaSegmentType
import dev.bitstorm.sashimi.core.model.MediaSourceInfo
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.model.Studio
import dev.bitstorm.sashimi.core.model.TrickplayInfo
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import dev.bitstorm.sashimi.core.playback.VideoRanges
import dev.bitstorm.sashimi.core.time.Ticks
import java.time.Instant
import kotlin.math.roundToInt

/**
 * Turns what Plex answers into the models the screens already use. Nothing here asks a server
 * or remembers anything.
 *
 * An item's id is its Plex `ratingKey`. A library's id has [SECTION_PREFIX] before its key:
 * library keys are small numbers, and the same number can be an item on the same server.
 */
internal object PlexTranslator {
    const val SECTION_PREFIX = "plex-section-"

    /** The key in a library's id; null for an item's. */
    fun sectionKey(id: String): String? = id.takeIf { it.startsWith(SECTION_PREFIX) }?.removePrefix(SECTION_PREFIX)

    // Items

    /** [sectionTitle] and [sectionId] are the container's: in a list, the items don't say their library. */
    fun item(m: PlexMetadata): BaseItemDto {
        val type = itemType(m.type)
        val isEpisode = type == ItemType.EPISODE
        val isSeason = type == ItemType.SEASON
        val images = images(m)
        val ids = providerIds(m.guids)
        return BaseItemDto(
            id = m.ratingKey.orEmpty(),
            name = m.title.orEmpty(),
            type = type,
            sortName = m.titleSort ?: m.title,
            seriesName = if (isEpisode) m.grandparentTitle else m.parentTitle.takeIf { isSeason },
            seriesId = if (isEpisode) m.grandparentRatingKey else m.parentRatingKey.takeIf { isSeason },
            seasonId = m.parentRatingKey.takeIf { isEpisode },
            parentId = m.parentRatingKey ?: m.librarySectionId?.let { SECTION_PREFIX + it },
            indexNumber = m.index.takeIf { isEpisode || isSeason },
            // A season's parentIndex is its show's number, which means nothing here.
            parentIndexNumber = m.parentIndex.takeIf { isEpisode },
            overview = m.summary,
            runTimeTicks = m.duration?.let { it * Ticks.PER_MS },
            userData = userData(m),
            imageTags = images.own.ifEmpty { null },
            backdropImageTags = images.backdrop?.let(::listOf),
            parentBackdropImageTags = images.seriesBackdrop?.let(::listOf),
            seriesPrimaryImageTag =
                when {
                    isEpisode -> imageTag(m.grandparentThumb)
                    isSeason -> imageTag(m.parentThumb)
                    else -> null
                },
            parentLogoImageTag = images.seriesLogo,
            mediaType = if (type == ItemType.MOVIE || isEpisode || type == ItemType.VIDEO) "Video" else null,
            productionYear = m.year,
            providerIds = ids.ifEmpty { null },
            communityRating = m.audienceRating ?: m.rating,
            officialRating = m.contentRating,
            genres = m.genres.mapNotNull { it.tag }.ifEmpty { null },
            studios = m.studio?.takeIf { it.isNotEmpty() }?.let { listOf(Studio(it)) },
            childCount = m.childCount.takeIf { type == ItemType.SERIES },
            taglines = m.tagline?.takeIf { it.isNotEmpty() }?.let(::listOf),
            people = people(m).ifEmpty { null },
            premiereDate = m.originallyAvailableAt,
            chapters = chapters(m).ifEmpty { null },
            localTrailerCount = m.trailerCount,
            canDelete = false,
            mediaStreams =
                m.media
                    .firstOrNull()
                    ?.let { media -> media.parts.firstOrNull()?.let { streams(media, it) } }
                    ?.ifEmpty { null },
            trickplay = scrubbingPictures(m).ifEmpty { null },
        )
    }

    /**
     * The show a newly added season belongs to. Plex lists new episodes as their season;
     * Jellyfin's Recently Added has the show, and so do the cards. What is watched isn't known
     * from here.
     */
    fun showOf(season: PlexMetadata): BaseItemDto? {
        val id = season.parentRatingKey ?: return null
        val images = images(season)
        return BaseItemDto(
            id = id,
            name = season.parentTitle.orEmpty(),
            type = ItemType.SERIES,
            parentId = season.librarySectionId?.let { SECTION_PREFIX + it },
            imageTags =
                buildMap {
                    imageTag(season.parentThumb)?.let { put(ItemImages.PRIMARY, it) }
                    images.seriesLogo?.let { put(ItemImages.LOGO, it) }
                }.ifEmpty { null },
            backdropImageTags = images.seriesBackdrop?.let(::listOf),
        )
    }

    private fun itemType(plexType: String?): ItemType =
        when (plexType) {
            "movie" -> ItemType.MOVIE
            "show" -> ItemType.SERIES
            "season" -> ItemType.SEASON
            "episode" -> ItemType.EPISODE
            "clip" -> ItemType.VIDEO
            "collection" -> ItemType.BOX_SET
            else -> ItemType.UNKNOWN
        }

    /** Movie and show libraries. Music, photos and other videos are left out, as on the other Sashimi apps. */
    fun library(d: PlexDirectory): JellyfinLibrary? {
        val key = d.key?.takeIf { it.isNotEmpty() } ?: return null
        val collectionType =
            when (d.type) {
                "movie" -> "movies"
                "show" -> "tvshows"
                else -> return null
            }
        return JellyfinLibrary(id = SECTION_PREFIX + key, name = d.title.orEmpty(), collectionType = collectionType)
    }

    /** A library as the item it is on Jellyfin, for a title's ancestors. */
    fun libraryItem(m: PlexMetadata): BaseItemDto? =
        m.librarySectionId?.let {
            BaseItemDto(id = SECTION_PREFIX + it, name = m.librarySectionTitle.orEmpty(), type = ItemType.COLLECTION_FOLDER)
        }

    fun userData(m: PlexMetadata): UserItemDataDto {
        val leaves = m.leafCount
        val viewed = m.viewedLeafCount
        val unplayed = if (leaves != null && viewed != null) maxOf(0, leaves - viewed) else null
        val isContainer = m.type == "show" || m.type == "season"
        return UserItemDataDto(
            playbackPositionTicks = (m.viewOffset ?: 0) * Ticks.PER_MS,
            playCount = m.viewCount ?: 0,
            played = if (isContainer) unplayed == 0 && (leaves ?: 0) > 0 else (m.viewCount ?: 0) > 0,
            lastPlayedDate = m.lastViewedAt?.let { Instant.ofEpochSecond(it).toString() },
            unplayedItemCount = unplayed,
        )
    }

    /** The cast, then directors, then writers. The picture's tag is its whole plex.tv address: see [PlexArtwork]. */
    fun people(m: PlexMetadata): List<PersonInfo> {
        fun of(
            tags: List<PlexTag>,
            type: String,
        ) = tags.mapNotNull { tag ->
            tag.tag?.takeIf { it.isNotEmpty() }?.let { name ->
                PersonInfo(id = tag.id ?: name, name = name, role = tag.role, type = type, primaryImageTag = tag.thumb)
            }
        }
        return of(m.roles, "Actor") + of(m.directors, "Director") + of(m.writers, "Writer")
    }

    /** `tmdb://123` to `Tmdb: 123`. Plex's own ids are dropped. */
    fun providerIds(guids: List<String>): Map<String, String> =
        buildMap {
            guids.forEach { guid ->
                val name = PROVIDERS[guid.substringBefore("://").lowercase()] ?: return@forEach
                val value = guid.substringAfter("://", "")
                if (value.isNotEmpty() && name !in this) put(name, value)
            }
        }

    // Files and streams

    /**
     * One source for each file. The server's own paths aren't passed on, and whether a file
     * plays as it is, the decision says ([PlexPlayback]).
     */
    fun mediaSources(m: PlexMetadata): List<MediaSourceInfo> =
        m.media.flatMap { media -> media.parts.mapNotNull { mediaSource(media, it) } }

    fun mediaSource(
        media: PlexMedia,
        part: PlexPart,
    ): MediaSourceInfo? =
        part.id?.let { id ->
            MediaSourceInfo(
                id = id,
                container = part.container ?: media.container,
                supportsTranscoding = true,
                mediaStreams = streams(media, part),
                defaultAudioStreamIndex = defaultAudio(part.streams)?.id,
                bitrate = bitsPerSecond(media.bitrate),
                size = part.size,
            )
        }

    /** What plays when nobody picks a track: the account's choice for this file, or the file's own. */
    fun defaultAudio(streams: List<PlexStream>): PlexStream? {
        val audio = streams.filter { it.isAudio }
        return audio.firstOrNull { it.selected == true } ?: audio.firstOrNull { it.isDefault == true } ?: audio.firstOrNull()
    }

    /** Lists carry no streams, only the picture's size and codec, which is all a card's 4K badge needs. */
    private fun streams(
        media: PlexMedia,
        part: PlexPart,
    ): List<MediaStream> {
        if (part.streams.isNotEmpty()) return part.streams.map(::stream)
        if (media.width == null && media.height == null) return emptyList()
        return listOf(MediaStream(type = "Video", codec = codec(media.videoCodec), height = media.height, width = media.width))
    }

    /** [MediaStream.index] is Plex's id of the stream, which is what Plex takes to pick one. */
    fun stream(s: PlexStream): MediaStream {
        val range = if (s.isVideo) videoRangeType(s) else null
        return MediaStream(
            type =
                when {
                    s.isVideo -> "Video"
                    s.isAudio -> "Audio"
                    s.isSubtitle -> "Subtitle"
                    else -> null
                },
            codec = codec(s.codec),
            language = s.languageCode,
            displayTitle = (s.extendedDisplayTitle ?: s.displayTitle)?.let(::trackTitle),
            title = s.title,
            height = s.height,
            width = s.width,
            channels = s.channels,
            index = s.id,
            isDefault = s.isDefault,
            isExternal = s.key != null,
            videoRangeType = range,
            videoRange = range?.let { if (it == VideoRanges.SDR) "SDR" else "HDR" },
            bitDepth = s.bitDepth,
            bitRate = bitsPerSecond(s.bitrate),
            realFrameRate = s.frameRate?.toFloat().takeIf { s.isVideo },
        )
    }

    /** Plex calls DTS `dca`, and `dca-ma` in a list; everything else here says `dts`. */
    fun codec(plex: String?): String? = if (plex?.startsWith("dca", ignoreCase = true) == true) "dts" else plex?.lowercase()

    private fun bitsPerSecond(kilobits: Int?): Int? = kilobits?.let { (it * 1000L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }

    /** Plex writes "name (details)", and only " (details)" for a track without a name. */
    fun trackTitle(title: String): String {
        val text = title.trim()
        val isDetailsAlone = text.startsWith("(") && text.endsWith(")") && text.lastIndexOf('(') == 0
        return if (isDetailsAlone) text.substring(1, text.length - 1) else text
    }

    /** In the words of Jellyfin, which [VideoRanges] and the device profile know. */
    fun videoRangeType(s: PlexStream): String {
        val underneath =
            when (s.colorTrc?.lowercase()) {
                "smpte2084" -> VideoRanges.HDR10
                "arib-std-b67" -> VideoRanges.HLG
                else -> VideoRanges.SDR
            }
        if (s.doviPresent != true) return underneath
        return when (s.doviProfile) {
            5 -> VideoRanges.DOVI
            // Two layers: only a real Dolby Vision decoder takes it, and Media3 has no way round it.
            7 -> VideoRanges.DOVI_WITH_EL
            else ->
                when (s.doviBaseLayerCompatibility) {
                    1, 6 -> VideoRanges.DOVI_WITH_HDR10
                    2 -> VideoRanges.DOVI_WITH_SDR
                    4 -> VideoRanges.DOVI_WITH_HLG
                    0 -> VideoRanges.DOVI
                    // Without a word on what kind it is, it may have nothing underneath: then only a decoder for it will do.
                    else -> if (s.doviProfile == null) VideoRanges.DOVI else underneath
                }
        }
    }

    // The player's timeline

    /** In the order they come; one without both ends is dropped. Commercials and the like are never offered to skip. */
    fun segments(markers: List<PlexMarker>): List<MediaSegmentDto> =
        markers
            .mapNotNull { marker ->
                val start = marker.startTimeOffset ?: return@mapNotNull null
                val end = marker.endTimeOffset ?: return@mapNotNull null
                val type = marker.type ?: "unknown"
                MediaSegmentDto(
                    id = "$type-$start",
                    type =
                        when (type) {
                            "intro" -> MediaSegmentType.INTRO
                            "credits" -> MediaSegmentType.OUTRO
                            else -> MediaSegmentType.UNKNOWN
                        },
                    startSeconds = start / 1000.0,
                    endSeconds = end / 1000.0,
                )
            }.sortedBy { it.startSeconds }

    private fun chapters(m: PlexMetadata): List<ChapterInfo> =
        m.chapters.mapNotNull { chapter ->
            chapter.startTimeOffset?.let { ChapterInfo(startPositionTicks = it * Ticks.PER_MS, name = chapter.tag) }
        }

    /**
     * Plex hands out scrubbing pictures one by one, the nearest it has to any moment: a "sheet"
     * with a single picture on it, asked for every ten seconds of the film. By the file's id.
     */
    private fun scrubbingPictures(m: PlexMetadata): Map<String, Map<String, TrickplayInfo>> =
        buildMap {
            m.media.forEach { media ->
                media.parts.forEach { part ->
                    val id = part.id ?: return@forEach
                    val duration = part.duration ?: media.duration ?: m.duration ?: 0
                    if (part.indexes?.split(',')?.contains("sd") != true || duration <= 0) return@forEach
                    val info =
                        TrickplayInfo(
                            width = PICTURE_WIDTH,
                            height = pictureHeight(media),
                            tileWidth = 1,
                            tileHeight = 1,
                            thumbnailCount = (duration / PICTURE_INTERVAL_MS).toInt() + 1,
                            interval = PICTURE_INTERVAL_MS,
                        )
                    put(id, mapOf("$PICTURE_WIDTH" to info))
                }
            }
        }

    private fun pictureHeight(media: PlexMedia): Int {
        val width = media.width ?: 0
        val height = media.height ?: 0
        if (width <= 0 || height <= 0) return PICTURE_WIDTH * 9 / 16
        return (PICTURE_WIDTH.toDouble() * height / width).roundToInt().coerceAtLeast(1)
    }

    // Pictures

    /** The end of a picture's path, which changes when the picture does: `/library/metadata/1/thumb/1699` to `1699`. */
    fun imageTag(path: String?): String? = path?.split('/')?.lastOrNull { it.isNotEmpty() }

    /** Whose picture `/library/metadata/{ratingKey}/…` is. */
    private fun imageOwner(path: String): String? {
        val parts = path.split('/').filter { it.isNotEmpty() }
        return if (parts.size >= 3 && parts[0] == "library" && parts[1] == "metadata") parts[2] else null
    }

    private class Images(
        val own: Map<String, String>,
        val backdrop: String?,
        val seriesBackdrop: String?,
        val seriesLogo: String?,
    )

    /**
     * Splits an item's pictures into its own and its show's. An episode or season comes with
     * its show's `art` and `clearLogo`, and the path says so.
     */
    private fun images(m: PlexMetadata): Images {
        fun isInherited(path: String?) = path?.let(::imageOwner)?.let { it != m.ratingKey } == true
        val logo = m.images.firstOrNull { it.type == "clearLogo" }?.url
        val primary = imageTag(m.thumb)
        return Images(
            own =
                buildMap {
                    primary?.let { put(ItemImages.PRIMARY, it) }
                    if (!isInherited(logo)) imageTag(logo)?.let { put(ItemImages.LOGO, it) }
                },
            backdrop = imageTag(m.art).takeIf { !isInherited(m.art) },
            seriesBackdrop = imageTag(m.art).takeIf { isInherited(m.art) } ?: imageTag(m.grandparentArt).takeIf { m.type == "episode" },
            seriesLogo = imageTag(logo).takeIf { isInherited(logo) },
        )
    }

    const val PICTURE_INTERVAL_MS = 10_000

    /** The only size Plex makes. */
    private const val PICTURE_WIDTH = 320
    private val PROVIDERS = mapOf("tmdb" to "Tmdb", "tvdb" to "Tvdb", "imdb" to "Imdb")
}

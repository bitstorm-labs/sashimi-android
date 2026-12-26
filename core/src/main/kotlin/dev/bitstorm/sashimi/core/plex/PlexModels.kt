package dev.bitstorm.sashimi.core.plex

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// What a Plex Media Server and plex.tv answer, as far as Sashimi reads it.
//
// Every field may be missing, and reading is lenient: Plex sends some ids as a number in one
// answer and as text in another ("ratingKey", "librarySectionID"), and booleans as true, 1 or
// "1". A field of an unexpected kind reads as null instead of losing the whole answer. That is
// why these are read by hand from the JSON rather than with @Serializable, which gives up on
// the first field it doesn't like. PlexTranslator turns them into Sashimi's own models; nothing
// outside the Plex package should use them.

/** A server's `MediaContainer`: a list of items, libraries or hubs, or `/identity`. */
internal data class PlexContainer(
    val size: Int?,
    val totalSize: Int?,
    val librarySectionId: Int?,
    val librarySectionTitle: String?,
    val machineIdentifier: String?,
    val metadata: List<PlexMetadata>,
    val directories: List<PlexDirectory>,
    val hubs: List<PlexHub>,
) {
    companion object {
        fun from(o: JsonObject) =
            PlexContainer(
                size = o.int("size"),
                totalSize = o.int("totalSize"),
                librarySectionId = o.int("librarySectionID"),
                librarySectionTitle = o.text("librarySectionTitle"),
                machineIdentifier = o.text("machineIdentifier"),
                metadata = o.list("Metadata", PlexMetadata::from),
                directories = o.list("Directory", PlexDirectory::from),
                hubs = o.list("Hub", PlexHub::from),
            )
    }
}

/** A movie, show, season, episode or extra. Times are milliseconds. */
internal data class PlexMetadata(
    val ratingKey: String?,
    val type: String?,
    val title: String?,
    /** The title Plex sorts by, without a leading article. Missing when it is the title itself. */
    val titleSort: String?,
    val summary: String?,
    val year: Int?,
    val contentRating: String?,
    val audienceRating: Double?,
    val rating: Double?,
    val duration: Long?,
    val viewOffset: Long?,
    val viewCount: Int?,
    /** Seconds since 1970. */
    val lastViewedAt: Long?,
    val leafCount: Int?,
    val viewedLeafCount: Int?,
    val childCount: Int?,
    val index: Int?,
    val parentIndex: Int?,
    val parentRatingKey: String?,
    val grandparentRatingKey: String?,
    val parentTitle: String?,
    val grandparentTitle: String?,
    val librarySectionId: Int?,
    val librarySectionTitle: String?,
    val thumb: String?,
    val art: String?,
    val parentThumb: String?,
    val grandparentThumb: String?,
    val grandparentArt: String?,
    val theme: String?,
    val grandparentTheme: String?,
    val originallyAvailableAt: String?,
    val tagline: String?,
    val studio: String?,
    val subtype: String?,
    val genres: List<PlexTag>,
    val roles: List<PlexTag>,
    val directors: List<PlexTag>,
    val writers: List<PlexTag>,
    /** External ids: `imdb://tt0111161`, `tmdb://278`, `tvdb://190`. */
    val guids: List<String>,
    val images: List<PlexImage>,
    val markers: List<PlexMarker>,
    val chapters: List<PlexChapter>,
    val media: List<PlexMedia>,
    /** Trailers among the item's extras; null when the answer carries no extras (lists don't). */
    val trailerCount: Int?,
) {
    companion object {
        fun from(o: JsonObject) =
            PlexMetadata(
                ratingKey = o.text("ratingKey"),
                type = o.text("type"),
                title = o.text("title"),
                titleSort = o.text("titleSort"),
                summary = o.text("summary"),
                year = o.int("year"),
                contentRating = o.text("contentRating"),
                audienceRating = o.double("audienceRating"),
                rating = o.double("rating"),
                duration = o.long("duration"),
                viewOffset = o.long("viewOffset"),
                viewCount = o.int("viewCount"),
                lastViewedAt = o.long("lastViewedAt"),
                leafCount = o.int("leafCount"),
                viewedLeafCount = o.int("viewedLeafCount"),
                childCount = o.int("childCount"),
                index = o.int("index"),
                parentIndex = o.int("parentIndex"),
                parentRatingKey = o.text("parentRatingKey"),
                grandparentRatingKey = o.text("grandparentRatingKey"),
                parentTitle = o.text("parentTitle"),
                grandparentTitle = o.text("grandparentTitle"),
                librarySectionId = o.int("librarySectionID"),
                librarySectionTitle = o.text("librarySectionTitle"),
                thumb = o.text("thumb"),
                art = o.text("art"),
                parentThumb = o.text("parentThumb"),
                grandparentThumb = o.text("grandparentThumb"),
                grandparentArt = o.text("grandparentArt"),
                theme = o.text("theme"),
                grandparentTheme = o.text("grandparentTheme"),
                originallyAvailableAt = o.text("originallyAvailableAt"),
                tagline = o.text("tagline"),
                studio = o.text("studio"),
                subtype = o.text("subtype"),
                genres = o.list("Genre", PlexTag::from),
                roles = o.list("Role", PlexTag::from),
                directors = o.list("Director", PlexTag::from),
                writers = o.list("Writer", PlexTag::from),
                guids = o.list("Guid") { it.text("id") }.filterNotNull(),
                images = o.list("Image", PlexImage::from),
                markers = o.list("Marker", PlexMarker::from),
                chapters = o.list("Chapter", PlexChapter::from),
                media = o.list("Media", PlexMedia::from),
                trailerCount =
                    (o["Extras"] as? JsonObject)?.takeIf { it["Metadata"] is JsonArray }?.let { extras ->
                        extras.list("Metadata") { it.text("subtype") }.count { it == TRAILER }
                    },
            )

        const val TRAILER = "trailer"
    }
}

/** One version of a title. [bitrate] is kilobits a second. */
internal data class PlexMedia(
    val duration: Long?,
    val bitrate: Int?,
    val width: Int?,
    val height: Int?,
    val container: String?,
    val videoCodec: String?,
    val audioCodec: String?,
    val parts: List<PlexPart>,
) {
    companion object {
        fun from(o: JsonObject) =
            PlexMedia(
                duration = o.long("duration"),
                bitrate = o.int("bitrate"),
                width = o.int("width"),
                height = o.int("height"),
                container = o.text("container"),
                videoCodec = o.text("videoCodec"),
                audioCodec = o.text("audioCodec"),
                parts = o.list("Part", PlexPart::from),
            )
    }
}

/** One file of a version. */
internal data class PlexPart(
    val id: String?,
    /** `/library/parts/{id}/{changedAt}/file.{ext}`: the file itself. */
    val key: String?,
    val container: String?,
    val duration: Long?,
    /** Bytes. */
    val size: Long?,
    /** Has "sd" in it when the server made scrubbing pictures for the file. By default it makes none. */
    val indexes: String?,
    /** In a decision only: "directplay", "copy" or "transcode". */
    val decision: String?,
    val streams: List<PlexStream>,
) {
    companion object {
        fun from(o: JsonObject) =
            PlexPart(
                id = o.text("id"),
                key = o.text("key"),
                container = o.text("container"),
                duration = o.long("duration"),
                size = o.long("size"),
                indexes = o.text("indexes"),
                decision = o.text("decision"),
                streams = o.list("Stream", PlexStream::from),
            )
    }
}

/** A video (1), audio (2) or subtitle (3) stream. [bitrate] is kilobits a second. */
internal data class PlexStream(
    val id: Int?,
    val streamType: Int?,
    val codec: String?,
    val languageCode: String?,
    val displayTitle: String?,
    val extendedDisplayTitle: String?,
    val title: String?,
    val isDefault: Boolean?,
    /** What plays for this account when nobody picks a track. */
    val selected: Boolean?,
    val channels: Int?,
    val height: Int?,
    val width: Int?,
    val bitrate: Int?,
    val bitDepth: Int?,
    val colorTrc: String?,
    val frameRate: Double?,
    val doviPresent: Boolean?,
    val doviProfile: Int?,
    val doviBaseLayerCompatibility: Int?,
    /** Where to fetch a subtitle that is a file of its own; null for one inside the video's file. */
    val key: String?,
    /** In a decision only: "directplay", "copy" or "transcode". */
    val decision: String?,
) {
    val isVideo: Boolean get() = streamType == VIDEO
    val isAudio: Boolean get() = streamType == AUDIO
    val isSubtitle: Boolean get() = streamType == SUBTITLE

    companion object {
        const val VIDEO = 1
        const val AUDIO = 2
        const val SUBTITLE = 3

        fun from(o: JsonObject) =
            PlexStream(
                id = o.int("id"),
                streamType = o.int("streamType"),
                codec = o.text("codec"),
                languageCode = o.text("languageCode"),
                displayTitle = o.text("displayTitle"),
                extendedDisplayTitle = o.text("extendedDisplayTitle"),
                title = o.text("title"),
                isDefault = o.bool("default"),
                selected = o.bool("selected"),
                channels = o.int("channels"),
                height = o.int("height"),
                width = o.int("width"),
                bitrate = o.int("bitrate"),
                bitDepth = o.int("bitDepth"),
                colorTrc = o.text("colorTrc"),
                frameRate = o.double("frameRate"),
                doviPresent = o.bool("DOVIPresent"),
                doviProfile = o.int("DOVIProfile"),
                doviBaseLayerCompatibility = o.int("DOVIBLCompatID"),
                key = o.text("key"),
                decision = o.text("decision"),
            )
    }
}

internal data class PlexChapter(
    val tag: String?,
    val startTimeOffset: Long?,
) {
    companion object {
        fun from(o: JsonObject) = PlexChapter(o.text("tag"), o.long("startTimeOffset"))
    }
}

/** Where the intro or the credits are. */
internal data class PlexMarker(
    val type: String?,
    val startTimeOffset: Long?,
    val endTimeOffset: Long?,
) {
    companion object {
        fun from(o: JsonObject) = PlexMarker(o.text("type"), o.long("startTimeOffset"), o.long("endTimeOffset"))
    }
}

/** A genre, or somebody in the cast or crew, whose [thumb] is a whole plex.tv address. */
internal data class PlexTag(
    val id: String?,
    val tag: String?,
    val role: String?,
    val thumb: String?,
) {
    companion object {
        fun from(o: JsonObject) = PlexTag(o.text("id"), o.text("tag"), o.text("role"), o.text("thumb"))
    }
}

/** More artwork: `clearLogo`, `background` and so on. */
internal data class PlexImage(
    val type: String?,
    val url: String?,
) {
    companion object {
        fun from(o: JsonObject) = PlexImage(o.text("type"), o.text("url"))
    }
}

/** A library, a genre, or a letter with how many titles begin with it. */
internal data class PlexDirectory(
    val key: String?,
    val fastKey: String?,
    val title: String?,
    val type: String?,
    val size: Int?,
) {
    companion object {
        fun from(o: JsonObject) = PlexDirectory(o.text("key"), o.text("fastKey"), o.text("title"), o.text("type"), o.int("size"))
    }
}

/** A titled row of items. */
internal data class PlexHub(
    val type: String?,
    val metadata: List<PlexMetadata>,
) {
    companion object {
        fun from(o: JsonObject) = PlexHub(o.text("type"), o.list("Metadata", PlexMetadata::from))
    }
}

/** What Plex will do with a title. A [generalCode] from 1000 to 1999 means it plays. */
internal data class PlexDecision(
    val generalCode: Int?,
    val generalText: String?,
    val metadata: List<PlexMetadata>,
) {
    val media: PlexMedia? get() = metadata.firstOrNull()?.media?.firstOrNull()
    val part: PlexPart? get() = media?.parts?.firstOrNull()

    companion object {
        fun from(o: JsonObject) =
            PlexDecision(o.int("generalDecisionCode"), o.text("generalDecisionText"), o.list("Metadata", PlexMetadata::from))
    }
}

/** One device of a plex.tv account. */
internal class PlexResource(
    val name: String?,
    val provides: String?,
    val clientIdentifier: String?,
    /** This server's own token for this account. Never logged; not a data class, so never printed. */
    val accessToken: String?,
    val owned: Boolean?,
    val sourceTitle: String?,
    val presence: Boolean?,
    val connections: List<PlexConnectionInfo>,
) {
    companion object {
        fun from(o: JsonObject) =
            PlexResource(
                name = o.text("name"),
                provides = o.text("provides"),
                clientIdentifier = o.text("clientIdentifier"),
                accessToken = o.text("accessToken"),
                owned = o.bool("owned"),
                sourceTitle = o.text("sourceTitle"),
                presence = o.bool("presence"),
                connections =
                    o
                        .list("connections") { c ->
                            c.text("uri")?.let { uri ->
                                PlexConnectionInfo(uri, isLocal = c.bool("local") == true, isRelay = c.bool("relay") == true)
                            }
                        }.filterNotNull(),
            )
    }
}

/** Reads Plex's JSON. Throws [PlexError.Decoding] for an answer that isn't Plex's at all, never with the answer in it. */
internal object PlexJson {
    private val json = Json { isLenient = true }

    fun container(text: String): PlexContainer = PlexContainer.from(mediaContainer(text))

    fun decision(text: String): PlexDecision = PlexDecision.from(mediaContainer(text))

    fun resources(text: String): List<PlexResource> =
        (parse(text) as? JsonArray ?: throw PlexError.Decoding).mapNotNull { (it as? JsonObject)?.let(PlexResource::from) }

    fun account(text: String): PlexAccount {
        val user = parse(text) as? JsonObject ?: throw PlexError.Decoding
        val uuid = user.text("uuid")?.takeIf { it.isNotBlank() } ?: throw PlexError.Decoding
        // Somebody in a Plex Home may have a title and no username.
        val name = listOf(user.text("username"), user.text("title")).firstOrNull { !it.isNullOrBlank() }.orEmpty()
        return PlexAccount(uuid, name.trim(), user.text("thumb"))
    }

    private fun mediaContainer(text: String): JsonObject =
        (parse(text) as? JsonObject)?.get("MediaContainer") as? JsonObject ?: throw PlexError.Decoding

    /** The parser's own message quotes the text it failed on, so it is left out. */
    private fun parse(text: String): JsonElement =
        try {
            json.parseToJsonElement(text)
        } catch (_: SerializationException) {
            throw PlexError.Decoding
        }
}

private fun JsonObject.primitive(key: String): JsonPrimitive? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }

private fun JsonObject.text(key: String): String? = primitive(key)?.content

private fun JsonObject.double(key: String): Double? = text(key)?.toDoubleOrNull()?.takeIf { it.isFinite() }

private fun JsonObject.long(key: String): Long? =
    text(key)?.let {
        it.toLongOrNull()
            ?: it.toDoubleOrNull()?.takeIf { d -> d % 1.0 == 0.0 }?.toLong()
    }

private fun JsonObject.int(key: String): Int? = long(key)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()

private fun JsonObject.bool(key: String): Boolean? =
    when (text(key)?.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }

private fun <T> JsonObject.list(
    key: String,
    read: (JsonObject) -> T,
): List<T> = (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(read) }

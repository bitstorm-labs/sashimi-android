package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.ItemsResponse
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.plex.PlexServer.Companion.metadataPath
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/** Libraries, lists and titles: everything that only reads. */
internal class PlexBrowse(
    private val server: PlexServer,
    private val random: Random,
) {
    /** Each parent's Plex type. It never changes for an id, so one lookup is enough. */
    private val parentTypes = ConcurrentHashMap<String, String>()

    /** Genre name to Plex's id, for each library and type. */
    private val genreIds = ConcurrentHashMap<String, Map<String, String>>()

    private fun items(container: PlexContainer): List<BaseItemDto> =
        container.metadata.map { PlexTranslator.item(it.inSectionOf(container)) }

    private fun page(container: PlexContainer): ItemsResponse {
        val items = items(container)
        return ItemsResponse(items, container.totalSize ?: container.size ?: items.size)
    }

    suspend fun libraries(): List<JellyfinLibrary> = server.fetch("/library/sections").directories.mapNotNull(PlexTranslator::library)

    // Lists

    /** A list as the screens ask for it. What Plex has no filter for is refused rather than left out. */
    class Query(
        val parentId: String?,
        val includeTypes: List<ItemType>?,
        val sortBy: String,
        val sortOrder: String,
        val isPlayed: Boolean?,
        val genres: List<String>? = null,
    )

    suspend fun list(
        query: Query,
        startIndex: Int,
        limit: Int,
    ): ItemsResponse {
        val parentId = query.parentId ?: throw PlexError.Unsupported
        val section = PlexTranslator.sectionKey(parentId) ?: return children(parentId, query, startIndex, limit)
        val filters = sectionFilters(section, query) ?: return ItemsResponse()
        val sort = sort(query.sortBy, query.sortOrder, isSection = true)
        val container =
            server.fetch("/library/sections/$section/all", filters + listOfNotNull(sort?.let { "sort" to it }), startIndex, limit)
        return page(container)
    }

    /** All of a list's ids at once, for a random order that must not be drawn anew for each page. */
    suspend fun ids(query: Query): List<String> {
        val parentId = query.parentId ?: throw PlexError.Unsupported
        val section = PlexTranslator.sectionKey(parentId) ?: return children(parentId, query, 0, Int.MAX_VALUE).items.map { it.id }
        val filters = sectionFilters(section, query) ?: return emptyList()
        // Drawn here: Plex would draw anew for each part of the list.
        val isRandom = query.sortBy == "Random"
        val sort = if (isRandom) null else sort(query.sortBy, query.sortOrder, isSection = true)
        val ids = linkedSetOf<String>()
        var start = 0
        while (true) {
            val part =
                server
                    .fetch(
                        "/library/sections/$section/all",
                        filters + listOfNotNull(sort?.let { "sort" to it }),
                        start,
                        IDS_AT_ONCE,
                    )
            val before = ids.size
            part.metadata.mapNotNullTo(ids) { it.ratingKey }
            start += part.metadata.size
            // It may give fewer at a time than asked for, so a short part is only the last one when it doesn't say how many there are.
            val isLast = part.totalSize?.let { start >= it } ?: (part.metadata.size < IDS_AT_ONCE)
            // A server that takes no notice of the start would go on for ever.
            if (isLast || ids.size == before) break
        }
        return if (isRandom) ids.shuffled(random) else ids.toList()
    }

    /** These titles, in this order. One that is gone is left out. */
    suspend fun byIds(ids: List<String>): ItemsResponse {
        if (ids.isEmpty()) return ItemsResponse()
        ids.forEach { metadataPath(it) }
        val container =
            try {
                server.fetch("/library/metadata/" + ids.distinct().joinToString(","))
            } catch (e: PlexError.HttpStatus) {
                if (e.code == NOT_FOUND) return ItemsResponse() else throw e
            }
        val found = items(container).associateBy { it.id }
        val items = ids.mapNotNull { found[it] }
        return ItemsResponse(items, items.size)
    }

    /**
     * How many titles come before [bound] in the library's alphabet, from Plex's own count for
     * each first letter. "#" holds what begins with a digit or a sign.
     */
    suspend fun countBefore(
        bound: String,
        query: Query,
    ): Int {
        val section = query.parentId?.let(PlexTranslator::sectionKey) ?: throw PlexError.Unsupported
        val filters = sectionFilters(section, query) ?: return 0
        val limit = bound.uppercase()
        return server
            .fetch("/library/sections/$section/firstCharacter", filters)
            .directories
            .filter { letter -> letter.title == "#" || (letter.title?.uppercase() ?: return@filter false) < limit }
            .sumOf { (it.size ?: 0).toLong() }
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
    }

    suspend fun genres(
        parentId: String,
        includeTypes: List<ItemType>?,
    ): List<String> {
        val section = PlexTranslator.sectionKey(parentId) ?: throw PlexError.Unsupported
        return genreIds(section, plexType(includeTypes), isFresh = true).keys.toList()
    }

    private suspend fun genreIds(
        section: String,
        type: String?,
        isFresh: Boolean = false,
    ): Map<String, String> {
        val cacheKey = "$section/$type"
        genreIds[cacheKey]?.takeIf { !isFresh }?.let { return it }
        val found =
            server
                .fetch("/library/sections/$section/genre", listOfNotNull(type?.let { "type" to it }))
                .directories
                .mapNotNull { genre ->
                    val name = genre.title ?: return@mapNotNull null
                    val id = genre.fastKey?.let(::genreFilter) ?: genre.key?.let(::genreFilter) ?: genre.key?.substringAfterLast('/')
                    id?.takeIf { it.isNotEmpty() }?.let { name to it }
                }.toMap()
        genreIds[cacheKey] = found
        return found
    }

    /** `/library/sections/1/all?genre=105` to `105`. */
    private fun genreFilter(key: String): String? =
        key
            .substringAfter('?', "")
            .split('&')
            .firstOrNull { it.startsWith("genre=") }
            ?.removePrefix("genre=")

    /** Null when nothing can match: none of the genres is one of this library's. */
    private suspend fun sectionFilters(
        section: String,
        query: Query,
    ): List<Pair<String, String>>? {
        val type = plexType(query.includeTypes)
        val genres =
            query.genres?.takeIf { it.isNotEmpty() }?.let { names ->
                val known = genreIds(section, type).let { if (it.keys.containsAll(names)) it else genreIds(section, type, isFresh = true) }
                names.mapNotNull { known[it] }.ifEmpty { return null }
            }
        return buildList {
            type?.let { add("type" to it) }
            when (query.isPlayed) {
                false -> add("unwatched" to "1")
                true -> add(watched(type))
                null -> Unit
            }
            // A comma is "or" in Plex's filters.
            genres?.let { add("genre" to it.joinToString(",")) }
        }
    }

    /**
     * A show counts as watched once every episode is, as on Jellyfin; `unwatched=0` would let
     * the half watched ones in. `>>` is Plex's "greater than".
     */
    private fun watched(type: String?): Pair<String, String> = if (type == TYPE_SHOW) "unwatchedLeaves" to "0" else "viewCount>>" to "0"

    /** What is under a show or a season. Plex filters these by unwatched alone, so the rest is done here, on the whole list. */
    private suspend fun children(
        parentId: String,
        query: Query,
        startIndex: Int,
        limit: Int,
    ): ItemsResponse {
        if (!query.genres.isNullOrEmpty()) throw PlexError.Unsupported
        val path = childrenPath(parentId, query.includeTypes)
        val sort = sort(query.sortBy, query.sortOrder, isSection = false)
        val asked = listOfNotNull(sort?.let { "sort" to it }, ("unwatched" to "1").takeIf { query.isPlayed == false })
        if (query.isPlayed != true) {
            return page(server.fetch(path, asked, startIndex.takeIf { limit != Int.MAX_VALUE }, limit.takeIf { it != Int.MAX_VALUE }))
        }
        val watched = items(server.fetch(path, asked)).filter { it.userData?.played == true }
        return ItemsResponse(watched.drop(startIndex).take(limit), watched.size)
    }

    /**
     * Where the episodes under a parent are. `/allLeaves` answers only for a show; on a season
     * it is empty, and a season's children are its episodes already. Callers have either.
     */
    private suspend fun childrenPath(
        parentId: String,
        includeTypes: List<ItemType>?,
    ): String {
        if (includeTypes?.contains(ItemType.EPISODE) != true) return metadataPath(parentId, CHILDREN)
        val type =
            parentTypes[parentId]
                ?: (
                    server
                        .fetch(metadataPath(parentId))
                        .metadata
                        .firstOrNull()
                        ?.type ?: ""
                ).also { parentTypes[parentId] = it }
        return metadataPath(parentId, if (type == "season") CHILDREN else ALL_LEAVES)
    }

    suspend fun random(
        parentId: String,
        includeTypes: List<ItemType>,
    ): BaseItemDto? {
        val section = PlexTranslator.sectionKey(parentId)
        if (section == null) return items(server.fetch(childrenPath(parentId, includeTypes))).randomOrNull(random)
        val query = listOfNotNull("sort" to "random", plexType(includeTypes)?.let { "type" to it })
        return items(server.fetch("/library/sections/$section/all", query, 0, 1)).firstOrNull()
    }

    // Home

    /** On Deck; for one show, its first unwatched episode that isn't a special. */
    suspend fun nextUp(
        limit: Int,
        seriesId: String?,
    ): List<BaseItemDto> {
        if (seriesId == null) return items(server.fetch("/library/onDeck", size = limit))
        val container = server.fetch(metadataPath(seriesId, ALL_LEAVES), listOf("unwatched" to "1"))
        val next = container.metadata.firstOrNull { (it.parentIndex ?: 0) > 0 } ?: return emptyList()
        return listOf(PlexTranslator.item(next.inSectionOf(container)))
    }

    /** What was started and not finished: Plex's row also has next episodes, which have no position. */
    suspend fun resume(limit: Int): List<BaseItemDto> {
        val container = server.fetch("/hubs/continueWatching/items", size = limit)
        return items(container.copy(metadata = container.metadata.filter { it.viewOffset != null }))
    }

    /**
     * What was added last. Plex lists a new season as one entry where Jellyfin has its show, so
     * the show stands in, once. With [asEpisodes], the episodes themselves.
     */
    suspend fun latest(
        parentId: String?,
        limit: Int,
        includeWatched: Boolean,
        asEpisodes: Boolean,
    ): List<BaseItemDto> {
        val section = parentId?.let { PlexTranslator.sectionKey(it) ?: throw PlexError.Unsupported }
        val filter = if (includeWatched) emptyList() else listOf("unwatched" to "1")
        if (asEpisodes && section != null) {
            val query = listOf("type" to TYPE_EPISODE, "sort" to "addedAt:desc") + filter
            return items(server.fetch("/library/sections/$section/all", query, 0, limit))
        }
        val container =
            server.fetch(
                if (section ==
                    null
                ) {
                    "/library/recentlyAdded"
                } else {
                    "/library/sections/$section/recentlyAdded"
                },
                filter,
                size = limit,
            )
        return container.metadata
            .map { it.inSectionOf(container) }
            .map { m -> if (m.type == "season") PlexTranslator.showOf(m) ?: PlexTranslator.item(m) else PlexTranslator.item(m) }
            .distinctBy { it.id }
    }

    /**
     * Films and shows. Episodes are left out as on Jellyfin: for a common word their full row,
     * ranked first, pushed every film and show past the limit.
     */
    suspend fun search(
        query: String,
        limit: Int,
    ): List<BaseItemDto> {
        val container = server.fetch("/hubs/search", listOf("query" to query, "limit" to "$limit"))
        // Plex's limit is for each kind, the caller's for all of them.
        return container.hubs
            .filter { it.type == "movie" || it.type == "show" }
            .flatMap { it.metadata }
            .map(PlexTranslator::item)
            .distinctBy { it.id }
            .take(limit)
    }

    // A title

    suspend fun item(itemId: String): BaseItemDto = PlexTranslator.item(server.metadata(itemId))

    suspend fun similar(
        itemId: String,
        limit: Int,
    ): List<BaseItemDto> = items(server.fetch(metadataPath(itemId, "/similar"), listOf("count" to "$limit"))).take(limit)

    suspend fun seasons(seriesId: String): List<BaseItemDto> =
        // A show may answer with "All episodes" first, which is no season and has no id.
        items(server.fetch(metadataPath(seriesId, CHILDREN))).filter { it.id.isNotEmpty() }

    suspend fun episodes(
        seriesId: String,
        seasonId: String?,
    ): List<BaseItemDto> =
        items(server.fetch(if (seasonId != null) metadataPath(seasonId, CHILDREN) else metadataPath(seriesId, ALL_LEAVES)))

    /** The show, for an episode or a season, and the library. */
    suspend fun ancestors(itemId: String): List<BaseItemDto> {
        val m = server.metadata(itemId)
        val item = PlexTranslator.item(m)
        return listOfNotNull(item.seriesId?.let { item(it) }, PlexTranslator.libraryItem(m))
    }

    suspend fun trailers(itemId: String): List<BaseItemDto> =
        server
            .fetch(metadataPath(itemId, "/extras"))
            .metadata
            .filter { it.subtype == PlexMetadata.TRAILER }
            .map(PlexTranslator::item)

    /** The theme's own path, which stands in for the id a theme has on Jellyfin. */
    suspend fun themePath(itemId: String): String? {
        val m = server.metadata(itemId)
        return (m.theme ?: m.grandparentTheme)?.takeIf { it.startsWith("/") }
    }

    companion object {
        /** A whole library in one answer can be more than a small box has room for. */
        const val IDS_AT_ONCE = 1_000
        private const val CHILDREN = "/children"
        private const val ALL_LEAVES = "/allLeaves"
        private const val NOT_FOUND = 404
        private const val TYPE_SHOW = "2"
        private const val TYPE_EPISODE = "4"

        private fun plexType(types: List<ItemType>?): String? =
            types.orEmpty().firstNotNullOfOrNull {
                when (it) {
                    ItemType.MOVIE -> "1"
                    ItemType.SERIES -> TYPE_SHOW
                    ItemType.SEASON -> "3"
                    ItemType.EPISODE -> TYPE_EPISODE
                    else -> null
                }
            }

        /**
         * Plex's sort for Jellyfin's, or null to keep the order Plex has. Under a show that is
         * by season and episode, and stays so for a sort by name: Jellyfin's names for sorting
         * go by the number there, and by title "Season 10" would come before "Season 2".
         */
        fun sort(
            sortBy: String,
            sortOrder: String,
            isSection: Boolean,
        ): String? {
            val field =
                when (sortBy.substringBefore(',')) {
                    "IndexNumber", "ParentIndexNumber" -> return null
                    "SortName" -> if (isSection) "titleSort" else return null
                    "DateCreated" -> "addedAt"
                    "PremiereDate", "ProductionYear" -> "originallyAvailableAt"
                    "DatePlayed" -> "lastViewedAt"
                    "CommunityRating" -> "audienceRating"
                    "CriticRating" -> "rating"
                    "Runtime" -> "duration"
                    "VideoBitRate" -> "mediaBitrate"
                    "Random" -> return "random"
                    else -> "titleSort"
                }
            return if (sortOrder == "Descending") "$field:desc" else field
        }
    }
}

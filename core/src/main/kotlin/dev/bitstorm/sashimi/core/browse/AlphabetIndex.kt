package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.server.MediaServerClient
import java.text.Normalizer

/**
 * The side alphabet index (# A–Z) on a name-sorted library grid.
 *
 * The grid is paged, so a letter can point past what has loaded. A letter's
 * position comes from the server instead: an Items count with the grid's own
 * filters plus `NameLessThan`, which Jellyfin compares against each item's
 * SortName, the same key `SortBy=SortName` orders by ("The Matrix" sorts and
 * files as "matrix"). That count is the index of the first item at or after
 * the letter.
 */
object AlphabetIndex {
    const val OTHER = '#'

    /**
     * Not on the strip: what [sortLetterOf] gives a name the server sorts after "z"
     * (Cyrillic, CJK, ...). The strip files those under #, but the server puts them
     * after Z, so [localIndex] must rank them there or a descending grid, which
     * starts with them, sends every letter to the top.
     */
    const val AFTER_Z = '\uE000'

    /** Below this many items the grid is short enough to scroll by hand. */
    const val MIN_ITEMS = 50

    private val ASCENDING_LETTERS: List<Char> = listOf(OTHER) + ('A'..'Z')
    private val LEADING_ARTICLES = listOf("the ", "a ", "an ")

    /** The strip top to bottom: # A–Z, or Z–A # when the grid is descending. */
    fun letters(direction: SortDirection): List<Char> =
        if (direction == SortDirection.ASCENDING) ASCENDING_LETTERS else ASCENDING_LETTERS.reversed()

    /** 0 for #, 1..26 for A..Z, 27 for [AFTER_Z]: the order the server sorts them in. */
    private fun rank(letter: Char): Int =
        when (letter) {
            OTHER -> 0
            AFTER_Z -> 27
            else -> letter - 'A' + 1
        }

    /** The index letter a sort key files under; digits, punctuation and blanks are #. */
    fun letterOf(sortKey: String): Char {
        val first = sortKey.trimStart().firstOrNull() ?: return OTHER
        val base = Normalizer.normalize(first.toString(), Normalizer.Form.NFD).first().uppercaseChar()
        return if (base in 'A'..'Z') base else OTHER
    }

    /**
     * An item's letter, from its SortName when the server sent one. Without it,
     * the name minus a leading article, which is Jellyfin's default sort rule.
     */
    fun letterOf(item: BaseItemDto): Char = letterOf(sortKey(item))

    /** [letterOf], except a name the server sorts after "z" is [AFTER_Z]: where it sits in the grid. */
    fun sortLetterOf(item: BaseItemDto): Char {
        val key = sortKey(item)
        val letter = letterOf(key)
        if (letter != OTHER) return letter
        val first = key.trimStart().firstOrNull() ?: return OTHER
        return if (first.lowercaseChar() > 'z') AFTER_Z else OTHER
    }

    private fun sortKey(item: BaseItemDto): String {
        item.sortName?.let { return it }
        val name = item.name.trimStart()
        val article = LEADING_ARTICLES.firstOrNull { name.startsWith(it, ignoreCase = true) && name.length > it.length }
        return if (article != null) name.substring(article.length) else name
    }

    /**
     * Whether the grid gets an index: only when sorted by name (either
     * direction), not filtered by a client-side search (indices would not match
     * the server's), and at least two screens long.
     */
    fun isAvailable(
        sort: LibrarySort,
        searchText: String,
        totalCount: Int,
        itemsPerScreen: Int,
    ): Boolean =
        sort == LibrarySort.NAME &&
            searchText.isBlank() &&
            totalCount >= maxOf(MIN_ITEMS, itemsPerScreen * 2)

    /**
     * The `NameLessThan` bound whose count positions [letter], or null when the
     * answer is the top of the grid with no query (# ascending).
     * Ascending counts what sorts before the letter; descending counts what
     * sorts before the next letter, and the index is everything else. Z
     * descending is not the top: names the server sorts after "z" (Cyrillic,
     * CJK) come first, so it counts up to "{", the character after "z".
     */
    fun nameLessThan(
        letter: Char,
        direction: SortDirection,
    ): String? =
        when (direction) {
            SortDirection.ASCENDING -> if (letter == OTHER) null else letter.lowercase()
            SortDirection.DESCENDING ->
                when (letter) {
                    OTHER -> "a"
                    'Z' -> "{"
                    else -> (letter + 1).lowercase()
                }
        }

    /**
     * The index of the first item at [letter] (or, when it has none, the next
     * letter in the grid's order), given [countBefore] from [nameLessThan]'s
     * query. A letter past the last item lands on the last item.
     */
    fun indexFromCount(
        letter: Char,
        direction: SortDirection,
        countBefore: Int,
        total: Int,
    ): Int {
        if (nameLessThan(letter, direction) == null) return 0
        val raw = if (direction == SortDirection.ASCENDING) countBefore else total - countBefore
        return raw.coerceIn(0, maxOf(total - 1, 0))
    }

    /**
     * The same answer from the items already loaded ([itemLetters] in grid
     * order), with no request. Null when it depends on items not loaded yet.
     */
    fun localIndex(
        itemLetters: List<Char>,
        letter: Char,
        direction: SortDirection,
        fullyLoaded: Boolean,
    ): Int? {
        val target = rank(letter)
        val found =
            itemLetters.indexOfFirst {
                if (direction == SortDirection.ASCENDING) rank(it) >= target else rank(it) <= target
            }
        return when {
            found >= 0 -> found
            fullyLoaded && itemLetters.isNotEmpty() -> itemLetters.lastIndex
            else -> null
        }
    }

    /**
     * The absolute index of [letter] in a name-sorted grid of [totalCount]
     * items, asked of the server with the grid's own [query]: library, types,
     * watched/favorites filter and genre.
     */
    suspend fun resolve(
        client: MediaServerClient,
        letter: Char,
        query: LibraryQuery,
        totalCount: Int,
    ): Int {
        val direction = query.direction
        val bound = nameLessThan(letter, direction) ?: return 0
        val countBefore =
            client
                .getItems(
                    parentId = query.parentId,
                    includeTypes = query.includeTypes,
                    sortBy = LibrarySort.NAME.wire,
                    sortOrder = direction.wire,
                    limit = 0,
                    startIndex = 0,
                    isPlayed = query.filter.isPlayed,
                    isFavorite = query.filter.isFavorite,
                    genres = query.genre?.let { listOf(it) },
                    nameLessThan = bound,
                ).totalRecordCount
        return indexFromCount(letter, direction, countBefore, totalCount)
    }
}

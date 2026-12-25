package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.model.BaseItemDto

/** What a library's titles are gathered by. */
enum class LibraryGrouping(
    val label: String,
    /** How it is saved: never renamed. */
    val wire: String,
    /** The group of the titles that don't say. */
    val missing: String,
) {
    NONE("None", "none", ""),
    DECADE("Decade", "decade", "No year"),
    GENRE("Genre", "genre", "No genre"),
    PARENTAL_RATING("Parental Rating", "rating", "Not rated"),
    STUDIO("Studio", "studio", "No studio"),
    ;

    /** A film can have several genres and studios, and is in the group of each. */
    internal fun of(item: BaseItemDto): List<String> =
        when (this) {
            NONE -> emptyList()
            DECADE -> listOfNotNull(item.displayYear?.let { "${it / 10 * 10}s" })
            GENRE -> item.genres.orEmpty()
            PARENTAL_RATING -> listOfNotNull(item.officialRating)
            STUDIO -> item.studios.orEmpty().map { it.name }
        }.filter { it.isNotBlank() }.distinct()
}

/** Never empty, and in the library's own order. */
data class LibraryGroup(
    val name: String,
    val items: List<BaseItemDto>,
    /** The one whose picture stands for them all. */
    val cover: BaseItemDto = items.first(),
)

object LibraryGroups {
    fun of(
        items: List<BaseItemDto>,
        grouping: LibraryGrouping,
    ): List<LibraryGroup> {
        if (grouping == LibraryGrouping.NONE) return emptyList()
        val byName = linkedMapOf<String, MutableList<BaseItemDto>>()
        for (item in items) {
            grouping.of(item).ifEmpty { listOf(grouping.missing) }.forEach { byName.getOrPut(it) { mutableListOf() } += item }
        }
        val names = byName.keys.sortedWith(orderOf(grouping) { byName.getValue(it).size })
        // A film in several groups would stand for all of them.
        val taken = mutableSetOf<String>()
        return names.map { name ->
            val own = byName.getValue(name)
            val cover = own.firstOrNull { it.id !in taken } ?: own.first()
            taken += cover.id
            LibraryGroup(name, own, cover)
        }
    }

    /** The newest decade first, and the studio with the most titles: there can be hundreds with one. */
    private fun orderOf(
        grouping: LibraryGrouping,
        sizeOf: (String) -> Int,
    ): Comparator<String> {
        val byName = String.CASE_INSENSITIVE_ORDER
        val order =
            when (grouping) {
                LibraryGrouping.DECADE -> byName.reversed()
                LibraryGrouping.STUDIO -> compareByDescending(sizeOf).then(byName)
                else -> byName
            }
        return compareBy<String> { it == grouping.missing }.then(order)
    }
}

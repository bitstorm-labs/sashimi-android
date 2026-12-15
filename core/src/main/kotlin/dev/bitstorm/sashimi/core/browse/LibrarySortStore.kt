package dev.bitstorm.sashimi.core.browse

/** A library's sort field and direction. */
data class LibrarySortChoice(
    val sort: LibrarySort = LibrarySort.NAME,
    val direction: SortDirection = SortDirection.ASCENDING,
)

/** Where [LibrarySortStore] keeps its strings (SharedPreferences in the app). */
interface LibrarySortPersistence {
    fun load(libraryId: String): String?

    fun save(
        libraryId: String,
        value: String,
    )
}

/**
 * The sort each library was last browsed with, kept on this device only (not
 * settings-synced: library ids are per server). Stored as "Wire:Direction"
 * using Jellyfin's names, so it survives enum renames; a value this build does
 * not know, from an older or newer build, reads as Name and never throws.
 */
class LibrarySortStore(
    private val persistence: LibrarySortPersistence,
) {
    fun load(libraryId: String): LibrarySortChoice {
        val raw = persistence.load(libraryId) ?: return LibrarySortChoice()
        val sort = raw.substringBefore(SEPARATOR)
        val direction = if (SEPARATOR in raw) raw.substringAfter(SEPARATOR) else null
        return LibrarySortChoice(LibrarySort.fromWire(sort), SortDirection.fromWire(direction))
    }

    fun save(
        libraryId: String,
        choice: LibrarySortChoice,
    ) = persistence.save(libraryId, "${choice.sort.wire}$SEPARATOR${choice.direction.wire}")

    private companion object {
        const val SEPARATOR = ":"
    }
}

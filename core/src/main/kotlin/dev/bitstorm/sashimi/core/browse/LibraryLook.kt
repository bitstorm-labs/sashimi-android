package dev.bitstorm.sashimi.core.browse

/** How a library's titles are laid out: the same four as in Sashimi for Apple. */
enum class LibraryViewMode(
    val label: String,
    /** How it is saved: never renamed. */
    val wire: String,
) {
    /** A grid of 2:3 covers, round ones for YouTube channels. */
    POSTER("Poster", "poster"),

    /** A grid of 16:9 pictures. */
    THUMBNAILS("Thumbnails", "thumbnails"),

    /** Rows with a small cover, the title's facts and the start of its plot. */
    INFO_LIST("Info List", "infoList"),

    /** Dense rows: title and year. */
    LIST("List", "list"),
    ;

    val isRows: Boolean get() = this == INFO_LIST || this == LIST
}

/** How large the pictures of a grid are. */
enum class LibraryPictureSize(
    val label: String,
    val wire: String,
) {
    SMALL("Small", "small"),
    MEDIUM("Medium", "medium"),
    LARGE("Large", "large"),
}

/** Which way a grid runs. Rows of titles always go down, and so does everything on a TV. */
enum class LibraryScroll(
    val label: String,
    val wire: String,
) {
    DOWN("Up and Down", "down"),
    SIDEWAYS("Sideways", "sideways"),
}

/** A library's layout. The size and the way it scrolls wait for the next grid while the titles are in rows. */
data class LibraryLook(
    val mode: LibraryViewMode = LibraryViewMode.POSTER,
    val size: LibraryPictureSize = LibraryPictureSize.MEDIUM,
    val grouping: LibraryGrouping = LibraryGrouping.NONE,
    val scroll: LibraryScroll = LibraryScroll.DOWN,
) {
    val isSideways: Boolean get() = scroll == LibraryScroll.SIDEWAYS && !mode.isRows
}

/** Where [LibraryLookStore] keeps its strings (SharedPreferences in the app). */
interface LibraryLookPersistence {
    fun load(key: String): String?

    fun save(
        key: String,
        value: String,
    )
}

/**
 * The layout each library was last browsed in, on this device only: what fits a
 * phone doesn't fit a TV. Whatever this build doesn't know reads as the default.
 */
class LibraryLookStore(
    private val persistence: LibraryLookPersistence,
) {
    fun load(library: LibraryKey): LibraryLook {
        val saved = persistence.load(library.wire).orEmpty().split(SEPARATOR)
        val default = LibraryLook()
        return LibraryLook(
            mode = LibraryViewMode.entries.firstOrNull { it.wire == saved.first() } ?: default.mode,
            size = LibraryPictureSize.entries.firstOrNull { it.wire == saved.getOrNull(1) } ?: default.size,
            grouping = LibraryGrouping.entries.firstOrNull { it.wire == saved.getOrNull(2) } ?: default.grouping,
            scroll = LibraryScroll.entries.firstOrNull { it.wire == saved.getOrNull(3) } ?: default.scroll,
        )
    }

    fun save(
        library: LibraryKey,
        look: LibraryLook,
    ) = persistence.save(
        library.wire,
        listOf(look.mode.wire, look.size.wire, look.grouping.wire, look.scroll.wire).joinToString(SEPARATOR),
    )

    private companion object {
        const val SEPARATOR = ":"
    }
}

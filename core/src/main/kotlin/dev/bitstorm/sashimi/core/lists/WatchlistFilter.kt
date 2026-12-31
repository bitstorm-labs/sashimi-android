package dev.bitstorm.sashimi.core.lists

/**
 * The Watchlist page's "All / Available" filter, the same on every Sashimi app.
 * Available: on the Jellyfin server you're signed in to, by the test that decides
 * the "Not on server" tag ([Watchlist.tag]). A requested title isn't.
 */
data class WatchlistFilter(
    /** The whole Watchlist, in the server's order. */
    private val all: List<WatchlistEntry>,
    private val availableOnly: Boolean,
) {
    /** The titles to show, still in the server's order. */
    val shown: List<WatchlistEntry> = if (availableOnly) all.filter { it.itemId != null } else all

    /** How many there are without the filter. */
    val total: Int get() = all.size

    /** The count says how many of the total are shown. An empty Watchlist has nothing to filter. */
    val isOn: Boolean get() = availableOnly && all.isNotEmpty()

    /** With both kinds of title to tell apart, or to turn it off again. */
    val isOffered: Boolean get() = isOn || (all.any { it.itemId != null } && all.any { it.itemId == null })

    /** There are titles, and the filter hides every one. */
    val hidesAll: Boolean get() = isOn && shown.isEmpty()
}

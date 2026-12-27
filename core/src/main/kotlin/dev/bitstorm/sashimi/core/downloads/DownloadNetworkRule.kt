package dev.bitstorm.sashimi.core.downloads

/** Why no download moves right now. */
enum class DownloadWait {
    NETWORK,

    /** There is a network, but "Download over Mobile Data" is off and this one may cost something. */
    WIFI,
}

/**
 * "Download over Mobile Data". Off, all of a download keeps to Wi-Fi or a cable: the video, its pictures, its subtitles
 * and what a Plex server is asked meanwhile, whether a person or the app queued it. It goes on by itself there.
 */
object DownloadNetworkRule {
    /**
     * Mobile data is mobile data on an unlimited plan too, which Android calls unmetered. A Wi-Fi can be metered:
     * another phone's hotspot, or one the person has marked so.
     */
    fun isFree(
        isMobile: Boolean,
        isMetered: Boolean,
        isRoaming: Boolean,
    ): Boolean = !isMobile && !isMetered && !isRoaming

    fun wait(
        allowsMobileData: Boolean,
        isOnline: Boolean,
        isFree: Boolean,
    ): DownloadWait? =
        when {
            !isOnline -> DownloadWait.NETWORK
            allowsMobileData || isFree -> null
            else -> DownloadWait.WIFI
        }
}

/** "Delete Downloads After Watching". */
object WatchedDownload {
    /** Where the servers call a title watched, so that stopping in the credits counts. */
    fun isWatched(row: DownloadedItemEntity): Boolean = KeepNextEpisodesPlanner.download(row).isWatchedLocally

    fun notice(names: List<String>): String =
        names.singleOrNull()?.let { "Deleted $it after watching" } ?: "Deleted ${names.size} downloads after watching"
}

package dev.bitstorm.sashimi.core.model

/**
 * YouTube-library detection, the one rule every screen uses (#316). A YouTube
 * library reports collection type "tvshows", so it is recognised by its name,
 * or by a media path when the caller has one (Swift `isYouTube` parity). It
 * used to be spelled out in six places, five of them name-only, so a library
 * the detail page treated as YouTube got square posters and a Shuffle button
 * on Home, See All and the library grid.
 */
object YouTubeLibrary {
    fun matches(
        libraryName: String?,
        path: String? = null,
    ): Boolean =
        libraryName?.contains("youtube", ignoreCase = true) == true ||
            path?.contains("youtube", ignoreCase = true) == true

    /**
     * A grid card's round poster. The path test needs a library around it:
     * Search and other library-less grids mix every library, so a movie
     * that merely sits under a folder named "youtube" must stay square there.
     */
    fun gridCardMatches(
        libraryName: String?,
        path: String?,
    ): Boolean = libraryName != null && matches(libraryName, path)
}

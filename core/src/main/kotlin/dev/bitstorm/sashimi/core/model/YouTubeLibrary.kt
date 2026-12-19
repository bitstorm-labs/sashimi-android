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
}

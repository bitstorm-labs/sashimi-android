package dev.bitstorm.sashimi.core.model

/**
 * The two letters of an episode code. A screen passes the ones of its language ("F" for Folge);
 * [ENGLISH] is for what is sent elsewhere and so reads the same whatever this device speaks.
 */
data class EpisodeLetters(
    val season: String,
    val episode: String,
) {
    /** "S2:E4" with [separator] ":". */
    fun code(
        seasonNumber: Int,
        episodeNumber: Int,
        separator: String,
    ): String = season(seasonNumber) + separator + episode(episodeNumber)

    /** "S2"; [number] may come padded, "04". */
    fun season(number: Any): String = "$season$number"

    /** "E4", for where no season is named. */
    fun episode(number: Any): String = "$episode$number"

    companion object {
        val ENGLISH = EpisodeLetters(season = "S", episode = "E")
    }
}

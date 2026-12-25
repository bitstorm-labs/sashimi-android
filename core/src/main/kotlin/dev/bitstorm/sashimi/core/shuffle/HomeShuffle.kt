package dev.bitstorm.sashimi.core.shuffle

import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.model.YouTubeLibrary

/** When Home has its Shuffle button. */
enum class HomeShuffleButton(
    val key: String,
    val label: String,
) {
    ALWAYS("always", "Always"),
    PORTRAIT("portrait", "In portrait only"),
    OFF("off", "Never"),
    ;

    fun isShown(isPortrait: Boolean) = this == ALWAYS || (this == PORTRAIT && isPortrait)

    companion object {
        fun fromKey(key: String?): HomeShuffleButton = entries.firstOrNull { it.key == key } ?: ALWAYS
    }
}

/**
 * What Home's Shuffle button picks from: a library chosen in Settings, else it asks each time. The choices
 * are kept as "server/library": Jellyfin makes a library's id from its name, so two servers can share one.
 */
object HomeShuffle {
    /** Those with films or episodes: Shuffle finds nothing in music or home videos. Null is a mixed library. */
    private val KINDS = setOf(null, "movies", "tvshows", "mixed")

    /** YouTube libraries have no Shuffle of their own either. */
    fun offered(libraries: List<JellyfinLibrary>): List<JellyfinLibrary> =
        libraries.filter { it.collectionType?.lowercase() in KINDS && !YouTubeLibrary.matches(it.name) }

    /** The one to shuffle without asking, or null. */
    fun direct(
        offered: List<JellyfinLibrary>,
        chosen: String?,
    ): JellyfinLibrary? = offered.singleOrNull() ?: offered.firstOrNull { it.id == chosen }

    /** The library chosen on [serverId]. */
    fun chosen(
        choices: Set<String>,
        serverId: String?,
    ): String? = choices.firstOrNull { it.startsWith("$serverId/") }?.substringAfter('/')

    /** [choices] with [libraryId] (null: ask each time) for [serverId]. */
    fun choose(
        choices: Set<String>,
        serverId: String,
        libraryId: String?,
    ): Set<String> = choices.filterNot { it.startsWith("$serverId/") }.toSet() + setOfNotNull(libraryId?.let { "$serverId/$it" })
}

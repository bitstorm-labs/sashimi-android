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

/** What Home's Shuffle button picks from: a library chosen in Settings, else it asks each time. */
object HomeShuffle {
    /** The libraries that have a Shuffle button of their own. */
    fun offered(libraries: List<JellyfinLibrary>): List<JellyfinLibrary> = libraries.filterNot { YouTubeLibrary.matches(it.name) }

    /**
     * The one to shuffle without asking, or null. [chosen] has one for each server the viewer chose on: ids
     * of another server's libraries are simply not among [offered].
     */
    fun direct(
        offered: List<JellyfinLibrary>,
        chosen: Set<String>,
    ): JellyfinLibrary? = offered.singleOrNull() ?: offered.firstOrNull { it.id in chosen }

    /** [chosen] with [libraryId] (null: ask each time) for the server that has [known] libraries. */
    fun choose(
        chosen: Set<String>,
        known: Collection<String>,
        libraryId: String?,
    ): Set<String> = chosen - known.toSet() + setOfNotNull(libraryId)
}

package dev.bitstorm.sashimi.core.browse

/**
 * Whose choices for a library: Jellyfin makes a library's id from its name, so
 * libraries of the same name have the same id on every server.
 */
data class LibraryKey(
    val serverId: String?,
    val libraryId: String,
) {
    /** What the choices are saved under. */
    val wire: String get() = "$serverId/$libraryId"
}

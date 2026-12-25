package dev.bitstorm.sashimi.ui.library

import dev.bitstorm.sashimi.core.browse.LibraryLookPersistence

class SavedLooks : LibraryLookPersistence {
    private val map = mutableMapOf<String, String>()

    override fun load(libraryId: String): String? = map[libraryId]

    override fun save(
        libraryId: String,
        value: String,
    ) {
        map[libraryId] = value
    }
}

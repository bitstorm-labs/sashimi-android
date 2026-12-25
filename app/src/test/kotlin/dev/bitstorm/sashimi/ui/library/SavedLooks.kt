package dev.bitstorm.sashimi.ui.library

import dev.bitstorm.sashimi.core.browse.LibraryLookPersistence

class SavedLooks : LibraryLookPersistence {
    private val map = mutableMapOf<String, String>()

    override fun load(key: String): String? = map[key]

    override fun save(
        key: String,
        value: String,
    ) {
        map[key] = value
    }
}

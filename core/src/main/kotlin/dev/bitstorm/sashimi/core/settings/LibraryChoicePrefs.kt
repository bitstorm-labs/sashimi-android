package dev.bitstorm.sashimi.core.settings

import android.content.SharedPreferences
import dev.bitstorm.sashimi.core.browse.LibraryKey
import dev.bitstorm.sashimi.core.browse.LibraryLookPersistence
import dev.bitstorm.sashimi.core.browse.LibrarySortPersistence

/**
 * One kind of choice per library, in a file of its own. Up to 0.38.0-beta8 it went by the library's id alone
 * and so counted for every server: the first time it is asked, each of [serverIds] gets a copy of those.
 */
internal class LibraryChoicePrefs(
    private val prefs: SharedPreferences,
    private val serverIds: () -> List<String>,
) : LibrarySortPersistence,
    LibraryLookPersistence {
    private var isMoved = false

    override fun load(key: String): String? {
        moveOld()
        return prefs.getString(key, null)
    }

    override fun save(
        key: String,
        value: String,
    ) {
        moveOld()
        prefs.edit().putString(key, value).apply()
    }

    private fun moveOld() {
        if (isMoved) return
        val servers = serverIds()
        if (servers.isEmpty()) return
        isMoved = true
        val old = prefs.all.filterKeys { '/' !in it }
        if (old.isEmpty()) return
        val edit = prefs.edit()
        for ((libraryId, value) in old) {
            for (server in servers) edit.putString(LibraryKey(server, libraryId).wire, value as? String)
            edit.remove(libraryId)
        }
        edit.apply()
    }
}

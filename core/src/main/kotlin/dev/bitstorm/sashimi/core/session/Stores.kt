package dev.bitstorm.sashimi.core.session

/**
 * Persistence for the saved-server list + active-server pointer. The real
 * Android impl is SharedPreferences-backed; tests use an in-memory fake. Kept
 * as an interface so the session recover/reauth logic can be unit-tested
 * without Android.
 */
interface ServerStore {
    fun loadServers(): List<ServerConfig>

    /** Whether an earlier list that couldn't be read is still kept. Its servers' tokens may be wanted again. */
    fun hasUnreadableServers(): Boolean = false

    fun saveServers(servers: List<ServerConfig>)

    fun getActiveServerId(): String?

    fun setActiveServerId(id: String?)
}

/**
 * Secure per-server token storage. Mirrors the Swift KeychainHelper contract:
 * [save] returns false when the write fails (login then aborts visibly instead
 * of stranding a session that vanishes next launch). The real impl is backed by
 * EncryptedSharedPreferences.
 */
interface TokenStore {
    fun get(key: String): String?

    /**
     * [get] for values that belong together, all from before a [saveAll] or all from
     * after it. Those there are; null when the store can't say, which is not "none".
     */
    fun getAll(keys: Set<String>): Map<String, String>? = keys.mapNotNull { key -> get(key)?.let { key to it } }.toMap()

    /** Everything stored, or null when the store can't say. */
    fun keys(): Set<String>? = null

    fun save(
        value: String,
        key: String,
    ): Boolean

    fun delete(key: String)

    /** [save] for values that belong together. The app's own store saves all of them, or none and returns false. */
    fun saveAll(values: Map<String, String>): Boolean = values.all { (key, value) -> save(value, key) }

    /** [delete] for values that belong together. They are gone for good once it returns true. */
    fun deleteAll(keys: Set<String>): Boolean {
        keys.forEach(::delete)
        return true
    }
}

/**
 * Servers the user removed whose unfinished downloads are still to be cleared.
 * Written before the server leaves the list, so a kill in between is made up
 * for at the next start. Only an explicit removal ever adds to it: a server
 * merely missing from the session's list may not be loaded yet.
 */
interface RemovedServers {
    fun add(serverId: String)

    fun pending(): Set<String>

    fun done(serverId: String)
}

/** Not durable: for tests. */
class InMemoryRemovedServers : RemovedServers {
    private val ids = mutableSetOf<String>()

    @Synchronized
    override fun add(serverId: String) {
        ids += serverId
    }

    @Synchronized
    override fun pending(): Set<String> = ids.toSet()

    @Synchronized
    override fun done(serverId: String) {
        ids -= serverId
    }
}

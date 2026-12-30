package dev.bitstorm.sashimi.core.session

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dev.bitstorm.sashimi.core.channels.ChannelReminder
import dev.bitstorm.sashimi.core.channels.ReminderStore
import dev.bitstorm.sashimi.core.channels.ServerClockStore
import dev.bitstorm.sashimi.core.downloads.DownloadFoldStore
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesPersistence
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesSetting
import dev.bitstorm.sashimi.core.home.HiddenSeries
import dev.bitstorm.sashimi.core.home.HiddenSeriesStore
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowStore
import dev.bitstorm.sashimi.core.playback.RememberedPicks
import dev.bitstorm.sashimi.core.playback.TrackMemoryStore
import dev.bitstorm.sashimi.core.plex.PlexPutBack
import dev.bitstorm.sashimi.core.plex.PlexPutBackStore
import dev.bitstorm.sashimi.core.search.RecentSearchPersistence
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.settings.earlierEntry
import dev.bitstorm.sashimi.core.wrapped.WrappedHomeRowStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Duration

/**
 * SharedPreferences-backed [ServerStore]. The server list is non-secret
 * metadata (URLs, usernames, ids); only tokens go in the encrypted store.
 */
class PrefsServerStore(
    context: Context,
) : ServerStore,
    RemovedServers {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Plex servers have a list of their own. An app from before there were any reads everything in
     * [KEY_SERVERS] as a Jellyfin server: it would send that server the Plex token, and
     * save the entry back without what makes it a Plex one.
     */
    override fun loadServers(): List<ServerConfig> {
        val jellyfin = load(KEY_SERVERS, KEY_SERVERS_UNREADABLE)
        val plex = load(KEY_PLEX, KEY_PLEX_UNREADABLE)
        if (plex.isEmpty()) return jellyfin
        val order = prefs.getString(KEY_ORDER, null)?.split(',').orEmpty()
        // Those an older app has added since come last, as they would have.
        return (jellyfin + plex).sortedBy { server -> order.indexOf(server.id).takeIf { it >= 0 } ?: Int.MAX_VALUE }
    }

    private fun load(
        key: String,
        keyUnreadable: String,
    ): List<ServerConfig> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ServerConfig>>(raw) }.getOrElse {
            // Unreadable: the app starts signed out, but the next save must not
            // overwrite the only copy of the list the tokens are keyed by (#318).
            // Keep it aside so it can still be recovered.
            prefs.edit().putString(keyUnreadable, raw).commit()
            emptyList()
        }
    }

    override fun hasUnreadableServers(): Boolean = prefs.contains(KEY_SERVERS_UNREADABLE) || prefs.contains(KEY_PLEX_UNREADABLE)

    override fun saveServers(servers: List<ServerConfig>) {
        // commit, not apply: the token for a newly added server is already
        // committed, so a kill before an async write landed left a token with
        // no server entry and the server silently gone at the next launch (#318).
        val (plex, jellyfin) = servers.partition { it.kind == ServerKind.PLEX }
        prefs
            .edit()
            .putString(KEY_SERVERS, json.encodeToString(jellyfin))
            .apply {
                if (plex.isEmpty()) {
                    remove(KEY_PLEX).remove(KEY_ORDER)
                } else {
                    putString(KEY_PLEX, json.encodeToString(plex)).putString(KEY_ORDER, servers.joinToString(",") { it.id })
                }
            }.commit()
    }

    override fun getActiveServerId(): String? = prefs.getString(KEY_ACTIVE, null)

    override fun setActiveServerId(id: String?) {
        prefs
            .edit()
            .apply {
                if (id == null) remove(KEY_ACTIVE) else putString(KEY_ACTIVE, id)
            }.apply()
    }

    override fun pending(): Set<String> = prefs.getStringSet(KEY_REMOVED, null)?.toSet().orEmpty()

    override fun add(serverId: String) = updateRemoved { it + serverId }

    override fun done(serverId: String) = updateRemoved { it - serverId }

    /** commit, as in [saveServers]: it has to be there after a kill. */
    @Synchronized
    private fun updateRemoved(change: (Set<String>) -> Set<String>) {
        prefs.edit().putStringSet(KEY_REMOVED, change(pending())).commit()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_servers"
        private const val KEY_SERVERS = "servers"
        private const val KEY_PLEX = "servers.plex"

        /** The ids of both lists, as they are shown. */
        private const val KEY_ORDER = "servers.order"
        private const val KEY_ACTIVE = "activeServerId"
        private const val KEY_REMOVED = "removedServerIds"

        /** The last server list that failed to decode, kept for recovery. */
        const val KEY_SERVERS_UNREADABLE = "servers.unreadable"
        const val KEY_PLEX_UNREADABLE = "servers.plex.unreadable"
    }
}

/**
 * EncryptedSharedPreferences-backed [TokenStore] — the Android analogue of the
 * Swift Keychain. [save] returns the commit result so a failed write aborts
 * login visibly (see SessionManager.login).
 */
class EncryptedTokenStore(
    context: Context,
) : TokenStore {
    private val appContext = context.applicationContext

    /**
     * Null when the store cannot be opened right now. Opening is fallible in
     * ways that are not the caller's fault: the Tink keyset lives in this prefs
     * file but the AES master key lives in the hardware-backed Android
     * Keystore, so the two can desynchronise, and the keystore itself can be
     * briefly unavailable.
     *
     * This once threw straight out of the lazy initialiser and crash-looped
     * the app at launch; the fix for that deleted the whole file on ANY
     * failure. [TokenStoreOpener] resets only a keyset that can never be
     * decrypted again, or one that failed the same way on three separate
     * launches with the user unlocked; anything else keeps every token and is
     * retried after a short backoff. Either way the rest of the app just sees
     * "no saved token" for now, never a crash.
     */
    private val opener =
        TokenStoreOpener(
            open = ::open,
            reset = { appContext.deleteSharedPreferences(PREFS_NAME) },
            ledger = PrefsTokenStoreFailureLedger(appContext),
            isUserUnlocked = { appContext.getSystemService(UserManager::class.java)?.isUserUnlocked ?: true },
        )

    private val prefs: SharedPreferences? get() = opener.get()

    private fun open(): SharedPreferences {
        val masterKey =
            MasterKey
                .Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
        return EncryptedSharedPreferences.create(
            appContext,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    override fun get(key: String): String? = prefs?.getString(key, null)

    // Returning false when the store is unavailable preserves the existing
    // contract: SessionManager.login aborts visibly rather than appearing to
    // succeed and then losing the session on the next launch.
    override fun save(
        value: String,
        key: String,
    ): Boolean = prefs?.edit()?.putString(key, value)?.commit() ?: false

    override fun delete(key: String) {
        prefs?.edit()?.remove(key)?.apply()
    }

    override fun getAll(keys: Set<String>): Map<String, String>? = prefs.readAll(keys)

    override fun keys(): Set<String>? = runCatching { prefs?.all?.keys?.toSet() }.getOrNull()

    override fun saveAll(values: Map<String, String>): Boolean = prefs.commit { values.forEach { (key, value) -> putString(key, value) } }

    // commit: a kill right after must not bring a token back that belongs to no server any more.
    override fun deleteAll(keys: Set<String>): Boolean = prefs.commit { keys.forEach(::remove) }

    companion object {
        private const val PREFS_NAME = "sashimi_tokens"
    }
}

/** Everything in one edit, on disk when this returns true. A store that can't be opened, or that throws, changes nothing. */
internal fun SharedPreferences?.commit(change: SharedPreferences.Editor.() -> Unit): Boolean =
    runCatching { this?.let { prefs -> synchronized(prefs) { prefs.edit().apply(change).commit() } } }.getOrNull() ?: false

/** One reading, never of half a [commit]. Null for a store that can't be opened, or a value that can't be read. */
internal fun SharedPreferences?.readAll(keys: Set<String>): Map<String, String>? =
    runCatching {
        this?.let { prefs ->
            synchronized(prefs) { keys.mapNotNull { key -> prefs.getString(key, null)?.let { key to it } }.toMap() }
        }
    }.getOrNull()

/**
 * Plain prefs for [TokenStoreOpener]'s cross-launch failure count: never a
 * token, and readable even when the encrypted store is not.
 */
internal class PrefsTokenStoreFailureLedger(
    context: Context,
) : TokenStoreFailureLedger {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun read(): Pair<String, Int>? {
        val name = prefs.getString(KEY_CLASS, null) ?: return null
        return name to prefs.getInt(KEY_LAUNCHES, 0)
    }

    override fun write(
        failureClass: String,
        launches: Int,
    ) {
        // commit, not apply: the count must be on disk if this launch dies next.
        prefs
            .edit()
            .putString(KEY_CLASS, failureClass)
            .putInt(KEY_LAUNCHES, launches)
            .commit()
    }

    override fun clear() {
        prefs.edit().clear().commit()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_token_store_health"
        private const val KEY_CLASS = "failureClass"
        private const val KEY_LAUNCHES = "failedLaunches"
    }
}

/**
 * SharedPreferences-backed [HomeRowStore] — the Home row order/visibility, one
 * per signed-in account ([account], server + user; #318). The device-wide one
 * earlier versions saved goes, once, to the accounts there were then. One added
 * later starts from the defaults: that order is somebody else's.
 */
class PrefsHomeRowStore(
    context: Context,
    private val account: () -> String? = { null },
    /** The same for every saved server. */
    private val savedAccounts: () -> List<String> = { emptyList() },
) : HomeRowStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<HomeRowConfig>? {
        account()?.let {
            shareUnattributed(it)
            takeOverFromEarlierEntry(it)
        }
        val raw = prefs.getString(key(), null) ?: return null
        return runCatching { json.decodeFromString<List<HomeRowConfig>>(raw) }.getOrNull()
    }

    override fun save(rows: List<HomeRowConfig>) {
        prefs.edit().putString(key(), json.encodeToString(rows)).apply()
    }

    private fun shareUnattributed(current: String) {
        if (prefs.getBoolean(KEY_PER_ACCOUNT, false)) return
        val rows = prefs.getString(KEY_ROWS, null)
        prefs.edit(commit = true) {
            if (rows != null) {
                (savedAccounts().toSet() + current)
                    .filter { !prefs.contains("$KEY_ROWS.$it") }
                    .forEach { putString("$KEY_ROWS.$it", rows) }
            }
            putBoolean(KEY_PER_ACCOUNT, true)
        }
    }

    /** After signing out and in again, as the settings do ([dev.bitstorm.sashimi.core.settings.AppSettings]). */
    private fun takeOverFromEarlierEntry(current: String) {
        if (prefs.contains("$KEY_ROWS.$current")) return
        val kept =
            prefs.all.keys
                .filter { it.startsWith("$KEY_ROWS.") }
                .map { it.removePrefix("$KEY_ROWS.") }
        val earlier = earlierEntry(kept, current, savedAccounts()) ?: return
        val rows = prefs.getString("$KEY_ROWS.$earlier", null) ?: return
        prefs.edit(commit = true) {
            putString("$KEY_ROWS.$current", rows)
            remove("$KEY_ROWS.$earlier")
        }
    }

    private fun key(): String = account()?.let { "$KEY_ROWS.$it" } ?: KEY_ROWS

    companion object {
        /** Whether a Home order is saved for [account], or was for the whole device when it was not yet handed out. */
        internal fun hasRows(
            context: Context,
            account: String,
        ): Boolean {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.contains("$KEY_ROWS.$account") || (!prefs.getBoolean(KEY_PER_ACCOUNT, false) && prefs.contains(KEY_ROWS))
        }

        private const val PREFS_NAME = "sashimi_home_rows"
        private const val KEY_ROWS = "homeRowOrder"
        private const val KEY_PER_ACCOUNT = "rowsPerAccount"
    }
}

/** SharedPreferences-backed [RecentSearchPersistence] — the last-10 queries. */
class PrefsRecentSearchStore(
    context: Context,
) : RecentSearchPersistence {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<String> {
        val raw = prefs.getString(KEY_SEARCHES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    override fun save(searches: List<String>) {
        prefs.edit().putString(KEY_SEARCHES, json.encodeToString(searches)).apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_recent_searches"
        private const val KEY_SEARCHES = "recentSearches"
    }
}

/** SharedPreferences-backed [ReminderStore]. */
class PrefsReminderStore(
    context: Context,
) : ReminderStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<ChannelReminder> {
        val raw = prefs.getString(KEY_REMINDERS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ChannelReminder>>(raw) }.getOrDefault(emptyList())
    }

    override fun save(reminders: List<ChannelReminder>) {
        prefs.edit().putString(KEY_REMINDERS, json.encodeToString(reminders)).apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_channel_reminders"
        private const val KEY_REMINDERS = "reminders"
    }
}

/** SharedPreferences-backed [ServerClockStore], for the last account only. */
class PrefsServerClockStore(
    context: Context,
) : ServerClockStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(account: String): Duration? =
        if (prefs.getString(KEY_ACCOUNT, null) == account) Duration.ofMillis(prefs.getLong(KEY_AHEAD_MS, 0)) else null

    override fun save(
        account: String,
        isAhead: Duration,
    ) {
        prefs
            .edit()
            .putString(KEY_ACCOUNT, account)
            .putLong(KEY_AHEAD_MS, isAhead.toMillis())
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_server_clock"
        private const val KEY_ACCOUNT = "account"
        private const val KEY_AHEAD_MS = "ahead_ms"
    }
}

/** SharedPreferences-backed [TrackMemoryStore]. */
class PrefsTrackMemoryStore(
    context: Context,
) : TrackMemoryStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<RememberedPicks> {
        val raw = prefs.getString(KEY_PICKS, null) ?: return emptyList()
        // Unreadable only costs the picks: the settings decide again.
        return runCatching { json.decodeFromString<List<RememberedPicks>>(raw) }.getOrDefault(emptyList())
    }

    override fun save(entries: List<RememberedPicks>) {
        prefs.edit().putString(KEY_PICKS, json.encodeToString(entries)).apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_track_memory"
        private const val KEY_PICKS = "picks"
    }
}

/** SharedPreferences-backed [PlexPutBackStore]: one JSON list per server and account. */
class PrefsPlexPutBackStore(
    context: Context,
) : PlexPutBackStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(account: String): List<PlexPutBack> {
        val raw = prefs.getString(account, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PlexPutBack>>(raw) }.getOrDefault(emptyList())
    }

    // commit: it has to be there after a kill.
    override fun save(
        account: String,
        putBacks: List<PlexPutBack>,
    ) {
        prefs
            .edit()
            .apply { if (putBacks.isEmpty()) remove(account) else putString(account, json.encodeToString(putBacks)) }
            .commit()
    }

    private companion object {
        const val PREFS_NAME = "sashimi_plex_subtitles"
    }
}

/** SharedPreferences-backed [HiddenSeriesStore]: one JSON list per server + user. */
class PrefsHiddenSeriesStore(
    context: Context,
) : HiddenSeriesStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(scope: String): List<HiddenSeries> {
        val raw = prefs.getString(scope, null) ?: return emptyList()
        // A corrupt list only costs the hides: the series show again.
        return runCatching { json.decodeFromString<List<HiddenSeries>>(raw) }.getOrDefault(emptyList())
    }

    override fun save(
        scope: String,
        entries: List<HiddenSeries>,
    ) {
        prefs
            .edit()
            .apply {
                if (entries.isEmpty()) remove(scope) else putString(scope, json.encodeToString(entries))
            }.apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_cw_hidden"
    }
}

/** SharedPreferences-backed [DownloadFoldStore]. */
class PrefsDownloadFoldStore(
    context: Context,
) : DownloadFoldStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): Set<String> = prefs.getStringSet(KEY, null)?.toSet().orEmpty()

    override fun save(folded: Set<String>) {
        prefs.edit().putStringSet(KEY, folded).apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_download_folds"
        private const val KEY = "folded"
    }
}

/** SharedPreferences-backed [KeepNextEpisodesPersistence]: JSON, the settings and what was removed. */
class PrefsKeepNextEpisodesStore(
    context: Context,
) : KeepNextEpisodesPersistence {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<KeepNextEpisodesSetting> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        // A corrupt blob only turns the setting off; downloads stay.
        return runCatching { json.decodeFromString<List<KeepNextEpisodesSetting>>(raw) }.getOrDefault(emptyList())
    }

    override fun save(settings: List<KeepNextEpisodesSetting>) {
        prefs.edit().putString(KEY, json.encodeToString(settings)).apply()
    }

    override fun loadRemoved(): Map<String, Set<String>> {
        val raw = prefs.getString(KEY_REMOVED, null) ?: return emptyMap()
        // A corrupt blob only costs the memory: a removed episode may be downloaded again.
        return runCatching { json.decodeFromString<Map<String, Set<String>>>(raw) }.getOrDefault(emptyMap())
    }

    override fun saveRemoved(removed: Map<String, Set<String>>) {
        prefs.edit().putString(KEY_REMOVED, json.encodeToString(removed)).apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_keep_next"
        private const val KEY = "settings"
        private const val KEY_REMOVED = "removed"
    }
}

/**
 * SharedPreferences-backed [dev.bitstorm.sashimi.core.seerr.SeerrSettingsStore]:
 * the Seerr server, the last signed-in user (for an offline restore) and the
 * Plex client id. Never the session cookie, which lives in [EncryptedTokenStore].
 */
class PrefsSeerrSettingsStore(
    context: Context,
) : dev.bitstorm.sashimi.core.seerr.SeerrSettingsStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun getInt(key: String): Int? = if (prefs.contains(key)) prefs.getInt(key, 0) else null

    override fun putString(
        key: String,
        value: String?,
    ) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }

    override fun putInt(
        key: String,
        value: Int?,
    ) {
        prefs.edit().apply { if (value == null) remove(key) else putInt(key, value) }.apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_seerr"
    }
}

/**
 * Device-local (not synced) memory of Wrapped years hidden from Home, one boolean per account and
 * year. Before #318 the key was per year only ("banner.dismissed.<year>", from the 0.25.0 banner);
 * those years move to the first account that reads them, the one signed in at the upgrade.
 */
class PrefsWrappedHomeRowStore(
    context: Context,
) : WrappedHomeRowStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun dismissedYears(account: String?): Set<Int> {
        account ?: return emptySet()
        migrateLegacy(account)
        val prefix = accountPrefix(account)
        return prefs.all
            .filter { (k, v) -> k.startsWith(prefix) && v == true }
            .keys
            .mapNotNull { it.removePrefix(prefix).toIntOrNull() }
            .toSet()
    }

    override fun dismiss(
        account: String?,
        year: Int,
    ) {
        account ?: return
        prefs.edit().putBoolean("${accountPrefix(account)}$year", true).apply()
    }

    private fun migrateLegacy(account: String) {
        val legacy =
            prefs.all.keys.filter { k ->
                k.startsWith(LEGACY_PREFIX) &&
                    k.removePrefix(LEGACY_PREFIX).toIntOrNull() != null
            }
        if (legacy.isEmpty()) return
        prefs
            .edit()
            .apply {
                for (key in legacy) {
                    if (prefs.getBoolean(key, false)) putBoolean("${accountPrefix(account)}${key.removePrefix(LEGACY_PREFIX)}", true)
                    remove(key)
                }
            }.commit()
    }

    private fun accountPrefix(account: String) = "$ACCOUNT_PREFIX$account."

    companion object {
        private const val PREFS_NAME = "sashimi_wrapped"
        private const val LEGACY_PREFIX = "banner.dismissed."
        private const val ACCOUNT_PREFIX = "home.dismissed."
    }
}

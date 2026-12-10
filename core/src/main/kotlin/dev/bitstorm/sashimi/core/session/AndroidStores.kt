package dev.bitstorm.sashimi.core.session

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesPersistence
import dev.bitstorm.sashimi.core.downloads.KeepNextEpisodesSetting
import dev.bitstorm.sashimi.core.home.HiddenSeries
import dev.bitstorm.sashimi.core.home.HiddenSeriesStore
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowStore
import dev.bitstorm.sashimi.core.search.RecentSearchPersistence
import dev.bitstorm.sashimi.core.wrapped.WrappedHomeRowStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * SharedPreferences-backed [ServerStore]. The server list is non-secret
 * metadata (URLs, usernames, ids); only tokens go in the encrypted store.
 */
class PrefsServerStore(
    context: Context,
) : ServerStore {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun loadServers(): List<ServerConfig> {
        val raw = prefs.getString(KEY_SERVERS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ServerConfig>>(raw) }.getOrDefault(emptyList())
    }

    override fun saveServers(servers: List<ServerConfig>) {
        prefs.edit().putString(KEY_SERVERS, json.encodeToString(servers)).apply()
    }

    override fun getActiveServerId(): String? = prefs.getString(KEY_ACTIVE, null)

    override fun setActiveServerId(id: String?) {
        prefs
            .edit()
            .apply {
                if (id == null) remove(KEY_ACTIVE) else putString(KEY_ACTIVE, id)
            }.apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_servers"
        private const val KEY_SERVERS = "servers"
        private const val KEY_ACTIVE = "activeServerId"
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
     * Null when the store cannot be opened at all. Opening is fallible in ways
     * that are not the caller's fault: the Tink keyset lives in this prefs file
     * but the AES master key lives in the hardware-backed Android Keystore, so
     * the two can desynchronise — a restored backup or device-to-device
     * transfer brings the keyset across without the key, and some OEMs
     * invalidate keystore entries when the screen lock changes.
     *
     * This used to throw straight out of the lazy initialiser. The first read is
     * SessionManager.restoreSession(), launched from Application.onCreate as a
     * root coroutine with no handler, so the throw reached the default uncaught
     * handler and killed the process on *every* launch — an unrecoverable crash
     * loop whose only exit was Clear data.
     *
     * An unreadable token store means exactly one thing to the rest of the app:
     * there is no saved token, so sign in again. That is a recoverable state and
     * must never be a crash.
     */
    private val prefs: SharedPreferences? by lazy {
        runCatching { open() }
            .recoverCatching {
                // The keyset cannot be decrypted by the current master key.
                // Nothing in it is recoverable, so drop it and start clean
                // rather than leave the user permanently unable to sign in.
                appContext.deleteSharedPreferences(PREFS_NAME)
                open()
            }.getOrNull()
    }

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

    companion object {
        private const val PREFS_NAME = "sashimi_tokens"
    }
}

/** SharedPreferences-backed [HomeRowStore] — the Home row order/visibility. */
class PrefsHomeRowStore(
    context: Context,
) : HomeRowStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    override fun load(): List<HomeRowConfig>? {
        val raw = prefs.getString(KEY_ROWS, null) ?: return null
        return runCatching { json.decodeFromString<List<HomeRowConfig>>(raw) }.getOrNull()
    }

    override fun save(rows: List<HomeRowConfig>) {
        prefs.edit().putString(KEY_ROWS, json.encodeToString(rows)).apply()
    }

    companion object {
        private const val PREFS_NAME = "sashimi_home_rows"
        private const val KEY_ROWS = "homeRowOrder"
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

/** SharedPreferences-backed [KeepNextEpisodesPersistence]: one JSON list. */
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

    companion object {
        private const val PREFS_NAME = "sashimi_keep_next"
        private const val KEY = "settings"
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
 * Device-local (not synced) memory of Wrapped years hidden from Home, one boolean per year. The
 * key still says "banner" (the 0.25.0 entry point) so a year hidden then stays hidden.
 */
class PrefsWrappedHomeRowStore(
    context: Context,
) : WrappedHomeRowStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun dismissedYears(): Set<Int> =
        prefs.all
            .filter { (k, v) -> k.startsWith(KEY_PREFIX) && v == true }
            .keys
            .mapNotNull { it.removePrefix(KEY_PREFIX).toIntOrNull() }
            .toSet()

    override fun dismiss(year: Int) {
        prefs.edit().putBoolean(key(year), true).apply()
    }

    private fun key(year: Int) = "$KEY_PREFIX$year"

    companion object {
        private const val PREFS_NAME = "sashimi_wrapped"
        private const val KEY_PREFIX = "banner.dismissed."
    }
}

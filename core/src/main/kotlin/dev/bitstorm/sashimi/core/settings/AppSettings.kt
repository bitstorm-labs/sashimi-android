package dev.bitstorm.sashimi.core.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.bitstorm.sashimi.core.browse.LibraryLookStore
import dev.bitstorm.sashimi.core.browse.LibrarySortStore
import dev.bitstorm.sashimi.core.playback.VideoViewModeStore
import dev.bitstorm.sashimi.core.playback.ViewModeDefaultPersistence
import dev.bitstorm.sashimi.core.session.PrefsHomeRowStore
import dev.bitstorm.sashimi.core.settingssync.PrefsSettingsSyncState
import dev.bitstorm.sashimi.core.settingssync.SettingsSyncSchema
import dev.bitstorm.sashimi.core.settingssync.SettingsSyncSuppression
import dev.bitstorm.sashimi.core.shuffle.HomeShuffle
import dev.bitstorm.sashimi.core.shuffle.HomeShuffleButton
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-facing feature toggles (SharedPreferences-backed), the Android port of
 * the Swift `PlaybackSettings` `@AppStorage` surface. Every key name and default
 * mirrors the reference exactly — notably `maxBitrate` defaults to **0 (Auto /
 * no cap)**: a non-zero default would silently throttle users.
 *
 * Each setting is exposed as a [StateFlow] so Compose observers recompose on
 * change, and the playback pipeline (which is Compose-free) reads `.value`.
 */
class AppSettings(
    context: Context,
    /** The saved servers' ids, for what is kept per server. */
    private val serverIds: () -> List<String> = { emptyList() },
    /** The signed-in server + user ("serverId/userId"), or null when signed out. */
    private val account: () -> String? = { null },
    /** The same for every saved server. */
    private val savedAccounts: () -> List<String> = { emptyList() },
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * Whose synced settings these are. They are kept under `<key>.<account>`, as their stamps are
     * ([dev.bitstorm.sashimi.core.settingssync.PrefsSettingsSyncState]): with one value for the device,
     * what one person chose was shown, and written, as the next person's.
     */
    @Volatile private var loadedFor: String? = null
    private val reloads = mutableListOf<() -> Unit>()

    /**
     * Sign-in and server or user switch: show that account's own settings, or the defaults for what it never
     * chose here. Signed out, the last ones stay. Every change and every sync checks first, so neither can be
     * early.
     */
    @Synchronized
    fun accountChanged() {
        val now = account() ?: return
        if (now == loadedFor) return
        shareUnattributed(now)
        takeOverFromEarlierEntry(now)
        loadedFor = now
        reloads.forEach { it() }
        videoViewModes.reload()
    }

    /**
     * Once, on an install from before the settings were kept per account: nobody knows who made the choices on
     * it. Every account it has keeps seeing them, but the stamps stop being stamps, so none is written to
     * anybody's account. They stay as what was seen ([PrefsSettingsSyncState.seen]) where the value shown is
     * known to be that account's, so that an entry this device had already passed over does not change it now.
     * The old keys stay, for whoever is signed out.
     */
    private fun shareUnattributed(current: String) {
        if (prefs.getBoolean(KEY_PER_ACCOUNT, false)) return
        val stored = prefs.all
        val accounts = savedAccounts().toSet() + current
        prefs.edit(commit = true) {
            for (key in PER_ACCOUNT_KEYS) {
                val value = stored[key] ?: continue
                for (account in accounts) putAny("$key.$account", value)
            }
            for (account in accounts) {
                val seen = seenBefore(account, stored, isShared = accounts.size > 1)
                putString("${PrefsSettingsSyncState.KEY_SEEN}.$account", PrefsSettingsSyncState.encode(seen))
            }
            stored.keys.filter { it.startsWith(PrefsSettingsSyncState.KEY_STAMPS) }.forEach(::remove)
            putBoolean(KEY_PER_ACCOUNT, true)
        }
    }

    /**
     * The stamps [account] had, as far as they say something about the value it is shown. That value was one for
     * the device: with several accounts here it may be another person's, and what the account has stored wins
     * over it. The Home order was each account's own.
     */
    private fun seenBefore(
        account: String,
        stored: Map<String, *>,
        isShared: Boolean,
    ): Map<String, Long> {
        val own = PrefsSettingsSyncState.decode(stored["${PrefsSettingsSyncState.KEY_STAMPS}.$account"] as? String).orEmpty()
        val seen =
            if (isShared) {
                own.filterKeys { it == SettingsSyncSchema.HOME_ROWS }
            } else {
                PrefsSettingsSyncState.decode(stored[PrefsSettingsSyncState.KEY_STAMPS] as? String).orEmpty() + own
            }
        // A value set here never gave way to an entry that only says how a setting was before sync, whoever's it is.
        val set = SYNCED_KEYS.filter { it in stored }.toMutableSet()
        if (PrefsHomeRowStore.hasRows(appContext, account)) set += listOf(SettingsSyncSchema.HOME_ROWS, SettingsSyncSchema.SIDE_MENU)
        if (KEY_SHOW_LISTS in stored) set += SettingsSyncSchema.SIDE_MENU
        return seen + set.associateWith { maxOf(seen[it] ?: 0, SettingsSyncSchema.SEED_STAMP) }
    }

    /** Signing out removes the server entry and signing in again makes a new one: the same user finds their settings there. */
    private fun takeOverFromEarlierEntry(current: String) {
        val stored = prefs.all
        if (stored.keys.any { it.endsWith(".$current") }) return
        val keys = PER_ACCOUNT_KEYS + PrefsSettingsSyncState.KEY_STAMPS + PrefsSettingsSyncState.KEY_SEEN
        val kept = stored.keys.mapNotNull { name -> keys.firstOrNull { name.startsWith("$it.") }?.let { name.removePrefix("$it.") } }
        val earlier = earlierEntry(kept, current, savedAccounts()) ?: return
        // The Home order comes along too (PrefsHomeRowStore), before or after this.
        val hasRows = PrefsHomeRowStore.hasRows(appContext, earlier) || PrefsHomeRowStore.hasRows(appContext, current)
        prefs.edit(commit = true) {
            for (key in keys) {
                val value = stored["$key.$earlier"] ?: continue
                val comesAlong = hasRows || key in PER_ACCOUNT_KEYS
                putAny("$key.$current", if (comesAlong) value else PrefsSettingsSyncState.withoutLayouts(value as String))
                remove("$key.$earlier")
            }
        }
    }

    private fun SharedPreferences.Editor.putAny(
        key: String,
        value: Any,
    ) {
        when (value) {
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is String -> putString(key, value)
        }
    }

    /** Where [key] is kept: with the account's name for a setting each account has its own of. */
    private fun at(key: String): String = loadedFor?.takeIf { key in PER_ACCOUNT_KEYS }?.let { "$key.$it" } ?: key

    private fun <T> perAccount(
        key: String,
        read: (String) -> T,
    ): MutableStateFlow<T> {
        val flow = MutableStateFlow(read(at(key)))
        reloads += { flow.value = read(at(key)) }
        return flow
    }

    /**
     * Told the shared key of every synced setting the user changes on this
     * device (settings sync, WORK-106). Not told about a value being applied
     * from the server ([SettingsSyncSuppression]), nor about device-only settings.
     */
    @Volatile var onSyncedSettingChanged: ((String) -> Unit)? = null

    private val _showQualityBadges = perAccount(KEY_QUALITY_BADGES) { prefs.getBoolean(it, true) }
    val showQualityBadges: StateFlow<Boolean> = _showQualityBadges.asStateFlow()

    private val _showReviewRatings = perAccount(KEY_REVIEW_RATINGS) { prefs.getBoolean(it, true) }
    val showReviewRatings: StateFlow<Boolean> = _showReviewRatings.asStateFlow()

    private val _useEpisodeRatings = perAccount(KEY_USE_EPISODE_RATINGS) { prefs.getBoolean(it, false) }
    val useEpisodeRatings: StateFlow<Boolean> = _useEpisodeRatings.asStateFlow()

    // A value saved by an older list is mapped onto the shared ladder and written back once
    // (see BitrateLadder), so the picker always shows a real option.
    private val _maxBitrate =
        MutableStateFlow(
            if (prefs.contains(KEY_MAX_BITRATE)) {
                val saved = prefs.getInt(KEY_MAX_BITRATE, 0)
                val mapped = BitrateLadder.normalize(saved)
                if (mapped != saved) prefs.edit().putInt(KEY_MAX_BITRATE, mapped).apply()
                mapped
            } else {
                0
            },
        )
    val maxBitrate: StateFlow<Int> = _maxBitrate.asStateFlow()

    private val _autoPlayNextEpisode = perAccount(KEY_AUTO_PLAY_NEXT) { prefs.getBoolean(it, true) }
    val autoPlayNextEpisode: StateFlow<Boolean> = _autoPlayNextEpisode.asStateFlow()

    private val _showEpisodeButtons = MutableStateFlow(prefs.getBoolean(KEY_EPISODE_BUTTONS, false))

    /** Previous and next episode in the player. Off unless asked for, and not synced, as on Apple. */
    val showEpisodeButtons: StateFlow<Boolean> = _showEpisodeButtons.asStateFlow()

    private val _autoSkipIntro = perAccount(KEY_AUTO_SKIP_INTRO) { prefs.getBoolean(it, false) }
    val autoSkipIntro: StateFlow<Boolean> = _autoSkipIntro.asStateFlow()

    private val _autoSkipCredits = perAccount(KEY_AUTO_SKIP_CREDITS) { prefs.getBoolean(it, false) }
    val autoSkipCredits: StateFlow<Boolean> = _autoSkipCredits.asStateFlow()

    private val _resumeThresholdSeconds = perAccount(KEY_RESUME_THRESHOLD) { prefs.getInt(it, 30) }
    val resumeThresholdSeconds: StateFlow<Int> = _resumeThresholdSeconds.asStateFlow()

    private val _forceDirectPlay = perAccount(KEY_FORCE_DIRECT_PLAY) { prefs.getBoolean(it, false) }
    val forceDirectPlay: StateFlow<Boolean> = _forceDirectPlay.asStateFlow()

    private val _subtitlesEnabled = perAccount(KEY_SUBTITLES_ENABLED) { prefs.getBoolean(it, false) }
    val subtitlesEnabled: StateFlow<Boolean> = _subtitlesEnabled.asStateFlow()

    private val _preferredAudioLanguage = perAccount(KEY_PREF_AUDIO_LANG) { prefs.getString(it, "") ?: "" }
    val preferredAudioLanguage: StateFlow<String> = _preferredAudioLanguage.asStateFlow()

    private val _preferredSubtitleLanguage = perAccount(KEY_PREF_SUB_LANG) { prefs.getString(it, "") ?: "" }
    val preferredSubtitleLanguage: StateFlow<String> = _preferredSubtitleLanguage.asStateFlow()

    /**
     * "Play theme songs", or null until the user picks. Unset, it follows the
     * window like the hero trailers (see
     * [dev.bitstorm.sashimi.core.themesong.ThemeSongPolicy.settingOn]): off at
     * compact width (a phone), on on tablets and wide windows, matching Sashimi
     * Apple (off on iPhone, on elsewhere).
     *
     * Storage: the key is only ever written by [setThemeSongsEnabled], which the
     * Settings toggle calls, and the old default (on) was never persisted. So a
     * stored value, true or false, is always the user's own choice and stays as
     * set; an absent key is "never chose". Not a synced setting (neither
     * Android's nor Apple's sync schema carries it), so a remote device cannot
     * write it.
     */
    private val _themeSongsEnabled =
        MutableStateFlow(if (prefs.contains(KEY_THEME_SONGS)) prefs.getBoolean(KEY_THEME_SONGS, true) else null)
    val themeSongsEnabled: StateFlow<Boolean?> = _themeSongsEnabled.asStateFlow()

    /**
     * "Play trailers on detail screens", or null until the user picks. Unset, it
     * follows the window: off at compact width, on when wide (see
     * [dev.bitstorm.sashimi.core.herotrailer.HeroTrailerPolicy.settingOn]),
     * the same split as iPhone and iPad.
     */
    private val _heroTrailers =
        MutableStateFlow(if (prefs.contains(KEY_HERO_TRAILERS)) prefs.getBoolean(KEY_HERO_TRAILERS, false) else null)
    val heroTrailers: StateFlow<Boolean?> = _heroTrailers.asStateFlow()

    /**
     * Show clock times as 24-hour ("21:45") instead of 12-hour ("9:45 PM").
     * Defaults off, like the other clients. Read by [dev.bitstorm.sashimi.core.time.ClockFormat] callers.
     */
    private val _use24HourTime = perAccount(KEY_USE_24_HOUR_TIME) { prefs.getBoolean(it, false) }
    val use24HourTime: StateFlow<Boolean> = _use24HourTime.asStateFlow()

    /** Off, downloads wait for Wi-Fi. On until the user says otherwise, as before there was a choice. For this device only, as on Apple. */
    private val _downloadOverMobileData = MutableStateFlow(prefs.getBoolean(KEY_DOWNLOAD_OVER_MOBILE_DATA, true))
    val downloadOverMobileData: StateFlow<Boolean> = _downloadOverMobileData.asStateFlow()

    /** For this device only, as on Apple. */
    private val _deleteDownloadsAfterWatching = MutableStateFlow(prefs.getBoolean(KEY_DELETE_AFTER_WATCHING, false))
    val deleteDownloadsAfterWatching: StateFlow<Boolean> = _deleteDownloadsAfterWatching.asStateFlow()

    private val _watchlistAvailableOnly = MutableStateFlow(prefs.getBoolean(KEY_WATCHLIST_AVAILABLE_ONLY, false))

    /** The Watchlist shows only what is on the server. One choice for this device, not synced, as on Apple and Roku. */
    val watchlistAvailableOnly: StateFlow<Boolean> = _watchlistAvailableOnly.asStateFlow()

    /** Lists in the side menu and tab bar; hidden from Home & Side Menu, like a library. */
    private val _showLists = perAccount(KEY_SHOW_LISTS) { prefs.getBoolean(it, true) }
    val showLists: StateFlow<Boolean> = _showLists.asStateFlow()

    /** What a TV library's Shuffle button plays (sashimi-roku#141). */
    private val _tvShuffleMode = perAccount(KEY_TV_SHUFFLE_MODE) { TvShuffleMode.fromKey(prefs.getString(it, null)) }
    val tvShuffleMode: StateFlow<TvShuffleMode> = _tvShuffleMode.asStateFlow()

    /** Home's Shuffle button, and the libraries it picks from without asking ([HomeShuffle]). For this device: its shape decides. */
    private val _homeShuffleButton = MutableStateFlow(HomeShuffleButton.fromKey(prefs.getString(KEY_HOME_SHUFFLE_BUTTON, null)))
    val homeShuffleButton: StateFlow<HomeShuffleButton> = _homeShuffleButton.asStateFlow()

    private val _homeShuffleLibraries = MutableStateFlow(prefs.getStringSet(KEY_HOME_SHUFFLE_LIBRARIES, null).orEmpty().toSet())
    val homeShuffleLibraries: StateFlow<Set<String>> = _homeShuffleLibraries.asStateFlow()

    /**
     * Video view mode (Normal / Zoom / Stretch): the saved default plus this
     * app session's player pick. Change the default only through this store,
     * never the pref directly, because setting it must also clear the session pick.
     */
    val videoViewModes =
        VideoViewModeStore(
            object : ViewModeDefaultPersistence {
                override fun load(): String? = prefs.getString(at(KEY_DEFAULT_VIEW_MODE), null)

                override fun save(key: String) {
                    accountChanged()
                    prefs.edit().putString(at(KEY_DEFAULT_VIEW_MODE), key).apply()
                    changed(KEY_DEFAULT_VIEW_MODE)
                }
            },
        )

    /**
     * Each library's last sort (sashimi-android#258). Its own prefs file: it is
     * device-only, never settings-synced, and grows with the libraries browsed.
     */
    val librarySorts = LibrarySortStore(choices(context, LIBRARY_SORT_PREFS))

    /** Each library's layout, in its own file for the same reasons. */
    val libraryLooks = LibraryLookStore(choices(context, LIBRARY_LOOK_PREFS))

    private fun choices(
        context: Context,
        file: String,
    ) = LibraryChoicePrefs(context.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE), serverIds)

    fun setShowQualityBadges(value: Boolean) = putBoolean(_showQualityBadges, KEY_QUALITY_BADGES, value)

    fun setShowReviewRatings(value: Boolean) = putBoolean(_showReviewRatings, KEY_REVIEW_RATINGS, value)

    fun setUseEpisodeRatings(value: Boolean) = putBoolean(_useEpisodeRatings, KEY_USE_EPISODE_RATINGS, value)

    fun setMaxBitrate(value: Int) {
        _maxBitrate.value = value
        prefs.edit().putInt(KEY_MAX_BITRATE, value).apply()
    }

    fun setAutoPlayNextEpisode(value: Boolean) = putBoolean(_autoPlayNextEpisode, KEY_AUTO_PLAY_NEXT, value)

    fun setShowEpisodeButtons(value: Boolean) = putBoolean(_showEpisodeButtons, KEY_EPISODE_BUTTONS, value)

    fun setAutoSkipIntro(value: Boolean) = putBoolean(_autoSkipIntro, KEY_AUTO_SKIP_INTRO, value)

    fun setAutoSkipCredits(value: Boolean) = putBoolean(_autoSkipCredits, KEY_AUTO_SKIP_CREDITS, value)

    fun setResumeThresholdSeconds(value: Int) {
        accountChanged()
        _resumeThresholdSeconds.value = value
        prefs.edit().putInt(at(KEY_RESUME_THRESHOLD), value).apply()
        changed(KEY_RESUME_THRESHOLD)
    }

    fun setForceDirectPlay(value: Boolean) = putBoolean(_forceDirectPlay, KEY_FORCE_DIRECT_PLAY, value)

    fun setSubtitlesEnabled(value: Boolean) = putBoolean(_subtitlesEnabled, KEY_SUBTITLES_ENABLED, value)

    fun setPreferredAudioLanguage(value: String) = putString(_preferredAudioLanguage, KEY_PREF_AUDIO_LANG, value)

    fun setPreferredSubtitleLanguage(value: String) = putString(_preferredSubtitleLanguage, KEY_PREF_SUB_LANG, value)

    fun setThemeSongsEnabled(value: Boolean) {
        _themeSongsEnabled.value = value
        prefs.edit().putBoolean(KEY_THEME_SONGS, value).apply()
    }

    fun setHeroTrailers(value: Boolean) {
        _heroTrailers.value = value
        prefs.edit().putBoolean(KEY_HERO_TRAILERS, value).apply()
    }

    fun setUse24HourTime(value: Boolean) = putBoolean(_use24HourTime, KEY_USE_24_HOUR_TIME, value)

    fun setDownloadOverMobileData(value: Boolean) = putBoolean(_downloadOverMobileData, KEY_DOWNLOAD_OVER_MOBILE_DATA, value)

    fun setDeleteDownloadsAfterWatching(value: Boolean) = putBoolean(_deleteDownloadsAfterWatching, KEY_DELETE_AFTER_WATCHING, value)

    fun setWatchlistAvailableOnly(value: Boolean) = putBoolean(_watchlistAvailableOnly, KEY_WATCHLIST_AVAILABLE_ONLY, value)

    fun setShowLists(value: Boolean) = putBoolean(_showLists, KEY_SHOW_LISTS, value)

    fun setTvShuffleMode(value: TvShuffleMode) {
        accountChanged()
        _tvShuffleMode.value = value
        prefs.edit().putString(at(KEY_TV_SHUFFLE_MODE), value.key).apply()
        changed(KEY_TV_SHUFFLE_MODE)
    }

    fun setHomeShuffleButton(value: HomeShuffleButton) {
        _homeShuffleButton.value = value
        prefs.edit().putString(KEY_HOME_SHUFFLE_BUTTON, value.key).apply()
    }

    fun setHomeShuffleLibraries(value: Set<String>) {
        _homeShuffleLibraries.value = value
        prefs.edit().putStringSet(KEY_HOME_SHUFFLE_LIBRARIES, value).apply()
    }

    private fun putBoolean(
        flow: MutableStateFlow<Boolean>,
        key: String,
        value: Boolean,
    ) {
        accountChanged()
        flow.value = value
        prefs.edit().putBoolean(at(key), value).apply()
        changed(key)
    }

    private fun putString(
        flow: MutableStateFlow<String>,
        key: String,
        value: String,
    ) {
        accountChanged()
        flow.value = value
        prefs.edit().putString(at(key), value).apply()
        changed(key)
    }

    private fun changed(key: String) {
        val shared =
            when (key) {
                in SYNCED_KEYS -> key
                // The Lists menu switch is the `lists` entry's flag in the shared side menu.
                KEY_SHOW_LISTS -> SettingsSyncSchema.SIDE_MENU
                else -> return
            }
        if (!SettingsSyncSuppression.isApplyingRemote) onSyncedSettingChanged?.invoke(shared)
    }

    companion object {
        const val PREFS = "sashimi_settings"
        private const val LIBRARY_SORT_PREFS = "sashimi_library_sort"
        private const val LIBRARY_LOOK_PREFS = "sashimi_library_look"
        private const val KEY_QUALITY_BADGES = "showQualityBadges"
        private const val KEY_REVIEW_RATINGS = "showReviewRatings"
        private const val KEY_USE_EPISODE_RATINGS = "useEpisodeRatings"
        private const val KEY_MAX_BITRATE = "maxBitrate"
        private const val KEY_AUTO_PLAY_NEXT = "autoPlayNextEpisode"
        private const val KEY_EPISODE_BUTTONS = "showEpisodeNavigationControls"
        private const val KEY_AUTO_SKIP_INTRO = "autoSkipIntro"
        private const val KEY_AUTO_SKIP_CREDITS = "autoSkipCredits"
        private const val KEY_RESUME_THRESHOLD = "resumeThresholdSeconds"
        private const val KEY_FORCE_DIRECT_PLAY = "forceDirectPlay"
        private const val KEY_SUBTITLES_ENABLED = "subtitlesEnabled"
        private const val KEY_PREF_AUDIO_LANG = "preferredAudioLanguage"
        private const val KEY_PREF_SUB_LANG = "preferredSubtitleLanguage"
        private const val KEY_THEME_SONGS = "themeSongsEnabled"
        private const val KEY_HERO_TRAILERS = "playHeroTrailers"
        private const val KEY_USE_24_HOUR_TIME = "use24HourTime"
        private const val KEY_TV_SHUFFLE_MODE = "tvShuffleMode"
        private const val KEY_HOME_SHUFFLE_BUTTON = "homeShuffleButton"
        private const val KEY_HOME_SHUFFLE_LIBRARIES = "homeShuffleLibraries"
        private const val KEY_SHOW_LISTS = "showListsInSideMenu"
        private const val KEY_WATCHLIST_AVAILABLE_ONLY = "watchlistAvailableOnly"
        private const val KEY_DOWNLOAD_OVER_MOBILE_DATA = "downloadOverMobileData"
        private const val KEY_DELETE_AFTER_WATCHING = "deleteDownloadsAfterWatching"
        private const val KEY_DEFAULT_VIEW_MODE = "defaultViewMode"

        /** Local keys that are synced; on Android each equals its shared key. */
        private val SYNCED_KEYS =
            setOf(
                KEY_QUALITY_BADGES,
                KEY_REVIEW_RATINGS,
                KEY_USE_EPISODE_RATINGS,
                KEY_AUTO_PLAY_NEXT,
                KEY_AUTO_SKIP_INTRO,
                KEY_AUTO_SKIP_CREDITS,
                KEY_RESUME_THRESHOLD,
                KEY_FORCE_DIRECT_PLAY,
                KEY_SUBTITLES_ENABLED,
                KEY_PREF_AUDIO_LANG,
                KEY_PREF_SUB_LANG,
                KEY_USE_24_HOUR_TIME,
                KEY_TV_SHUFFLE_MODE,
                KEY_DEFAULT_VIEW_MODE,
            )

        /** Each account has its own on this device: the synced settings, and the Lists switch that is part of `sideMenu`. */
        private val PER_ACCOUNT_KEYS = SYNCED_KEYS + KEY_SHOW_LISTS

        /** The choices from before that have been handed to the accounts there were. */
        private const val KEY_PER_ACCOUNT = "settingsPerAccount"

        /**
         * Sentinel for "send no meaningful ceiling". Distinct from 0, which
         * means Auto: a measured cap, or a default for a server whose link has
         * not been measured yet (AutoBitrate.cap). Unlimited never guesses.
         */
        const val UNLIMITED_BITRATE = -1

        /** Max Bitrate menu options in bits/sec: the ladder shared by every Sashimi app. */
        val MAX_BITRATE_OPTIONS: Map<String, Int> = BitrateLadder.OPTIONS
    }
}

package dev.bitstorm.sashimi.ui.tv.settings

import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.BuildConfig
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerPolicy
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.core.lists.PlexSetting
import dev.bitstorm.sashimi.core.plex.PlexAccount
import dev.bitstorm.sashimi.core.plex.PlexSignOutImpact
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.themesong.ThemeSongPolicy
import dev.bitstorm.sashimi.core.util.AppVersion
import dev.bitstorm.sashimi.core.wrapped.Wrapped
import dev.bitstorm.sashimi.core.wrapped.showsEntry
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.channels.rememberHasChannels
import dev.bitstorm.sashimi.ui.home.displayName
import dev.bitstorm.sashimi.ui.home.label
import dev.bitstorm.sashimi.ui.plex.PlexAccountViewModel
import dev.bitstorm.sashimi.ui.plex.SIGNING_OUT_OF_PLEX
import dev.bitstorm.sashimi.ui.plex.plexAccountText
import dev.bitstorm.sashimi.ui.plex.plexSignOutText
import dev.bitstorm.sashimi.ui.plugins.ServerPluginsUi
import dev.bitstorm.sashimi.ui.plugins.serverPluginsUi
import dev.bitstorm.sashimi.ui.settings.LanguageOptions
import dev.bitstorm.sashimi.ui.settings.PlexSettingViewModel
import dev.bitstorm.sashimi.ui.settings.ResumeThresholdOptions
import dev.bitstorm.sashimi.ui.settings.TvShuffleOptions
import dev.bitstorm.sashimi.ui.settings.ViewModeOptions
import dev.bitstorm.sashimi.ui.settings.hasUnfinishedDownloads
import dev.bitstorm.sashimi.ui.settings.serverRowDetail
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberIsLowOnMemory

/** The phone's settings that mean something on a TV: no Downloads, Sign In a TV or web links. */
@Composable
internal fun TvSettingsScreen(
    session: SessionManager,
    onAddServer: () -> Unit,
    onOpenWrapped: () -> Unit,
    /** Where it opens, when something else asked for a setting. */
    start: TvSettingsSection? = null,
) {
    val seerr = ServiceLocator.seerr
    val requests = requestsRows(seerr)
    val requestsAuth by seerr.state.collectAsStateWithLifecycle()
    val requestsTitle by seerr.applicationTitle.collectAsStateWithLifecycle()
    val requestsRefused by seerr.serverSetRefused.collectAsStateWithLifecycle()
    val servers = serverRows(session, onAddServer)
    val playback = playbackRows(ServiceLocator.appSettings)
    val wrapped by ServiceLocator.wrapped.current.collectAsStateWithLifecycle()
    val capabilities by session.capabilities.collectAsStateWithLifecycle()
    val general =
        generalRows(ServiceLocator.appSettings, capabilities.settingsSync) + listOfNotNull(wrappedSettingRow(wrapped, onOpenWrapped))
    // A read that failed at launch is tried again here, as on the phone. Without it an admin has no Dashboard.
    val isSignedIn by session.isAuthenticated.collectAsStateWithLifecycle()
    LaunchedEffect(isSignedIn) {
        if (isSignedIn && ServiceLocator.adminGate.needsRefresh) ServiceLocator.refreshAdminGate()
    }
    var section by remember { mutableStateOf(start) }
    // Read so that a change of language composes this again.
    LocalConfiguration.current
    val resources = LocalContext.current.resources
    val plugins = serverPluginsUi(session, isNeeded = section == TvSettingsSection.PLUGINS)
    TvSettings(
        rows = { section ->
            when (section) {
                TvSettingsSection.SERVERS -> servers
                TvSettingsSection.PLUGINS -> pluginRows(plugins)
                TvSettingsSection.PLAYBACK -> playback
                TvSettingsSection.GENERAL -> general
                TvSettingsSection.REQUESTS -> requests
                TvSettingsSection.ABOUT ->
                    listOf(
                        TvSettingRow.Info("Version", AppVersion(BuildConfig.VERSION_NAME).label.resolve(resources)),
                        TvSettingRow.Info("Build", BuildConfig.VERSION_CODE.toString()),
                    )
                TvSettingsSection.HOME, TvSettingsSection.SIGN_OUT -> emptyList()
            }
        },
        onSignOut = { session.logout() },
        start = start,
        intro = {
            when (it) {
                TvSettingsSection.REQUESTS -> requestsIntro(requestsAuth, requestsTitle, requestsRefused)
                TvSettingsSection.PLUGINS -> pluginsIntro(plugins)
                else -> null
            }
        },
        onShow = { shown ->
            section = shown
            if (shown == TvSettingsSection.REQUESTS) ServiceLocator.checkRequestsAddress()
        },
        sections = TvSettingsSection.entries.filter { it != TvSettingsSection.PLUGINS || capabilities.serverPlugins },
        editor = { MenuEditor(it, capabilities) },
    )
}

internal fun pluginsIntro(plugins: ServerPluginsUi?): String? = plugins?.let { listOfNotNull(it.intro, it.note).joinToString("\n") }

/** The last row stays while the server is asked, so that focus has somewhere to be. */
internal fun pluginRows(plugins: ServerPluginsUi?): List<TvSettingRow> {
    val rows =
        plugins
            ?.report
            ?.rows
            .orEmpty()
            .map { TvSettingRow.Plugin(it) }
    val again = if (plugins?.state is ServerPluginsState.Failed) "Try Again" else "Refresh"
    return rows + TvSettingRow.Action(again, Icons.Filled.Refresh) { plugins?.onRefresh?.invoke() }
}

/** Also when Wrapped is hidden on Home: this is the way back to it. */
internal fun wrappedSettingRow(
    wrapped: Wrapped?,
    onOpen: () -> Unit,
): TvSettingRow? = wrapped?.takeIf { it.showsEntry }?.let { TvSettingRow.Action("Your ${it.year} Wrapped", onClick = onOpen) }

private const val REMOVE_LABEL = "Sign Out and Remove"

/** Never the same for two rows, since a row is known by its label: one user can be saved under two addresses. */
internal fun serverRowLabel(
    server: ServerConfig,
    servers: List<ServerConfig>,
): String {
    val label = server.labelAmong(servers)
    return if (servers.count { it.labelAmong(servers) == label } > 1) "$label · ${server.url}" else label
}

@Composable
private fun serverRows(
    session: SessionManager,
    onAddServer: () -> Unit,
): List<TvSettingRow> {
    val servers by session.servers.collectAsStateWithLifecycle()
    val activeId by session.activeServerId.collectAsStateWithLifecycle()
    val hasWatchlist = servers.any { it.id == activeId && it.kind == ServerKind.JELLYFIN }
    return servers.map { server ->
        val isActive = server.id == activeId
        TvSettingRow.Choice(
            label = serverRowLabel(server, servers),
            value = null,
            subtitle = serverRowDetail(server),
            isCurrent = isActive,
            choices =
                listOfNotNull(
                    TvMenuRow("Switch to This Server") { session.switchServer(server.id) }.takeIf { !isActive },
                    TvMenuRow(REMOVE_LABEL) { session.removeServer(server.id) },
                ),
            confirms =
                mapOf(
                    REMOVE_LABEL to
                        TvConfirm(
                            "Remove ${server.name}?",
                            "You'll be signed out of ${server.name} as ${server.username} on this device.",
                            "Remove",
                        ),
                ),
        )
    } + listOfNotNull(TvSettingRow.Action("Add Server", Icons.Filled.Add, onAddServer), plexAccountRow(hasWatchlist))
}

private const val PLEX_SIGN_OUT = "Sign Out of Plex"

/** The app's Plex account, below the servers it signs in to; null without one. */
@Composable
internal fun plexAccountRow(
    hasWatchlist: Boolean,
    vm: PlexAccountViewModel = viewModel(),
    /** Whether one of these servers has downloads that aren't finished. */
    hasUnfinished: @Composable (serverIds: Set<String>) -> Boolean = { rememberHasUnfinished(it) },
    /** Asks the Watchlist's server. */
    readWatchlist: @Composable (hasWatchlist: Boolean) -> PlexSetting? = { rememberWatchlistPlex(it) },
): TvSettingRow? {
    val account by vm.account.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    // Without an account there is nothing to say about the Watchlist, and so nothing to ask.
    val current = account ?: return null
    val watchlist = readWatchlist(hasWatchlist)
    val linkedAs = (watchlist as? PlexSetting.Connected)?.username
    val isSigningOut by vm.isSigningOut.collectAsStateWithLifecycle()
    val impact = vm.impact(watchlist)
    val row =
        plexAccountRow(current, message?.asString(), watchlist != null, impact, hasUnfinished(impact.serverIds)) { vm.signOut(linkedAs) }
    return if (isSigningOut) TvSettingRow.Info(row.label, SIGNING_OUT_OF_PLEX) else row
}

internal fun plexAccountRow(
    account: PlexAccount,
    message: String?,
    hasWatchlist: Boolean,
    impact: PlexSignOutImpact,
    hasUnfinished: Boolean,
    text: String = plexSignOutText(impact, hasUnfinished = true.takeIf { hasUnfinished }),
    onSignOut: () -> Unit,
) = TvSettingRow.Choice(
    label = "Plex account",
    value = account.username,
    subtitle = message ?: plexAccountText(hasWatchlist),
    choices = listOf(TvMenuRow(PLEX_SIGN_OUT, onClick = onSignOut)),
    confirms =
        mapOf(
            PLEX_SIGN_OUT to
                TvConfirm("Sign out of Plex?", text, "Sign Out"),
        ),
)

/** A TV has no Downloads page, so they are only named when signing out removes some. */
@Composable
private fun rememberHasUnfinished(serverIds: Set<String>): Boolean {
    val downloads by ServiceLocator.downloadManager.downloads.collectAsStateWithLifecycle()
    return serverIds.any { hasUnfinishedDownloads(downloads, it) }
}

/** Whom the Watchlist is linked to on Plex, read when Settings opens. */
@Composable
private fun rememberWatchlistPlex(hasWatchlist: Boolean): PlexSetting? {
    val vm: PlexSettingViewModel = viewModel()
    LaunchedEffect(vm, hasWatchlist) { if (hasWatchlist) vm.refresh() }
    val setting by vm.setting.collectAsStateWithLifecycle()
    return setting.takeIf { hasWatchlist }
}

@Composable
private fun playbackRows(settings: AppSettings): List<TvSettingRow> {
    val maxBitrate by settings.maxBitrate.collectAsStateWithLifecycle()
    val autoPlayNext by settings.autoPlayNextEpisode.collectAsStateWithLifecycle()
    val episodeButtons by settings.showEpisodeButtons.collectAsStateWithLifecycle()
    val autoSkipIntro by settings.autoSkipIntro.collectAsStateWithLifecycle()
    val autoSkipCredits by settings.autoSkipCredits.collectAsStateWithLifecycle()
    val forceDirectPlay by settings.forceDirectPlay.collectAsStateWithLifecycle()
    val viewMode by settings.videoViewModes.defaultMode.collectAsStateWithLifecycle()
    val resumeThreshold by settings.resumeThresholdSeconds.collectAsStateWithLifecycle()
    val shuffle by settings.tvShuffleMode.collectAsStateWithLifecycle()
    val subtitles by settings.subtitlesEnabled.collectAsStateWithLifecycle()
    val audioLanguage by settings.preferredAudioLanguage.collectAsStateWithLifecycle()
    val subtitleLanguage by settings.preferredSubtitleLanguage.collectAsStateWithLifecycle()
    return listOf(
        choice("Maximum bitrate", AppSettings.MAX_BITRATE_OPTIONS, maxBitrate, settings::setMaxBitrate),
        TvSettingRow.Switch("Auto-play next episode", autoPlayNext, onChange = settings::setAutoPlayNextEpisode),
        TvSettingRow.Switch("Show Episode Navigation Controls", episodeButtons, onChange = settings::setShowEpisodeButtons),
        TvSettingRow.Switch("Auto-skip intro", autoSkipIntro, onChange = settings::setAutoSkipIntro),
        TvSettingRow.Switch("Auto-skip credits", autoSkipCredits, onChange = settings::setAutoSkipCredits),
        TvSettingRow.Switch(
            "Always play original",
            forceDirectPlay,
            "Play the untouched file; never convert quality.",
            settings::setForceDirectPlay,
        ),
        choice("Default View Mode", ViewModeOptions, viewMode, settings.videoViewModes::setDefault),
        choice("Resume threshold", ResumeThresholdOptions, resumeThreshold, settings::setResumeThresholdSeconds),
        choice("TV Shuffle", TvShuffleOptions, shuffle, settings::setTvShuffleMode),
        TvSettingRow.Switch("Subtitles on by default", subtitles, onChange = settings::setSubtitlesEnabled),
        choice("Preferred audio language", LanguageOptions, audioLanguage, settings::setPreferredAudioLanguage),
        choice("Preferred subtitle language", LanguageOptions, subtitleLanguage, settings::setPreferredSubtitleLanguage),
    )
}

@Composable
private fun generalRows(
    settings: AppSettings,
    canSync: Boolean,
): List<TvSettingRow> {
    val syncs by ServiceLocator.settingsSync.enabled.collectAsStateWithLifecycle()
    val badges by settings.showQualityBadges.collectAsStateWithLifecycle()
    val ratings by settings.showReviewRatings.collectAsStateWithLifecycle()
    val episodeRatings by settings.useEpisodeRatings.collectAsStateWithLifecycle()
    val themeSongs by settings.themeSongsEnabled.collectAsStateWithLifecycle()
    val trailers by settings.heroTrailers.collectAsStateWithLifecycle()
    val use24Hour by settings.use24HourTime.collectAsStateWithLifecycle()
    return listOfNotNull(
        TvSettingRow
            .Switch(
                "Sync settings across devices",
                syncs,
                "Playback, display and Home rows follow you to every Sashimi app on this server",
                ServiceLocator.settingsSync::setEnabled,
            ).takeIf { canSync },
        TvSettingRow.Switch("Show quality badges", badges, onChange = settings::setShowQualityBadges),
        TvSettingRow.Switch("Show Review Ratings", ratings, onChange = settings::setShowReviewRatings),
        TvSettingRow.Switch("Use Episode Ratings", episodeRatings, onChange = settings::setUseEpisodeRatings),
        TvSettingRow.Switch(
            "Play theme songs",
            ThemeSongPolicy.settingOn(themeSongs, isCompactWidth = false),
            "Play a show's theme music while you browse its page.",
            settings::setThemeSongsEnabled,
        ),
        TvSettingRow.Switch(
            "Play trailers on detail screens",
            HeroTrailerPolicy.settingOn(trailers, isCompactWidth = false, rememberIsLowOnMemory()),
            "Play a title's trailer behind its page.",
            settings::setHeroTrailers,
        ),
        TvSettingRow.Switch("24-Hour Time", use24Hour, onChange = settings::setUse24HourTime),
    )
}

@Composable
private fun MenuEditor(
    modifier: Modifier,
    capabilities: ServerCapabilities,
) {
    val settings = ServiceLocator.homeRowSettings
    val rows by settings.rows.collectAsStateWithLifecycle()
    val seerr by ServiceLocator.seerr.state.collectAsStateWithLifecycle()
    val isAdmin by ServiceLocator.adminGate.isAdmin.collectAsStateWithLifecycle()
    val showLists by ServiceLocator.appSettings.showLists.collectAsStateWithLifecycle()
    // Read so that a change of language composes this again.
    LocalConfiguration.current
    val resources = LocalContext.current.resources
    TvMenuEditor(
        rows =
            tvEditorRows(
                rows,
                resources,
                showLists,
                showsRequests = seerr.showsRequestsEntry,
                isAdmin = isAdmin,
                hasChannels = rememberHasChannels(),
                capabilities = capabilities,
            ),
        onMove = settings::moveRow,
        onToggleHome = settings::toggleRow,
        onToggleMenu = { id ->
            // Lists keeps its own switch: it also decides the phone's tab bar.
            val isLists = rows.any { it.id == id && it.kind == HomeRowConfig.Kind.LISTS }
            if (isLists) ServiceLocator.appSettings.setShowLists(!showLists) else settings.toggleSideMenu(id)
        },
        modifier = modifier,
    )
}

/** The phone's rows without what a TV hasn't got. Their places in the saved order stay. */
internal fun tvEditorRows(
    rows: List<HomeRowConfig>,
    resources: Resources,
    showLists: Boolean,
    showsRequests: Boolean,
    isAdmin: Boolean,
    hasChannels: Boolean = false,
    capabilities: ServerCapabilities = ServerCapabilities.JELLYFIN,
): List<TvEditorRow> =
    rows
        .filter {
            when {
                !SideMenu.isOnTelevision(it.kind) || !SideMenu.isOffered(it.kind, capabilities) -> false
                it.kind == HomeRowConfig.Kind.REQUESTS -> showsRequests
                it.kind == HomeRowConfig.Kind.DASHBOARD -> isAdmin
                it.kind == HomeRowConfig.Kind.CHANNELS -> hasChannels
                else -> true
            }
        }.map { row ->
            TvEditorRow(
                id = row.id,
                name = row.libraryName.takeIf { row.isSideMenuDestination } ?: row.displayName.resolve(resources),
                isOnHome = row.isEnabled.takeUnless { row.isMenuOnly },
                isInMenu =
                    when {
                        row.kind == HomeRowConfig.Kind.LISTS -> showLists
                        row.isSideMenuDestination -> row.showInSideMenu
                        else -> null
                    },
                note = resources.getString(R.string.home_menu_only_search).takeIf { row.isOnlyReachableFromSearch },
            )
        }

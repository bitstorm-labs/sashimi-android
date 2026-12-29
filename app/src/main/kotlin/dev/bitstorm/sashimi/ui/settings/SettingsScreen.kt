package dev.bitstorm.sashimi.ui.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.downloads.DownloadProgress
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.StorageAccounting
import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerPolicy
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.shuffle.HomeShuffle
import dev.bitstorm.sashimi.core.shuffle.HomeShuffleButton
import dev.bitstorm.sashimi.core.themesong.ThemeSongPolicy
import dev.bitstorm.sashimi.core.util.AppVersion
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.core.wrapped.showsEntry
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.home.label
import dev.bitstorm.sashimi.ui.plugins.serverPluginsUi
import dev.bitstorm.sashimi.ui.requests.nameWords
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberIsLowOnMemory
import dev.bitstorm.sashimi.ui.util.uiPlural
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The same list on every platform (settings sync): values one device writes, the others can show.
internal val ResumeThresholdOptions: Map<UiText, Int> =
    listOf(0, 10, 30, 60, 120, 300, 600).associateBy { seconds ->
        when {
            seconds == 0 -> uiText(R.string.settings_resume_always)
            seconds < 60 -> uiPlural(R.plurals.settings_resume_seconds, seconds)
            else -> uiPlural(R.plurals.settings_resume_minutes, seconds / 60)
        }
    }

// Empty string = "Device default" (no preference). The 18 languages every platform offers.
internal val LanguageOptions: Map<UiText, String> =
    linkedMapOf(
        uiText(R.string.settings_language_device_default) to "",
        uiText(R.string.settings_language_english) to "en",
        uiText(R.string.settings_language_spanish) to "es",
        uiText(R.string.settings_language_french) to "fr",
        uiText(R.string.settings_language_german) to "de",
        uiText(R.string.settings_language_italian) to "it",
        uiText(R.string.settings_language_portuguese) to "pt",
        uiText(R.string.settings_language_japanese) to "ja",
        uiText(R.string.settings_language_korean) to "ko",
        uiText(R.string.settings_language_chinese) to "zh",
        uiText(R.string.settings_language_russian) to "ru",
        uiText(R.string.settings_language_arabic) to "ar",
        uiText(R.string.settings_language_hindi) to "hi",
        uiText(R.string.settings_language_dutch) to "nl",
        uiText(R.string.settings_language_polish) to "pl",
        uiText(R.string.settings_language_swedish) to "sv",
        uiText(R.string.settings_language_danish) to "da",
        uiText(R.string.settings_language_norwegian) to "no",
        uiText(R.string.settings_language_finnish) to "fi",
    )

/** Whether removing [serverId] drops downloads: only finished ones are kept. */
internal fun hasUnfinishedDownloads(
    downloads: List<DownloadedItemEntity>,
    serverId: String?,
): Boolean = downloads.any { it.serverId == serverId && !it.isComplete }

internal fun signOutText(hasUnfinished: Boolean): UiText =
    uiText(if (hasUnfinished) R.string.settings_sign_out_unfinished else R.string.settings_sign_out_kept)

/** A Plex server's address says nothing, and changes: what it is and whose says more. */
internal fun serverRowDetail(server: ServerConfig): UiText =
    uiText(
        R.string.settings_two_facts,
        server.username,
        if (server.kind == ServerKind.PLEX) server.originWords else UiText.Raw(server.url),
    )

internal fun removeServerText(
    server: ServerConfig,
    hasUnfinished: Boolean,
): UiText =
    uiText(
        if (hasUnfinished) R.string.settings_remove_server_unfinished else R.string.settings_remove_server_kept,
        server.name,
        server.username,
    )

/** Also the URL filed in Play Console (App content → Privacy policy). */
private const val PRIVACY_POLICY_URL = "https://github.com/bitstorm-labs/sashimi-android/blob/main/PRIVACY.md"

/**
 * Settings: the real Servers section plus the playback preferences that M3's
 * player now honours (max bitrate, auto-play next, auto-skip intro/credits,
 * force direct play, resume threshold, audio/subtitle languages) and the quality
 * badge toggle.
 */

@Composable
fun SettingsScreen(
    session: SessionManager,
    onAddServer: () -> Unit,
    onOpenRowOrder: () -> Unit,
    /** Opens the admin dashboard; the row only exists for an administrator. */
    onOpenServerDashboard: () -> Unit,
    onOpenManageChannels: () -> Unit,
    onOpenServerPlugins: () -> Unit,
    /** Settings › Requests: the Seerr server and sign-in. */
    onOpenRequestsSettings: () -> Unit,
    /** Opens the Wrapped story; the row shows while the server offers this user a Wrapped. */
    onOpenWrapped: () -> Unit,
    /** Compact width decides the hero-trailer and theme-song defaults until the user picks one. */
    isCompact: Boolean,
    modifier: Modifier = Modifier,
) {
    val servers by session.servers.collectAsStateWithLifecycle()
    val activeId by session.activeServerId.collectAsStateWithLifecycle()
    val settings = ServiceLocator.appSettings
    val downloads by ServiceLocator.downloadManager.downloads.collectAsStateWithLifecycle()

    val capabilities by session.capabilities.collectAsStateWithLifecycle()
    val isAdmin by ServiceLocator.adminGate.isAdmin.collectAsStateWithLifecycle()
    val managesChannels by ServiceLocator.channelManagement.isOffered.collectAsStateWithLifecycle()
    val authenticated by session.isAuthenticated.collectAsStateWithLifecycle()
    // A gate read that failed at launch (offline) is retried when Settings opens.
    LaunchedEffect(authenticated) {
        if (authenticated && ServiceLocator.adminGate.needsRefresh) ServiceLocator.refreshAdminGate()
    }

    val plugins = serverPluginsUi(session)

    // The Settings entry ignores the Home row's "Hide Wrapped".
    val wrapped by ServiceLocator.wrapped.current.collectAsStateWithLifecycle()

    // Settings › Sign In a TV: approve a TV's Quick Connect code. The row shows
    // only once the active server says Quick Connect is on.
    val signInTv: SignInTvViewModel = viewModel()
    val signInTvState by signInTv.state.collectAsStateWithLifecycle()
    val currentUser by session.currentUser.collectAsStateWithLifecycle()
    LaunchedEffect(authenticated, activeId) {
        if (authenticated && capabilities.quickConnect) signInTv.refresh(activeId)
    }

    var showSignOut by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<ServerConfig?>(null) }
    var showDeleteAll by remember { mutableStateOf(false) }

    // Tablet pass: keep the settings content at a comfortable reading width rather
    // than stretching controls the full width of an expanded window.
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().widthIn(max = 640.dp),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.common_settings),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            item { SectionHeader(stringResource(R.string.settings_servers_header)) }

            items(servers, key = { it.id }) { server ->
                ServerRow(
                    server = server,
                    isActive = server.id == activeId,
                    onSwitch = { session.switchServer(server.id) },
                    // Asks first: the trash icon sits on the tap-to-switch card (#318).
                    onRemove = { removing = server },
                )
            }

            item {
                OutlinedButton(onClick = onAddServer, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(stringResource(R.string.settings_add_server), modifier = Modifier.padding(start = 8.dp))
                }
            }

            if (authenticated && capabilities.quickConnect && signInTvState.showsRow) {
                item(key = "sign-in-tv") {
                    NavRow(stringResource(R.string.settings_sign_in_tv), onClick = signInTv::open)
                }
            }

            val w = wrapped
            if (w != null && w.showsEntry) {
                item(key = "wrapped-header") { SectionHeader(stringResource(R.string.settings_wrapped_header)) }
                item(key = "wrapped") { NavRow(stringResource(R.string.settings_your_wrapped, w.year), onClick = onOpenWrapped) }
            }

            if (isAdmin) {
                item { SectionHeader(stringResource(R.string.settings_admin_header)) }
                item { NavRow(stringResource(R.string.admin_dashboard), onClick = onOpenServerDashboard) }
                if (managesChannels) item { NavRow(stringResource(R.string.channels_manage), onClick = onOpenManageChannels) }
            }

            if (plugins != null) {
                item { SectionHeader(stringResource(R.string.settings_plugins_header)) }
                item { NavRow(stringResource(R.string.settings_server_plugins), plugins.summary.asString(), onOpenServerPlugins) }
            }

            item { SectionHeader(stringResource(R.string.settings_requests_header)) }
            item {
                val seerr by ServiceLocator.seerr.state.collectAsStateWithLifecycle()
                val label =
                    when (val s = seerr) {
                        is dev.bitstorm.sashimi.core.seerr.SeerrAuthState.SignedIn ->
                            stringResource(
                                R.string.settings_requests_signed_in,
                                s.account.nameWords().asString(),
                            )
                        dev.bitstorm.sashimi.core.seerr.SeerrAuthState.Expired -> stringResource(R.string.settings_requests_expired)
                        else -> stringResource(R.string.settings_requests)
                    }
                NavRow(label, onClick = onOpenRequestsSettings)
            }

            // Settings › Plex: the account this app is signed in to, and the Watchlist's link to Plex; absent without either.
            item(key = "plex") { PlexSettingSection(hasWatchlist = capabilities.watchlist) { SectionHeader(it) } }

            item { SectionHeader(stringResource(R.string.settings_home_screen_header)) }
            item { NavRow(stringResource(R.string.settings_home_and_side_menu), onClick = onOpenRowOrder) }
            item(key = "home-shuffle") { HomeShuffleSettings(settings) }

            item { SectionHeader(stringResource(R.string.settings_playback_header)) }
            item { PlaybackSettingsSection(settings) }

            item { SectionHeader(stringResource(R.string.settings_general_header)) }
            item {
                val syncOn by ServiceLocator.settingsSync.enabled.collectAsStateWithLifecycle()
                if (capabilities.settingsSync) {
                    SwitchRow(
                        stringResource(R.string.settings_sync),
                        syncOn,
                        { ServiceLocator.settingsSync.setEnabled(it) },
                        subtitle = stringResource(R.string.settings_sync_detail),
                    )
                }
                val showBadges by settings.showQualityBadges.collectAsStateWithLifecycle()
                SwitchRow(stringResource(R.string.settings_quality_badges), showBadges, settings::setShowQualityBadges)
                val showRatings by settings.showReviewRatings.collectAsStateWithLifecycle()
                SwitchRow(stringResource(R.string.settings_review_ratings), showRatings, settings::setShowReviewRatings)
                val useEpisodeRatings by settings.useEpisodeRatings.collectAsStateWithLifecycle()
                SwitchRow(stringResource(R.string.settings_episode_ratings), useEpisodeRatings, settings::setUseEpisodeRatings)
                val themeSongs by settings.themeSongsEnabled.collectAsStateWithLifecycle()
                SwitchRow(
                    stringResource(R.string.settings_theme_songs),
                    ThemeSongPolicy.settingOn(themeSongs, isCompact),
                    settings::setThemeSongsEnabled,
                    subtitle = stringResource(R.string.settings_theme_songs_detail),
                )
                val heroTrailers by settings.heroTrailers.collectAsStateWithLifecycle()
                SwitchRow(
                    stringResource(R.string.settings_trailers),
                    HeroTrailerPolicy.settingOn(heroTrailers, isCompact, rememberIsLowOnMemory()),
                    settings::setHeroTrailers,
                    subtitle = stringResource(R.string.settings_trailers_detail_mobile),
                )
                val use24Hour by settings.use24HourTime.collectAsStateWithLifecycle()
                SwitchRow(stringResource(R.string.settings_24_hour), use24Hour, settings::setUse24HourTime)
            }

            val hasDownloadSettings = capabilities.downloads || downloads.isNotEmpty()
            if (hasDownloadSettings) item { SectionHeader(stringResource(R.string.settings_downloads_header)) }
            if (hasDownloadSettings) {
                item {
                    val used = StorageAccounting.bytesUsed(downloads)
                    // A filesystem query: off the main thread, and only when a
                    // download is added, removed or finishes, not on every
                    // progress tick that recomposes this row (#316).
                    val completedCount = downloads.count { it.isComplete }
                    val free by produceState(0L, downloads.size, completedCount) {
                        value = withContext(Dispatchers.IO) { ServiceLocator.downloadManager.availableDiskSpace() }
                    }
                    DownloadSettings(settings, used, free, onDeleteAll = { showDeleteAll = true })
                }
            }

            item { SectionHeader(stringResource(R.string.settings_about_header)) }
            item {
                val context = LocalContext.current
                val (versionName, versionCode) =
                    remember {
                        runCatchingCancellable {
                            val info = context.packageManager.getPackageInfo(context.packageName, 0)
                            // longVersionCode is API 28; minSdk is 26. The
                            // runCatching above swallowed the NoSuchMethodError
                            // on Android 8.x, so Settings quietly showed
                            // version "?" and build "0" there instead of the
                            // real values.
                            val code =
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                    info.longVersionCode
                                } else {
                                    @Suppress("DEPRECATION")
                                    info.versionCode.toLong()
                                }
                            info.versionName to code
                        }.getOrDefault("?" to 0L)
                    }
                InfoRow(stringResource(R.string.settings_version), AppVersion(versionName ?: "?").label.asString())
                InfoRow(stringResource(R.string.settings_build), versionCode.toString())
                val uriHandler = LocalUriHandler.current
                NavRow(stringResource(R.string.settings_privacy_policy)) { uriHandler.openUri(PRIVACY_POLICY_URL) }
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }

            item {
                OutlinedButton(
                    onClick = { showSignOut = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.common_sign_out), color = Color.Red)
                }
            }
        }
    }

    if (signInTvState.isOpen) {
        SignInTvDialog(
            state = signInTvState,
            userName = currentUser?.name,
            serverName = servers.firstOrNull { it.id == activeId }?.name,
            onCodeChange = signInTv::setCode,
            onApprove = signInTv::approve,
            onDismiss = signInTv::close,
        )
    }
    if (showSignOut) {
        AlertDialog(
            onDismissRequest = { showSignOut = false },
            title = { Text(stringResource(R.string.common_sign_out)) },
            text = { Text(signOutText(hasUnfinishedDownloads(downloads, activeId)).asString()) },
            confirmButton = {
                TextButton(onClick = {
                    showSignOut = false
                    session.logout()
                }) { Text(stringResource(R.string.common_sign_out), color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { showSignOut = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    removing?.let { server ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(stringResource(R.string.settings_remove_title, server.name)) },
            text = {
                Text(removeServerText(server, hasUnfinishedDownloads(downloads, server.id)).asString())
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    session.removeServer(server.id)
                }) { Text(stringResource(R.string.common_remove), color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    if (showDeleteAll) {
        AlertDialog(
            onDismissRequest = { showDeleteAll = false },
            title = { Text(stringResource(R.string.settings_delete_all_title)) },
            text = { Text(stringResource(R.string.settings_delete_all_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteAll = false
                    ServiceLocator.downloadManager.deleteAll()
                }) { Text(stringResource(R.string.settings_delete_all_confirm), color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { showDeleteAll = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun NavRow(
    label: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SashimiTextSecondary) }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = SashimiTextTertiary)
    }
}

@Composable
private fun InfoRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, color = SashimiTextSecondary, style = MaterialTheme.typography.bodyMedium)
    }
}

/** What Apple's Settings has under Downloads. */
@Composable
internal fun DownloadSettings(
    settings: AppSettings,
    usedBytes: Long,
    freeBytes: Long,
    onDeleteAll: () -> Unit,
) {
    val overMobileData by settings.downloadOverMobileData.collectAsStateWithLifecycle()
    val deletesWatched by settings.deleteDownloadsAfterWatching.collectAsStateWithLifecycle()
    Column {
        InfoRow(stringResource(R.string.settings_storage_used), DownloadProgress.formatBytes(usedBytes))
        InfoRow(stringResource(R.string.settings_available_space), DownloadProgress.formatBytes(freeBytes))
        SwitchRow(
            stringResource(R.string.settings_mobile_data),
            overMobileData,
            settings::setDownloadOverMobileData,
            subtitle = stringResource(R.string.settings_mobile_data_detail),
        )
        SwitchRow(
            stringResource(R.string.settings_delete_watched),
            deletesWatched,
            settings::setDeleteDownloadsAfterWatching,
            subtitle =
                stringResource(R.string.settings_delete_watched_detail),
        )
        TextButton(onClick = onDeleteAll, contentPadding = PaddingValues(vertical = 8.dp)) {
            Text(stringResource(R.string.settings_delete_all), color = Color.Red)
        }
    }
}

@Composable
private fun PlaybackSettingsSection(settings: AppSettings) {
    val maxBitrate by settings.maxBitrate.collectAsStateWithLifecycle()
    val autoPlayNext by settings.autoPlayNextEpisode.collectAsStateWithLifecycle()
    val episodeButtons by settings.showEpisodeButtons.collectAsStateWithLifecycle()
    val autoSkipIntro by settings.autoSkipIntro.collectAsStateWithLifecycle()
    val autoSkipCredits by settings.autoSkipCredits.collectAsStateWithLifecycle()
    val forceDirectPlay by settings.forceDirectPlay.collectAsStateWithLifecycle()
    val resumeThreshold by settings.resumeThresholdSeconds.collectAsStateWithLifecycle()
    val subtitlesEnabled by settings.subtitlesEnabled.collectAsStateWithLifecycle()
    val audioLang by settings.preferredAudioLanguage.collectAsStateWithLifecycle()
    val subLang by settings.preferredSubtitleLanguage.collectAsStateWithLifecycle()
    val tvShuffleMode by settings.tvShuffleMode.collectAsStateWithLifecycle()
    val defaultViewMode by settings.videoViewModes.defaultMode.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        DropdownRow(stringResource(R.string.settings_max_bitrate), MaxBitrateOptions.worded(), maxBitrate, settings::setMaxBitrate)
        SwitchRow(stringResource(R.string.settings_auto_play_next), autoPlayNext, settings::setAutoPlayNextEpisode)
        SwitchRow(stringResource(R.string.settings_episode_controls), episodeButtons, settings::setShowEpisodeButtons)
        SwitchRow(stringResource(R.string.settings_skip_intro), autoSkipIntro, settings::setAutoSkipIntro)
        SwitchRow(stringResource(R.string.settings_skip_credits), autoSkipCredits, settings::setAutoSkipCredits)
        SwitchRow(
            stringResource(R.string.settings_play_original),
            forceDirectPlay,
            settings::setForceDirectPlay,
            subtitle = stringResource(R.string.settings_play_original_detail),
        )
        // Through the store, not a raw pref: a new default also clears the
        // player's session pick, so the change is visible on the next video.
        DropdownRow(
            stringResource(R.string.settings_view_mode),
            ViewModeOptions.worded(),
            defaultViewMode,
            settings.videoViewModes::setDefault,
        )
        DropdownRow(
            stringResource(R.string.settings_resume_threshold),
            ResumeThresholdOptions.worded(),
            resumeThreshold,
            settings::setResumeThresholdSeconds,
        )
        DropdownRow(stringResource(R.string.settings_tv_shuffle), TvShuffleOptions.worded(), tvShuffleMode, settings::setTvShuffleMode)
        SwitchRow(stringResource(R.string.settings_subtitles_default), subtitlesEnabled, settings::setSubtitlesEnabled)
        DropdownRow(
            stringResource(R.string.settings_audio_language),
            LanguageOptions.worded(),
            audioLang,
            settings::setPreferredAudioLanguage,
        )
        DropdownRow(
            stringResource(R.string.settings_subtitle_language),
            LanguageOptions.worded(),
            subLang,
            settings::setPreferredSubtitleLanguage,
        )
    }
}

/** Home's Shuffle button: when it is there, and what it picks from. */
@Composable
private fun HomeShuffleSettings(settings: AppSettings) {
    val button by settings.homeShuffleButton.collectAsStateWithLifecycle()
    val choices by settings.homeShuffleLibraries.collectAsStateWithLifecycle()
    val serverId by ServiceLocator.session.activeServerId.collectAsStateWithLifecycle()
    val server = serverId ?: return
    val client = ServiceLocator.client
    val libraries by produceState(emptyMap<String, String>(), server) {
        // Not the previous server's while these load.
        value = emptyMap()
        value = runCatchingCancellable { client.inThisSession { shuffleLibraries(client.getUserViews()) } }.getOrDefault(emptyMap())
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        DropdownRow(
            stringResource(R.string.settings_home_shuffle_button),
            HomeShuffleOptions.worded(),
            button,
            settings::setHomeShuffleButton,
        )
        // With one library there is nothing to ask.
        if (button != HomeShuffleButton.OFF && libraries.size > 1) {
            DropdownRow(
                stringResource(R.string.settings_shuffle_from),
                mapOf<String, String?>(stringResource(R.string.settings_ask_each_time) to null) + libraries,
                HomeShuffle.chosen(choices, server)?.takeIf { it in libraries.values },
            ) { settings.setHomeShuffleLibraries(HomeShuffle.choose(choices, server, it)) }
        }
    }
}

/** By name, as [DropdownRow] lists them. Of two with one name, the second says so. */
internal fun shuffleLibraries(libraries: List<JellyfinLibrary>): Map<String, String> {
    val named = linkedMapOf<String, String>()
    for (library in HomeShuffle.offered(libraries)) {
        val name = generateSequence(1) { it + 1 }.map { if (it == 1) library.name else "${library.name} ($it)" }.first { it !in named }
        named[name] = library.id
    }
    return named
}

@Composable
private fun SectionHeader(text: String) {
    Text(text = text, style = MaterialTheme.typography.labelMedium, color = SashimiTextTertiary)
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SashimiTextSecondary) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/**
 * The label for [selected]. A stored value the list doesn't offer (a language code another
 * platform synced, say) shows as itself: showing the first option would claim a setting
 * that isn't the stored one.
 */
internal fun <T> dropdownLabel(
    options: Map<String, T>,
    selected: T,
): String = options.entries.firstOrNull { it.value == selected }?.key ?: selected.toString()

@Composable
private fun <T> DropdownRow(
    label: String,
    options: Map<String, T>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = dropdownLabel(options, selected)
    Box {
        // A choice too long to sit beside its label goes under it, not squeezing it into a column.
        FlowRow(
            modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 12.dp))
            Text(selectedLabel, color = SashimiAccent, style = MaterialTheme.typography.bodyMedium)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (optLabel, value) ->
                DropdownMenuItem(
                    text = { Text(optLabel) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

@Composable
private fun ServerRow(
    server: ServerConfig,
    isActive: Boolean,
    onSwitch: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSwitch),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = serverRowDetail(server).asString(),
                    style = MaterialTheme.typography.bodySmall,
                    color = SashimiTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isActive) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = stringResource(R.string.settings_active_server),
                    tint = SashimiAccent,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.settings_remove_server))
            }
        }
    }
}

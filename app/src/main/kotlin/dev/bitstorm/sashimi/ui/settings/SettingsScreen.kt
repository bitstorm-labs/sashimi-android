package dev.bitstorm.sashimi.ui.settings

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import dev.bitstorm.sashimi.core.downloads.DownloadProgress
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.StorageAccounting
import dev.bitstorm.sashimi.core.herotrailer.HeroTrailerPolicy
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.session.SessionManager
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.core.shuffle.HomeShuffle
import dev.bitstorm.sashimi.core.shuffle.HomeShuffleButton
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.core.themesong.ThemeSongPolicy
import dev.bitstorm.sashimi.core.util.AppVersion
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.core.wrapped.showsEntry
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.player.labelRes
import dev.bitstorm.sashimi.ui.plugins.serverPluginsUi
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.rememberIsLowOnMemory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The same list on every platform (settings sync): values one device writes, the others can show.
internal val ResumeThresholdOptions =
    linkedMapOf(
        "Always resume" to 0,
        "10 seconds" to 10,
        "30 seconds" to 30,
        "1 minute" to 60,
        "2 minutes" to 120,
        "5 minutes" to 300,
        "10 minutes" to 600,
    )

// What a TV library's Shuffle plays. A series' own Shuffle is always random.
internal val TvShuffleOptions = TvShuffleMode.entries.associateBy { it.label }

internal val HomeShuffleOptions = HomeShuffleButton.entries.associateBy { it.label }

// Normal / Zoom / Stretch, in the same order as the player and the other clients.
internal val ViewModeOptions: Map<String, VideoViewMode>
    @Composable get() = VideoViewMode.entries.associateBy { stringResource(it.labelRes) }

// Empty string = "Device default" (no preference). The 18 languages every platform offers.
internal val LanguageOptions =
    linkedMapOf(
        "Device default" to "",
        "English" to "en",
        "Spanish" to "es",
        "French" to "fr",
        "German" to "de",
        "Italian" to "it",
        "Portuguese" to "pt",
        "Japanese" to "ja",
        "Korean" to "ko",
        "Chinese" to "zh",
        "Russian" to "ru",
        "Arabic" to "ar",
        "Hindi" to "hi",
        "Dutch" to "nl",
        "Polish" to "pl",
        "Swedish" to "sv",
        "Danish" to "da",
        "Norwegian" to "no",
        "Finnish" to "fi",
    )

/** Whether removing [serverId] drops downloads: only finished ones are kept. */
internal fun hasUnfinishedDownloads(
    downloads: List<DownloadedItemEntity>,
    serverId: String?,
): Boolean = downloads.any { it.serverId == serverId && !it.isComplete }

internal const val UNFINISHED_DOWNLOADS_GO = "Finished downloads stay on your device. Unfinished ones are removed."

internal fun signOutText(hasUnfinished: Boolean): String =
    "Sign out of this server? " + if (hasUnfinished) UNFINISHED_DOWNLOADS_GO else "Downloaded content stays on your device."

/** A Plex server's address says nothing, and changes: what it is and whose says more. */
internal fun serverRowDetail(server: ServerConfig): String =
    "${server.username} · ${if (server.kind == ServerKind.PLEX) server.origin else server.url}"

internal fun removeServerText(
    server: ServerConfig,
    hasUnfinished: Boolean,
): String =
    "You'll be signed out of ${server.name} as ${server.username} on this device. " +
        if (hasUnfinished) UNFINISHED_DOWNLOADS_GO else "Downloads from it stay on your device."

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
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            item { SectionHeader("SERVERS") }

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
                    Text("Add Server", modifier = Modifier.padding(start = 8.dp))
                }
            }

            if (authenticated && capabilities.quickConnect && signInTvState.showsRow) {
                item(key = "sign-in-tv") {
                    NavRow("Sign In a TV", onClick = signInTv::open)
                }
            }

            val w = wrapped
            if (w != null && w.showsEntry) {
                item(key = "wrapped-header") { SectionHeader("WRAPPED") }
                item(key = "wrapped") { NavRow("Your ${w.year} Wrapped", onClick = onOpenWrapped) }
            }

            if (isAdmin) {
                item { SectionHeader("ADMIN") }
                item { NavRow("Dashboard", onClick = onOpenServerDashboard) }
            }

            if (plugins != null) {
                item { SectionHeader("SERVER PLUGINS") }
                item { NavRow("Server Plugins", plugins.summary, onOpenServerPlugins) }
            }

            item { SectionHeader("REQUESTS") }
            item {
                val seerr by ServiceLocator.seerr.state.collectAsStateWithLifecycle()
                val label =
                    when (val s = seerr) {
                        is dev.bitstorm.sashimi.core.seerr.SeerrAuthState.SignedIn -> "Requests \u00B7 ${s.account.name}"
                        dev.bitstorm.sashimi.core.seerr.SeerrAuthState.Expired -> "Requests \u00B7 sign in again"
                        else -> "Requests"
                    }
                NavRow(label, onClick = onOpenRequestsSettings)
            }

            // Settings › Plex: the account this app is signed in to, and the Watchlist's link to Plex; absent without either.
            item(key = "plex") { PlexSettingSection(hasWatchlist = capabilities.watchlist) { SectionHeader(it) } }

            item { SectionHeader("HOME SCREEN") }
            item { NavRow("Home & Side Menu", onClick = onOpenRowOrder) }
            item(key = "home-shuffle") { HomeShuffleSettings(settings) }

            item { SectionHeader("PLAYBACK") }
            item { PlaybackSettingsSection(settings) }

            item { SectionHeader("GENERAL") }
            item {
                val syncOn by ServiceLocator.settingsSync.enabled.collectAsStateWithLifecycle()
                if (capabilities.settingsSync) {
                    SwitchRow(
                        "Sync settings across devices",
                        syncOn,
                        { ServiceLocator.settingsSync.setEnabled(it) },
                        subtitle = "Playback, display and Home rows follow you to every Sashimi app on this server",
                    )
                }
                val showBadges by settings.showQualityBadges.collectAsStateWithLifecycle()
                SwitchRow("Show quality badges", showBadges, settings::setShowQualityBadges)
                val showRatings by settings.showReviewRatings.collectAsStateWithLifecycle()
                SwitchRow("Show Review Ratings", showRatings, settings::setShowReviewRatings)
                val useEpisodeRatings by settings.useEpisodeRatings.collectAsStateWithLifecycle()
                SwitchRow("Use Episode Ratings", useEpisodeRatings, settings::setUseEpisodeRatings)
                val themeSongs by settings.themeSongsEnabled.collectAsStateWithLifecycle()
                SwitchRow(
                    "Play theme songs",
                    ThemeSongPolicy.settingOn(themeSongs, isCompact),
                    settings::setThemeSongsEnabled,
                    subtitle = "Play a show's theme music while you browse its page.",
                )
                val heroTrailers by settings.heroTrailers.collectAsStateWithLifecycle()
                SwitchRow(
                    "Play trailers on detail screens",
                    HeroTrailerPolicy.settingOn(heroTrailers, isCompact, rememberIsLowOnMemory()),
                    settings::setHeroTrailers,
                    subtitle = "Play a title's trailer behind its page. Never on mobile data.",
                )
                val use24Hour by settings.use24HourTime.collectAsStateWithLifecycle()
                SwitchRow("24-Hour Time", use24Hour, settings::setUse24HourTime)
            }

            val hasDownloadSettings = capabilities.downloads || downloads.isNotEmpty()
            if (hasDownloadSettings) item { SectionHeader("DOWNLOADS") }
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

            item { SectionHeader("ABOUT") }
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
                InfoRow("Version", AppVersion(versionName ?: "?").label)
                InfoRow("Build", versionCode.toString())
                val uriHandler = LocalUriHandler.current
                NavRow("Privacy Policy") { uriHandler.openUri(PRIVACY_POLICY_URL) }
            }

            item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }

            item {
                OutlinedButton(
                    onClick = { showSignOut = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Sign Out", color = Color.Red)
                }
            }
        }
    }

    if (signInTvState.isOpen) {
        SignInTvDialog(
            state = signInTvState,
            userName = currentUser?.name ?: "you",
            serverName = servers.firstOrNull { it.id == activeId }?.name ?: "this server",
            onCodeChange = signInTv::setCode,
            onApprove = signInTv::approve,
            onDismiss = signInTv::close,
        )
    }
    if (showSignOut) {
        AlertDialog(
            onDismissRequest = { showSignOut = false },
            title = { Text("Sign Out") },
            text = { Text(signOutText(hasUnfinishedDownloads(downloads, activeId))) },
            confirmButton = {
                TextButton(onClick = {
                    showSignOut = false
                    session.logout()
                }) { Text("Sign Out", color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { showSignOut = false }) { Text("Cancel") } },
        )
    }
    removing?.let { server ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${server.name}?") },
            text = {
                Text(removeServerText(server, hasUnfinishedDownloads(downloads, server.id)))
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    session.removeServer(server.id)
                }) { Text("Remove", color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
    if (showDeleteAll) {
        AlertDialog(
            onDismissRequest = { showDeleteAll = false },
            title = { Text("Delete All Downloads?") },
            text = { Text("This will remove all downloaded files from your device. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteAll = false
                    ServiceLocator.downloadManager.deleteAll()
                }) { Text("Delete All", color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { showDeleteAll = false }) { Text("Cancel") } },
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
        InfoRow("Storage used", DownloadProgress.formatBytes(usedBytes))
        InfoRow("Available space", DownloadProgress.formatBytes(freeBytes))
        SwitchRow(
            "Download over Mobile Data",
            overMobileData,
            settings::setDownloadOverMobileData,
            subtitle = "When off, downloads wait for Wi-Fi that isn't a hotspot or marked as metered. A VPN can count as metered too.",
        )
        SwitchRow(
            "Delete Downloads After Watching",
            deletesWatched,
            settings::setDeleteDownloadsAfterWatching,
            subtitle =
                "Removes a download once you've watched it to the end, or stopped past about 90%, " +
                    "and its server counts it as watched.",
        )
        TextButton(onClick = onDeleteAll, contentPadding = PaddingValues(vertical = 8.dp)) {
            Text("Delete All Downloads", color = Color.Red)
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
        DropdownRow("Maximum bitrate", AppSettings.MAX_BITRATE_OPTIONS, maxBitrate, settings::setMaxBitrate)
        SwitchRow("Auto-play next episode", autoPlayNext, settings::setAutoPlayNextEpisode)
        SwitchRow("Show Episode Navigation Controls", episodeButtons, settings::setShowEpisodeButtons)
        SwitchRow("Auto-skip intro", autoSkipIntro, settings::setAutoSkipIntro)
        SwitchRow("Auto-skip credits", autoSkipCredits, settings::setAutoSkipCredits)
        SwitchRow(
            "Always play original",
            forceDirectPlay,
            settings::setForceDirectPlay,
            subtitle = "Play the untouched file; never convert quality.",
        )
        // Through the store, not a raw pref: a new default also clears the
        // player's session pick, so the change is visible on the next video.
        DropdownRow("Default View Mode", ViewModeOptions, defaultViewMode, settings.videoViewModes::setDefault)
        DropdownRow("Resume threshold", ResumeThresholdOptions, resumeThreshold, settings::setResumeThresholdSeconds)
        DropdownRow("TV Shuffle", TvShuffleOptions, tvShuffleMode, settings::setTvShuffleMode)
        SwitchRow("Subtitles on by default", subtitlesEnabled, settings::setSubtitlesEnabled)
        DropdownRow("Preferred audio language", LanguageOptions, audioLang, settings::setPreferredAudioLanguage)
        DropdownRow("Preferred subtitle language", LanguageOptions, subLang, settings::setPreferredSubtitleLanguage)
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
        DropdownRow("Shuffle button on Home", HomeShuffleOptions, button, settings::setHomeShuffleButton)
        // With one library there is nothing to ask.
        if (button != HomeShuffleButton.OFF && libraries.size > 1) {
            DropdownRow(
                "Shuffle from",
                mapOf<String, String?>("Ask each time" to null) + libraries,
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
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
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
                    text = serverRowDetail(server),
                    style = MaterialTheme.typography.bodySmall,
                    color = SashimiTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isActive) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = "Active server",
                    tint = SashimiAccent,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove server")
            }
        }
    }
}

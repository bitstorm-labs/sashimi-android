package dev.bitstorm.sashimi.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.core.lists.PlexSetting
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistPlexStatus
import dev.bitstorm.sashimi.core.plex.PlexAccount
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.lists.ConnectPlexDialog
import dev.bitstorm.sashimi.ui.lists.PLEX_STILL_LINKED
import dev.bitstorm.sashimi.ui.lists.lateWatchlistMessage
import dev.bitstorm.sashimi.ui.lists.launchForGood
import dev.bitstorm.sashimi.ui.lists.watchlistErrorMessage
import dev.bitstorm.sashimi.ui.plex.PlexAccountViewModel
import dev.bitstorm.sashimi.ui.plex.SIGNING_OUT_OF_PLEX
import dev.bitstorm.sashimi.ui.plex.plexAccountText
import dev.bitstorm.sashimi.ui.plex.plexSignOutText
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive

/** Settings › Plex: the Watchlist's Plex link, a second way to the same link as the Watchlist card. */
class PlexSettingViewModel(
    private val linker: WatchlistPlexLinker<UiText> = ServiceLocator.watchlistLinker,
) : ViewModel() {
    private val status = WatchlistPlexStatus(ServiceLocator.watchlist, linker, viewModelScope)
    val setting: StateFlow<PlexSetting?> = status.setting

    private val _message = MutableStateFlow<UiText?>(null)

    /** A Disconnect that didn't go through. */
    val message: StateFlow<UiText?> = _message.asStateFlow()

    /** Each time Settings shows: the server or user may have changed since. */
    fun refresh() {
        _message.value = null
        status.refresh()
    }

    fun disconnect() {
        _message.value = null
        launchForGood(ServiceLocator.watchlist.forThisSession()) {
            runCatchingCancellable { linker.disconnect() }.onFailure { e ->
                if (viewModelScope.isActive) {
                    _message.value = watchlistErrorMessage(e)
                } else {
                    linker.notice(lateWatchlistMessage(PLEX_STILL_LINKED, e))
                }
            }
        }
    }
}

/** The account, and how signing out of it goes. */
@Composable
internal fun PlexAccountState(
    account: PlexAccount,
    vm: PlexAccountViewModel,
    hasWatchlist: Boolean,
    onSignOut: () -> Unit,
) {
    val message by vm.message.collectAsStateWithLifecycle()
    val isSigningOut by vm.isSigningOut.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Signed in as ${account.username}", style = MaterialTheme.typography.bodyLarge)
        Text(plexAccountText(hasWatchlist), style = MaterialTheme.typography.bodySmall, color = SashimiTextSecondary)
        message?.let { Text(it.asString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (isSigningOut) {
            Row(
                Modifier.padding(vertical = 12.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), color = SashimiAccent, strokeWidth = 2.dp)
                Text(SIGNING_OUT_OF_PLEX, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            OutlinedButton(onSignOut, Modifier.padding(top = 4.dp)) { Text("Sign Out of Plex", color = Color.Red) }
        }
    }
}

/** Who this app is signed in to Plex as, and signing out of it. */
@Composable
private fun PlexAccountRow(
    account: PlexAccount,
    vm: PlexAccountViewModel,
    /** Null without a Watchlist. */
    watchlist: PlexSetting?,
) {
    val downloads by ServiceLocator.downloadManager.downloads.collectAsStateWithLifecycle()
    var confirms by rememberSaveable { mutableStateOf(false) }
    PlexAccountState(account, vm, hasWatchlist = watchlist != null) { confirms = true }
    if (confirms) {
        val impact = vm.impact(watchlist)
        val hasUnfinished = impact.serverIds.any { hasUnfinishedDownloads(downloads, it) }
        AlertDialog(
            onDismissRequest = { confirms = false },
            title = { Text("Sign out of Plex?") },
            text = { Text(plexSignOutText(impact, hasUnfinished)) },
            confirmButton = {
                TextButton(onClick = {
                    confirms = false
                    vm.signOut((watchlist as? PlexSetting.Connected)?.username)
                }) { Text("Sign Out of Plex", color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { confirms = false }) { Text("Cancel") } },
        )
    }
}

/** The Plex row: hidden when the server has no Watchlist (404). */
@Composable
fun PlexSettingSection(
    /** Only Jellyfin has a Watchlist to ask about. */
    hasWatchlist: Boolean,
    sectionHeader: @Composable (String) -> Unit,
) {
    val vm: PlexSettingViewModel = viewModel()
    val read by vm.setting.collectAsStateWithLifecycle()
    val setting = read.takeIf { hasWatchlist }
    val message by vm.message.collectAsStateWithLifecycle()
    var connecting by rememberSaveable { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }
    LifecycleResumeEffect(vm, hasWatchlist) {
        if (hasWatchlist) vm.refresh()
        onPauseOrDispose {}
    }
    val accounts: PlexAccountViewModel = viewModel()
    val account by accounts.account.collectAsStateWithLifecycle()
    account?.let {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            sectionHeader("PLEX")
            PlexAccountRow(it, accounts, setting)
        }
    }
    val current = setting ?: return

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (account == null) sectionHeader("PLEX")
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (account == null) "Plex" else "Watchlist on Plex", style = MaterialTheme.typography.bodyLarge)
            Text(
                when (current) {
                    PlexSetting.Loading -> "Checking…"
                    PlexSetting.NotConnected -> "Not connected"
                    is PlexSetting.Connected ->
                        if (current.needsReconnect) {
                            "Connected as ${current.username} · stopped syncing"
                        } else {
                            "Connected as ${current.username}"
                        }
                    PlexSetting.Unknown -> "Couldn't check right now"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Keeps your Watchlist in sync with your Plex watchlist.",
                style = MaterialTheme.typography.bodySmall,
                color = SashimiTextSecondary,
            )
            message?.let { Text(it.asString(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (current) {
                    PlexSetting.Loading -> Unit
                    PlexSetting.NotConnected, PlexSetting.Unknown ->
                        OutlinedButton(onClick = { connecting = true }) { Text("Connect Plex") }
                    is PlexSetting.Connected -> {
                        if (current.needsReconnect) OutlinedButton(onClick = { connecting = true }) { Text("Reconnect Plex") }
                        TextButton(onClick = { confirmDisconnect = true }) { Text("Disconnect") }
                    }
                }
            }
        }
    }

    if (connecting) {
        // The same flow as the Watchlist card; the linker's change signal refreshes this row.
        ConnectPlexDialog(onDismiss = { connecting = false }, onLinked = { connecting = false })
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect Plex?") },
            text = { Text("Your Watchlist stays as it is. Changes stop syncing with Plex.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    vm.disconnect()
                }) { Text("Disconnect") }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text("Cancel") } },
        )
    }
}

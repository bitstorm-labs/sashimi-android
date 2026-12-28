package dev.bitstorm.sashimi.ui.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.EpisodeDownloadPlanner
import dev.bitstorm.sashimi.core.downloads.key
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.episodeLetters
import kotlinx.coroutines.launch

private enum class MenuPage { MAIN, NEXT_COUNT, KEEP_NEXT }

/**
 * An episode's download button (#181). Opens a menu instead of downloading
 * at once:
 *
 *     S2 E3 · Shooter Ready
 *     ↓ This episode            (or the existing Remove / Cancel / Retry)
 *     ↓ This and the next…      (pick N)
 *     ─────────────
 *     ↓ Unwatched in Season 2
 *     ↓ Unwatched in series
 *     ⟳ Keep next N downloaded  (pick N)
 *
 * then the usual quality picker. Which episodes each entry queues is decided
 * by [EpisodeDownloadPlanner] in :core. Offline, the bulk entries can't load
 * the series, so the plain [DownloadButton] is used instead.
 */
@Composable
fun EpisodeDownloadMenu(
    episode: BaseItemDto,
    serverId: String?,
    client: MediaServerClient,
    modifier: Modifier = Modifier,
) {
    val manager = ServiceLocator.downloadManager
    val downloads by manager.downloads.collectAsStateWithLifecycle()
    val key = DownloadKey.of(serverId, episode.id)
    val row = downloads.firstOrNull { it.key == key }
    val seriesId = episode.seriesId

    val scope = rememberCoroutineScope()
    val flow = rememberBulkDownloadFlow(serverId)
    val notificationGate = rememberNotificationPermissionGate()
    var open by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(MenuPage.MAIN) }
    var loading by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }

    val loadFailed = stringResource(R.string.detail_episodes_load_retry)

    fun close() {
        open = false
        page = MenuPage.MAIN
    }

    /** Loads the whole series once per choice, then stages what [select] picks. */
    fun fromSeries(select: (List<BaseItemDto>, List<DownloadedItemEntity>) -> List<BaseItemDto>) {
        close()
        val id = seriesId ?: return
        scope.launch {
            loading = true
            val all = runCatchingCancellable { client.getEpisodes(id) }.getOrNull()
            loading = false
            if (all == null) {
                flow.failed(loadFailed)
            } else {
                flow.stage(select(all, manager.downloads.value), chosen = select(all, emptyList()))
            }
        }
    }

    Box(modifier) {
        if (loading) {
            Box(Modifier.size(40.dp), Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        } else {
            FilledTonalIconButton(onClick = { open = true }) { DownloadButtonIcon(row) }
        }

        DropdownMenu(expanded = open, onDismissRequest = ::close) {
            when (page) {
                MenuPage.MAIN -> {
                    DropdownMenuItem(
                        text = { Text(EpisodeDownloadPlanner.menuTitle(episode, episodeLetters()), fontWeight = FontWeight.SemiBold) },
                        onClick = {},
                        enabled = false,
                    )
                    when (row?.downloadStatus) {
                        null ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.downloads_this_episode)) },
                                leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                                onClick = {
                                    close()
                                    showQualityDialog = true
                                },
                            )
                        DownloadStatus.COMPLETED ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.downloads_remove_download)) },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                onClick = {
                                    close()
                                    showRemoveConfirm = true
                                },
                            )
                        DownloadStatus.FAILED ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.downloads_retry_download_menu)) },
                                leadingIcon = { Icon(Icons.Filled.Refresh, contentDescription = null) },
                                onClick = {
                                    close()
                                    notificationGate { manager.retry(key) }
                                },
                            )
                        else ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.downloads_cancel_download)) },
                                leadingIcon = { Icon(Icons.Filled.Close, contentDescription = null) },
                                onClick = {
                                    close()
                                    manager.cancel(key)
                                },
                            )
                    }
                    if (seriesId != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.downloads_this_and_next)) },
                            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                            onClick = { page = MenuPage.NEXT_COUNT },
                        )
                        HorizontalDivider()
                        episode.parentIndexNumber?.let { season ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (season == 0) {
                                            stringResource(R.string.downloads_unwatched_in_specials)
                                        } else {
                                            stringResource(R.string.downloads_unwatched_in_season, season)
                                        },
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                                onClick = {
                                    fromSeries { all, here -> EpisodeDownloadPlanner.unwatchedInSeason(episode, all, here, serverId) }
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.downloads_unwatched_in_series)) },
                            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                            onClick = {
                                fromSeries { all, here -> EpisodeDownloadPlanner.unwatchedInSeries(all, here, serverId) }
                            },
                        )
                        if (client.capabilities.keepNextEpisodes) {
                            val keeping =
                                dev.bitstorm.sashimi.ui.downloads
                                    .keepNextCount(flow, seriesId)
                            DropdownMenuItem(
                                text = { Text(keepNextTitle(keeping).asString()) },
                                leadingIcon = { Icon(Icons.Filled.Autorenew, contentDescription = null) },
                                onClick = { page = MenuPage.KEEP_NEXT },
                            )
                        }
                    }
                }
                MenuPage.NEXT_COUNT -> {
                    BackItem(stringResource(R.string.downloads_this_and_next)) { page = MenuPage.MAIN }
                    EpisodeDownloadPlanner.NEXT_COUNTS.forEach { n ->
                        DropdownMenuItem(
                            text = { Text(nextEpisodesTitle(n).asString()) },
                            onClick = {
                                fromSeries { all, here -> EpisodeDownloadPlanner.thisAndNext(episode, all, n, here, serverId) }
                            },
                        )
                    }
                }
                MenuPage.KEEP_NEXT -> {
                    BackItem(stringResource(R.string.downloads_keep_next)) { page = MenuPage.MAIN }
                    if (seriesId != null) {
                        KeepNextEpisodesMenuItems(flow, seriesId, proxyItem = episode, onChosen = ::close)
                    }
                }
            }
        }
    }

    BulkDownloadDialogs(flow, serverId, client)

    if (showQualityDialog) {
        QualityDialog(
            item = episode,
            client = client,
            asksSubtitle = true,
            onDismiss = { showQualityDialog = false },
            onPick = { quality ->
                showQualityDialog = false
                notificationGate { manager.enqueueDownload(episode, quality, serverId) }
            },
        )
    }
    if (showRemoveConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            title = { Text(stringResource(R.string.downloads_remove_title)) },
            text = { Text(stringResource(R.string.downloads_remove_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showRemoveConfirm = false
                    manager.delete(key)
                }) { Text(stringResource(R.string.common_remove), color = Color.Red) }
            },
            dismissButton = { TextButton(onClick = { showRemoveConfirm = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun BackItem(
    title: String,
    onBack: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(title, fontWeight = FontWeight.SemiBold) },
        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back)) },
        onClick = onBack,
    )
    HorizontalDivider()
}

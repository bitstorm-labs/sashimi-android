package dev.bitstorm.sashimi.ui.downloads

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadQuality
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadSubtitleChoices
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.downloads.key
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.MediaStream
import dev.bitstorm.sashimi.core.playback.languageName
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.theme.SashimiSuccess
import kotlinx.coroutines.launch

/**
 * Per-item download control, ported from the Swift `DownloadButton` state
 * machine: idle → quality dialog → queued/preparing/downloading% → completed
 * (tap to remove) / failed (tap to retry). The Original tier is fail-closed —
 * hidden unless the item's media source can direct-play on this device.
 */
@Composable
fun DownloadButton(
    item: BaseItemDto,
    /** The saved server [item] is on; the download fetches from it. */
    serverId: String?,
    /** That server's client, for the Original-quality probe. */
    client: MediaServerClient,
    modifier: Modifier = Modifier,
) {
    val manager = ServiceLocator.downloadManager
    val downloads by manager.downloads.collectAsStateWithLifecycle()
    // Keyed by server + item: the same item id downloaded from another server
    // is a different download (#86).
    val key = DownloadKey.of(serverId, item.id)
    val row = downloads.firstOrNull { it.key == key }

    var showQualityDialog by remember { mutableStateOf(false) }
    var showRemoveConfirm by remember { mutableStateOf(false) }
    var showCancelConfirm by remember { mutableStateOf(false) }
    val notificationGate = rememberNotificationPermissionGate()

    FilledTonalIconButton(onClick = {
        when (row?.downloadStatus) {
            null -> showQualityDialog = true
            // Asks first: the progress icon reads as a status, and one tap on it
            // used to throw away everything downloaded so far.
            DownloadStatus.QUEUED, DownloadStatus.PREPARING, DownloadStatus.DOWNLOADING -> showCancelConfirm = true
            DownloadStatus.COMPLETED -> showRemoveConfirm = true
            DownloadStatus.FAILED -> notificationGate { manager.retry(key) }
        }
    }, modifier = modifier) {
        DownloadButtonIcon(row)
    }

    if (showQualityDialog) {
        QualityDialog(
            item = item,
            client = client,
            asksSubtitle = true,
            onDismiss = { showQualityDialog = false },
            onPick = { quality ->
                showQualityDialog = false
                notificationGate { manager.enqueueDownload(item, quality, serverId) }
            },
        )
    }

    if (showCancelConfirm) {
        AlertDialog(
            onDismissRequest = { showCancelConfirm = false },
            title = { Text(stringResource(R.string.downloads_cancel_title)) },
            text = { Text(stringResource(R.string.downloads_cancel_text)) },
            confirmButton = {
                TextButton(onClick = {
                    showCancelConfirm = false
                    manager.cancel(key)
                }) { Text(stringResource(R.string.downloads_cancel_download), color = Color.Red) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCancelConfirm = false },
                ) { Text(stringResource(R.string.downloads_keep_downloading)) }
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
internal fun DownloadButtonIcon(row: DownloadedItemEntity?) {
    when (row?.downloadStatus) {
        // Not-downloaded: neutral tint (inherits the tonal button's content
        // color). Purple/accent is reserved for the COMPLETED state so the
        // accent actually signals "downloaded", not "downloadable".
        null ->
            Icon(Icons.Filled.Download, contentDescription = stringResource(R.string.downloads_download))
        DownloadStatus.QUEUED ->
            Icon(Icons.Filled.HourglassEmpty, contentDescription = stringResource(R.string.downloads_queued), tint = Color.Gray)
        DownloadStatus.PREPARING ->
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        DownloadStatus.DOWNLOADING -> {
            val p = row.progress
            if (p < 0) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                CircularProgressIndicator(
                    progress = { p.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                )
            }
        }
        DownloadStatus.COMPLETED ->
            Icon(Icons.Filled.CheckCircle, contentDescription = stringResource(R.string.downloads_downloaded), tint = SashimiSuccess)
        DownloadStatus.FAILED ->
            Icon(Icons.Filled.ErrorOutline, contentDescription = stringResource(R.string.downloads_retry_download), tint = Color.Red)
    }
}

/**
 * Quality confirmation dialog. Resolves the Original gate on open; Original is
 * only offered when it plays offline on this device (fail-closed on any error).
 */
@Composable
fun QualityDialog(
    item: BaseItemDto,
    /** The item's own server (not necessarily the active one). */
    client: MediaServerClient,
    /** For one title: which subtitle goes along, where the server can only put one in. A season takes what each has. */
    asksSubtitle: Boolean = false,
    onDismiss: () -> Unit,
    onPick: (DownloadQuality) -> Unit,
) {
    val manager = ServiceLocator.downloadManager
    val scope = rememberCoroutineScope()
    var originalAllowed by remember(item.id) { mutableStateOf<Boolean?>(null) }
    var subtitleChoices by remember(item.id) { mutableStateOf<DownloadSubtitleChoices?>(null) }
    var qualityAwaitingSubtitle by remember(item.id) { mutableStateOf<DownloadQuality?>(null) }

    LaunchedEffect(item.id) {
        if (asksSubtitle) subtitleChoices = manager.subtitlesToChoose(client, item.id)
        originalAllowed = manager.offersOriginal(client, item.id)
    }

    val waiting = qualityAwaitingSubtitle
    val choices = subtitleChoices
    if (waiting != null && choices != null) {
        DownloadSubtitleDialog(choices.subtitles, onDismiss) { subtitle ->
            scope.launch {
                // Refused (somebody else's server may not let them), the video comes without.
                subtitle?.index?.let { client.storeTrackPicks(choices.mediaSourceId, audioStreamIndex = null, subtitleStreamIndex = it) }
                onPick(waiting)
            }
        }
        return
    }

    val qualities =
        DownloadQuality.entries.filter { it != DownloadQuality.ORIGINAL || originalAllowed == true }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.downloads_quality_title)) },
        text = {
            if (originalAllowed == null) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                Column {
                    qualities.forEach { q ->
                        TextButton(onClick = {
                            if (subtitleChoices?.isAskedFor(q) == true) qualityAwaitingSubtitle = q else onPick(q)
                        }) {
                            Text(stringResource(R.string.downloads_quality_line, stringResource(q.nameRes), stringResource(q.detailRes)))
                        }
                    }
                    if (originalAllowed == false) {
                        Text(
                            stringResource(R.string.downloads_quality_original_unavailable),
                            color = Color.Gray,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Null for none. */
@Composable
internal fun DownloadSubtitleDialog(
    subtitles: List<MediaStream>,
    onDismiss: () -> Unit,
    onPick: (MediaStream?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.downloads_subtitles_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.downloads_subtitles_text))
                subtitles.forEach { subtitle ->
                    SubtitleChoice(
                        subtitle.displayTitle ?: subtitle.title ?: languageName(subtitle.language)
                            ?: stringResource(R.string.downloads_subtitle_unnamed),
                    ) { onPick(subtitle) }
                }
                SubtitleChoice(stringResource(R.string.downloads_no_subtitles)) { onPick(null) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** As wide as the dialog, or a short name would be centred in its button and start further in than the others. */
@Composable
private fun SubtitleChoice(
    name: String,
    onClick: () -> Unit,
) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(name, modifier = Modifier.fillMaxWidth())
    }
}

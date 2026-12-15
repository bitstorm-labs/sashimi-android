package dev.bitstorm.sashimi.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.core.detail.ItemContextAction
import dev.bitstorm.sashimi.core.detail.ItemContextActions
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadQuality
import dev.bitstorm.sashimi.core.downloads.key
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.util.runCatchingCancellable
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.downloads.QualityDialog
import dev.bitstorm.sashimi.ui.downloads.rememberNotificationPermissionGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Opens the player for an item id on the active server, as the detail page's
 * Play does (resuming unless `fromBeginning`). Provided by the app shell; null
 * where no player is reachable, and the menu then has no Play.
 */
val LocalItemPlayer = staticCompositionLocalOf<((itemId: String, fromBeginning: Boolean) -> Unit)?> { null }

/**
 * Wraps [content] with a tap (navigate) + long-press (context menu) affordance.
 * The entries come from [ItemContextActions.available] (port of the Swift
 * `ItemContextMenu`, #261): Play | watched, reset progress, favorite |
 * Download | admin Refresh Metadata. Server calls are fire-and-forget; [onAction]
 * lets the host refresh so the change becomes visible (Swift relied on the next
 * natural reload). [onRemoveFromContinueWatching] adds "Remove from Continue
 * Watching" at the top (only Continue Watching cards pass it).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContextMenuBox(
    item: BaseItemDto,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onAction: () -> Unit = {},
    onRemoveFromContinueWatching: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    // ServiceLocator.appScope, NOT rememberCoroutineScope(): this box is used
    // inside LazyVerticalGrid and LazyRow items, so a composable-tied scope dies
    // the moment the item leaves the viewport or the screen is popped. The
    // in-flight POST was then cancelled and runCatching swallowed the resulting
    // CancellationException, so "Mark as Watched" silently did nothing --
    // long-press, tap, press Back, and the item was never marked.
    val scope = ServiceLocator.appScope
    val client = ServiceLocator.client
    val player = LocalItemPlayer.current

    Box(
        modifier =
            modifier.combinedClickable(
                onClick = onClick,
                onLongClick = { expanded = true },
            ),
    ) {
        content()
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            // Collected only while the menu is open, not once per poster.
            val online by ServiceLocator.networkMonitor.isOnline.collectAsStateWithLifecycle()
            val isAdmin by ServiceLocator.adminGate.isAdmin.collectAsStateWithLifecycle()
            val serverId by ServiceLocator.session.activeServerId.collectAsStateWithLifecycle()
            val downloads by ServiceLocator.downloadManager.downloads.collectAsStateWithLifecycle()
            val downloadKey = DownloadKey.of(serverId, item.id)
            val hasDownload = downloads.any { it.key == downloadKey }
            val actions =
                ItemContextActions
                    .available(item, online, isAdmin, hasDownload)
                    .filter { it != ItemContextAction.PLAY || player != null }

            if (onRemoveFromContinueWatching != null) {
                DropdownMenuItem(
                    text = { Text("Remove from Continue Watching") },
                    leadingIcon = { Icon(Icons.Filled.RemoveCircleOutline, contentDescription = null) },
                    onClick = {
                        expanded = false
                        onRemoveFromContinueWatching()
                    },
                )
                HorizontalDivider()
            }
            actions.forEachIndexed { index, action ->
                if (index > 0 && actions[index - 1].group != action.group) HorizontalDivider()
                val (label, icon) = action.labelAndIcon()
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { Icon(icon, contentDescription = null) },
                    onClick = {
                        expanded = false
                        when (action) {
                            ItemContextAction.PLAY ->
                                scope.launch(Dispatchers.Main) {
                                    ItemContextActions.playTarget(client, item)?.let { player?.invoke(it.itemId, it.fromBeginning) }
                                }
                            ItemContextAction.DOWNLOAD -> downloading = true
                            else -> scope.launch { runServerAction(action, item, onAction) }
                        }
                    },
                )
            }
        }
        if (downloading) {
            ContextMenuDownload(item = item, onDone = { downloading = false })
        }
    }
}

private fun ItemContextAction.labelAndIcon(): Pair<String, ImageVector> =
    when (this) {
        ItemContextAction.PLAY -> "Play" to Icons.Filled.PlayArrow
        ItemContextAction.MARK_WATCHED -> "Mark as Watched" to Icons.Filled.Visibility
        ItemContextAction.MARK_UNWATCHED -> "Mark as Unwatched" to Icons.Filled.VisibilityOff
        ItemContextAction.RESET_PROGRESS -> "Reset Progress" to Icons.Filled.Replay
        ItemContextAction.ADD_FAVORITE -> "Add to Favorites" to Icons.Filled.FavoriteBorder
        ItemContextAction.REMOVE_FAVORITE -> "Remove from Favorites" to Icons.Filled.Favorite
        ItemContextAction.DOWNLOAD -> "Download" to Icons.Filled.Download
        ItemContextAction.REFRESH_METADATA -> "Refresh Metadata" to Icons.Filled.Refresh
    }

/** The fire-and-forget server entries; [onAction] runs afterwards either way. */
private suspend fun runServerAction(
    action: ItemContextAction,
    item: BaseItemDto,
    onAction: () -> Unit,
) {
    val client = ServiceLocator.client
    runCatchingCancellable {
        when (action) {
            ItemContextAction.MARK_WATCHED -> client.markPlayed(item.id)
            ItemContextAction.MARK_UNWATCHED -> client.markUnplayed(item.id)
            ItemContextAction.RESET_PROGRESS -> ItemContextActions.resetProgress(client, item)
            ItemContextAction.ADD_FAVORITE -> client.markFavorite(item.id)
            ItemContextAction.REMOVE_FAVORITE -> client.removeFavorite(item.id)
            ItemContextAction.REFRESH_METADATA -> {
                ItemContextActions.refreshMetadata(client, item)
                // The server refreshes in the background; give it a moment
                // before the host reloads, as the detail page does.
                delay(2000)
            }
            ItemContextAction.PLAY, ItemContextAction.DOWNLOAD -> Unit
        }
    }
    onAction()
}

/**
 * Download from the menu: the detail page's quality dialog (with its Original
 * probe), then the same [dev.bitstorm.sashimi.core.downloads.DownloadManager]
 * enqueue on the active server. Stays composed until the notification
 * permission answer comes back, so the enqueue is not lost.
 */
@Composable
private fun ContextMenuDownload(
    item: BaseItemDto,
    onDone: () -> Unit,
) {
    var picked by remember { mutableStateOf<DownloadQuality?>(null) }
    val notificationGate = rememberNotificationPermissionGate()
    if (picked == null) {
        QualityDialog(
            item = item,
            client = ServiceLocator.client,
            onDismiss = onDone,
            onPick = { quality ->
                picked = quality
                notificationGate {
                    ServiceLocator.downloadManager.enqueueDownload(
                        item,
                        quality,
                        ServiceLocator.session.activeServerId.value,
                    )
                    onDone()
                }
            },
        )
    }
}

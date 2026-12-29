package dev.bitstorm.sashimi.ui.components

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Image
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.detail.ItemContextAction
import dev.bitstorm.sashimi.core.detail.ItemContextActions
import dev.bitstorm.sashimi.core.downloads.DownloadKey
import dev.bitstorm.sashimi.core.downloads.DownloadQuality
import dev.bitstorm.sashimi.core.downloads.key
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.downloads.QualityDialog
import dev.bitstorm.sashimi.ui.downloads.rememberNotificationPermissionGate
import dev.bitstorm.sashimi.ui.util.UiText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Opens the player for an item id on the active server, as the detail page's
 * Play does (resuming unless `fromBeginning`). Provided by the app shell; null
 * where no player is reachable, and the menu then has no Play.
 */
val LocalItemPlayer = staticCompositionLocalOf<((itemId: String, fromBeginning: Boolean) -> Unit)?> { null }

/** Open an administrator's pages for a title on the active server. */
class ItemEditors(
    val metadata: (BaseItemDto) -> Unit,
    val artwork: (BaseItemDto) -> Unit,
    val channel: (ChannelTitle) -> Unit,
)

/** Null where there are no such pages, as on a TV. */
val LocalItemEditors = staticCompositionLocalOf<ItemEditors?> { null }

/**
 * Wraps [content] with a tap (navigate) + long-press (context menu) affordance.
 * The entries come from [ItemContextActions.available] (port of the Swift
 * `ItemContextMenu`, #261): Play | watched, reset progress, favorite |
 * Download | admin Refresh Metadata. A server call that fails says so in a
 * toast (the menu's host may be gone by then, so not a snackbar); [onAction]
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
    // the moment the item leaves the viewport or the screen is popped, and would
    // cancel an in-flight POST ("Mark as Watched" silently doing nothing).
    // Play is the exception: it goes with the page, see [launchWhileOpen].
    val scope = ServiceLocator.appScope
    val page = LocalLifecycleOwner.current
    val player = LocalItemPlayer.current
    val editors = LocalItemEditors.current
    val appContext = LocalContext.current.applicationContext
    val say: (UiText) -> Unit = { Toast.makeText(appContext, it.resolve(appContext.resources), Toast.LENGTH_LONG).show() }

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
                    .available(item, online, isAdmin, hasDownload, hasEditor = editors != null, ServiceLocator.client.capabilities)
                    .filter { it != ItemContextAction.PLAY || player != null }

            if (onRemoveFromContinueWatching != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.detail_menu_remove_continue_watching)) },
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
                val (labelRes, icon) = action.labelAndIcon()
                DropdownMenuItem(
                    text = { Text(stringResource(labelRes)) },
                    leadingIcon = { Icon(icon, contentDescription = null) },
                    onClick = {
                        expanded = false
                        when (action) {
                            ItemContextAction.PLAY ->
                                page.launchWhileOpen {
                                    ItemContextActions
                                        .playTarget(ServiceLocator.client, item) { say(it.words) }
                                        ?.let { player?.invoke(it.itemId, it.fromBeginning) }
                                }
                            ItemContextAction.DOWNLOAD -> downloading = true
                            ItemContextAction.EDIT_METADATA -> {
                                page.onReturn(onAction)
                                editors?.metadata?.invoke(item)
                            }
                            ItemContextAction.EDIT_ARTWORK -> {
                                page.onReturn(onAction)
                                editors?.artwork?.invoke(item)
                            }
                            else ->
                                scope.launch {
                                    runServerAction(action, item, onAction, say)
                                }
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

/**
 * For work that opens something: given up as soon as this page is no longer the one in
 * front, so the player can't come up over whatever the person has gone on to. A card
 * scrolled out of view doesn't end it.
 */
internal fun LifecycleOwner.launchWhileOpen(work: suspend () -> Unit) {
    val states = lifecycle.currentStateFlow
    lifecycleScope.launch {
        val working = launch { work() }
        val watching =
            launch {
                // It may still be sliding in.
                states.first { it == Lifecycle.State.RESUMED }
                states.first { it != Lifecycle.State.RESUMED }
                working.cancel()
            }
        working.join()
        watching.cancel()
    }
}

/** Once this page is in front again after another one, which opens now. */
internal fun LifecycleOwner.onReturn(work: () -> Unit) {
    val states = lifecycle.currentStateFlow
    lifecycleScope.launch {
        states.first { it != Lifecycle.State.RESUMED }
        states.first { it == Lifecycle.State.RESUMED }
        work()
    }
}

/** The label as a string resource. */
internal fun ItemContextAction.labelAndIcon(): Pair<Int, ImageVector> =
    when (this) {
        ItemContextAction.PLAY -> R.string.common_play to Icons.Filled.PlayArrow
        ItemContextAction.MARK_WATCHED -> R.string.detail_menu_mark_watched to Icons.Filled.Visibility
        ItemContextAction.MARK_UNWATCHED -> R.string.detail_menu_mark_unwatched to Icons.Filled.VisibilityOff
        ItemContextAction.RESET_PROGRESS -> R.string.detail_menu_reset_progress to Icons.Filled.Replay
        ItemContextAction.ADD_FAVORITE -> R.string.detail_add_to_favorites to Icons.Filled.FavoriteBorder
        ItemContextAction.REMOVE_FAVORITE -> R.string.detail_remove_from_favorites to Icons.Filled.Favorite
        ItemContextAction.DOWNLOAD -> R.string.detail_menu_download to Icons.Filled.Download
        ItemContextAction.EDIT_METADATA -> R.string.detail_edit_metadata to Icons.Filled.Edit
        ItemContextAction.EDIT_ARTWORK -> R.string.detail_edit_artwork to Icons.Filled.Image
        ItemContextAction.REFRESH_METADATA -> R.string.detail_refresh_metadata to Icons.Filled.Refresh
    }

/** The server entries; a failure is shown, and [onAction] runs afterwards either way. */
internal suspend fun runServerAction(
    action: ItemContextAction,
    item: BaseItemDto,
    onAction: () -> Unit,
    say: (UiText) -> Unit,
) {
    val failure = ItemContextActions.perform(ServiceLocator.client, action, item)
    if (failure != null) {
        withContext(Dispatchers.Main) { say(failure.words) }
    } else if (action == ItemContextAction.REFRESH_METADATA) {
        delay(ItemContextActions.METADATA_REFRESH_WAIT_MS)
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
            asksSubtitle = true,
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

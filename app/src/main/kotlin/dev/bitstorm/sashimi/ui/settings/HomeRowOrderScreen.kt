package dev.bitstorm.sashimi.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.channels.rememberHasChannels
import dev.bitstorm.sashimi.ui.home.displayName
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.asString
import kotlin.math.roundToInt

internal val RowHeight = 56.dp

/** The gap the column puts between rows. */
internal val RowGap = 8.dp

/**
 * One row's step when dragging: its height plus the gap below it. Using the height
 * alone made the dragged row jump by the gap on every swap and flip back and forth
 * near the threshold.
 */
internal val RowPitch = RowHeight + RowGap

/**
 * Home & Side Menu (#187): long-press-drag to reorder (the order drives both
 * Home and the side menu), and two independent toggles per row: shown on Home,
 * and shown in the side menu. Libraries, Requests, Lists, the Dashboard, the
 * Watchlist, Search and Downloads are side-menu destinations (the menu-only
 * ones show "—" for Home); Home and Settings are pinned and not listed;
 * other rows show "—" for the side menu. The Watchlist's switch also decides
 * the phone tab bar, as Lists' does. A library hidden from both says it is only reachable from
 * Search. Built on a plain scrollable [Column] with fixed-height rows so the
 * drag arithmetic is simple and reliable for the handful of rows involved.
 */
@Composable
fun HomeRowOrderScreen(
    settings: HomeRowSettings,
    modifier: Modifier = Modifier,
) {
    val allRows by settings.rows.collectAsStateWithLifecycle()
    val seerr by ServiceLocator.seerr.state.collectAsStateWithLifecycle()
    val isAdmin by ServiceLocator.adminGate.isAdmin.collectAsStateWithLifecycle()
    val showLists by ServiceLocator.appSettings.showLists.collectAsStateWithLifecycle()
    // Requests is listed only while Seerr is connected or expired, the Dashboard
    // only for administrators: the same rule as their side-menu entries. The
    // channels only where the server has some.
    val hasChannels = rememberHasChannels()
    val capabilities by ServiceLocator.session.capabilities.collectAsStateWithLifecycle()
    val downloads by ServiceLocator.downloadManager.downloads.collectAsStateWithLifecycle()
    val rows =
        allRows.filter { SideMenu.isOffered(it.kind, capabilities, hasDownloads = downloads.isNotEmpty()) }.filter {
            when (it.kind) {
                HomeRowConfig.Kind.REQUESTS -> seerr.showsRequestsEntry
                HomeRowConfig.Kind.DASHBOARD -> isAdmin
                HomeRowConfig.Kind.CHANNELS -> hasChannels
                else -> true
            }
        }
    val rowsState = rememberUpdatedState(rows)
    val rowPitchPx = with(LocalDensity.current) { RowPitch.toPx() }

    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(RowGap),
    ) {
        Text(stringResource(R.string.settings_home_and_side_menu), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(R.string.settings_row_order_intro),
            style = MaterialTheme.typography.bodySmall,
            color = SashimiTextTertiary,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        // Same padding and spacing as the rows below, so the headers sit over their toggles.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("", modifier = Modifier.weight(1f))
            ColumnHeader(stringResource(R.string.settings_column_home))
            ColumnHeader(stringResource(R.string.settings_column_side_menu))
            Spacer(Modifier.width(DragHandleWidth))
        }

        rows.forEach { row ->
            // Keyed by id: a drag moves the row, and without the key its slot (and the
            // pointerInput below) would pass to the next row, ending the drag after one step.
            key(row.id) {
                val isDragging = draggingId == row.id
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(RowHeight)
                            .zIndex(if (isDragging) 1f else 0f)
                            .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                            .clip(RoundedCornerShape(8.dp))
                            .background(SashimiCard)
                            .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            // A library row is about the library in both places now ("Movies").
                            (row.libraryName.takeIf { row.isSideMenuDestination } ?: row.displayName.asString()),
                            color = SashimiTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (row.isOnlyReachableFromSearch) {
                            Text(
                                stringResource(R.string.home_menu_only_search),
                                style = MaterialTheme.typography.bodySmall,
                                color = SashimiTextTertiary,
                                maxLines = 1,
                            )
                        }
                    }
                    if (row.isMenuOnly) {
                        Box(Modifier.width(ToggleColumnWidth), Alignment.Center) { Text("\u2014", color = SashimiTextTertiary) }
                    } else {
                        ToggleCell(
                            on = row.isEnabled,
                            description = stringResource(R.string.settings_on_home, row.displayName.asString()),
                            onToggle = { settings.toggleRow(row.id) },
                        )
                    }
                    if (row.kind == HomeRowConfig.Kind.LISTS) {
                        // Lists keeps its own switch: it also decides the phone tab bar.
                        ToggleCell(
                            on = showLists,
                            description = stringResource(R.string.settings_lists_in_side_menu),
                            onToggle = { ServiceLocator.appSettings.setShowLists(!showLists) },
                        )
                    } else if (row.isSideMenuDestination) {
                        ToggleCell(
                            on = row.showInSideMenu,
                            description = stringResource(R.string.settings_in_side_menu, row.displayName.asString()),
                            onToggle = { settings.toggleSideMenu(row.id) },
                        )
                    } else {
                        Box(Modifier.width(ToggleColumnWidth), Alignment.Center) {
                            Text("\u2014", color = SashimiTextTertiary)
                        }
                    }
                    Icon(
                        Icons.Filled.DragHandle,
                        contentDescription = stringResource(R.string.settings_reorder),
                        tint = SashimiTextTertiary,
                        modifier =
                            Modifier.size(24.dp).pointerInput(row.id) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingId = row.id
                                        dragOffset = 0f
                                    },
                                    onDragEnd = {
                                        draggingId = null
                                        dragOffset = 0f
                                    },
                                    onDragCancel = {
                                        draggingId = null
                                        dragOffset = 0f
                                    },
                                    onDrag = { change, delta ->
                                        change.consume()
                                        dragOffset += delta.y
                                        val current = rowsState.value.indexOfFirst { it.id == draggingId }
                                        if (current < 0) return@detectDragGesturesAfterLongPress
                                        val shift = (dragOffset / rowPitchPx).roundToInt()
                                        val target = current + shift
                                        if (shift != 0 && target in rowsState.value.indices) {
                                            // By id: rows that don't apply now are not on screen.
                                            settings.moveRow(fromId = rowsState.value[current].id, toId = rowsState.value[target].id)
                                            dragOffset -= shift * rowPitchPx
                                        }
                                    },
                                )
                            },
                    )
                }
            }
        }
        Text(
            stringResource(R.string.home_menu_always_shown),
            style = MaterialTheme.typography.bodySmall,
            color = SashimiTextTertiary,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

private val ToggleColumnWidth = 72.dp
private val DragHandleWidth = 24.dp

@Composable
private fun ColumnHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = SashimiTextTertiary,
        textAlign = TextAlign.Center,
        modifier = Modifier.width(ToggleColumnWidth),
    )
}

@Composable
private fun ToggleCell(
    on: Boolean,
    description: String,
    onToggle: () -> Unit,
) {
    Box(
        Modifier
            .width(ToggleColumnWidth)
            .height(RowHeight)
            .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics { contentDescription = description },
        Alignment.Center,
    ) {
        Icon(
            if (on) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
            contentDescription = null,
            tint = if (on) SashimiAccent else SashimiTextTertiary,
            modifier = Modifier.size(24.dp),
        )
    }
}

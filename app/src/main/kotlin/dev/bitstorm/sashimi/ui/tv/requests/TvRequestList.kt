package dev.bitstorm.sashimi.ui.tv.requests

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.core.seerr.SeerrRequestAction
import dev.bitstorm.sashimi.core.seerr.SeerrRequestFilter
import dev.bitstorm.sashimi.core.seerr.SeerrRequestRow
import dev.bitstorm.sashimi.core.seerr.SeerrRequestScope
import dev.bitstorm.sashimi.core.seerr.SeerrStatusLabel
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvProgressBar
import dev.bitstorm.sashimi.ui.tv.detail.CouldNotLoad
import dev.bitstorm.sashimi.ui.tv.focus.TvBringIntoViewSpec
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvSidePanel
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight

/** Red enough to say what it does, light enough to read on a panel. */
private val DestructiveColor = Color(0xFFFF7B72)

/** Filters above, one request to a line below. OK on one opens what can be done with it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvRequestList(
    state: TvRequestsState,
    actions: TvRequestsActions,
    over: TvOverRequests,
    focusRequester: FocusRequester,
) {
    val list = state.list
    val rows = list.rows
    val error = list.errorMessage.takeIf { rows.isEmpty() }
    var lastId by rememberSaveable { mutableIntStateOf(0) }
    var lastIndex by rememberSaveable { mutableIntStateOf(0) }
    // Saved with the page: Back from a title is to the request it was opened from.
    var isInRows by rememberSaveable { mutableStateOf(false) }
    var hasFocus by remember { mutableStateOf(false) }
    val filters = remember { FocusRequester() }
    val target = remember { FocusRequester() }
    val ids = rows.map { it.id }
    val targetIndex = ids.indexOf(lastId).takeIf { it >= 0 } ?: lastIndex.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
    val hasBody = rows.isNotEmpty() || error != null
    val inUse = if (isInRows && hasBody) target else filters

    // An approved or deleted request can leave the list, and a filter brings others: the focus stays near.
    val lostItsRow = remember(ids, error) { hasFocus && isInRows && lastId !in ids }
    LaunchedEffect(ids, error) { if (lostItsRow) inUse.requestFocusWhenPlaced() }

    CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties { onEnter = { inUse.requestFocus() } }
                .focusGroup(),
            rememberLazyListState(),
            contentPadding = PaddingValues(start = PageStart, end = TvMargins.Side, top = 19.dp, bottom = TvMargins.Vertical),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            item(key = "filters") {
                Column(Modifier.onFocusChanged { if (it.hasFocus) isInRows = false }) {
                    Filters(state, actions, filters)
                    list.count?.let {
                        Text(it.summary, Modifier.padding(top = 10.dp, bottom = 5.dp), color = SashimiTextTertiary, fontSize = 12.5.sp)
                    }
                }
            }
            when {
                rows.isNotEmpty() ->
                    itemsIndexed(rows, key = { _, row -> row.id }) { index, row ->
                        LaunchedEffect(row.id) { actions.onRequestShown(row) }
                        RequestLine(
                            row,
                            state.showsRequester,
                            isOpen = over.requestId == row.id,
                            onClick = { over.opened = row },
                            (if (index == targetIndex) Modifier.focusRequester(target) else Modifier).onFocusChanged {
                                if (it.isFocused) {
                                    lastId = row.id
                                    lastIndex = index
                                    isInRows = true
                                }
                            },
                        )
                    }
                error != null ->
                    item(key = "error") {
                        Box(
                            Modifier.fillMaxWidth().padding(top = 90.dp).onFocusChanged { if (it.hasFocus) isInRows = true },
                            Alignment.Center,
                        ) { CouldNotLoad(error, actions.onRetry, focusRequester = target) }
                    }
                else ->
                    item(key = "empty") {
                        Box(Modifier.fillMaxWidth().padding(top = 90.dp), Alignment.Center) {
                            if (list.hasLoaded && !list.isLoading) {
                                Text("No requests here.", color = SashimiTextSecondary, fontSize = 15.sp)
                            } else {
                                CircularProgressIndicator(color = SashimiAccent)
                            }
                        }
                    }
            }
        }
    }
}

/** What is open over the page: a request's choices, or the question about one of them. */
@Stable
internal class TvOverRequests {
    var opened by mutableStateOf<SeerrRequestRow?>(null)
    var asking by mutableStateOf<Pair<SeerrRequestAction, SeerrRequestRow>?>(null)

    val requestId: Int? get() = (opened ?: asking?.second)?.id
}

/** [onClosed] moves the focus back to the list. */
@Composable
internal fun TvRequestPanels(
    over: TvOverRequests,
    state: TvRequestsState,
    actions: TvRequestsActions,
    onClosed: () -> Unit,
) {
    fun close() {
        over.opened = null
        over.asking = null
        onClosed()
    }
    // As it is now, not as it was when it was opened.
    over.opened?.let { open -> state.list.rows.firstOrNull { it.id == open.id } ?: open }?.let { row ->
        RequestPanel(
            row,
            state.showsRequester,
            actions.actionsFor(row),
            isBusy = row.id in state.list.busy,
            onDismiss = ::close,
            onOpen = {
                over.opened = null
                actions.onOpen(row.target)
            },
            onAction = { action ->
                if (action.isDestructive) {
                    over.opened = null
                    over.asking = action to row
                } else {
                    actions.onPerform(action, row)
                    close()
                }
            },
        )
    }
    over.asking?.let { (action, row) ->
        TvDialog(
            "${action.title}?",
            "${row.displayTitle}, requested by ${row.requesterName}.",
            dismissLabel = "Keep",
            onDismiss = ::close,
            confirmLabel = action.title,
            onConfirm = {
                actions.onPerform(action, row)
                close()
            },
        )
    }
}

@Composable
private fun Filters(
    state: TvRequestsState,
    actions: TvRequestsActions,
    focusRequester: FocusRequester,
) = Row(
    Modifier.focusProperties { onEnter = { focusRequester.requestFocus() } }.focusGroup(),
    Arrangement.spacedBy(7.dp),
) {
    SeerrRequestFilter.entries.forEach { filter ->
        TvPill(
            filter.title,
            isSelected = filter == state.filter,
            onClick = { if (filter != state.filter) actions.onFilter(filter) },
            if (filter == state.filter) Modifier.focusRequester(focusRequester) else Modifier,
        )
    }
    state.scope?.let { scope ->
        Spacer(Modifier.width(10.dp))
        val other = if (scope == SeerrRequestScope.EVERYONE) SeerrRequestScope.MINE else SeerrRequestScope.EVERYONE
        TvPill(
            scope.title,
            isSelected = scope == SeerrRequestScope.EVERYONE,
            onClick = { actions.onScope(other) },
            Modifier.semantics { contentDescription = "Requests from: ${scope.title}" },
            icon = if (scope == SeerrRequestScope.EVERYONE) Icons.Filled.Group else Icons.Filled.Person,
        )
    }
}

@Composable
private fun RequestLine(
    row: SeerrRequestRow,
    showsRequester: Boolean,
    /** Its panel is open: it stays highlighted though the panel has the focus. */
    isOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .tvRowHighlight(interaction.isHighlighted() || isOpen)
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .fillMaxWidth()
            .padding(7.dp),
        Arrangement.spacedBy(13.dp),
        Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp, 57.dp).clip(RoundedCornerShape(4.dp))) { TvSeerrPoster(row.posterPath) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Text(
                row.title,
                fontSize = 15.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("${row.kindLabel} · ${row.requestedLabel()}", color = SashimiTextSecondary, fontSize = 12.5.sp, lineHeight = 15.sp)
            val progress = row.progress
            if (showsRequester || progress != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (showsRequester) {
                        Icon(Icons.Filled.Person, contentDescription = null, Modifier.size(13.dp), tint = SashimiTextSecondary)
                        Text(row.requesterName, color = SashimiTextSecondary, fontSize = 12.5.sp, lineHeight = 15.sp, maxLines = 1)
                        Spacer(Modifier.width(6.dp))
                    }
                    if (progress != null) TvProgressBar(progress.toFloat(), Modifier.width(130.dp))
                }
            }
        }
        Statuses(row)
    }
}

/** Where the request stands, then the title when that says more. */
@Composable
private fun Statuses(row: SeerrRequestRow) =
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOfNotNull<SeerrStatusLabel>(row.requestStatus, row.mediaStatus).forEach { TvStatusTag(it) }
    }

@Composable
private fun RequestPanel(
    row: SeerrRequestRow,
    showsRequester: Boolean,
    choices: List<SeerrRequestAction>,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onAction: (SeerrRequestAction) -> Unit,
) = TvSidePanel(onDismiss) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    Row(Modifier.padding(top = TvMargins.Vertical, bottom = 20.dp), Arrangement.spacedBy(13.dp)) {
        Box(Modifier.size(75.dp, 112.dp).clip(RoundedCornerShape(5.dp))) { TvSeerrPoster(row.posterPath) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                row.title,
                fontSize = 19.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(row.kindLabel, color = SashimiTextSecondary, fontSize = 13.sp)
            val who = if (showsRequester) " by ${row.requesterName}" else ""
            Text(row.requestedLabel() + who, color = SashimiTextSecondary, fontSize = 13.sp, maxLines = 2)
            Statuses(row)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        PanelLine("Open", Icons.AutoMirrored.Filled.KeyboardArrowRight, Color.White, onOpen, Modifier.focusRequester(first))
        choices.forEach { action ->
            PanelLine(
                action.title,
                when (action) {
                    SeerrRequestAction.APPROVE -> Icons.Outlined.CheckCircle
                    SeerrRequestAction.DECLINE -> Icons.Filled.Close
                    SeerrRequestAction.CANCEL, SeerrRequestAction.DELETE -> Icons.Outlined.RemoveCircleOutline
                },
                if (action.isDestructive) DestructiveColor else Color.White,
                onClick = { if (!isBusy) onAction(action) },
            )
        }
    }
}

@Composable
private fun PanelLine(
    text: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .tvRowHighlight(interaction.isHighlighted())
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .fillMaxWidth()
            .heightIn(min = 38.dp)
            .padding(horizontal = 13.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(17.dp), tint = color)
        Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

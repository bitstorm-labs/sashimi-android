package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.AddToListTarget
import dev.bitstorm.sashimi.core.lists.AddToListUiState
import dev.bitstorm.sashimi.core.lists.SharedList
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.ui.lists.AddToListViewModel
import dev.bitstorm.sashimi.ui.lists.pickerMeta
import dev.bitstorm.sashimi.ui.lists.words
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvToast
import dev.bitstorm.sashimi.ui.tv.components.TvTryAgain
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvSidePanel
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.after
import dev.bitstorm.sashimi.ui.util.asString

/** Add to List for a title's page: the phone's view model, in a side panel. [onDone] closes it; the caller moves focus back. */
@Composable
internal fun TvAddToListPanel(
    target: AddToListTarget,
    onDone: () -> Unit,
) {
    val vm: AddToListViewModel = viewModel(key = "add-to-list-${target.key}", factory = AddToListViewModel.Factory(target))
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current.applicationContext
    LaunchedEffect(vm) { vm.load() }
    // Closed with Back meanwhile: the title page may have something else open by the time the server answers.
    var isOpen by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { isOpen = false } }
    val person = remember { TvToast.person }
    val done: (UiText, Boolean) -> Unit = { message, isFailure ->
        TvToast.show(context, message.resolve(context.resources), isFailure, person = person)
        if (isOpen) onDone()
    }
    TvAddToList(
        title = target.title,
        state = state,
        onDismiss = onDone,
        onRetry = vm::retry,
        onAddToWatchlist = { vm.addToWatchlist(done) },
        onAdd = { vm.add(it, done) },
        onCreate = { name, isPublic -> vm.createAndAdd(name, isPublic, done) },
    )
}

/** The Watchlist first, then your lists, then a new one. A list the title is on says so, and OK on it does nothing. */
@Composable
internal fun TvAddToList(
    title: String,
    state: AddToListUiState,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
    onAddToWatchlist: () -> Unit,
    onAdd: (SharedList) -> Unit,
    onCreate: (name: String, isPublic: Boolean) -> Unit,
) {
    var isNaming by rememberSaveable { mutableStateOf(false) }
    var startsOnNew by remember { mutableStateOf(false) }
    if (isNaming) {
        TvListNamePanel(stringResource(R.string.lists_new_list), stringResource(R.string.lists_create_and_add), onDismiss = {
            isNaming =
                false
        }, onDone = onCreate, isBusy = state.busy)
        return
    }
    val rows =
        buildList {
            state.watchlist?.let { row ->
                val note =
                    when {
                        row.alreadyOn -> stringResource(R.string.lists_already_on_this)
                        else ->
                            row.count?.let { stringResource(R.string.lists_private_count, it) }
                                ?: stringResource(R.string.lists_private)
                    }
                add(
                    Choice(
                        "watchlist",
                        stringResource(R.string.lists_watchlist),
                        note,
                        Icons.Filled.Bookmark,
                        row.alreadyOn,
                        onAddToWatchlist,
                    ),
                )
            }
            state.rows.forEach { row ->
                val note = if (row.alreadyOn) stringResource(R.string.lists_already_on_this) else pickerMeta(row.list)
                add(Choice(row.list.id, row.list.name, note, Icons.AutoMirrored.Filled.PlaylistPlay, row.alreadyOn) { onAdd(row.list) })
            }
            if (!state.isLoading && state.error == null && state.showsLists) {
                add(
                    Choice(NEW, stringResource(R.string.lists_new_ellipsis), null, Icons.Filled.Add, isOff = false) {
                        startsOnNew = true
                        isNaming = true
                    },
                )
            }
        }
    TvSidePanel(onDismiss) {
        val first = remember { FocusRequester() }
        val waiting = remember { FocusRequester() }
        // Something must have focus while the lists are on their way, or the remote would work the page behind.
        // The row in use can go: the Watchlist's does when the server turns out to have none, and all of
        // them do for a moment when the panel is opened again.
        var inUse by remember { mutableStateOf<String?>(null) }
        val failure = state.failure
        LaunchedEffect(rows.map { it.key }, failure == null) {
            if (rows.isEmpty()) {
                waiting.requestFocusWhenPlaced()
            } else if (rows.none { it.key == inUse }) {
                first.requestFocusWhenPlaced()
            }
        }
        Text(
            stringResource(R.string.lists_add_to_title, title),
            Modifier.announced().padding(top = 27.dp, bottom = 9.dp),
            fontSize = 19.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(top = 5.dp, bottom = TvMargins.Vertical),
            Arrangement.spacedBy(6.dp),
        ) {
            val start = if (startsOnNew) rows.lastIndex else 0
            rows.forEachIndexed { index, row ->
                key(row.key) {
                    ChoiceRow(
                        row,
                        isBusy = state.busy,
                        (if (index == start) Modifier.focusRequester(first) else Modifier)
                            .onFocusChanged {
                                if (it.isFocused) {
                                    inUse = row.key
                                } else if (inUse == row.key) {
                                    inUse = null
                                }
                            },
                    )
                }
            }
            val error = state.error?.words?.asString()
            when {
                failure != null -> {
                    val isUnreachable = failure == ServerFailure.UNREACHABLE
                    val why =
                        if (isUnreachable) {
                            stringResource(R.string.lists_picker_unreachable)
                        } else {
                            failure.after(R.string.lists_picker_load_failed).asString()
                        }
                    Text(
                        why,
                        Modifier.announced(),
                        color = SashimiTextSecondary,
                        fontSize = 13.sp,
                    )
                    Row(Modifier.padding(top = 13.dp), Arrangement.spacedBy(14.dp)) {
                        TvTryAgain(state.isLoading, onRetry, Modifier.focusRequester(waiting), TvButtonStyle.Submit)
                        TvButton(stringResource(R.string.common_cancel), onDismiss, style = TvButtonStyle.Submit)
                    }
                }
                error != null -> Text(error, Modifier.announced().padding(top = 8.dp), color = SashimiTextSecondary, fontSize = 14.sp)
                state.isLoading ->
                    Box(Modifier.fillMaxWidth().height(80.dp), Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(26.dp), color = SashimiAccent)
                    }
            }
            if (state.busy) {
                Text(
                    stringResource(R.string.common_saving),
                    Modifier.padding(start = 13.dp, top = 8.dp),
                    color = SashimiTextSecondary,
                    fontSize = 14.sp,
                )
            }
            if (rows.isEmpty() && failure == null) {
                TvButton(stringResource(R.string.common_cancel), onDismiss, Modifier.focusRequester(waiting), style = TvButtonStyle.Submit)
            }
        }
    }
}

private const val NEW = "new list"

private class Choice(
    val key: String,
    val label: String,
    val note: String?,
    val icon: ImageVector,
    val isOff: Boolean,
    val onClick: () -> Unit,
)

@Composable
private fun ChoiceRow(
    row: Choice,
    isBusy: Boolean,
    modifier: Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    val color = if (row.isOff) SashimiTextTertiary else SashimiTextPrimary
    Row(
        modifier
            .tvRowHighlight(interaction.isHighlighted())
            .tvClickable(interaction) { if (!row.isOff && !isBusy) row.onClick() }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (row.isOff) disabled()
            }.fillMaxWidth()
            .heightIn(min = 38.dp)
            .padding(horizontal = 13.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Icon(row.icon, contentDescription = null, Modifier.size(17.dp), tint = color)
        Text(
            row.label,
            Modifier.weight(1f),
            color = color,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (row.note != null) Text(row.note, color = SashimiTextTertiary, fontSize = 12.5.sp, maxLines = 1)
    }
}

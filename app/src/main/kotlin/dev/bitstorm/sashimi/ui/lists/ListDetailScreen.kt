package dev.bitstorm.sashimi.ui.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.ListItem
import dev.bitstorm.sashimi.core.lists.ListSpotlight
import dev.bitstorm.sashimi.core.lists.SharedList
import dev.bitstorm.sashimi.ui.components.BackTopBar
import dev.bitstorm.sashimi.ui.components.CannotLoad
import dev.bitstorm.sashimi.ui.components.PosterCard
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.util.ImageUrls
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

/** How the owner is editing the list's titles, if at all. */
private enum class EditMode { NONE, REORDER, REMOVE }

/**
 * One list. Everyone gets the name, creator, count ("3 new since you last
 * looked" for a subscriber), Subscribe and Shuffle, and the titles as a
 * poster grid with NEW marks. The owner also gets Edit List: Rename,
 * Make Public/Private, Reorder Titles, Remove a Title, Delete List.
 */
@Composable
fun ListDetailScreen(
    listId: String,
    isCompact: Boolean,
    onBack: () -> Unit,
    onOpenDetail: (String) -> Unit,
    onPlay: (String) -> Unit,
    vm: ListDetailViewModel = viewModel(key = "list-$listId", factory = ListDetailViewModel.Factory(listId)),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var editMode by remember { mutableStateOf(EditMode.NONE) }

    LifecycleResumeEffect(Unit) {
        vm.onScreenResumed()
        onPauseOrDispose {}
    }
    val context = LocalContext.current
    LaunchedEffect(vm) { vm.messages.collect { snackbar.showSnackbar(it.resolve(context.resources)) } }
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }

    Scaffold(
        topBar = { BackTopBar(title = "", onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val list = state.list
            when {
                list == null && state.isLoading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                state.gone -> Message(stringResource(R.string.lists_gone))
                list == null -> CannotLoad(state.error?.asString() ?: stringResource(R.string.lists_load_failed), vm::retry)
                editMode != EditMode.NONE ->
                    EditTitles(list, editMode, isCompact, vm, onDone = { editMode = EditMode.NONE })
                else ->
                    ListBody(list, state, isCompact, vm, onOpenDetail, onPlay, onEdit = { editMode = it })
            }
        }
    }
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) { Text(text, color = SashimiTextTertiary) }
}

@Composable
private fun ListBody(
    list: SharedList,
    state: ListDetailUiState,
    isCompact: Boolean,
    vm: ListDetailViewModel,
    onOpenDetail: (String) -> Unit,
    onPlay: (String) -> Unit,
    onEdit: (EditMode) -> Unit,
) {
    val selectedKey by vm.spotlight.selected.collectAsStateWithLifecycle()
    val loaded by vm.spotlight.loaded.collectAsStateWithLifecycle()
    val selectedCard = list.items.firstOrNull { it.display.id == selectedKey }
    // The full item once it arrives: a series card is only its first episode's outline.
    val spotlitItem = selectedCard?.let { loaded[it.item.id] ?: it.item }
    val imageWidth = rememberImageWidth(LocalConfiguration.current.screenWidthDp.dp)
    val titles = titleCount(list.count)
    SpotlightPage(
        isCompact = isCompact,
        overline = stringResource(R.string.lists_two_facts, list.name, titles),
        entries = list.items,
        key = { it.display.id },
        selectedKey = selectedKey,
        spotlight =
            spotlitItem?.let { item ->
                SpotlightContent(
                    info = ListSpotlight.info(item),
                    backdrop = ImageUrls.detailBackdrop(item, isYouTubeSeries = false, widthPx = imageWidth),
                    poster = ImageUrls.cardPoster(item, imageWidth),
                )
            },
        onSelect = { key -> vm.spotlight.select(key, key) },
        onOpen = { onOpenDetail(it.item.id) },
        emptyText = stringResource(if (list.isMine) R.string.lists_empty_own else R.string.lists_empty),
        actions = {
            spotlitItem?.let { item ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.play(item, onPlay) }) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.common_play), modifier = Modifier.padding(start = 4.dp))
                    }
                    FilledTonalButton(onClick = { onOpenDetail(item.id) }) {
                        Icon(Icons.Outlined.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.lists_details), modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        },
        listControls = { Header(list, state, vm, onOpenDetail, onEdit) },
    ) { card, width ->
        PosterCard(item = card.item, width = width, isNew = card.display.id in state.newIds)
    }
}

/** The list's own line and buttons, under the spotlight: who made it, Subscribe, Shuffle, Edit List. */
@Composable
private fun Header(
    list: SharedList,
    state: ListDetailUiState,
    vm: ListDetailViewModel,
    onOpenDetail: (String) -> Unit,
    onEdit: (EditMode) -> Unit,
) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!list.isMine && list.ownerName != null) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(Color(0xFF8A5A9E)), Alignment.Center) {
                    Text(
                        list.ownerName
                            .orEmpty()
                            .take(1)
                            .uppercase(),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    )
                }
            }
            val facts = listOfNotNull(listByline(list), countLine(list, state))
            Text(facts.joinToString(" · "), color = SashimiTextTertiary, fontSize = 13.sp)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.subscribed) {
                OutlinedButton(onClick = vm::toggleSubscribe) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.lists_subscribed), modifier = Modifier.padding(start = 4.dp))
                }
            } else {
                OutlinedButton(onClick = vm::toggleSubscribe) { Text(stringResource(R.string.lists_subscribe)) }
            }
            if (list.items.isNotEmpty()) {
                OutlinedButton(onClick = { vm.shuffleTarget()?.let(onOpenDetail) }) {
                    Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.common_shuffle), modifier = Modifier.padding(start = 4.dp))
                }
            }
            if (list.isMine) OwnerMenu(list, state.publicSaving, vm, onEdit)
        }
    }
}

@Composable
internal fun countLine(
    list: SharedList,
    state: ListDetailUiState,
): String? =
    when {
        state.subscribed && state.newIds.isNotEmpty() ->
            pluralStringResource(R.plurals.lists_new_since, state.newIds.size, state.newIds.size)
        list.isMine ->
            if (state.publicSaving) {
                stringResource(R.string.common_saving)
            } else if (list.isPublic) {
                stringResource(R.string.lists_public_explained)
            } else {
                stringResource(R.string.lists_private_explained)
            }
        else -> null
    }

@Composable
private fun OwnerMenu(
    list: SharedList,
    publicSaving: Boolean,
    vm: ListDetailViewModel,
    onEdit: (EditMode) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.lists_edit_list), modifier = Modifier.padding(start = 4.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.lists_rename)) }, onClick = {
                open = false
                renaming = true
            })
            DropdownMenuItem(text = {
                Text(stringResource(if (list.isPublic) R.string.lists_make_private else R.string.lists_make_public))
            }, enabled = !publicSaving, onClick = {
                open = false
                vm.setPublic(!list.isPublic)
            })
            if (list.items.size > 1) {
                DropdownMenuItem(text = { Text(stringResource(R.string.lists_reorder_titles)) }, onClick = {
                    open = false
                    onEdit(EditMode.REORDER)
                })
            }
            if (list.items.isNotEmpty()) {
                DropdownMenuItem(text = { Text(stringResource(R.string.lists_remove_a_title)) }, onClick = {
                    open = false
                    onEdit(EditMode.REMOVE)
                })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.lists_delete_list), color = Color(0xFFFF6B6B)) }, onClick = {
                open = false
                confirmDelete = true
            })
        }
    }
    if (renaming) {
        RenameDialog(list.name, onDismiss = { renaming = false }) {
            renaming = false
            vm.rename(it)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.lists_delete_question, list.name)) },
            text = { Text(stringResource(R.string.lists_delete_explained)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.delete()
                }) { Text(stringResource(R.string.common_delete), color = Color(0xFFFF6B6B)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

/** Reorder (up/down) or Remove (trash) as plain rows: works by touch and by D-pad alike. */
@Composable
private fun EditTitles(
    list: SharedList,
    mode: EditMode,
    isCompact: Boolean,
    vm: ListDetailViewModel,
    onDone: () -> Unit,
) {
    val sidePadding = if (isCompact) 16.dp else 48.dp
    androidx.compose.foundation.lazy.LazyColumn(
        contentPadding = PaddingValues(horizontal = sidePadding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (mode ==
                        EditMode.REORDER
                    ) {
                        stringResource(R.string.lists_reorder_titles)
                    } else {
                        stringResource(R.string.lists_remove_a_title)
                    },
                    color = SashimiTextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = onDone) { Text(stringResource(R.string.common_done)) }
            }
        }
        itemsIndexed(list.items, key = { _, card -> card.display.id }) { index, card ->
            EditRow(card, index, list.items.size, mode, vm)
        }
    }
}

@Composable
private fun EditRow(
    card: ListItem,
    index: Int,
    size: Int,
    mode: EditMode,
    vm: ListDetailViewModel,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SashimiCard)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = ImageUrls.cardPoster(card.item, rememberImageWidth(40.dp)),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(4.dp)),
        )
        Text(
            card.item.seriesName?.takeIf { !card.display.isSeries } ?: card.item.name,
            color = SashimiTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (mode == EditMode.REORDER) {
            IconButton(enabled = index > 0, onClick = { vm.move(card, -1) }) {
                Icon(Icons.Filled.ArrowUpward, contentDescription = stringResource(R.string.lists_move_up))
            }
            IconButton(enabled = index < size - 1, onClick = { vm.move(card, +1) }) {
                Icon(Icons.Filled.ArrowDownward, contentDescription = stringResource(R.string.lists_move_down))
            }
        } else {
            IconButton(onClick = { vm.remove(card) }) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.common_remove), tint = SashimiAccent)
            }
        }
    }
}

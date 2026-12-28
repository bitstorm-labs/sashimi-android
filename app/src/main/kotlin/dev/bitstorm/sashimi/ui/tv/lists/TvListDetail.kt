package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.ListItem
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.ui.lists.ListDetailUiState
import dev.bitstorm.sashimi.ui.lists.ListDetailViewModel
import dev.bitstorm.sashimi.ui.lists.countLine
import dev.bitstorm.sashimi.ui.lists.itemSpotlight
import dev.bitstorm.sashimi.ui.lists.listByline
import dev.bitstorm.sashimi.ui.lists.titleCount
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.tv.components.TvCannotLoad
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.tv.components.TvPage
import dev.bitstorm.sashimi.ui.tv.components.TvPosterCard
import dev.bitstorm.sashimi.ui.tv.components.rememberTvItemMenu
import dev.bitstorm.sashimi.ui.tv.detail.MORE_KEY
import dev.bitstorm.sashimi.ui.tv.detail.PLAY_KEY
import dev.bitstorm.sashimi.ui.tv.detail.TvDetailButton
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.rememberImageWidth

/** One list on a TV: the phone's view model, with a layout for a remote. */
@Composable
fun TvListDetailScreen(
    listId: String,
    onBack: () -> Unit,
    onOpenDetail: (itemId: String) -> Unit,
    onPlay: (itemId: String, fromBeginning: Boolean) -> Unit,
) {
    val vm: ListDetailViewModel = viewModel(key = "list-$listId", factory = ListDetailViewModel.Factory(listId))
    val state by vm.state.collectAsStateWithLifecycle()
    val selected by vm.spotlight.selected.collectAsStateWithLifecycle()
    val loaded by vm.spotlight.loaded.collectAsStateWithLifecycle()
    val itemMenu = rememberTvItemMenu(onPlay = onPlay, onChanged = vm::onItemChanged)
    TvToasts(vm.messages)
    LifecycleResumeEffect(vm) {
        vm.onScreenResumed()
        onPauseOrDispose {}
    }
    LaunchedEffect(state.deleted) { if (state.deleted) onBack() }
    TvListDetail(
        state = state,
        spotlit = TvSpotlit(selected, loaded),
        actions =
            TvListActions(
                onSelect = { vm.spotlight.select(it.display.id, it.display.id, afterMillis = STAYED_MILLIS) },
                onOpen = onOpenDetail,
                onPlay = { item -> vm.play(item) { onPlay(it, false) } },
                onShuffle = { vm.shuffleTarget()?.let(onOpenDetail) },
                onToggleSubscribe = vm::toggleSubscribe,
                onRename = vm::rename,
                onSetPublic = vm::setPublic,
                onMove = vm::move,
                onRemove = vm::remove,
                onDelete = vm::delete,
                onBack = onBack,
                onRetry = vm::retry,
                itemRows = { itemMenu(it, null) },
            ),
    )
}

/** What the page can do, so it can be tested without a server. */
internal class TvListActions(
    val onSelect: (ListItem) -> Unit = {},
    val onOpen: (itemId: String) -> Unit = {},
    val onPlay: (BaseItemDto) -> Unit = {},
    val onShuffle: () -> Unit = {},
    val onToggleSubscribe: () -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onSetPublic: (Boolean) -> Unit = {},
    val onMove: (ListItem, by: Int) -> Unit = { _, _ -> },
    val onRemove: (ListItem) -> Unit = {},
    val onDelete: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val itemRows: (BaseItemDto) -> List<TvMenuRow> = { emptyList() },
)

/** The whole screen is the list's: no side menu beside it. */
private val ListStart = 70.dp

@Composable
internal fun TvListDetail(
    state: ListDetailUiState,
    spotlit: TvSpotlit,
    actions: TvListActions,
) = Box(Modifier.fillMaxSize().background(SashimiBackground)) {
    val list = state.list
    if (list == null) {
        val middle = Modifier.align(Alignment.Center)
        val failure = if (state.gone) ServerFailure.GONE else state.failure
        if (failure == null) {
            CircularProgressIndicator(middle, color = SashimiAccent)
        } else {
            // Which of the two, the server doesn't say.
            TvCannotLoad(failure, TvPage.LIST, state.isLoading, actions.onRetry, actions.onBack, R.string.lists_deleted_or_unshared)
        }
        return@Box
    }
    var isRenaming by rememberSaveable { mutableStateOf(false) }
    var asksToDelete by remember { mutableStateOf(false) }
    val selected = list.items.firstOrNull { it.display.id == spotlit.key }
    // The full item once it arrives: a series card is only its first episode's outline.
    val item = selected?.let { spotlit.items[it.item.id] ?: it.item }
    val images = LocalImageUrls.current
    val imageWidth = rememberImageWidth(LocalConfiguration.current.screenWidthDp.dp)

    // Resolved by plain functions: the menus' rows are built at the press.
    val resources = LocalContext.current.resources

    /** A series card stands for its first episode and doesn't know what was watched; the series itself does, once looked at. */
    fun current(card: ListItem): BaseItemDto =
        if (card.item.userData != null) card.item else card.item.copy(userData = spotlit.items[card.item.id]?.userData)

    /** What the owner can do with one title. */
    fun ownerRows(card: ListItem): List<TvMenuRow> {
        if (!list.isMine) return emptyList()
        val place = list.items.indexOfFirst { it.display.id == card.display.id }
        return listOfNotNull(
            TvMenuRow(
                resources.getString(R.string.lists_move_earlier),
                Icons.AutoMirrored.Filled.ArrowBack,
            ) { actions.onMove(card, -1) }.takeIf {
                place >
                    0
            },
            TvMenuRow(
                resources.getString(R.string.lists_move_later),
                Icons.AutoMirrored.Filled.ArrowForward,
            ) { actions.onMove(card, 1) }.takeIf {
                place <
                    list.items.lastIndex
            },
            TvMenuRow(resources.getString(R.string.lists_remove_from_list), Icons.Filled.RemoveCircleOutline) { actions.onRemove(card) },
        )
    }

    fun listRows(): List<TvMenuRow> =
        listOfNotNull(
            TvMenuRow(resources.getString(R.string.lists_rename), Icons.Filled.Edit) { isRenaming = true },
            TvMenuRow(
                resources.getString(if (list.isPublic) R.string.lists_make_private else R.string.lists_make_public),
                if (list.isPublic) Icons.Filled.Lock else Icons.Filled.Public,
            ) { actions.onSetPublic(!list.isPublic) }.takeUnless { state.publicSaving },
            TvMenuRow(resources.getString(R.string.lists_delete_list), Icons.Filled.Delete, startsGroup = true) { asksToDelete = true },
        )
    TvSpotlight(
        overline = stringResource(R.string.lists_two_facts, list.name, titleCount(list.count)),
        note = listOfNotNull(listByline(list), countLine(list, state)).joinToString(" · "),
        entries = list.items,
        key = { it.display.id },
        title = ::cardName,
        selectedKey = spotlit.key,
        spotlight = item?.let { itemSpotlight(it, images, imageWidth) },
        emptyText = stringResource(if (list.isMine) R.string.lists_empty_own else R.string.lists_empty),
        buttons =
            listOfNotNull(
                item?.let { TvDetailButton(PLAY_KEY, stringResource(R.string.common_play), Icons.Filled.PlayArrow) { actions.onPlay(it) } },
                item?.let {
                    TvDetailButton(
                        "DETAILS",
                        stringResource(R.string.lists_details),
                        Icons.Outlined.Info,
                    ) { actions.onOpen(it.id) }
                },
                TvDetailButton(
                    "SHUFFLE",
                    stringResource(R.string.common_shuffle),
                    Icons.Filled.Shuffle,
                    onClick = actions.onShuffle,
                ).takeIf {
                    list.items.isNotEmpty()
                },
                if (state.subscribed) {
                    TvDetailButton(
                        "SUBSCRIBE",
                        stringResource(R.string.lists_subscribed),
                        Icons.Filled.Check,
                        isOn = true,
                        onClick = actions.onToggleSubscribe,
                    )
                } else {
                    TvDetailButton(
                        "SUBSCRIBE",
                        stringResource(R.string.lists_subscribe),
                        Icons.Filled.Add,
                        onClick = actions.onToggleSubscribe,
                    )
                },
                TvDetailButton(MORE_KEY, stringResource(R.string.lists_edit_list), Icons.Filled.Edit) {}.takeIf { list.isMine },
            ),
        actions =
            TvSpotlightActions(
                onSelect = actions.onSelect,
                onOpen = { actions.onOpen(it.item.id) },
                moreRows = ::listRows,
                menuRows = { card ->
                    val own = ownerRows(card)
                    val rest = actions.itemRows(current(card))
                    own + rest.mapIndexed { index, row -> if (index == 0 && own.isNotEmpty()) row.copy(startsGroup = true) else row }
                },
            ),
        isCovered = isRenaming || asksToDelete,
        menuTitle = list.name,
        start = ListStart,
    ) { card, isHeld, onClick, onLongClick, modifier ->
        TvPosterCard(TvCardItem(current(card), isNew = card.display.id in state.newIds), onClick, modifier, onLongClick, isHeld)
    }
    if (isRenaming) {
        TvListNamePanel(
            title = stringResource(R.string.lists_rename_list),
            confirmLabel = stringResource(R.string.lists_rename),
            onDismiss = { isRenaming = false },
            onDone = { name, _ ->
                isRenaming = false
                actions.onRename(name)
            },
            current = list.name,
            asksWhoSees = false,
        )
    }
    if (asksToDelete) {
        TvDialog(
            title = stringResource(R.string.lists_delete_question, list.name),
            text = stringResource(R.string.lists_delete_explained),
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = { asksToDelete = false },
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                asksToDelete = false
                actions.onDelete()
            },
        )
    }
}

private fun cardName(card: ListItem): String = card.item.seriesName?.takeIf { !card.display.isSeries } ?: card.item.name

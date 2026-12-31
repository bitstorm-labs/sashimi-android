package dev.bitstorm.sashimi.ui.tv.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.detail.SeasonPage
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.PersonInfo
import dev.bitstorm.sashimi.core.person.CastOrdering
import dev.bitstorm.sashimi.ui.detail.DetailUiState
import dev.bitstorm.sashimi.ui.detail.confirmRes
import dev.bitstorm.sashimi.ui.detail.explanation
import dev.bitstorm.sashimi.ui.detail.questionRes
import dev.bitstorm.sashimi.ui.detail.seasonTitle
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvCannotLoad
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.tv.components.TvCardMenu
import dev.bitstorm.sashimi.ui.tv.components.TvPage
import dev.bitstorm.sashimi.ui.tv.components.TvPosterCard
import dev.bitstorm.sashimi.ui.tv.components.playKey
import dev.bitstorm.sashimi.ui.tv.focus.TvBringIntoViewSpec
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.TvNoBringIntoView
import dev.bitstorm.sashimi.ui.tv.focus.TvRow
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.util.asString

/** What a title page can do, so it can be tested without a server. */
class TvDetailActions(
    val onPlay: (fromBeginning: Boolean) -> Unit = {},
    val onPlayItem: (BaseItemDto) -> Unit = {},
    val onTrailer: () -> Unit = {},
    val onShuffle: () -> Unit = {},
    val onToggleWatched: () -> Unit = {},
    val onSetSeasonPlayed: (seasonId: String, played: Boolean) -> Unit = { _, _ -> },
    val onSelectSeason: (seasonId: String) -> Unit = {},
    val onOpen: (itemId: String) -> Unit = {},
    val onOpenPerson: (PersonInfo) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onDelete: () -> Unit = {},
    /** More: everything but File Info and Delete, which ask on the page itself. */
    val moreRows: (BaseItemDto, TvDetailPrompts) -> List<TvMenuRow> = { _, _ -> emptyList() },
    /** A held card's menu. */
    val cardRows: (BaseItemDto) -> List<TvMenuRow> = { emptyList() },
    /** Add to List, over the page until it is done. Null where the title can't go on one. */
    val addToList: (@Composable (item: BaseItemDto, onDone: () -> Unit) -> Unit)? = null,
    /** Add to Channel, over the page as well. The More menu only has it for who may do that. */
    val addToChannel: @Composable (item: BaseItemDto, onDone: () -> Unit) -> Unit = { _, _ -> },
)

/** What the More menu can ask the page to show. */
class TvDetailPrompts(
    val onFileInfo: () -> Unit,
    val onDelete: () -> Unit,
    val onAddToChannel: () -> Unit = {},
)

/** The page's rows, top to bottom. */
internal enum class TvDetailSection { BUTTONS, SEASONS, EPISODES, CAST, SIMILAR }

/** Over the page, one at a time. */
private sealed interface Overlay {
    class Card(
        val item: BaseItemDto,
        val near: Rect,
    ) : Overlay

    class More(
        val near: Rect,
    ) : Overlay

    data object FileInfo : Overlay

    data object Delete : Overlay

    data object MarkSeason : Overlay

    data object AddToList : Overlay

    data object AddToChannel : Overlay
}

private val PageStart = 70.dp
private val PagePadding = PaddingValues(start = PageStart, end = TvMargins.Side)

/** A row below the first screenful has its title here when it is in use. */
private val RowInUseTop = 190.dp

/**
 * A movie, series, season or episode. [backdrop] draws behind, and stays put
 * while the page moves over it. Focus starts on Play; coming back from
 * something opened here, on what opened it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvDetail(
    state: DetailUiState,
    isYouTube: Boolean,
    settings: TvDetailSettings,
    actions: TvDetailActions,
    backdrop: @Composable () -> Unit = {},
) {
    // Read so that the buttons are in the language of the moment.
    LocalConfiguration.current
    val resources = LocalContext.current.resources
    val item = state.item
    if (item == null) {
        Box(Modifier.fillMaxSize().background(SashimiBackground), Alignment.Center) {
            val failure = state.failure
            if (failure == null) {
                CircularProgressIndicator(color = SashimiAccent)
            } else {
                TvCannotLoad(failure, TvPage.TITLE, state.isLoading, actions.onRetry, actions.onBack)
            }
        }
        return
    }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    var inUse by rememberSaveable { mutableStateOf(TvDetailSection.BUTTONS) }
    var hasFocus by remember { mutableStateOf(false) }
    var hadFocus by remember { mutableStateOf(false) }
    val buttons = remember { FocusRequester() }
    val row = remember { FocusRequester() }
    val sections = sections(state, item)
    val target = if (inUse in sections) inUse else TvDetailSection.BUTTONS
    val page = if (target == TvDetailSection.BUTTONS) buttons else row

    TvFirstFocus(page)
    // What had focus went away: a row that is no longer there, or Try Again once pressed.
    LaunchedEffect(hasFocus, overlay == null) {
        if (hasFocus) hadFocus = true
        if (!hasFocus && hadFocus && overlay == null && !page.requestFocusWhenPlaced()) buttons.requestFocus()
    }

    val scroll = rememberScrollState()
    val tops = remember { mutableStateMapOf<TvDetailSection, Int>() }
    ScrollToRow(scroll, target, tops[target])

    fun openMenu(
        card: BaseItemDto,
        near: Rect,
    ) {
        // Another server's cards have none.
        if (actions.cardRows(card).isNotEmpty()) overlay = Overlay.Card(card, near)
    }
    val close: () -> Unit = {
        overlay = null
        page.requestFocus()
    }
    Box(Modifier.fillMaxSize().background(SashimiBackground)) {
        backdrop()
        CompositionLocalProvider(LocalBringIntoViewSpec provides TvNoBringIntoView) {
            Column(
                Modifier
                    .fillMaxSize()
                    .onFocusChanged { hasFocus = it.hasFocus }
                    .verticalScroll(
                        scroll,
                    ).padding(bottom = TvMargins.Vertical),
            ) {
                val top = if (item.type == ItemType.SEASON) 60.dp else 33.dp
                TvDetailHeader(state, item, isYouTube, settings, Modifier.padding(start = PageStart, top = top))
                CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
                    sections.forEach { section ->
                        key(section) {
                            val own = remember { FocusRequester() }
                            val requester =
                                when (section) {
                                    TvDetailSection.BUTTONS -> buttons
                                    target -> row
                                    else -> own
                                }
                            Column(
                                Modifier
                                    .onPlaced { tops[section] = it.positionInParent().y.toInt() }
                                    .onFocusChanged { if (it.hasFocus) inUse = section },
                            ) {
                                when (section) {
                                    TvDetailSection.BUTTONS -> {
                                        val shown =
                                            tvDetailButtons(
                                                resources,
                                                state,
                                                item,
                                                actions,
                                                onMarkSeason = { overlay = Overlay.MarkSeason },
                                                onAddToList = actions.addToList?.let { { overlay = Overlay.AddToList } },
                                            )
                                        TvButtonRow(shown, requester) { near -> overlay = Overlay.More(near) }
                                    }
                                    TvDetailSection.SEASONS -> Seasons(state, requester, actions)
                                    TvDetailSection.EPISODES ->
                                        Episodes(state, item, isYouTube, requester, actions, ::openMenu)
                                    TvDetailSection.CAST -> Cast(item, requester, actions)
                                    TvDetailSection.SIMILAR ->
                                        Similar(state, requester, actions, ::openMenu)
                                }
                            }
                        }
                    }
                }
            }
        }
        overlay?.let { Prompt(it, state, item, actions, onShow = { next -> overlay = next }, onClose = close) }
    }
}

/** The rows this title has now. Cast and similar titles arrive after the rest. */
internal fun sections(
    state: DetailUiState,
    item: BaseItemDto,
): List<TvDetailSection> =
    buildList {
        add(TvDetailSection.BUTTONS)
        if (state.seasons.isNotEmpty() && item.type != ItemType.SEASON) add(TvDetailSection.SEASONS)
        val hasEpisodes = item.type == ItemType.SERIES || item.type == ItemType.SEASON || item.type == ItemType.EPISODE
        if (hasEpisodes && (state.episodes.isNotEmpty() || state.isLoadingEpisodes || state.contentError != null)) {
            add(TvDetailSection.EPISODES)
        }
        if (item.type != ItemType.SEASON && !item.people.isNullOrEmpty()) add(TvDetailSection.CAST)
        if (state.similar.isNotEmpty()) add(TvDetailSection.SIMILAR)
    }

/** The first screenful holds the buttons and seasons. Any other row moves up to the same place when it is in use. */
@Composable
private fun ScrollToRow(
    scroll: ScrollState,
    section: TvDetailSection,
    top: Int?,
) {
    val rowTop = with(LocalDensity.current) { RowInUseTop.roundToPx() }
    val to = if (section <= TvDetailSection.SEASONS || top == null) 0 else (top - rowTop).coerceAtLeast(0)
    LaunchedEffect(to) { scroll.animateScrollTo(to) }
}

@Composable
internal fun TvButtonRow(
    buttons: List<TvDetailButton>,
    focusRequester: FocusRequester,
    contentPadding: PaddingValues = PagePadding,
    onMore: (Rect) -> Unit = {},
) = TvRow(
    items = buttons,
    key = { it.key },
    modifier = Modifier.padding(top = 15.dp),
    focusRequester = focusRequester,
    contentPadding = contentPadding,
    spacing = 14.dp,
) { button, modifier ->
    val place = remember { arrayOf(Rect.Zero) }
    TvButton(
        text = button.label,
        onClick = if (button.key == MORE_KEY) ({ onMore(place[0]) }) else button.onClick,
        modifier =
            modifier
                .then(button.whenEmpty?.let { Modifier.focusRequester(it) } ?: Modifier)
                .onGloballyPositioned { place[0] = it.boundsInRoot() },
        icon = button.icon,
        style = if (button.key == PLAY_KEY) TvButtonStyle.Prominent else TvButtonStyle.Normal,
        iconTint =
            when {
                button.isOn -> SashimiAccent
                button.key == PLAY_KEY -> TvButtonStyle.Prominent.content
                else -> TvButtonStyle.Normal.content
            },
    )
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, Modifier.padding(start = PageStart, top = 13.dp), fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)

@Composable
private fun Seasons(
    state: DetailUiState,
    focusRequester: FocusRequester,
    actions: TvDetailActions,
) {
    SectionTitle(stringResource(R.string.detail_seasons_heading))
    TvRow(
        items = state.seasons,
        key = { it.id },
        modifier = Modifier.padding(top = 8.dp),
        focusRequester = focusRequester,
        contentPadding = PagePadding,
        spacing = 7.dp,
        startKey = state.selectedSeasonId,
    ) { season, modifier ->
        TvSeasonTab(
            name = seasonTitle(season).asString(),
            isSelected = season.id == state.selectedSeasonId,
            onClick = {
                // OK on the season already showing opens its own page.
                if (season.id == state.selectedSeasonId) actions.onOpen(season.id) else actions.onSelectSeason(season.id)
            },
            onLongClick = { actions.onOpen(season.id) },
            modifier = modifier,
        )
    }
}

@Composable
private fun Episodes(
    state: DetailUiState,
    item: BaseItemDto,
    isYouTube: Boolean,
    focusRequester: FocusRequester,
    actions: TvDetailActions,
    onMenu: (BaseItemDto, Rect) -> Unit,
) {
    SectionTitle(stringResource(if (state.isEpisode) R.string.detail_more_episodes_heading else R.string.detail_episodes_heading))
    // One height whatever it shows, so the rows below stay put while a season loads.
    Box(Modifier.padding(top = 9.dp).fillMaxWidth().height(110.dp)) {
        // While a season refreshes its list stays; another season's must not stand in for it.
        val isThisSeason = state.episodesSeasonId == state.selectedSeasonId
        val error = state.contentError
        when {
            state.episodes.isNotEmpty() && (!state.isLoadingEpisodes || isThisSeason) -> {
                val current =
                    if (item.type == ItemType.SEASON) SeasonPage.playTarget(state.episodes)?.episode?.id else state.currentEpisodeId
                key(state.selectedSeasonId) {
                    TvRow(
                        items = state.episodes,
                        key = { it.id },
                        focusRequester = focusRequester,
                        contentPadding = PagePadding,
                        spacing = 15.dp,
                        startKey = current,
                    ) { episode, modifier ->
                        val place = remember { arrayOf(Rect.Zero) }
                        TvEpisodeCard(
                            episode = episode,
                            isYouTube = isYouTube,
                            isCurrent = episode.id == current,
                            onClick = { actions.onOpen(episode.id) },
                            onLongClick = { onMenu(episode, place[0]) },
                            modifier =
                                modifier.onGloballyPositioned { place[0] = it.boundsInRoot() }.playKey {
                                    actions.onPlayItem(
                                        episode,
                                    )
                                },
                        )
                    }
                }
            }
            state.isLoadingEpisodes -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = SashimiAccent)
            error != null -> CouldNotLoad(error.asString(), actions.onRetry, Modifier.align(Alignment.Center), focusRequester)
        }
    }
}

@Composable
private fun Cast(
    item: BaseItemDto,
    focusRequester: FocusRequester,
    actions: TvDetailActions,
) {
    val people = remember(item.people) { CastOrdering.sortedForDisplay(item.people.orEmpty()) }
    SectionTitle(stringResource(if (people.any { !CastOrdering.isCast(it) }) R.string.detail_cast_and_crew else R.string.detail_cast))
    TvRow(
        // Someone who acted and directed is listed once for each.
        items = people.withIndex().toList(),
        key = { (index, person) -> "$index ${person.id}" },
        modifier = Modifier.padding(top = 11.dp),
        focusRequester = focusRequester,
        // The faces line up with the text above them; the names under them are wider.
        contentPadding = PaddingValues(start = 60.dp, end = TvMargins.Side),
        spacing = 12.dp,
    ) { (_, person), modifier -> TvPersonCard(person, onClick = { actions.onOpenPerson(person) }, modifier = modifier) }
}

@Composable
private fun Similar(
    state: DetailUiState,
    focusRequester: FocusRequester,
    actions: TvDetailActions,
    onMenu: (BaseItemDto, Rect) -> Unit,
) {
    SectionTitle(stringResource(R.string.detail_more_like_this))
    TvRow(
        items = state.similar,
        key = { it.id },
        modifier = Modifier.padding(top = 11.dp),
        focusRequester = focusRequester,
        contentPadding = PagePadding,
    ) { title, modifier ->
        val place = remember { arrayOf(Rect.Zero) }
        TvPosterCard(
            card = TvCardItem(title),
            onClick = { actions.onOpen(title.id) },
            modifier = modifier.onGloballyPositioned { place[0] = it.boundsInRoot() },
            onLongClick = { onMenu(title, place[0]) },
        )
    }
}

@Composable
private fun Prompt(
    overlay: Overlay,
    state: DetailUiState,
    item: BaseItemDto,
    actions: TvDetailActions,
    onShow: (Overlay) -> Unit,
    onClose: () -> Unit,
) = when (overlay) {
    is Overlay.Card -> TvCardMenu(overlay.item.name, actions.cardRows(overlay.item), overlay.near, onClose)
    is Overlay.More -> {
        val prompts = TvDetailPrompts({ onShow(Overlay.FileInfo) }, { onShow(Overlay.Delete) }, { onShow(Overlay.AddToChannel) })
        // As it opened: a row that is known only later would move the others under the remote.
        val rows = remember(overlay) { actions.moreRows(item, prompts) }
        TvCardMenu(item.name, rows, overlay.near, onClose)
    }
    Overlay.FileInfo ->
        TvDialog(
            stringResource(R.string.detail_file_info),
            state.mediaInfo?.path ?: item.path ?: stringResource(R.string.detail_path_unavailable),
            dismissLabel = stringResource(R.string.common_close),
            onDismiss = onClose,
        )
    Overlay.Delete ->
        TvDialog(
            title = stringResource(R.string.detail_delete_item_title),
            text = stringResource(R.string.detail_delete_item_text),
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = onClose,
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                onClose()
                actions.onDelete()
            },
        )
    Overlay.AddToList -> actions.addToList?.invoke(item, onClose)
    Overlay.AddToChannel -> actions.addToChannel(item, onClose)
    Overlay.MarkSeason -> {
        val action = SeasonPage.watchedAction(item, state.episodes)
        TvDialog(
            title = stringResource(action.questionRes),
            text = action.explanation(item).asString(),
            dismissLabel = stringResource(R.string.common_cancel),
            onDismiss = onClose,
            confirmLabel = stringResource(action.confirmRes),
            onConfirm = {
                onClose()
                actions.onSetSeasonPlayed(item.id, action.markPlayed)
            },
        )
    }
}

@Composable
internal fun CouldNotLoad(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    val own = remember { FocusRequester() }
    if (focusRequester == null) TvFirstFocus(own)
    Text(message, color = SashimiTextSecondary, fontSize = 14.sp)
    Spacer(Modifier.height(10.dp))
    TvButton(stringResource(R.string.common_try_again), onRetry, Modifier.focusRequester(focusRequester ?: own))
}

package dev.bitstorm.sashimi.ui.tv.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.seerr.SeerrTarget
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvCannotLoad
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.tv.components.TvCardMenu
import dev.bitstorm.sashimi.ui.tv.components.TvContinueWatchingCard
import dev.bitstorm.sashimi.ui.tv.components.TvPage
import dev.bitstorm.sashimi.ui.tv.components.TvPosterCard
import dev.bitstorm.sashimi.ui.tv.components.TvTryAgain
import dev.bitstorm.sashimi.ui.tv.components.playKey
import dev.bitstorm.sashimi.ui.tv.focus.TvBringIntoViewSpec
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.TvNoBringIntoView
import dev.bitstorm.sashimi.ui.tv.focus.TvRow
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.wrapped.TvWrappedCard
import dev.bitstorm.sashimi.ui.util.asString

/** The first row starts just under the hero's faded edge. */
private val FirstRowTop = 242.5.dp

/** Any other row in use has its title here, with the next row in view below. */
private val RowTop = 33.dp
private val PagePadding = PaddingValues(start = 20.dp, end = TvMargins.Side)
private const val PLACEHOLDERS = 6

/** What a held OK opened: the card's menu, and where the card is. */
private class OpenMenu(
    val rowKey: String,
    /** The card's own key in its row. */
    val card: String,
    val title: String,
    val near: Rect,
    val rows: () -> List<TvMenuRow>,
)

/** The row the viewer was in, as of the last time Home was drawn. */
private class RowInUse(
    var key: String = "",
    var index: Int = 0,
)

/** Home's layout and focus, over plain state. */
@Composable
internal fun TvHome(
    /** Whose Home it is. Where one person was on it is nothing to the next: it opens at the top for them. */
    account: String,
    rows: List<TvHomeRow>,
    hero: List<HeroTitle>,
    isLoading: Boolean,
    failure: ServerFailure?,
    onOpen: (TvCardItem) -> Unit,
    onPlay: (TvCardItem) -> Unit,
    onRetry: () -> Unit,
    menuRows: (TvHomeRow, TvCardItem) -> List<TvMenuRow>,
    onOpenRequest: (SeerrTarget) -> Unit = {},
    onOpenWrapped: (year: Int) -> Unit = {},
    onHideWrapped: () -> Unit = {},
    use24Hour: Boolean = false,
    onOpenChannel: (ChannelCard) -> Unit = {},
) = key(account) {
    Rows(
        rows,
        hero,
        isLoading,
        failure,
        onOpen,
        onPlay,
        onRetry,
        menuRows,
        onOpenRequest,
        onOpenWrapped,
        onHideWrapped,
        use24Hour,
        onOpenChannel,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Rows(
    allRows: List<TvHomeRow>,
    hero: List<HeroTitle>,
    isLoading: Boolean,
    failure: ServerFailure?,
    onOpen: (TvCardItem) -> Unit,
    onPlay: (TvCardItem) -> Unit,
    onRetry: () -> Unit,
    menuRows: (TvHomeRow, TvCardItem) -> List<TvMenuRow>,
    onOpenRequest: (SeerrTarget) -> Unit,
    onOpenWrapped: (year: Int) -> Unit,
    onHideWrapped: () -> Unit,
    use24Hour: Boolean,
    onOpenChannel: (ChannelCard) -> Unit,
) {
    val resources = LocalContext.current.resources
    if (allRows.none { it.isUsable }) {
        if (failure != null) {
            // In place of the phone's offline library, which a TV has no downloads for.
            TvCannotLoad(failure, TvPage.HOME, isLoading, onRetry, onBack = null)
        } else {
            EmptyHome(isLoading || allRows.isNotEmpty())
        }
        return
    }
    val listState = rememberLazyListState()
    var lastKey by rememberSaveable { mutableStateOf("") }
    var lastIndex by rememberSaveable { mutableIntStateOf(0) }
    // Until the viewer does something, Home stays as it opens: at the top, on the first row.
    var hasMoved by rememberSaveable { mutableStateOf(false) }
    var hasFocus by remember { mutableStateOf(false) }
    var openMenu by remember { mutableStateOf<OpenMenu?>(null) }
    val rowsFor by rememberUpdatedState(menuRows)
    val target = remember { FocusRequester() }

    val usable = allRows.filter { it.isUsable }
    val targetKey =
        when {
            !hasMoved -> usable.first()
            else -> usable.firstOrNull { it.key == lastKey } ?: usable[lastIndex.coerceAtMost(usable.lastIndex)]
        }.key
    // A new library above the row Home opened on would push it down the page: it waits until it has its
    // cards, also when the viewer moves meanwhile. The row that was in use is what Home itself waits for.
    val waiting = rememberSaveable { arrayListOf<String>() }
    val waitsAbove = !hasMoved && lastKey.isNotEmpty()
    val indexOfTarget = allRows.indexOfFirst { it.key == targetKey }
    val (held, rows) =
        allRows
            .withIndex()
            .partition { (index, row) ->
                row.cards == null && row.key != lastKey && (row.key in waiting || waitsAbove && index < indexOfTarget)
            }.let { (held, others) -> held.map { it.value.key } to others.map { it.value } }
    SideEffect {
        waiting.clear()
        waiting += held
    }
    // The first time, wait for the rows above to finish loading: one that arrives
    // later would push the focused row down the page. Coming back, wait for the row that was in use.
    val ready =
        if (lastKey.isEmpty()) {
            rows.takeWhile { it.key != targetKey }.none { it.cards == null }
        } else {
            rows.none { it.key == lastKey && it.cards == null }
        }
    TvFirstFocus(target, ready)
    // Read when the focus arrives, which can be before the rows are drawn again.
    val opensOn by rememberUpdatedState(targetKey.takeIf { ready })

    // Where the row in use is now, also after others came or went: when it goes, the next one takes its place.
    val indexInUse = usable.indexOfFirst { it.key == lastKey }
    SideEffect { if (indexInUse >= 0) lastIndex = indexInUse }

    // The row in use went away (its last card was removed), or one came above it before the viewer
    // did anything: the row that is in use now gets focus. Noted while composing, as a row that goes
    // takes the focus with it.
    val focusIsElsewhere = remember(targetKey, usable.map { it.key }) { hasFocus && targetKey != lastKey }
    LaunchedEffect(targetKey) { if (focusIsElsewhere) target.requestFocusWhenPlaced() }

    // Try Again worked: the cards that took its place get focus. Only in the row that had it:
    // moving on to another row changes this too, and asking again there would lose its card.
    val hasNotice = usable.any { it.key == targetKey && it.notice != null }
    val noticeRow = remember { arrayOfNulls<String>(1) }
    val recovered = remember(targetKey, hasNotice) { hasFocus && !hasNotice && noticeRow[0] == targetKey }
    SideEffect { noticeRow[0] = targetKey.takeIf { hasNotice } }
    LaunchedEffect(targetKey, hasNotice) { if (recovered) target.requestFocusWhenPlaced() }

    // While the rows load, the only one with something in it can be far down. The page doesn't go there.
    val place = rows.indexOfFirst { it.key == targetKey }
    val rowInUse = if (hasMoved) place else 0
    val rowTop = with(LocalDensity.current) { RowTop.roundToPx() }
    // A row that comes or goes above the one in use doesn't move it on screen. Only where it becomes
    // the first does the page go back to the top.
    val drawn = remember { RowInUse() }
    val keptAt =
        remember(targetKey, rowInUse) {
            Snapshot.withoutReadObservation {
                listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.key == targetKey }
                    ?.offset
                    ?.takeIf { drawn.key == targetKey && rowInUse > 0 && !listState.isScrollInProgress }
            }
        }
    SideEffect {
        if (keptAt != null && drawn.index != rowInUse) listState.requestScrollToItem(rowInUse + 1, -keptAt)
        // Before the viewer moves the page is at the top, wherever that row is.
        drawn.key = if (rowInUse == place) targetKey else ""
        drawn.index = rowInUse
    }

    // A pointer's wheel moves the page and not the focus. The page stays there, whatever comes or goes,
    // and the hero makes way for what is drawn over it.
    var isMovedByHand by remember { mutableStateOf(false) }

    // Only then it is back: one that is stopped halfway has to be made again.
    suspend fun scrollToRowInUse() {
        if (rowInUse == 0) listState.animateScrollToItem(0) else listState.animateScrollToItem(rowInUse + 1, -rowTop)
        isMovedByHand = false
    }
    LaunchedEffect(targetKey, rowInUse) {
        if (keptAt == null && (!isMovedByHand || focusIsElsewhere)) scrollToRowInUse()
    }
    // The arrows again: back to the row they are in, which can be out of sight by now.
    var returns by remember { mutableIntStateOf(0) }
    LaunchedEffect(returns, hasFocus) { if (hasFocus && isMovedByHand) scrollToRowInUse() }
    val onHand by rememberUpdatedState {
        hasMoved = true
        isMovedByHand = true
    }
    val byHand =
        remember {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput && consumed.y != 0f) onHand()
                    return Offset.Zero
                }
            }
        }
    val isAtTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < rowTop / 2 }
    }
    val showsHero = if (isMovedByHand) isAtTop else rowInUse == 0

    val hideWrapped = stringResource(R.string.home_hide_wrapped)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(SashimiBackground, Color.Black)))) {
        val dim by animateFloatAsState(if (showsHero) 0f else 1f, label = "heroDim")
        TvHero(hero)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
        CompositionLocalProvider(LocalBringIntoViewSpec provides TvNoBringIntoView) {
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyDown) {
                            hasMoved = true
                            if (isMovedByHand) returns++
                        }
                        false
                    }.nestedScroll(byHand)
                    .onFocusChanged { hasFocus = it.hasFocus }
                    // Back in from the side menu: the row in use, not whichever is nearest the corner.
                    .focusProperties { onEnter = { target.requestFocus() } }
                    .focusGroup(),
                listState,
                contentPadding = PaddingValues(bottom = TvMargins.Vertical),
            ) {
                item(key = "hero") { Spacer(Modifier.height(FirstRowTop)) }
                items(rows, key = { it.key }) { row ->
                    CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
                        HomeRow(
                            row = row,
                            focusRequester = if (row.key == targetKey) target else null,
                            onFocus = {
                                // Without a key here: from the side menu while rows still load, or by a screen reader.
                                if (row.key != opensOn) hasMoved = true
                                if (row.key != lastKey) isMovedByHand = false
                                lastKey = row.key
                            },
                            isLoading = isLoading,
                            onRetry = onRetry,
                            onOpen = onOpen,
                            onOpenRequest = onOpenRequest,
                            onPlay = onPlay,
                            onOpenWrapped = onOpenWrapped,
                            use24Hour = use24Hour,
                            onOpenChannel = onOpenChannel,
                            onMenu = { card, near ->
                                openMenu = OpenMenu(row.key, card.item.id, card.item.name, near) { rowsFor(row, card) }
                            },
                            onWrappedMenu = { year, near ->
                                openMenu =
                                    OpenMenu(row.key, "$year", resources.getString(R.string.wrapped_home_title, year), near) {
                                        listOf(TvMenuRow(hideWrapped, Icons.Filled.VisibilityOff, onClick = onHideWrapped))
                                    }
                            },
                            heldId = openMenu?.takeIf { it.rowKey == row.key }?.card,
                        )
                    }
                }
            }
        }
        openMenu?.let { menu ->
            val close: () -> Unit = {
                openMenu = null
                target.requestFocus()
            }
            TvCardMenu(menu.title, menu.rows(), menu.near, onClose = close)
        }
    }
}

@Composable
private fun HomeRow(
    row: TvHomeRow,
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    isLoading: Boolean,
    onRetry: () -> Unit,
    onOpen: (TvCardItem) -> Unit,
    onOpenRequest: (SeerrTarget) -> Unit,
    onOpenWrapped: (year: Int) -> Unit,
    use24Hour: Boolean,
    onOpenChannel: (ChannelCard) -> Unit,
    onPlay: (TvCardItem) -> Unit,
    onMenu: (TvCardItem, Rect) -> Unit,
    onWrappedMenu: (year: Int, Rect) -> Unit,
    /** The card whose menu is open: it stays highlighted while the menu has focus. */
    heldId: String?,
) = Column(Modifier.padding(bottom = if (row.isWide) 26.dp else 21.dp).onFocusChanged { if (it.hasFocus) onFocus() }) {
    Text(
        row.title.asString(),
        Modifier.padding(PagePadding),
        fontSize = 20.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(if (row.isWide) 20.dp else 17.dp))
    if (row.notice != null) {
        RowNotice(row.notice.asString(), isLoading, onRetry, focusRequester)
        return@Column
    }
    val focus = focusRequester ?: remember { FocusRequester() }
    if (row.requests.isNotEmpty()) {
        TvRow(row.requests, key = { it.id }, focusRequester = focus, contentPadding = PagePadding) { request, modifier ->
            TvRequestCard(request, onClick = { onOpenRequest(request.row.target) }, modifier)
        }
        return@Column
    }
    if (row.wrappedYears.isNotEmpty()) {
        TvRow(row.wrappedYears, key = Int::toString, focusRequester = focus, contentPadding = PagePadding) { year, modifier ->
            val place = remember { arrayOf(Rect.Zero) }
            TvWrappedCard(
                year,
                onClick = { onOpenWrapped(year) },
                modifier.onGloballyPositioned { place[0] = it.boundsInRoot() },
                onLongClick = { onWrappedMenu(year, place[0]) },
                isHeld = heldId == "$year",
            )
        }
        return@Column
    }
    if (row.channels.isNotEmpty()) {
        TvRow(row.channels, key = { it.channel.id }, focusRequester = focus, contentPadding = PagePadding) { card, modifier ->
            TvChannelCard(card, use24Hour, onClick = { onOpenChannel(card) }, modifier)
        }
        return@Column
    }
    val cards = row.cards
    if (cards == null) {
        Placeholders(row.isCircular)
        return@Column
    }
    TvRow(
        items = cards,
        key = { it.item.id },
        focusRequester = focus,
        contentPadding = PagePadding,
    ) { card, modifier ->
        // Read only when the menu opens, so moving through a row doesn't recompose for it.
        val place = remember { arrayOf(Rect.Zero) }
        val placed = modifier.onGloballyPositioned { place[0] = it.boundsInRoot() }
        val open = { onOpen(card) }
        val hold = { onMenu(card, place[0]) }
        if (row.isContinueWatching) {
            TvContinueWatchingCard(card, open, placed.playKey { onPlay(card) }, hold, isHeld = card.item.id == heldId)
        } else {
            TvPosterCard(card, open, placed, hold, isHeld = card.item.id == heldId)
        }
    }
}

/** Where the cards would be, at their height, so the rows below don't move when they come. */
@Composable
private fun RowNotice(
    text: String,
    isLoading: Boolean,
    onRetry: () -> Unit,
    focusRequester: FocusRequester?,
) = Column(Modifier.padding(PagePadding).height(166.dp), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
    Text(text, color = SashimiTextSecondary, fontSize = 16.sp)
    val focus = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
    TvTryAgain(isLoading, onRetry, focus.semantics { stateDescription = text }, TvButtonStyle.Large)
}

@Composable
private fun Placeholders(isCircular: Boolean) =
    Row(Modifier.padding(PagePadding), Arrangement.spacedBy(20.dp)) {
        repeat(PLACEHOLDERS) {
            Column {
                val art = if (isCircular) Modifier.size(110.dp) else Modifier.size(110.dp, 165.dp)
                Box(art.background(SashimiCard, if (isCircular) CircleShape else RoundedCornerShape(6.dp)))
                Spacer(Modifier.height(21.dp))
            }
        }
    }

@Composable
private fun EmptyHome(isLoading: Boolean) =
    Box(Modifier.fillMaxSize().focusGroup(), Alignment.Center) {
        if (isLoading) {
            CircularProgressIndicator(color = SashimiAccent)
        } else {
            Text(stringResource(R.string.home_nothing_started), color = SashimiTextSecondary, fontSize = 16.sp)
        }
    }

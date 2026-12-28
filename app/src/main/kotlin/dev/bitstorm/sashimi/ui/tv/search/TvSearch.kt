package dev.bitstorm.sashimi.ui.tv.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.person.ServerMediaGroup
import dev.bitstorm.sashimi.core.seerr.SeerrSearchItem
import dev.bitstorm.sashimi.core.seerr.SeerrStatusLabel
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.search.SearchUiState
import dev.bitstorm.sashimi.ui.search.whereItIs
import dev.bitstorm.sashimi.ui.search.withStillWaiting
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiCaution
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.accentShade
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvCardItem
import dev.bitstorm.sashimi.ui.tv.components.TvCardMenu
import dev.bitstorm.sashimi.ui.tv.components.TvPosterCard
import dev.bitstorm.sashimi.ui.tv.focus.TvBringIntoViewSpec
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvNoBringIntoView
import dev.bitstorm.sashimi.ui.tv.focus.TvRow
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusRing
import dev.bitstorm.sashimi.ui.tv.person.TvServerMenu
import dev.bitstorm.sashimi.ui.tv.requests.TvSeerrCard
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.asString
import dev.bitstorm.sashimi.ui.util.uiText

private val KeyboardWidth = 260.dp
private val ResultsStart = 314.dp

/** Room left of the results for the first card's glow, which the list would otherwise cut off. */
private val CardInset = 20.dp

/** As many as fit under the keyboard. */
private const val RECENT_SHOWN = 3

/** One poster among the results. */
internal sealed interface TvResult {
    val id: String

    data class InLibrary(
        val title: ServerMediaGroup,
    ) : TvResult {
        override val id get() = title.key
    }

    /** Seerr knows it and the library doesn't have it. */
    data class Elsewhere(
        val item: SeerrSearchItem,
    ) : TvResult {
        override val id get() = item.id
    }
}

/** Results of one kind, in a row of their own. */
internal data class TvResultRow(
    val title: UiText,
    val items: List<TvResult>,
) {
    /** The same in every language, to find a row again. */
    val key: String get() = title.toString()
}

/** What could be requested, or null without any. */
internal fun tvElsewhereRow(
    title: String,
    items: List<SeerrSearchItem>,
): TvResultRow? = items.takeIf { it.isNotEmpty() }?.let { TvResultRow(UiText.Raw(title), it.map(TvResult::Elsewhere)) }

/** The rows of the library's own results, in this order. */
private val KindRows =
    listOf(
        ItemType.MOVIE to R.string.search_row_movies,
        ItemType.SERIES to R.string.search_row_shows,
        ItemType.EPISODE to R.string.search_row_episodes,
        ItemType.BOX_SET to R.string.search_row_collections,
    )

internal fun tvResultRows(titles: List<ServerMediaGroup>): List<TvResultRow> {
    val byKind = titles.groupBy { title -> KindRows.indexOfFirst { it.first == title.primary.item.type } }
    // Every other kind comes last.
    return byKind.entries
        .sortedBy { (kind, _) -> if (kind < 0) KindRows.size else kind }
        .map { (kind, items) ->
            val name = KindRows.getOrNull(kind)?.second ?: R.string.search_row_more
            TvResultRow(uiText(name), items.map(TvResult::InLibrary))
        }
}

/** Search's keyboard, recent searches and results, over plain state. */
@Composable
internal fun TvSearch(
    state: SearchUiState,
    recent: List<String>,
    actions: TvSearchActions,
    servers: List<ServerConfig> = emptyList(),
    images: (serverId: String) -> ImageUrlBuilder? = { null },
    /** Under the library's own rows, or alone when the library has nothing. */
    elsewhere: TvResultRow? = null,
    /** False while that is still being looked up, or couldn't be: then only the library is known to have nothing. */
    hasSearchedElsewhere: Boolean = true,
) {
    val keyboard = remember { FocusRequester() }
    val results = remember { FocusRequester() }
    val rows = remember(state.titles, elsewhere) { tvResultRows(state.titles) + listOfNotNull(elsewhere) }
    val showsResults = state.searchText.isNotEmpty() && (rows.isNotEmpty() || state.error != null)
    var wasInResults by rememberSaveable { mutableStateOf(false) }
    // A recent search is picked for what it found, so focus goes on to that, unless the viewer moves first.
    var goesToResults by remember { mutableStateOf(false) }

    TvFirstFocus(if (wasInResults && showsResults) results else keyboard)
    // Not after the last server: what the first one found is there to go to.
    val isAnswered = showsResults && state.answeredQuery == state.searchText
    LaunchedEffect(isAnswered) {
        if (goesToResults && isAnswered) {
            goesToResults = false
            results.requestFocusWhenPlaced()
        }
    }
    // Posters give way to another search's, or to an error, and an error's button to the next try: whatever had focus there is gone.
    var resultsHaveFocus by remember { mutableStateOf(false) }
    val shows =
        if (!showsResults) {
            SHOWS_NONE
        } else if (state.error != null) {
            SHOWS_ERROR
        } else {
            SHOWS_POSTERS
        }
    val lostFocus = remember(shows, state.answeredQuery) { resultsHaveFocus }
    LaunchedEffect(shows, state.answeredQuery) { if (lostFocus) keyboard.requestFocusWhenPlaced() }

    Row(
        Modifier
            .fillMaxSize()
            .background(SashimiBackground)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) goesToResults = false
                val typed = event.typeInto(actions.onEdit)
                // Typing while on a poster: these are about to go, so back to the keys right away.
                if (typed && resultsHaveFocus) keyboard.requestFocus()
                typed
            }.focusProperties { onEnter = { (if (wasInResults && showsResults) results else keyboard).requestFocus() } }
            .focusGroup(),
    ) {
        Column(
            Modifier
                .padding(start = 20.dp, top = 26.dp)
                .width(KeyboardWidth)
                .onFocusChanged { if (it.hasFocus) wasInResults = false },
        ) {
            TvSearchField(state.searchText)
            Spacer(Modifier.height(13.dp))
            TvKeyboard(actions.onEdit, keyboard)
            if (state.searchText.isEmpty() && recent.isNotEmpty()) {
                Recent(
                    recent.take(RECENT_SHOWN),
                    onPick = {
                        // The list goes away as soon as there is something to search for.
                        keyboard.requestFocus()
                        goesToResults = true
                        actions.onEdit { _ -> it }
                    },
                    onClear = {
                        keyboard.requestFocus()
                        actions.onClearRecent()
                    },
                )
            }
        }
        Box(
            Modifier
                .padding(start = ResultsStart - 20.dp - KeyboardWidth - CardInset)
                .fillMaxSize()
                .onFocusChanged {
                    resultsHaveFocus = it.hasFocus
                    if (it.hasFocus) wasInResults = true
                },
        ) {
            // Before retrying: the button goes at once, and Compose would pick a key of its own.
            val onRetry = {
                keyboard.requestFocus()
                actions.onRetry()
            }
            Results(state, rows, hasSearchedElsewhere, onRetry, results) { summary ->
                ResultRows(rows, summary, state, servers, images, actions, results)
            }
        }
    }
}

/** A real keyboard, or a phone standing in for one, types here too. Its Enter is OK. */
internal fun KeyEvent.typeInto(onEdit: ((String) -> String) -> Unit): Boolean {
    val character =
        nativeKeyEvent.unicodeChar
            .takeIf { it > 0 }
            ?.toChar()
            ?.lowercaseChar()
    val edit: (String) -> String =
        when {
            key == Key.Backspace -> ::withoutLast
            key == Key.Enter || key == Key.NumPadEnter || character == null || character.isISOControl() -> return false
            else -> ({ withCharacter(it, character) })
        }
    if (type == KeyEventType.KeyDown) onEdit(edit)
    return true
}

/** [text] and one more. It never starts with a space, and two in a row are a slip. */
internal fun withCharacter(
    text: String,
    character: Char,
): String = if (character == ' ' && (text.isEmpty() || text.endsWith(' '))) text else text + character

internal fun withoutLast(text: String): String = text.dropLast(1)

private const val SHOWS_NONE = 0
private const val SHOWS_ERROR = 1
private const val SHOWS_POSTERS = 2

/** Shows what has been typed. The keyboard has the focus, so this never does. */
@Composable
internal fun TvSearchField(text: String) {
    val search = stringResource(R.string.common_search)
    val spoken = if (text.isEmpty()) search else stringResource(R.string.search_field_for, text)
    Row(
        Modifier
            .fillMaxWidth()
            .height(43.dp)
            .background(SashimiCard, RoundedCornerShape(8.dp))
            .border(1.dp, SashimiAccent, RoundedCornerShape(8.dp))
            .padding(horizontal = 13.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                // Each letter lands here while the focus stays on the keyboard.
                if (text.isNotEmpty()) liveRegion = LiveRegionMode.Polite
            },
        Arrangement.spacedBy(9.dp),
        Alignment.CenterVertically,
    ) {
        val isEmpty = text.isEmpty()
        val color = if (isEmpty) Color.White.copy(alpha = 0.55f) else Color.White
        Icon(Icons.Filled.Search, contentDescription = null, Modifier.size(20.dp), tint = color)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (isEmpty) search else text.uppercase(),
                Modifier.weight(1f, fill = false).notSpoken(),
                color = color,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                // The end is what is being typed.
                overflow = TextOverflow.StartEllipsis,
            )
            if (!isEmpty) Box(Modifier.padding(start = 4.dp).size(1.5.dp, 21.dp).background(SashimiCaution))
        }
    }
}

@Composable
private fun Recent(
    searches: List<String>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
) = Column(Modifier.padding(top = 11.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(
            stringResource(R.string.search_recent_caps),
            color = SashimiTextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
        )
        val interaction = remember { TvInteractionSource() }
        val highlighted = interaction.isHighlighted()
        val shape = RoundedCornerShape(50)
        Text(
            stringResource(R.string.search_clear),
            Modifier
                .tvFocusRing(highlighted, shape)
                .background(if (highlighted) SashimiAccent.copy(alpha = 0.24f) else Color.Transparent, shape)
                .tvClickable(interaction, onClick = onClear)
                .semantics { role = Role.Button }
                .padding(horizontal = 6.dp, vertical = 2.dp),
            color = ClearColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
    Spacer(Modifier.height(4.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { searches.forEach { RecentSearch(it) { onPick(it) } } }
}

private val ClearColor get() = accentShade(Color(0xFFB08AE0))

@Composable
private fun RecentSearch(
    search: String,
    onClick: () -> Unit,
) {
    val interaction = remember(search) { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .tvFocusRing(highlighted, shape)
            .background(SashimiCard, shape)
            .background(if (highlighted) SashimiAccent.copy(alpha = 0.24f) else Color.Transparent, shape)
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .fillMaxWidth()
            .height(30.dp)
            .padding(horizontal = 14.dp),
        Arrangement.spacedBy(9.dp),
        Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.History,
            contentDescription = null,
            Modifier.size(14.dp),
            tint = if (highlighted) Color.White else SashimiTextSecondary,
        )
        Text(search, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Results(
    state: SearchUiState,
    rows: List<TvResultRow>,
    hasSearchedElsewhere: Boolean,
    onRetry: () -> Unit,
    focusRequester: FocusRequester,
    posters: @Composable (summary: String) -> Unit,
) {
    val error = state.error?.asString()
    // Of what was answered: the posters stay while the next search runs.
    val asked = state.answeredQuery.trim().uppercase()
    val nothingHere = stringResource(R.string.search_tv_nothing_in_library_for, state.answeredQuery.trim().uppercase())
    val count = state.titles.size
    when {
        state.searchText.isEmpty() -> Prompt()
        error != null ->
            Column(
                Modifier.fillMaxSize(),
                Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                Alignment.CenterHorizontally,
            ) {
                Text(
                    error,
                    Modifier.announced().padding(horizontal = 40.dp),
                    color = SashimiTextSecondary,
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center,
                )
                TvButton(
                    stringResource(R.string.common_try_again),
                    onRetry,
                    Modifier.focusRequester(focusRequester),
                    style = TvButtonStyle.Large,
                )
            }
        rows.isNotEmpty() ->
            // Another search starts at the top, in every row.
            key(state.answeredQuery) {
                val found = if (count == 0) nothingHere else pluralStringResource(R.plurals.search_results_for, count, count, asked)
                val line = withStillWaiting(found, state.stillWaiting?.asString())
                posters(listOfNotNull(line, state.missing?.asString()).joinToString("\n"))
            }
        state.isPending -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = SashimiAccent) }
        else ->
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text(
                    listOfNotNull(
                        if (hasSearchedElsewhere) stringResource(R.string.search_tv_no_results_for, asked) else nothingHere,
                        state.missing?.asString(),
                    ).joinToString("\n"),
                    Modifier.announced(),
                    textAlign = TextAlign.Center,
                    color = SashimiTextSecondary,
                    fontSize = 16.sp,
                )
            }
    }
}

@Composable
private fun Prompt() =
    Column(
        Modifier.fillMaxSize().padding(end = TvMargins.Side),
        Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, Modifier.size(50.dp), tint = Color.White.copy(alpha = 0.5f))
        Text(stringResource(R.string.search_tv_title), Modifier.padding(top = 8.dp), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.search_tv_hint), color = SashimiTextSecondary, fontSize = 14.sp)
    }

private class HeldResult(
    val item: BaseItemDto,
    val near: Rect,
)

/** Where the row in use has its title, with the end of the one above it still showing. */
private val RowTop = 27.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultRows(
    rows: List<TvResultRow>,
    summary: String,
    state: SearchUiState,
    servers: List<ServerConfig>,
    images: (serverId: String) -> ImageUrlBuilder?,
    actions: TvSearchActions,
    focusRequester: FocusRequester,
) {
    var lastRow by rememberSaveable { mutableStateOf("") }
    var held by remember { mutableStateOf<HeldResult?>(null) }
    var choosing by remember { mutableStateOf<ServerMediaGroup?>(null) }
    var hasFocus by remember { mutableStateOf(false) }
    val target = remember { FocusRequester() }
    // The only title of its kind can go in a refresh, and its row with it.
    val lostItsRow = remember(rows.map { it.key }) { hasFocus && rows.none { it.key == lastRow } }
    val targetKey = (rows.firstOrNull { it.key == lastRow } ?: rows.first()).key
    val list = rememberLazyListState()
    val inUse = rows.indexOfFirst { it.key == targetKey }
    LaunchedEffect(rows.map { it.key }) { if (lostItsRow) target.requestFocusWhenPlaced() }
    val rowTop = with(LocalDensity.current) { RowTop.roundToPx() }
    LaunchedEffect(inUse) { if (inUse == 0) list.animateScrollToItem(0) else list.animateScrollToItem(inUse + 1, -rowTop) }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides TvNoBringIntoView) {
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .focusRequester(focusRequester)
                    .onFocusChanged { hasFocus = it.hasFocus }
                    .focusProperties { onEnter = { target.requestFocus() } }
                    .focusGroup(),
                list,
                contentPadding = PaddingValues(top = 31.dp, bottom = TvMargins.Vertical),
            ) {
                item(key = "summary") {
                    // Not again to somebody going up and down the results.
                    val heard = if (hasFocus) Modifier else Modifier.announced()
                    Text(summary, heard.padding(start = CardInset, bottom = 13.dp), color = SashimiTextSecondary, fontSize = 14.sp)
                }
                items(rows, key = { it.key }) { row ->
                    CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
                        Column(Modifier.padding(bottom = 19.dp).onFocusChanged { if (it.hasFocus) lastRow = row.key }) {
                            RowTitle(row)
                            TvRow(
                                items = row.items,
                                key = { it.id },
                                focusRequester = if (row.key == targetKey) target else remember { FocusRequester() },
                                contentPadding = PaddingValues(start = CardInset, end = TvMargins.Side),
                                spacing = 18.dp,
                            ) { item, modifier ->
                                when (item) {
                                    is TvResult.InLibrary -> {
                                        val place = remember { arrayOf(Rect.Zero) }
                                        val title = item.title
                                        val source = title.primary
                                        val hold = { held = HeldResult(source.item, place[0]) }
                                        CompositionLocalProvider(
                                            LocalImageUrls provides (images(source.serverId) ?: LocalImageUrls.current),
                                        ) {
                                            TvPosterCard(
                                                TvCardItem(source.item),
                                                onClick = { if (title.sources.size == 1) actions.onOpen(source) else choosing = title },
                                                modifier = modifier.onGloballyPositioned { place[0] = it.boundsInRoot() },
                                                onLongClick = hold.takeIf { state.hasMenu(title) },
                                                isHeld = held?.item === source.item || choosing?.key == title.key,
                                                note = whereItIs(title, state, servers),
                                            )
                                        }
                                    }
                                    is TvResult.Elsewhere ->
                                        TvSeerrCard(
                                            item.item,
                                            onClick = { actions.onOpenElsewhere(item.item.target) },
                                            modifier,
                                            tag = SeerrStatusLabel(item.item.badge.label, item.item.badge),
                                        )
                                }
                            }
                        }
                    }
                }
            }
        }
        held?.let { card ->
            TvCardMenu(card.item.name, actions.menuRows(card.item), card.near, onClose = {
                held = null
                target.requestFocus()
            })
        }
        choosing?.let { title ->
            TvServerMenu(title, servers, actions.onOpen, onClose = {
                choosing = null
                target.requestFocus()
            }, Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun RowTitle(row: TvResultRow) {
    val title = row.title.asString()
    Text(
        buildAnnotatedString {
            append(title)
            withStyle(SpanStyle(color = Color.White.copy(alpha = 0.5f), fontWeight = FontWeight.Normal)) { append(" · ${row.items.size}") }
        },
        Modifier.padding(start = CardInset, bottom = 10.dp),
        fontSize = 17.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

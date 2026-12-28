package dev.bitstorm.sashimi.ui.tv.requests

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.seerr.SeerrBadge
import dev.bitstorm.sashimi.core.seerr.SeerrDiscoverRow
import dev.bitstorm.sashimi.core.seerr.SeerrImages
import dev.bitstorm.sashimi.core.seerr.SeerrSearchItem
import dev.bitstorm.sashimi.core.seerr.SeerrStatusLabel
import dev.bitstorm.sashimi.ui.requests.color
import dev.bitstorm.sashimi.ui.requests.labelRes
import dev.bitstorm.sashimi.ui.requests.titleRes
import dev.bitstorm.sashimi.ui.requests.words
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.theme.accentShade
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.PosterSize
import dev.bitstorm.sashimi.ui.tv.components.TvPosterTitle
import dev.bitstorm.sashimi.ui.tv.detail.CouldNotLoad
import dev.bitstorm.sashimi.ui.tv.focus.TvBringIntoViewSpec
import dev.bitstorm.sashimi.ui.tv.focus.TvCard
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvNoBringIntoView
import dev.bitstorm.sashimi.ui.tv.focus.TvRow
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusRing
import dev.bitstorm.sashimi.ui.util.asString

/** Where the row in use has its title, with the end of the one above it still showing. */
private val RowTop = 24.dp

/** What has the focus when it isn't a row's title. */
private const val FIELD = "search field"

/** The search, then Seerr's rows of titles. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TvDiscover(
    state: TvRequestsState,
    actions: TvRequestsActions,
    onSearch: () -> Unit,
    /** Back from the search: to the field that opened it, not the last poster. */
    startsOnField: Boolean,
    focusRequester: FocusRequester,
) {
    val rows = state.discover.rows
    if (rows.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            CouldNotLoad(
                state.discover.errorMessage
                    ?.words()
                    ?.asString() ?: stringResource(R.string.requests_nothing_to_discover),
                actions.onRetry,
                focusRequester = focusRequester,
            )
        }
        return
    }
    var inUse by rememberSaveable { mutableStateOf("") }
    if (startsOnField && inUse.isEmpty()) inUse = FIELD
    val field = remember { FocusRequester() }
    val target = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    val names = rows.map { it.slider.name }
    // A row can go in a refresh, with the poster that has the focus.
    val lostItsRow = remember(names) { hasFocus && inUse != FIELD && inUse !in names }
    val targetRow = inUse.takeIf { it in names } ?: names.first()
    LaunchedEffect(names) { if (lostItsRow) target.requestFocusWhenPlaced(unless = { hasFocus }) }

    val list = rememberLazyListState()
    val rowTop = with(LocalDensity.current) { RowTop.roundToPx() }
    val index = if (inUse == FIELD) 0 else names.indexOf(targetRow)
    // The first row has the search above it.
    LaunchedEffect(index) { if (index == 0) list.animateScrollToItem(0) else list.animateScrollToItem(index + 1, -rowTop) }

    CompositionLocalProvider(LocalBringIntoViewSpec provides TvNoBringIntoView) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties {
                    // A row's cards come a frame after it. Until then this would end at the search.
                    onEnter = { if (!(if (inUse == FIELD) field else target).requestFocus(FocusDirection.Enter)) cancelFocusChange() }
                }.focusGroup(),
            list,
            contentPadding = PaddingValues(top = 19.dp, bottom = TvMargins.Vertical),
        ) {
            item(key = FIELD) {
                SearchField(
                    stringResource(R.string.requests_search_app_for, state.appTitle),
                    onSearch,
                    Modifier.focusRequester(field).onFocusChanged { if (it.isFocused) inUse = FIELD },
                )
            }
            items(rows, key = { it.slider.name }) { row ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides TvBringIntoViewSpec) {
                    DiscoverRow(
                        row,
                        actions,
                        if (row.slider.name == targetRow) target else remember { FocusRequester() },
                        Modifier.onFocusChanged { if (it.hasFocus) inUse = row.slider.name },
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverRow(
    row: SeerrDiscoverRow,
    actions: TvRequestsActions,
    focusRequester: FocusRequester,
    modifier: Modifier,
) = Column(modifier.padding(top = 21.dp)) {
    Text(
        stringResource(row.slider.titleRes),
        Modifier.padding(start = PageStart),
        fontSize = 17.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.SemiBold,
    )
    TvRow(
        items = row.items,
        key = { it.id },
        focusRequester = focusRequester,
        // Room for the ring and glow of the one with focus.
        contentPadding = PaddingValues(start = PageStart, end = TvMargins.Side, top = 10.dp),
        spacing = 18.dp,
    ) { item, modifier ->
        LaunchedEffect(item.id) { actions.onTitleShown(row.slider, item) }
        TvSeerrCard(item, onClick = { actions.onOpen(item.target) }, modifier)
    }
}

/** Opens the search. */
@Composable
private fun SearchField(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .padding(start = PageStart)
            .then(modifier)
            .tvFocusRing(interaction.isHighlighted(), shape)
            .background(FieldColor, shape)
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .width(450.dp)
            .height(36.dp)
            .padding(horizontal = 12.dp),
        Arrangement.spacedBy(9.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, Modifier.size(17.dp), tint = SashimiTextSecondary)
        Text(text, color = SashimiTextSecondary, fontSize = 14.sp, maxLines = 1)
    }
}

private val FieldColor = Color(0xFF2A2A30)

/** A title from Seerr, with where it stands in its corner. */
@Composable
internal fun TvSeerrCard(
    item: SeerrSearchItem,
    onClick: () -> Unit,
    modifier: Modifier,
    tag: SeerrStatusLabel? = item.discoverTag,
) = TvCard(
    onClick = onClick,
    artSize = PosterSize,
    modifier = modifier,
    art = {
        TvSeerrPoster(item.result.posterPath)
        tag?.let { TvStatusTag(it, Modifier.align(Alignment.TopEnd).padding(4.5.dp)) }
    },
    caption = { TvPosterTitle(item.result.title) },
)

@Composable
internal fun TvSeerrPoster(path: String?) {
    val url = SeerrImages.poster(path, width = 342)
    if (url == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            Icon(Icons.Filled.Movie, contentDescription = null, Modifier.size(28.dp), tint = SashimiTextTertiary)
        }
    } else {
        AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

private val RequestColor get() = accentShade(Color(0xFFB28EDE))

/** "Available", "Pending": coloured words on a dark ground, readable over any poster. */
@Composable
internal fun TvStatusTag(
    status: SeerrStatusLabel,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(4.dp)
    Text(
        stringResource(status.word.labelRes),
        modifier
            .background(Color(0xD9121118), shape)
            .border(0.5.dp, Color.White.copy(alpha = 0.18f), shape)
            .padding(horizontal = 6.dp, vertical = 3.dp),
        // The app's purple is too dark to read this small.
        color = if (status.tone == SeerrBadge.REQUEST) RequestColor else status.tone.color(),
        // "Partially Available" is a little wider than a poster.
        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 11.sp, stepSize = 0.25.sp),
        lineHeight = 12.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
    )
}

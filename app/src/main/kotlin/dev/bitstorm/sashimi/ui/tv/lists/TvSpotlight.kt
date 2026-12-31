package dev.bitstorm.sashimi.ui.tv.lists

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.ui.components.SpotlightWashes
import dev.bitstorm.sashimi.ui.lists.NotOnServerFilter
import dev.bitstorm.sashimi.ui.lists.SpotlightContent
import dev.bitstorm.sashimi.ui.lists.words
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.components.TvCardMenu
import dev.bitstorm.sashimi.ui.tv.detail.TvButtonRow
import dev.bitstorm.sashimi.ui.tv.detail.TvDetailButton
import dev.bitstorm.sashimi.ui.tv.focus.TvFirstFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvLostFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvMenuRow
import dev.bitstorm.sashimi.ui.tv.focus.TvNextFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvRow
import dev.bitstorm.sashimi.ui.util.asString
import androidx.compose.runtime.key as composeKey

/** What the page does with the list's titles. */
internal class TvSpotlightActions<T>(
    /** The viewer moved to a title: the page above follows. */
    val onSelect: (T) -> Unit,
    val onOpen: (T) -> Unit,
    /** The list's More button. */
    val moreRows: () -> List<TvMenuRow>,
    /** A held poster's menu. */
    val menuRows: (T) -> List<TvMenuRow>,
)

/**
 * A list as the phone's wide Spotlight page has it: the posters in a row along
 * the bottom, and the one the viewer is on fills the page above. One OK opens it.
 * [buttons] belong to that title and to the list; Up from the posters reaches them.
 */
@Composable
internal fun <T> TvSpotlight(
    overline: String,
    note: String,
    entries: List<T>,
    key: (T) -> String,
    title: (T) -> String,
    selectedKey: String?,
    spotlight: SpotlightContent?,
    emptyText: String,
    buttons: List<TvDetailButton>,
    actions: TvSpotlightActions<T>,
    /** Beside the spotlight, above the buttons: a question about the list. */
    card: (@Composable (FocusRequester) -> Unit)? = null,
    /** Something else is over the page and has the focus. */
    isCovered: Boolean = false,
    /** Over the list's own menu. */
    menuTitle: String = stringResource(R.string.common_more),
    /** What the viewer chose to see of the list. Another choice starts the posters at the spotlight. */
    choice: Any? = null,
    start: Dp = PageStart,
    poster: @Composable (entry: T, isHeld: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier) -> Unit,
) {
    val posterRow = remember { FocusRequester() }
    val buttonRow = remember { FocusRequester() }
    val cardFocus = remember { FocusRequester() }
    var inUse by rememberSaveable { mutableStateOf(Area.POSTERS) }
    var menu by remember { mutableStateOf<OpenMenu<T>?>(null) }
    var hasFocus by remember { mutableStateOf(false) }
    val page =
        when {
            inUse == Area.POSTERS && entries.isNotEmpty() -> posterRow
            inUse == Area.CARD && card != null -> cardFocus
            else -> buttonRow
        }

    TvFirstFocus(page)
    TvLostFocus(page, { hasFocus }, isPaused = menu != null || isCovered)
    // After the row above has seen to its own focus: with nothing left to show, the way back comes first.
    val wayBack = if (entries.isEmpty()) buttons.firstNotNullOfOrNull { it.whenEmpty } else null
    TvNextFocus(wayBack != null, wayBack ?: buttonRow, unless = { wayBack == null || menu != null || isCovered })

    Box(Modifier.fillMaxSize().background(SashimiBackground)) {
        spotlight?.let { TvSpotlightBackdrop(it) }
        Column(
            Modifier
                .fillMaxSize()
                .onFocusChanged { hasFocus = it.hasFocus }
                // In from the side menu, or from what covered the page: to what was in use, not the first thing there is.
                .focusProperties { onEnter = { page.requestFocus() } }
                .focusGroup()
                .padding(top = 33.dp, bottom = 12.dp),
        ) {
            Row(Modifier.weight(1f)) {
                Column(Modifier.weight(1f).padding(start = start, end = 20.dp)) {
                    TvSpotlightText(overline, spotlight)
                    if (entries.isEmpty()) Text(emptyText, Modifier.padding(top = 10.dp), color = SashimiTextSecondary, fontSize = 15.sp)
                    Text(note, Modifier.padding(top = 9.dp), color = SashimiTextTertiary, fontSize = 13.sp)
                }
                Box(
                    Modifier.width(300.dp).padding(end = TvMargins.Side).onFocusChanged { if (it.hasFocus) inUse = Area.CARD },
                ) { card?.invoke(cardFocus) }
            }
            Box(
                Modifier
                    .onFocusChanged { if (it.hasFocus) inUse = Area.BUTTONS }
                    .focusGroup(),
            ) {
                TvButtonRow(buttons, buttonRow, PaddingValues(start = start, end = TvMargins.Side)) { near ->
                    menu =
                        OpenMenu(null, near)
                }
            }
            if (entries.isNotEmpty()) {
                composeKey(choice) {
                    TvRow(
                        items = entries,
                        key = key,
                        modifier = Modifier.onFocusChanged { if (it.hasFocus) inUse = Area.POSTERS },
                        focusRequester = posterRow,
                        // Room for the ring and glow of the one with focus.
                        contentPadding = PaddingValues(start = start, end = TvMargins.Side, top = 22.dp, bottom = 15.dp),
                        spacing = 18.dp,
                        startKey = selectedKey,
                    ) { entry, modifier ->
                        val place = remember { arrayOf(Rect.Zero) }
                        poster(
                            entry,
                            menu?.entry?.let(key) == key(entry),
                            { actions.onOpen(entry) },
                            { menu = OpenMenu(entry, place[0]) },
                            modifier
                                .onGloballyPositioned { place[0] = it.boundsInRoot() }
                                .onFocusChanged { if (it.isFocused) actions.onSelect(entry) },
                        )
                    }
                }
            }
        }
        menu?.let { open ->
            // As they were when it opened: a reload must not move them under the viewer's finger.
            val rows = remember(open) { open.entry?.let(actions.menuRows) ?: actions.moreRows() }
            TvCardMenu(
                title = open.entry?.let(title) ?: menuTitle,
                rows = rows,
                near = open.near,
                onClose = {
                    menu = null
                    page.requestFocus()
                },
            )
        }
    }
}

/** Where on the page the viewer is. */
private enum class Area { CARD, BUTTONS, POSTERS }

/** A held poster's menu, or the list's own when [entry] is null. */
private class OpenMenu<T>(
    val entry: T?,
    val near: Rect,
)

/** Lined up with Home's rows, to the right of the side menu. */
internal val PageStart = 20.dp

/** The picture across the page, dark to the left and below where the words are. */
@Composable
internal fun TvSpotlightBackdrop(content: SpotlightContent) =
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = content.backdrop ?: content.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
            colorFilter = if (content.dimmed) NotOnServerFilter else null,
            modifier = Modifier.fillMaxSize(),
        )
        SpotlightWashes()
    }

@Composable
internal fun TvSpotlightText(
    overline: String?,
    content: SpotlightContent?,
    overviewLines: Int = 3,
) {
    if (overline != null) {
        Text(
            overline.uppercase(LocalConfiguration.current.locales[0]),
            color = SashimiTextSecondary,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
        )
    }
    if (content == null) return
    Text(
        content.info.title,
        Modifier.padding(top = 5.dp),
        fontSize = 28.sp,
        lineHeight = 33.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    val facts = listOfNotNull(content.tag) + content.info.facts.map { it.words().asString() }
    if (facts.isNotEmpty()) {
        Text(
            facts.joinToString(" · "),
            Modifier.padding(top = 4.dp),
            color = SashimiTextSecondary,
            fontSize = 14.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    content.info.overview?.let {
        Text(
            it,
            Modifier.padding(top = 7.dp),
            color = SashimiTextSecondary,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            maxLines = overviewLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

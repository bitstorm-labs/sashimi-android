package dev.bitstorm.sashimi.ui.tv.library

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.SortDirection
import dev.bitstorm.sashimi.ui.library.LibraryBrowseUiState
import dev.bitstorm.sashimi.ui.library.filterLabel
import dev.bitstorm.sashimi.ui.library.icon
import dev.bitstorm.sashimi.ui.library.labelRes
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusRing
import dev.bitstorm.sashimi.ui.util.asString

/** The buttons above a library's posters. */
internal enum class TvLibraryPill { SORT, DIRECTION, FILTER, VIEW, SHUFFLE }

/** Finds each pill: for focus, and to open its menu under it. */
@Stable
internal class TvPillsFocus {
    private val requesters = TvLibraryPill.entries.associateWith { FocusRequester() }
    private val starts = mutableMapOf<TvLibraryPill, Float>()
    var hasFocus by mutableStateOf(false)

    fun of(pill: TvLibraryPill): FocusRequester = requesters.getValue(pill)

    fun startOf(pill: TvLibraryPill): Float = starts[pill] ?: 0f

    fun place(
        pill: TvLibraryPill,
        start: Float,
    ) {
        starts[pill] = start
    }
}

@Composable
internal fun TvLibraryPills(
    state: LibraryBrowseUiState,
    focus: TvPillsFocus,
    /** Whose menu is open: it stays highlighted though the menu has focus. */
    open: TvLibraryPill?,
    hasShuffle: Boolean,
    onFocus: (TvLibraryPill) -> Unit,
    /** A key was pressed on it. */
    onUse: (TvLibraryPill) -> Unit,
    onPress: (TvLibraryPill) -> Unit,
    modifier: Modifier = Modifier,
) = Row(
    modifier
        .onFocusChanged { focus.hasFocus = it.hasFocus }
        .focusProperties {
            // Up from the posters would take the last one, and OK there starts playing something. Left from a
            // button in the middle of the page is on its way to the side menu.
            onEnter = {
                if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Left) {
                    focus.of(TvLibraryPill.SORT).requestFocus()
                }
            }
        }.focusGroup(),
    Arrangement.spacedBy(8.dp),
    Alignment.CenterVertically,
) {
    @Composable
    fun Pill(
        pill: TvLibraryPill,
        text: String,
        description: String,
        icon: ImageVector?,
        opensMenu: Boolean = false,
    ) {
        val interaction = remember { TvInteractionSource() }
        val highlighted = interaction.isHighlighted() || open == pill
        val shape = RoundedCornerShape(50)
        Row(
            Modifier
                .onGloballyPositioned { focus.place(pill, it.positionInParent().x) }
                .focusRequester(focus.of(pill))
                .onFocusChanged { if (it.isFocused) onFocus(pill) }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) onUse(pill)
                    false
                }.tvFocusRing(highlighted, shape)
                .background(SashimiCard, shape)
                .background(if (highlighted) SashimiAccent.copy(alpha = 0.24f) else Color.Transparent, shape)
                .tvClickable(interaction) { onPress(pill) }
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = description
                }.height(27.dp)
                .padding(horizontal = 10.dp),
            Arrangement.spacedBy(4.dp),
            Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, contentDescription = null, Modifier.size(15.dp))
            Text(text, Modifier.notSpoken(), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            if (opensMenu) Icon(Icons.Filled.ArrowDropDown, contentDescription = null, Modifier.size(15.dp))
        }
    }

    val sort = stringResource(state.sort.labelRes)
    Pill(TvLibraryPill.SORT, sort, stringResource(R.string.library_sort_spoken, sort), icon = null, opensMenu = true)
    // A random order has no direction; picking Random again draws a new one.
    if (state.sort.isDirectional) {
        val ascends = state.direction == SortDirection.ASCENDING
        val label = stringResource(state.direction.labelRes)
        Pill(TvLibraryPill.DIRECTION, label, label, if (ascends) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward)
    }
    val filter = filterLabel(state.filter, state.genre).asString()
    Pill(TvLibraryPill.FILTER, filter, stringResource(R.string.library_filter_spoken, filter), Icons.Filled.FilterList, opensMenu = true)
    Pill(TvLibraryPill.VIEW, stringResource(state.look.mode.labelRes), viewSpoken(state.look), state.look.mode.icon, opensMenu = true)
    val shuffle = stringResource(R.string.common_shuffle)
    if (hasShuffle) Pill(TvLibraryPill.SHUFFLE, shuffle, shuffle, Icons.Filled.Shuffle)
}

/** "View: Poster", "View: Poster, grouped by decade". */
@Composable
private fun viewSpoken(look: LibraryLook): String {
    val spoken =
        when (look.grouping) {
            LibraryGrouping.NONE -> R.string.library_view_spoken
            LibraryGrouping.DECADE -> R.string.library_view_grouped_decade
            LibraryGrouping.GENRE -> R.string.library_view_grouped_genre
            LibraryGrouping.PARENTAL_RATING -> R.string.library_view_grouped_parental_rating
            LibraryGrouping.STUDIO -> R.string.library_view_grouped_studio
        }
    return stringResource(spoken, stringResource(look.mode.labelRes))
}

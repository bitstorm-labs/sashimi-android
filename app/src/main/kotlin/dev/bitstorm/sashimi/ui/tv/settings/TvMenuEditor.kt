package dev.bitstorm.sashimi.ui.tv.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.home.SideMenu
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvFocusRing
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight

/** One entry of Home and the side menu. A null switch is a place it can't be. */
internal data class TvEditorRow(
    val id: String,
    val name: String,
    val isOnHome: Boolean?,
    val isInMenu: Boolean?,
    val note: String? = null,
)

private const val PART_NAME = 0
private const val PART_HOME = 1
private const val PART_MENU = 2

/**
 * The order of Home and the side menu, and what shows in each. OK on a name picks
 * it up, Up and Down move it, OK drops it and Back puts it back. Only a drop is
 * saved: a move at a time would send every step to the viewer's other devices.
 */
@Composable
internal fun TvMenuEditor(
    rows: List<TvEditorRow>,
    onMove: (id: String, toId: String) -> Unit,
    onToggleHome: (id: String) -> Unit,
    onToggleMenu: (id: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picked by remember { mutableStateOf<String?>(null) }

    // Where it would drop: before this row, or at the end. By name, since a sync can add or
    // remove rows meanwhile; [place] only stands in when that row has gone too.
    var beforeId by remember { mutableStateOf<String?>(null) }
    var place by remember { mutableIntStateOf(0) }
    var hasFocus by remember { mutableStateOf(false) }
    var lastId by rememberSaveable { mutableStateOf("") }
    var lastIndex by rememberSaveable { mutableIntStateOf(0) }
    var lastPart by rememberSaveable { mutableIntStateOf(PART_NAME) }
    val inUse = remember { FocusRequester() }
    val pickedRow = rows.firstOrNull { it.id == picked }
    val others = rows.filterNot { it.id == picked }

    fun placeNow(): Int {
        if (beforeId == null) return others.size
        return others.indexOfFirst { it.id == beforeId }.takeIf { it >= 0 } ?: place.coerceIn(0, others.size)
    }
    val shown = if (pickedRow == null) rows else others.toMutableList().apply { add(placeNow(), pickedRow) }
    val target = shown.firstOrNull { it.id == lastId } ?: shown.getOrNull(lastIndex.coerceAtMost(shown.lastIndex))

    LaunchedEffect(pickedRow == null) { if (pickedRow == null) picked = null }
    // The row in use went away: its neighbour takes the focus.
    val lostItsRow = remember(rows.map { it.id }) { hasFocus && rows.none { it.id == lastId } }
    LaunchedEffect(rows.map { it.id }) { if (lostItsRow) inUse.requestFocusWhenPlaced() }
    BackHandler(enabled = pickedRow != null) { picked = null }

    fun moveTo(to: Int) {
        place = to.coerceIn(0, others.size)
        beforeId = others.getOrNull(place)?.id
    }

    fun drop() {
        val id = pickedRow?.id ?: return
        val toId = rows[placeNow().coerceAtMost(rows.lastIndex)].id
        picked = null
        if (toId != id) onMove(id, toId)
    }

    Column(
        modifier
            .onFocusChanged { hasFocus = it.hasFocus }
            .focusProperties { onEnter = { inUse.requestFocus() } }
            .focusGroup()
            .onPreviewKeyEvent { event ->
                // A picked row goes where the arrows say; nothing else may take the focus.
                if (pickedRow == null || event.key !in Arrows) return@onPreviewKeyEvent false
                if (event.type == KeyEventType.KeyDown) {
                    if (event.key == Key.DirectionUp) moveTo(placeNow() - 1)
                    if (event.key == Key.DirectionDown) moveTo(placeNow() + 1)
                }
                true
            }.verticalScroll(rememberScrollState())
            .padding(top = 27.dp, bottom = TvMargins.Vertical),
        Arrangement.spacedBy(4.5.dp),
    ) {
        Title(stringResource(TvSettingsSection.HOME.titleRes))
        Text(
            stringResource(R.string.settings_tv_menu_help),
            color = SashimiTextSecondary,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
        )
        Row(Modifier.fillMaxWidth().padding(end = RowEnd)) {
            Spacer(Modifier.weight(1f))
            Heading(stringResource(R.string.settings_column_home))
            Heading(stringResource(R.string.settings_column_side_menu))
        }
        shown.forEach { row ->
            key(row.id) {
                fun part(part: Int) =
                    (if (row.id == target?.id && part == lastPart.coerceIn(row)) Modifier.focusRequester(inUse) else Modifier)
                        .onFocusChanged {
                            if (it.isFocused) {
                                lastId = row.id
                                lastIndex = shown.indexOf(row)
                                lastPart = part
                            }
                        }
                EditorRow(
                    row = row,
                    isPicked = row.id == picked,
                    place = shown.indexOf(row),
                    onPress = {
                        if (picked == row.id) {
                            drop()
                        } else {
                            place = rows.indexOf(row)
                            beforeId = rows.getOrNull(place + 1)?.id
                            picked = row.id
                        }
                    },
                    onToggleHome = { onToggleHome(row.id) },
                    onToggleMenu = { onToggleMenu(row.id) },
                    part = ::part,
                )
            }
        }
        Text(stringResource(R.string.home_menu_always_shown), Modifier.padding(top = 4.dp), color = SashimiTextSecondary, fontSize = 12.sp)
    }
}

/** The part to focus in a row that may lack the last one used. */
private fun Int.coerceIn(row: TvEditorRow): Int =
    when {
        this == PART_HOME && row.isOnHome == null -> PART_NAME
        this == PART_MENU && row.isInMenu == null -> PART_NAME
        else -> this
    }

private val Arrows = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)
private val RowHeight = 34.dp
private val SwitchWidth = 75.dp
private val RowEnd = 13.dp

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.width(SwitchWidth), color = SashimiTextSecondary, fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1)

@Composable
private fun EditorRow(
    row: TvEditorRow,
    isPicked: Boolean,
    place: Int,
    onPress: () -> Unit,
    onToggleHome: () -> Unit,
    onToggleMenu: () -> Unit,
    part: (Int) -> Modifier,
) {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(place) { if (isPicked) view.bringIntoView() }
    val pickedUp = stringResource(R.string.settings_picked_up, place + 1)
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    Row(
        Modifier
            .bringIntoViewRequester(view)
            // A row that lacks a circle ends early: Right there must not slip to another row's.
            .focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange() } }
            .focusGroup()
            .tvRowHighlight(highlighted || isPicked)
            .fillMaxWidth()
            .height(RowHeight)
            .padding(end = RowEnd),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            part(PART_NAME)
                .weight(1f)
                .fillMaxHeight()
                .tvClickable(interaction, onClick = onPress)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    if (isPicked) stateDescription = pickedUp
                }.padding(start = 13.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Icon(
                if (isPicked) Icons.Filled.UnfoldMore else Icons.Filled.DragHandle,
                contentDescription = null,
                Modifier.size(16.dp),
                tint = if (isPicked) Color.White else SashimiTextSecondary,
            )
            Text(row.name, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (row.note != null) Text(row.note, color = SashimiTextSecondary, fontSize = 11.5.sp, maxLines = 1)
        }
        Toggle(row.isOnHome, stringResource(R.string.settings_on_home, row.name), onToggleHome, part(PART_HOME))
        Toggle(row.isInMenu, stringResource(R.string.settings_in_side_menu, row.name), onToggleMenu, part(PART_MENU))
    }
}

@Composable
private fun Toggle(
    isOn: Boolean?,
    description: String,
    onToggle: () -> Unit,
    modifier: Modifier,
) = Box(Modifier.width(SwitchWidth), Alignment.Center) {
    if (isOn == null) {
        Text("—", Modifier.notSpoken(), color = SashimiTextSecondary, fontSize = 13.sp)
        return@Box
    }
    val interaction = remember { TvInteractionSource() }
    Box(
        modifier
            .tvFocusRing(interaction.isHighlighted(), CircleShape)
            .tvClickable(interaction, onClick = onToggle)
            .semantics {
                role = Role.Checkbox
                toggleableState = ToggleableState(isOn)
                contentDescription = description
            }.size(22.dp),
        Alignment.Center,
    ) {
        Icon(
            if (isOn) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
            contentDescription = null,
            Modifier.size(19.dp),
            tint = if (isOn) SashimiAccent else SashimiTextSecondary,
        )
    }
}

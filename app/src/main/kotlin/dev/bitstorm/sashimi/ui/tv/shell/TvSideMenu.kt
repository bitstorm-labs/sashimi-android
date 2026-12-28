package dev.bitstorm.sashimi.ui.tv.shell

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.util.AppVersion
import dev.bitstorm.sashimi.ui.home.label
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiAccentUnderWhite
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiBadge
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.util.asString

/** The strip the closed menu takes; pages start to the right of it, and the open menu covers them. */
val TvMenuClosedWidth = 84.dp
private val OpenWidth = 210.dp
private val EntryHeight = 27.dp
private val WidestGap = 8.dp
private const val CLOSED_ALPHA = 0.68f

/** One line of the side menu. */
data class TvMenuEntry(
    val key: String,
    val label: String,
    val icon: ImageVector,
)

/**
 * The side menu: a slim strip that opens over the page while it has focus.
 *
 * Moving onto an entry opens its section at once. That makes two things matter:
 * entering lands on [selectedKey] whichever entry is nearest, or arriving would
 * switch sections, and the list never scrolls, since scrolling carries focus
 * past entries and would open each one. A long list closes up its gaps instead.
 */
@Composable
fun TvSideMenu(
    entries: List<TvMenuEntry>,
    selectedKey: String,
    userName: String,
    version: String,
    isOpen: Boolean,
    /** The line of the open section. */
    selected: FocusRequester,
    /** The line at the foot, which opens the server list. */
    accountLine: FocusRequester,
    /** Focus is on its way back from the server list, so it belongs at the foot. */
    entersAtAccount: () -> Boolean,
    onOpenChange: (Boolean) -> Unit,
    onSelect: (TvMenuEntry) -> Unit,
    onLeave: () -> Unit,
    onOpenAccount: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val width by animateDpAsState(if (isOpen) OpenWidth else TvMenuClosedWidth, label = "menuWidth")
    Column(
        modifier
            .width(width)
            .fillMaxHeight()
            .background(Brush.verticalGradient(listOf(SashimiBackground, Color.Black)))
            .drawWithContent {
                drawContent()
                drawLine(Color.White.copy(alpha = 0.06f), Offset(size.width, 0f), Offset(size.width, size.height))
            }.onFocusChanged { onOpenChange(it.hasFocus) }
            .onPreviewKeyEvent { event ->
                val leaves = event.key == Key.DirectionRight
                if (leaves && event.type == KeyEventType.KeyDown) onLeave()
                leaves
            }.focusProperties { onEnter = { (if (entersAtAccount()) accountLine else selected).requestFocus() } }
            .focusGroup()
            .padding(start = TvMargins.Side, top = TvMargins.Vertical, bottom = TvMargins.Vertical, end = if (isOpen) 14.dp else 0.dp)
            .alpha(if (isOpen) 1f else CLOSED_ALPHA),
    ) {
        Header(isOpen)
        Entries(entries, selectedKey, isOpen, selected, onSelect, onLeave, Modifier.weight(1f))
        Account(userName, isOpen, onOpenAccount, Modifier.focusRequester(accountLine))
        Text(
            // The closed strip has room for "v0.34", not for "v0.34.2".
            "v" + AppVersion(version).let { if (isOpen) it.label.asString() else it.number.substringBeforeLast('.') },
            Modifier.padding(top = 3.dp),
            color = Color.White.copy(alpha = 0.45f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun Header(isOpen: Boolean) =
    Row(Modifier.height(38.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Image(painterResource(R.drawable.sashimi_mark), contentDescription = null, Modifier.width(if (isOpen) 42.dp else 31.dp))
        if (isOpen) Text("Sashimi", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false)
    }

@Composable
private fun Entries(
    entries: List<TvMenuEntry>,
    selectedKey: String,
    isOpen: Boolean,
    selected: FocusRequester,
    onSelect: (TvMenuEntry) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier,
) = BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
    val (height, gap) = entrySizes(entries.size, maxHeight)
    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
        entries.forEach { entry ->
            val isSelected = entry.key == selectedKey
            val interaction = remember(entry.key) { TvInteractionSource() }
            // Asked for even while closed: focus is what opens the menu, and one
            // that started listening afterwards would miss it.
            val hasFocus = interaction.isHighlighted()
            // A pointer doesn't open it.
            val isUnderPointer by interaction.collectIsHoveredAsState()
            MenuLine(
                highlighted = (isOpen && hasFocus) || isUnderPointer,
                modifier =
                    Modifier
                        .then(if (isSelected) Modifier.focusRequester(selected) else Modifier)
                        .onFocusChanged { if (it.isFocused && !isSelected) onSelect(entry) }
                        .tvClickable(interaction) {
                            // A pointer clicks without focusing first.
                            if (!isSelected) onSelect(entry)
                            onLeave()
                        }.semantics {
                            // Open as well: its words are still outside the menu when the focus comes to
                            // open it, and TalkBack passes over what has nothing to say.
                            contentDescription = entry.label
                            role = Role.Tab
                            this.selected = isSelected
                        },
                height = height,
            ) { highlighted ->
                val tint =
                    when {
                        highlighted -> Color.White
                        isSelected -> SashimiBadge
                        else -> Color.White.copy(alpha = 0.6f)
                    }
                Icon(entry.icon, contentDescription = null, Modifier.size(22.dp).padding(horizontal = 2.dp), tint = tint)
                if (isOpen) {
                    Text(
                        entry.label,
                        Modifier.notSpoken(),
                        color = tint,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun Account(
    userName: String,
    isOpen: Boolean,
    onOpenAccount: () -> Unit,
    modifier: Modifier,
) {
    val spoken = stringResource(R.string.home_switch_server_of, userName)
    val interaction = remember { TvInteractionSource() }
    val hasFocus = interaction.isHighlighted()
    val isUnderPointer by interaction.collectIsHoveredAsState()
    MenuLine(
        highlighted = (isOpen && hasFocus) || isUnderPointer,
        modifier =
            modifier.tvClickable(interaction, onClick = onOpenAccount).semantics {
                contentDescription = spoken
                role = Role.Button
            },
        height = 32.dp,
    ) {
        Box(
            Modifier
                .size(
                    26.dp,
                ).background(
                    Brush.linearGradient(listOf(SashimiAccentUnderWhite, SashimiAccentUnderWhite.copy(alpha = 0.6f))),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Person, contentDescription = null, Modifier.size(16.dp), tint = Color.White) }
        if (isOpen) {
            Column {
                Text(userName, Modifier.notSpoken(), fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1, softWrap = false)
                Text(
                    stringResource(R.string.home_switch_server),
                    Modifier.notSpoken(),
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

/** A line's highlight reaches a little left of its icon, into the page's margin. */
@Composable
private fun MenuLine(
    highlighted: Boolean,
    modifier: Modifier,
    height: Dp,
    content: @Composable (highlighted: Boolean) -> Unit,
) = Row(
    modifier
        .fillMaxWidth()
        .height(height)
        .drawBehind {
            if (!highlighted) return@drawBehind
            val outdent = 8.dp.toPx()
            val area = Size(size.width + outdent, size.height)
            val radius = CornerRadius(7.dp.toPx())
            drawRoundRect(SashimiAccent.copy(alpha = 0.22f), Offset(-outdent, 0f), area, radius)
            drawRoundRect(SashimiAccent, Offset(-outdent, 0f), area, radius, Stroke(1.5.dp.toPx()))
        },
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    verticalAlignment = Alignment.CenterVertically,
) { content(highlighted) }

/** The entries' height and the gap between them: gaps close first, then the entries themselves shrink. */
internal fun entrySizes(
    count: Int,
    available: Dp,
): Pair<Dp, Dp> {
    if (count <= 1) return EntryHeight to 0.dp
    val gap = ((available - EntryHeight * count) / (count - 1)).coerceIn(0.dp, WidestGap)
    val height = minOf(EntryHeight, (available - gap * (count - 1)) / count)
    return height to gap
}

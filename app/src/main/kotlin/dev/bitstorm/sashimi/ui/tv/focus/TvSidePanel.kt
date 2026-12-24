package dev.bitstorm.sashimi.ui.tv.focus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.tv.TvMargins

private val PanelColor = Color(0xFF1C1B21)
private val RowColor = Color(0xFF27272D)
private val CurrentTick = Color(0xFFB08AE0)

/** How a wide row shows it has focus: a ring around a tinted fill. */
@Composable
fun Modifier.tvRowHighlight(
    highlighted: Boolean,
    color: Color = SashimiCard,
    shape: Shape = RoundedCornerShape(7.dp),
): Modifier =
    tvFocusRing(highlighted, shape)
        .background(color, shape)
        .background(if (highlighted) SashimiAccent.copy(alpha = 0.24f) else Color.Transparent, shape)

/**
 * Slides over the right of a page: choices, or something opened. The arrows stay
 * in it. The caller removes it on [onDismiss] and moves focus back.
 */
@Composable
fun TvSidePanel(
    /** What it is, for TalkBack as it opens. */
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            // A pointer closes it from beside it, as it does any menu.
            .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
    ) {
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .ignoreHeldOk()
                .semantics { paneTitle = title }
                .width(380.dp)
                .fillMaxHeight()
                .background(PanelColor)
                .border(0.5.dp, Color.White.copy(alpha = 0.09f))
                .pointerInput(Unit) { detectTapGestures {} }
                .focusProperties { onExit = { if (requestedFocusDirection in TvArrows) cancelFocusChange() } }
                .focusGroup()
                .padding(start = 24.dp, end = TvMargins.Side),
            content = content,
        )
    }
}

/** Red enough to say what it does, light enough to read on a panel. */
private val DestructiveColor = Color(0xFFFF7B72)

/** Something a side panel can do. */
@Composable
internal fun TvPanelLine(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isDestructive: Boolean = false,
) {
    val interaction = remember { TvInteractionSource() }
    val color = if (isDestructive) DestructiveColor else Color.White
    Row(
        modifier
            .tvRowHighlight(interaction.isHighlighted())
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .fillMaxWidth()
            .heightIn(min = 38.dp)
            .padding(horizontal = 13.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(17.dp), tint = color)
        Text(text, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** A side panel of choices. Focus starts on the current one. */
@Composable
fun TvChoicePanel(
    title: String,
    rows: List<TvMenuRow>,
    onDismiss: () -> Unit,
) = TvSidePanel(title, onDismiss) {
    val first = remember { FocusRequester() }
    val firstIndex = rows.indexOfFirst { it.isCurrent }.coerceAtLeast(0)
    LaunchedEffect(Unit) { first.requestFocus() }
    Text(title, Modifier.padding(top = 27.dp, bottom = 9.dp), fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold)
    Column(
        // Room for the first and last row's glow inside what scrolls.
        Modifier.verticalScroll(rememberScrollState()).padding(top = 5.dp, bottom = TvMargins.Vertical),
        Arrangement.spacedBy(6.dp),
    ) {
        rows.forEachIndexed { index, row ->
            val interaction = remember { TvInteractionSource() }
            Row(
                (if (index == firstIndex) Modifier.focusRequester(first) else Modifier)
                    .tvRowHighlight(interaction.isHighlighted(), RowColor)
                    .tvClickable(interaction, onClick = row.onClick)
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        selected = row.isCurrent
                    }.fillMaxWidth()
                    .heightIn(min = 35.dp)
                    .padding(horizontal = 13.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                Text(
                    row.label,
                    Modifier.weight(1f),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.isCurrent) Icon(Icons.Filled.CheckCircle, contentDescription = null, Modifier.size(18.dp), tint = CurrentTick)
            }
        }
    }
}

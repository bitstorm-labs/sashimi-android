package dev.bitstorm.sashimi.ui.tv.focus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary

internal val TvPanelColor = Color(0xF71F1F24)
private val PanelShape = RoundedCornerShape(12.dp)
private val RowShape = RoundedCornerShape(6.dp)

data class TvMenuRow(
    val label: String,
    val icon: ImageVector? = null,
    /** The current choice, ticked and focused first. */
    val isCurrent: Boolean = false,
    /** Starts a new group, under a line. */
    val startsGroup: Boolean = false,
    /** The new group's name, above it. */
    val groupTitle: String? = null,
    val onClick: () -> Unit,
)

/**
 * A panel of choices over the page. Focus can't leave it except by choosing or
 * Back; the caller removes it and puts focus back where it came from.
 */
@Composable
fun TvMenu(
    /** Null where the button above it says enough. */
    title: String?,
    rows: List<TvMenuRow>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 300.dp,
) {
    BackHandler(onBack = onDismiss)
    val first = remember { FocusRequester() }
    val firstIndex = rows.indexOfFirst { it.isCurrent }.coerceAtLeast(0)
    LaunchedEffect(Unit) { first.requestFocus() }
    // A tick column only where something can be ticked.
    val hasTicks = rows.any { it.isCurrent }
    Column(
        modifier
            .ignoreHeldOk()
            .semantics { if (title != null) paneTitle = title }
            .background(TvPanelColor, PanelShape)
            .border(0.5.dp, Color.White.copy(alpha = 0.09f), PanelShape)
            .padding(horizontal = 6.dp, vertical = 7.dp),
    ) {
        if (title != null) {
            Text(
                title,
                Modifier.padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 5.dp),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(
            Modifier
                // Arrows stop at the ends; the caller may still move focus away to close it.
                .focusProperties { onExit = { if (requestedFocusDirection in TvArrows) cancelFocusChange() } }
                .focusGroup()
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState()),
        ) {
            rows.forEachIndexed { index, row ->
                if (row.startsGroup) HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), 0.5.dp, DividerColor)
                row.groupTitle?.let {
                    Text(
                        it,
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        color = SashimiTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                MenuRow(row, hasTicks, if (index == firstIndex) Modifier.focusRequester(first) else Modifier)
            }
        }
    }
}

@Composable
private fun MenuRow(
    row: TvMenuRow,
    hasTicks: Boolean,
    modifier: Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    val highlighted = interaction.isHighlighted()
    Row(
        modifier
            .padding(horizontal = 1.dp, vertical = 1.dp)
            .fillMaxWidth()
            .then(
                if (highlighted) {
                    Modifier.background(SashimiAccent.copy(alpha = 0.32f), RowShape).border(1.5.dp, SashimiAccent, RowShape)
                } else {
                    Modifier
                },
            ).tvClickable(interaction, onClick = row.onClick)
            .semantics {
                role = Role.Button
                if (hasTicks) selected = row.isCurrent
            }.height(30.dp)
            .padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // One column for ticks and icons, so the words line up.
        val icon = if (row.isCurrent) Icons.Filled.Check else row.icon
        if (icon != null) {
            Icon(icon, contentDescription = null, Modifier.size(17.dp))
        } else if (hasTicks) {
            Spacer(Modifier.width(17.dp))
        }
        Text(row.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal val TvArrows = setOf(FocusDirection.Up, FocusDirection.Down, FocusDirection.Left, FocusDirection.Right)
private val DividerColor = Color.White.copy(alpha = 0.13f)

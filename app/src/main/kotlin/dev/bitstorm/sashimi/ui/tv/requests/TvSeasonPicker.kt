package dev.bitstorm.sashimi.ui.tv.requests

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.seerr.SeerrSeasonPlan
import dev.bitstorm.sashimi.ui.requests.buttonWords
import dev.bitstorm.sashimi.ui.requests.detailWords
import dev.bitstorm.sashimi.ui.requests.titleWords
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.theme.SashimiTextTertiary
import dev.bitstorm.sashimi.ui.tv.focus.TvArrows
import dev.bitstorm.sashimi.ui.tv.focus.TvButton
import dev.bitstorm.sashimi.ui.tv.focus.TvButtonStyle
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvPanelColor
import dev.bitstorm.sashimi.ui.tv.focus.ignoreHeldOk
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import dev.bitstorm.sashimi.ui.util.asString

/**
 * Which seasons to ask for. The missing ones are ticked, the others are listed
 * but can't be changed. The caller removes it and moves focus back.
 */
@Composable
internal fun TvSeasonPicker(
    title: String,
    initial: SeerrSeasonPlan,
    onDismiss: () -> Unit,
    onRequest: (SeerrSeasonPlan) -> Unit,
) {
    BackHandler(onBack = onDismiss)
    var plan by remember(initial) { mutableStateOf(initial) }
    val first = remember { FocusRequester() }
    val request = remember { FocusRequester() }
    val hasAll = plan.missing.size > 1 && plan.partialRequestsEnabled
    val firstRow = plan.rows.firstOrNull { it.isPickable }?.id
    // Where a show is only requested whole, there is nothing to pick.
    LaunchedEffect(Unit) { (if (hasAll || firstRow != null) first else request).requestFocus() }
    val isReady = plan.requestSeasons.isNotEmpty()
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), Alignment.Center) {
        val shape = RoundedCornerShape(12.dp)
        Column(
            Modifier
                .ignoreHeldOk()
                .width(500.dp)
                .background(TvPanelColor, shape)
                .border(0.5.dp, Color.White.copy(alpha = 0.09f), shape)
                .focusProperties { onExit = { if (requestedFocusDirection in TvArrows) cancelFocusChange() } }
                .focusGroup()
                .padding(vertical = 22.dp, horizontal = 25.dp),
        ) {
            Text(title, fontSize = 19.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Column(
                // Room for the first and last row's glow inside what scrolls.
                Modifier
                    .padding(top = 8.dp)
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 5.dp, horizontal = 2.dp),
                Arrangement.spacedBy(6.dp),
            ) {
                if (hasAll) {
                    SeasonLine(
                        stringResource(R.string.requests_all_missing_seasons),
                        plan.missing.size.toString(),
                        isOn = plan.allMissingSelected,
                        canChange = true,
                        onClick = { plan = plan.setAllMissing(!plan.allMissingSelected) },
                        Modifier.focusRequester(first),
                    )
                }
                plan.rows.forEach { row ->
                    key(row.id) {
                        SeasonLine(
                            row.titleWords().asString(),
                            row.detailWords()?.asString().orEmpty(),
                            isOn = row.seasons.all { it in plan.selected },
                            canChange = row.isPickable,
                            onClick = { row.seasons.forEach { plan = plan.toggle(it) } },
                            if (!hasAll && row.id == firstRow) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                }
            }
            // Down from the wide rows above goes to the nearest button otherwise, which can be Cancel.
            val buttons = Modifier.focusProperties { onEnter = { request.requestFocus() } }.focusGroup()
            Row(buttons.padding(top = 14.dp), Arrangement.spacedBy(14.dp)) {
                TvButton(
                    plan.buttonWords().asString(),
                    onClick = { if (isReady) onRequest(plan) },
                    Modifier.focusRequester(request),
                    icon = Icons.Filled.Add,
                    style = if (isReady) TvButtonStyle.Prominent else TvButtonStyle.OnCard,
                )
                TvButton(stringResource(R.string.common_cancel), onDismiss, icon = Icons.Filled.Close, style = TvButtonStyle.OnCard)
            }
        }
    }
}

@Composable
private fun SeasonLine(
    title: String,
    detail: String,
    isOn: Boolean,
    canChange: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val interaction = remember { TvInteractionSource() }
    Row(
        modifier
            .tvRowHighlight(interaction.isHighlighted())
            .tvClickable(interaction) { if (canChange) onClick() }
            .semantics(mergeDescendants = true) {
                role = Role.Checkbox
                toggleableState = ToggleableState(isOn)
                if (!canChange) disabled()
            }.fillMaxWidth()
            .height(37.dp)
            .padding(horizontal = 13.dp),
        Arrangement.spacedBy(11.dp),
        Alignment.CenterVertically,
    ) {
        Icon(
            if (isOn) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
            contentDescription = null,
            Modifier.size(18.dp),
            tint =
                if (!canChange) {
                    SashimiTextTertiary
                } else if (isOn) {
                    SashimiAccent
                } else {
                    SashimiTextSecondary
                },
        )
        Text(
            title,
            Modifier.weight(1f),
            color = if (canChange) Color.White else SashimiTextTertiary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(detail, color = if (canChange) SashimiTextSecondary else SashimiTextTertiary, fontSize = 12.5.sp)
    }
}

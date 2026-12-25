package dev.bitstorm.sashimi.ui.tv.channels

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.core.channels.ChannelReminder
import dev.bitstorm.sashimi.core.channels.ChannelReminders
import dev.bitstorm.sashimi.ui.channels.CARD_CLOCK_MS
import dev.bitstorm.sashimi.ui.channels.KeepRemindersCurrent
import dev.bitstorm.sashimi.ui.channels.REMINDER_SHOWS_MS
import dev.bitstorm.sashimi.ui.channels.ReminderUi
import dev.bitstorm.sashimi.ui.channels.airs
import dev.bitstorm.sashimi.ui.channels.rememberNow
import dev.bitstorm.sashimi.ui.channels.status
import dev.bitstorm.sashimi.ui.remote.MessageBackground
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.TvDialog
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvPageFocus
import dev.bitstorm.sashimi.ui.tv.focus.TvPanelLine
import dev.bitstorm.sashimi.ui.tv.focus.TvSidePanel
import dev.bitstorm.sashimi.ui.tv.focus.announced
import dev.bitstorm.sashimi.ui.tv.focus.isHighlighted
import dev.bitstorm.sashimi.ui.tv.focus.notSpoken
import dev.bitstorm.sashimi.ui.tv.focus.requestFocusWhenPlaced
import dev.bitstorm.sashimi.ui.tv.focus.tvClickable
import dev.bitstorm.sashimi.ui.tv.focus.tvRowHighlight
import kotlinx.coroutines.delay

/**
 * [page] with a reminder that is due. Anywhere in the app it asks; over a film it only says so for a
 * while and takes no key, and asks when the viewer comes out in time.
 */
@Composable
internal fun WithTvReminders(
    reminders: ChannelReminders,
    isPlaying: Boolean,
    onWatch: (channelId: String) -> Unit,
    page: @Composable () -> Unit,
) {
    KeepRemindersCurrent(reminders)
    val due by reminders.due.collectAsStateWithLifecycle()
    val now = rememberNow(CARD_CLOCK_MS)
    val pageFocus = remember { FocusRequester() }
    val isAsking by rememberUpdatedState(due != null && !isPlaying)
    Box {
        Box(Modifier.focusRequester(pageFocus).focusGroup()) { TvPageFocus({ isAsking }, page) }
        val reminder = due ?: return@Box
        if (isPlaying) {
            key(reminder) { Passing(reminder, reminder.status(now), Modifier.align(Alignment.TopCenter)) }
        } else {
            TvDialog(
                title = reminder.title,
                text = reminder.status(now),
                dismissLabel = "Not Now",
                onDismiss = {
                    reminders.dismiss()
                    pageFocus.requestFocus()
                },
                confirmLabel = "Watch",
                onConfirm = {
                    reminders.dismiss()
                    onWatch(reminder.channelId)
                },
            )
        }
    }
}

@Composable
private fun Passing(
    reminder: ChannelReminder,
    status: String,
    modifier: Modifier,
) {
    var isShown by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(REMINDER_SHOWS_MS)
        isShown = false
    }
    if (!isShown) return
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .padding(TvMargins.Side, TvMargins.Vertical)
            .widthIn(max = 560.dp)
            .background(MessageBackground, shape)
            .border(0.5.dp, Color.White.copy(alpha = 0.09f), shape)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 18.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Notifications, contentDescription = null, Modifier.size(22.dp), tint = SashimiLink)
        Column {
            Text(
                reminder.title,
                color = SashimiTextPrimary,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(status, color = SashimiTextSecondary, fontSize = 13.sp)
        }
    }
}

/** Every reminder that is set. OK takes one back, and the last one closes it. */
@Composable
internal fun TvRemindersPanel(
    reminders: ReminderUi,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
) = TvSidePanel(onDismiss) {
    var place by remember { mutableStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(reminders.all.size) { if (reminders.all.isEmpty()) onDismiss() else focus.requestFocusWhenPlaced() }
    Text(
        "Reminders",
        Modifier.announced("Reminders", "Select one to remove it").padding(top = 27.dp),
        fontSize = 19.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Bold,
    )
    Text("Select one to remove it", Modifier.notSpoken().padding(bottom = 9.dp), color = SashimiTextSecondary, fontSize = 12.sp)
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 5.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        reminders.all.forEachIndexed { index, reminder ->
            val interaction = remember { TvInteractionSource() }
            Column(
                (if (index == place.coerceAtMost(reminders.all.lastIndex)) Modifier.focusRequester(focus) else Modifier)
                    .tvRowHighlight(interaction.isHighlighted())
                    .tvClickable(interaction) {
                        place = index
                        reminders.onRemove(reminder)
                    }.semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = "Remove ${reminder.title}, ${reminder.airs(use24Hour)}"
                    }.padding(horizontal = 13.dp, vertical = 6.dp),
            ) {
                Text(
                    reminder.title,
                    Modifier.notSpoken(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(reminder.airs(use24Hour), Modifier.notSpoken(), color = SashimiTextSecondary, fontSize = 11.5.sp, maxLines = 1)
            }
        }
    }
    TvPanelLine("Clear All", Icons.Filled.Delete, reminders.onClear, Modifier.padding(vertical = TvMargins.Vertical), isDestructive = true)
}

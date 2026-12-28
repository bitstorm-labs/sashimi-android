package dev.bitstorm.sashimi.ui.tv.channels

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelReminder
import dev.bitstorm.sashimi.core.channels.ChannelReminders
import dev.bitstorm.sashimi.ui.channels.CARD_CLOCK_MS
import dev.bitstorm.sashimi.ui.channels.KeepRemindersCurrent
import dev.bitstorm.sashimi.ui.channels.REMINDER_SHOWS_MS
import dev.bitstorm.sashimi.ui.channels.ReminderUi
import dev.bitstorm.sashimi.ui.channels.airs
import dev.bitstorm.sashimi.ui.channels.airsSpoken
import dev.bitstorm.sashimi.ui.channels.rememberNow
import dev.bitstorm.sashimi.ui.channels.status
import dev.bitstorm.sashimi.ui.channels.statusSpoken
import dev.bitstorm.sashimi.ui.remote.MessageBackground
import dev.bitstorm.sashimi.ui.theme.SashimiLink
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.tv.TvMargins
import dev.bitstorm.sashimi.ui.tv.focus.OkKeys
import dev.bitstorm.sashimi.ui.tv.focus.TvInteractionSource
import dev.bitstorm.sashimi.ui.tv.focus.TvPanelColor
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
    val asked = due?.takeIf { !isPlaying }
    val answer = { reminder: ChannelReminder, watches: Boolean ->
        reminders.dismiss()
        if (watches) onWatch(reminder.channelId)
    }
    val resources = LocalContext.current.resources
    val question = remember(asked) { asked?.let { ReminderQuestion { watches -> answer(it, watches) } } }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { question?.onKey(it) == true }) {
        page()
        due?.takeIf { isPlaying }?.let {
            key(
                it,
            ) { Passing(it, it.status(now, resources), it.statusSpoken(now, resources), reminders::passed) }
        }
        if (asked != null && question != null) Asking(asked, asked.status(now, resources), asked.statusSpoken(now, resources), question)
    }
}

/**
 * The remote, while a reminder asks. It can come over anything, so nothing under it gives up its focus:
 * the open page, panel or menu has no way to find its place again. The keys come here instead.
 */
private class ReminderQuestion(
    val onAnswer: (watches: Boolean) -> Unit,
) {
    var isOnWatch by mutableStateOf(false)
        private set
    private var isPressed = false

    /** Back has its own way ([BackHandler]). */
    fun onKey(event: KeyEvent): Boolean {
        if (event.key == Key.Back) return false
        val isNew = event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
        when {
            // A key held since before, and its release, answer nothing.
            event.key in OkKeys && isNew -> isPressed = true
            event.key in OkKeys && event.type == KeyEventType.KeyUp && isPressed -> onAnswer(isOnWatch)
            event.key == Key.DirectionRight && isNew -> isOnWatch = true
            event.key == Key.DirectionLeft && isNew -> isOnWatch = false
        }
        return true
    }
}

@Composable
private fun Asking(
    reminder: ChannelReminder,
    status: String,
    spoken: String,
    question: ReminderQuestion,
) {
    BackHandler { question.onAnswer(false) }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures {} },
        Alignment.Center,
    ) {
        val shape = RoundedCornerShape(12.dp)
        Column(
            Modifier
                .width(420.dp)
                .background(TvPanelColor, shape)
                .border(0.5.dp, Color.White.copy(alpha = 0.09f), shape)
                .padding(20.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            Text(
                reminder.title,
                Modifier.announced(reminder.title, spoken),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(status, Modifier.notSpoken(), color = SashimiTextSecondary, fontSize = 14.sp)
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(14.dp)) {
                Answer(stringResource(R.string.player_reminder_not_now), isCurrent = !question.isOnWatch) { question.onAnswer(false) }
                Answer(stringResource(R.string.player_guide_watch), isCurrent = question.isOnWatch) { question.onAnswer(true) }
            }
        }
    }
}

@Composable
private fun Answer(
    text: String,
    isCurrent: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { TvInteractionSource() }
    val shape = RoundedCornerShape(7.dp)
    Box(
        Modifier
            .tvRowHighlight(isCurrent || interaction.isHighlighted(), shape = shape)
            .focusProperties { canFocus = false }
            .tvClickable(interaction, onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                // Said as the remote comes to it: there is no focus for TalkBack to follow.
                if (isCurrent) liveRegion = LiveRegionMode.Polite
            }.height(38.dp)
            .padding(horizontal = 18.dp),
        Alignment.Center,
    ) { Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun Passing(
    reminder: ChannelReminder,
    status: String,
    spoken: String,
    onPassed: () -> Unit,
) = Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
    var isShown by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(REMINDER_SHOWS_MS)
        isShown = false
        onPassed()
    }
    if (!isShown) return@Box
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .padding(TvMargins.Side, TvMargins.Vertical)
            .widthIn(max = 560.dp)
            .background(MessageBackground, shape)
            .border(0.5.dp, Color.White.copy(alpha = 0.09f), shape)
            .announced(reminder.title, spoken)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Notifications, contentDescription = null, Modifier.size(22.dp), tint = SashimiLink)
        Column {
            Text(
                reminder.title,
                Modifier.notSpoken(),
                color = SashimiTextPrimary,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(status, Modifier.notSpoken(), color = SashimiTextSecondary, fontSize = 13.sp)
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
    val heading = stringResource(R.string.player_reminders)
    val hint = stringResource(R.string.player_reminders_select_to_remove)
    val resources = LocalContext.current.resources
    Text(
        heading,
        Modifier.announced(heading, hint).padding(top = 27.dp),
        fontSize = 19.sp,
        lineHeight = 23.sp,
        fontWeight = FontWeight.Bold,
    )
    Text(hint, Modifier.notSpoken().padding(bottom = 9.dp), color = SashimiTextSecondary, fontSize = 12.sp)
    Column(
        Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 5.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        reminders.all.forEachIndexed { index, reminder ->
            val interaction = remember { TvInteractionSource() }
            val remove =
                stringResource(R.string.player_reminder_remove_spoken, reminder.title, reminder.airsSpoken(use24Hour, resources))
            Column(
                (if (index == place.coerceAtMost(reminders.all.lastIndex)) Modifier.focusRequester(focus) else Modifier)
                    .tvRowHighlight(interaction.isHighlighted())
                    .tvClickable(interaction) {
                        place = index
                        reminders.onRemove(reminder)
                    }.semantics(mergeDescendants = true) {
                        role = Role.Button
                        contentDescription = remove
                    }.fillMaxWidth()
                    .padding(horizontal = 13.dp, vertical = 6.dp),
            ) {
                Text(
                    reminder.title,
                    Modifier.notSpoken(),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    reminder.airs(use24Hour, resources),
                    Modifier.notSpoken(),
                    color = SashimiTextSecondary,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                )
            }
        }
    }
    TvPanelLine(
        stringResource(R.string.player_reminders_clear_all),
        Icons.Filled.Delete,
        reminders.onClear,
        Modifier.padding(vertical = TvMargins.Vertical),
        isDestructive = true,
    )
}

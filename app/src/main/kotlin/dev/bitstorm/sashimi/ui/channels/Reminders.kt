package dev.bitstorm.sashimi.ui.channels

import android.content.res.Resources
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelReminder
import dev.bitstorm.sashimi.core.channels.ChannelReminders
import dev.bitstorm.sashimi.core.channels.Programme
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.remote.MessageBackground
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextPrimary
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary
import dev.bitstorm.sashimi.ui.util.Formatting
import kotlinx.coroutines.delay
import java.time.Instant

/** The reminders as the guide needs them. */
internal class ReminderUi(
    val all: List<ChannelReminder> = emptyList(),
    val onToggle: (VirtualChannel, Programme) -> Unit = { _, _ -> },
    val onRemove: (ChannelReminder) -> Unit = {},
    val onClear: () -> Unit = {},
) {
    fun isSet(
        channel: VirtualChannel,
        programme: Programme,
    ) = all.any { it.isFor(channel.id, programme.start) }
}

@Composable
internal fun rememberReminderUi(
    reminders: ChannelReminders,
    /** Asks for what a reminder needs before one is set. */
    before: (() -> Unit) -> Unit = { it() },
): ReminderUi {
    val all by reminders.reminders.collectAsStateWithLifecycle()
    return ReminderUi(
        all,
        onToggle = { channel, programme ->
            if (all.any { it.isFor(channel.id, programme.start) }) {
                reminders.toggle(channel, programme)
            } else {
                before { reminders.toggle(channel, programme) }
            }
        },
        reminders::remove,
        reminders::clearAll,
    )
}

/** How long one that nobody answers stays over what is on screen. */
internal const val REMINDER_SHOWS_MS = 45_000L
private const val REMINDER_TICK_MS = 20_000L

/** "Starts in 5 min on Late Films", "On now on Late Films". */
internal fun ChannelReminder.status(
    now: Instant,
    resources: Resources,
): String {
    val minutes = minutesLeft(start, now)
    return if (minutes > 0) {
        resources.getString(R.string.player_reminder_starts_in, minutes, channelName)
    } else {
        resources.getString(R.string.player_reminder_on_now, channelName)
    }
}

/** [status] for a screen reader: "Starts in 4 minutes on Late Films". */
internal fun ChannelReminder.statusSpoken(
    now: Instant,
    resources: Resources,
): String {
    val minutes = minutesLeft(start, now)
    if (minutes <= 0) return status(now, resources)
    val wait = Formatting.spoken(minutes * SECONDS_PER_MINUTE).resolve(resources)
    return resources.getString(R.string.channels_reminder_starts_in_spoken, wait, channelName)
}

/** [airs] for a screen reader: "Saturday, December 27, 6:00 PM, Late Films". */
internal fun ChannelReminder.airsSpoken(
    use24Hour: Boolean,
    resources: Resources,
): String = resources.getString(R.string.player_reminder_airs_spoken, wholeDay(start), clockTime(start, use24Hour), channelName)

/** "Sat, Dec 27 · 6:00 PM · Late Films". */
internal fun ChannelReminder.airs(
    use24Hour: Boolean,
    resources: Resources,
): String = resources.getString(R.string.player_reminder_airs, shortDay(start), clockTime(start, use24Hour), channelName)

/** Looks for a reminder that is due for as long as the app is on screen, and not in a small window over another. */
@Composable
internal fun KeepRemindersCurrent(
    reminders: ChannelReminders,
    isInPip: Boolean = false,
) {
    if (isInPip) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(reminders) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            reminders.isOnScreen = true
            try {
                while (true) {
                    reminders.tick()
                    delay(REMINDER_TICK_MS)
                }
            } finally {
                reminders.isOnScreen = false
            }
        }
    }
}

/** While [channelId] plays, nobody needs to be told what starts on it. */
@Composable
internal fun NoRemindersFor(channelId: String?) {
    if (channelId == null) return
    DisposableEffect(channelId) {
        ServiceLocator.reminders.watches(channelId)
        onDispose { ServiceLocator.reminders.leaves(channelId) }
    }
}

/** A reminder that is due, over every screen and the player: a tap goes there. */
@Composable
internal fun ReminderBanner(
    reminders: ChannelReminders,
    onWatch: (channelId: String) -> Unit,
    modifier: Modifier = Modifier,
    isInPip: Boolean = false,
) {
    KeepRemindersCurrent(reminders, isInPip)
    val due by reminders.due.collectAsStateWithLifecycle()
    LaunchedEffect(due) {
        if (due == null) return@LaunchedEffect
        delay(REMINDER_SHOWS_MS)
        reminders.dismiss()
    }
    // What leaves still has its words.
    val last = remember { arrayOfNulls<ChannelReminder>(1) }
    due?.let { last[0] = it }
    val now = rememberNow(CARD_CLOCK_MS)
    val resources = LocalContext.current.resources
    val watch = stringResource(R.string.player_guide_watch)
    AnimatedVisibility(
        due != null && !isInPip,
        modifier.safeDrawingPadding().padding(16.dp),
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut(),
    ) {
        val reminder = last[0] ?: return@AnimatedVisibility
        Row(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MessageBackground.copy(alpha = 1f))
                .clickable(onClickLabel = watch) {
                    reminders.dismiss()
                    onWatch(reminder.channelId)
                }.semantics { liveRegion = LiveRegionMode.Polite }
                .padding(start = 18.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Notifications, contentDescription = null, Modifier.size(22.dp), tint = SashimiAccent)
            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                Text(
                    reminder.title,
                    color = SashimiTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(reminder.status(now, resources), color = SashimiTextSecondary, fontSize = 13.sp)
            }
            Text(watch, color = SashimiAccent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            IconButton(reminders::dismiss) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.player_dismiss), tint = Color.White)
            }
        }
    }
}

/** Every reminder that is set, to take one back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemindersSheet(
    reminders: ReminderUi,
    use24Hour: Boolean,
    onDismiss: () -> Unit,
) = ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SashimiCard) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(
            stringResource(R.string.player_reminders),
            color = SashimiTextPrimary,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        TextButton({
            reminders.onClear()
            onDismiss()
        }) { Text(stringResource(R.string.player_reminders_clear_all)) }
    }
    LazyColumn(Modifier.padding(bottom = 24.dp)) {
        items(reminders.all) { reminder ->
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(reminder.title, color = SashimiTextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(reminder.airs(use24Hour, LocalContext.current.resources), color = SashimiTextSecondary, fontSize = 13.sp)
                }
                IconButton({
                    reminders.onRemove(reminder)
                    if (reminders.all.size == 1) onDismiss()
                }) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.player_reminder_remove, reminder.title),
                        tint = SashimiTextSecondary,
                    )
                }
            }
        }
    }
}

package dev.bitstorm.sashimi.reminders

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.bitstorm.sashimi.MainActivity
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.channels.ChannelReminder
import dev.bitstorm.sashimi.core.channels.ChannelReminders
import dev.bitstorm.sashimi.core.channels.ReminderAlarm
import dev.bitstorm.sashimi.core.deeplink.DeepLinkResolver
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.ui.channels.clockTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant

/**
 * When to have Android call for something at [at]. The only alarm that also comes to a phone lying
 * still, without a permission, may be late by three quarters of the time until it (from Android 12 on
 * no more than an hour). So one far ahead is set early enough to never miss [at], and again from there.
 */
internal fun callFor(
    at: Instant,
    now: Instant,
): Instant {
    val left = Duration.between(now, at)
    if (left <= MAX_LATE.multipliedBy(4).dividedBy(3)) return at
    return now + left.multipliedBy(4).dividedBy(7)
}

private val MAX_LATE = ChannelReminders.NOTIFICATION_LEAD

private fun canNotify(context: Context): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    val isAllowed =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    return isAllowed &&
        manager.areNotificationsEnabled() &&
        // Null before the first one.
        manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
}

/** Has Android call [ReminderReceiver]. */
internal class AndroidReminderAlarm(
    private val context: Context,
) : ReminderAlarm {
    override fun canNotify() = canNotify(context)

    override fun set(at: Instant?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val call =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, ReminderReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        if (at == null) {
            alarms.cancel(call)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, callFor(at, Instant.now()).toEpochMilli(), call)
        }
    }
}

/** For a reminder while the app isn't open. A restart of the phone forgets alarms, so it comes here too. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val result = goAsync()
        ServiceLocator.appScope.launch(Dispatchers.Main) {
            try {
                // Whose reminders these are is read from the disk first.
                val isKnown = withTimeoutOrNull(RESTORE_TIMEOUT_MS) { ServiceLocator.useReminderAccount() } != null
                if (isKnown) {
                    ServiceLocator.reminders.takeForNotification().forEach {
                        notify(
                            context,
                            it,
                            ServiceLocator.appSettings.use24HourTime.value,
                            ServiceLocator.serverClock.now(),
                        )
                    }
                }
            } finally {
                result.finish()
            }
        }
    }

    private companion object {
        const val RESTORE_TIMEOUT_MS = 8_000L
    }
}

private const val CHANNEL = "channel_reminders"

internal fun notify(
    context: Context,
    reminder: ChannelReminder,
    use24Hour: Boolean,
    /** By the server's clock, as [reminder]'s start is. */
    now: Instant,
) {
    if (!canNotify(context)) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL, context.getString(R.string.player_notification_channel), NotificationManager.IMPORTANCE_HIGH),
    )
    val id = "${reminder.channelId}-${reminder.start}".hashCode()
    val watch =
        Intent(Intent.ACTION_VIEW, Uri.parse(DeepLinkResolver.channelLink(reminder.channelId)), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    manager.notify(
        id,
        NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(reminder.title)
            .setContentText(
                context.getString(R.string.player_notification_starts, clockTime(reminder.start, use24Hour), reminder.channelName),
            ).setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(PendingIntent.getActivity(context, id, watch, PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            // Gone once it's too late to join.
            .setTimeoutAfter((Duration.between(now, reminder.start) + ChannelReminders.GRACE).toMillis().coerceAtLeast(1))
            .build(),
    )
}

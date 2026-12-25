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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dev.bitstorm.sashimi.MainActivity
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

/** Has Android call [ReminderReceiver], within ten minutes of the time: calling on the minute is for alarm clocks. */
internal class AndroidReminderAlarm(
    private val context: Context,
) : ReminderAlarm {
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
            alarms.setWindow(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), ChannelReminders.NOTIFICATION_LEAD.toMillis(), call)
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
                val isOpen =
                    ProcessLifecycleOwner
                        .get()
                        .lifecycle.currentState
                        .isAtLeast(Lifecycle.State.STARTED)
                // On screen the app says it itself.
                if (isKnown && !isOpen) {
                    ServiceLocator.reminders.takeForNotification().forEach { notify(context, it, ServiceLocator.appSettings.use24HourTime.value) }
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
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "SashimiTV reminders", NotificationManager.IMPORTANCE_HIGH))
    val id = "${reminder.channelId}-${reminder.start}".hashCode()
    val watch =
        Intent(Intent.ACTION_VIEW, Uri.parse(DeepLinkResolver.channelLink(reminder.channelId)), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    manager.notify(
        id,
        NotificationCompat
            .Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(reminder.title)
            .setContentText("Starts at ${clockTime(reminder.start, use24Hour)} on ${reminder.channelName}.")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(PendingIntent.getActivity(context, id, watch, PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            // Gone once it's too late to join.
            .setTimeoutAfter((Duration.between(Instant.now(), reminder.start) + ChannelReminders.GRACE).toMillis().coerceAtLeast(1))
            .build(),
    )
}

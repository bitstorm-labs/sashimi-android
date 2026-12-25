package dev.bitstorm.sashimi

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.channels.ChannelReminder
import dev.bitstorm.sashimi.reminders.AndroidReminderAlarm
import dev.bitstorm.sashimi.reminders.ReminderReceiver
import dev.bitstorm.sashimi.reminders.notify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReminderNotificationsTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val start = Instant.now().plusSeconds(500)
    private val reminder = ChannelReminder("alice", "0123456789abcdef0123456789abcdef", "Late Films", "Low Tide", start)
    private val manager = app.getSystemService(NotificationManager::class.java)

    @Test
    fun `a notification says what starts, and leads to the channel`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notify(app, reminder, use24Hour = true)
        val shown = shadowOf(manager).allNotifications.single()
        assertEquals("Low Tide", shown.extras.getString(Notification.EXTRA_TITLE))
        val at =
            java.time.format.DateTimeFormatter
                .ofPattern("HH:mm")
                .format(start.atZone(ZoneId.systemDefault()))
        assertEquals("Starts at $at on Late Films.", shown.extras.getString(Notification.EXTRA_TEXT))
        val untilTooLate = Duration.between(Instant.now(), start.plusSeconds(300)).toMillis()
        assertEquals("gone when it is too late to join", untilTooLate.toDouble(), shown.timeoutAfter.toDouble(), 60_000.0)
        val opens = shadowOf(shown.contentIntent).savedIntent
        assertEquals("sashimi://channel/0123456789abcdef0123456789abcdef", opens.dataString)
        assertEquals(MainActivity::class.java.name, opens.component?.className)
    }

    @Test
    fun `without the permission there is none`() {
        notify(app, reminder, use24Hour = true)
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    fun `there is one alarm, for the next reminder, and none without one`() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        val alarm = AndroidReminderAlarm(app)
        alarm.set(start.plusSeconds(900))
        alarm.set(start)
        val set = alarms.scheduledAlarms.single()
        assertEquals(start.toEpochMilli(), set.triggerAtMs)
        assertEquals(
            ReminderReceiver::class.java.name,
            shadowOf(set.operation)
                .savedIntent.component
                ?.className,
        )
        alarm.set(null)
        assertNull(alarms.peekNextScheduledAlarm())
    }
}

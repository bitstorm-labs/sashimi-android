package dev.bitstorm.sashimi

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.channels.ChannelReminder
import dev.bitstorm.sashimi.core.channels.ChannelReminders
import dev.bitstorm.sashimi.reminders.AndroidReminderAlarm
import dev.bitstorm.sashimi.reminders.ReminderReceiver
import dev.bitstorm.sashimi.reminders.callFor
import dev.bitstorm.sashimi.reminders.notify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    /** A server whose clock is six minutes ahead of the device's. */
    private val now = Instant.now().plusSeconds(360)
    private val reminder = ChannelReminder("alice", "0123456789abcdef0123456789abcdef", "Late Films", "Low Tide", start)
    private val manager = app.getSystemService(NotificationManager::class.java)

    @Test
    fun `a notification says what starts, and leads to the channel`() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        notify(app, reminder, use24Hour = true, now)
        val shown = shadowOf(manager).allNotifications.single()
        assertEquals("Low Tide", shown.extras.getString(Notification.EXTRA_TITLE))
        val at =
            java.time.format.DateTimeFormatter
                .ofPattern("HH:mm")
                .format(start.atZone(ZoneId.systemDefault()))
        assertEquals("Starts at $at on Late Films.", shown.extras.getString(Notification.EXTRA_TEXT))
        val untilTooLate = Duration.between(now, start.plusSeconds(300)).toMillis()
        assertEquals("gone when it is too late to join", untilTooLate.toDouble(), shown.timeoutAfter.toDouble(), 60_000.0)
        val opens = shadowOf(shown.contentIntent).savedIntent
        assertEquals("sashimi://channel/0123456789abcdef0123456789abcdef", opens.dataString)
        assertEquals(MainActivity::class.java.name, opens.component?.className)
    }

    @Test
    fun `without the permission there is none`() {
        notify(app, reminder, use24Hour = true, now)
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    fun `it knows whether a notification would be seen`() {
        val alarm = AndroidReminderAlarm(app)
        assertFalse("no permission", alarm.canNotify())
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(alarm.canNotify())
        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse("turned off for the app", alarm.canNotify())
        shadowOf(manager).setNotificationsEnabled(true)
        manager.createNotificationChannel(NotificationChannel("channel_reminders", "Reminders", NotificationManager.IMPORTANCE_NONE))
        assertFalse("turned off for reminders", alarm.canNotify())
    }

    /** As late as Android may be with an alarm that also comes to a phone lying still. */
    private fun latest(
        call: Instant,
        now: Instant,
        limit: Duration,
    ) = call + minOf(Duration.between(now, call).multipliedBy(3).dividedBy(4), limit)

    @Test
    fun `however late Android calls, it is in time, and it isn't asked often`() {
        val at = Instant.parse("2026-01-01T20:00:00Z")
        for (minutes in listOf(1L, 13, 14, 60, 139, 141, 600, 60 * 24 * 7)) {
            for (limit in listOf(Duration.ZERO, Duration.ofHours(1), Duration.ofDays(30))) {
                var now = at - Duration.ofMinutes(minutes)
                var calls = 0
                while (now < at) {
                    val call = callFor(at, now)
                    assertTrue("$minutes min ahead", call > now && call <= at)
                    now = latest(call, now, limit)
                    calls++
                }
                assertTrue("$minutes min ahead, at $now", now <= at + ChannelReminders.NOTIFICATION_LEAD)
                assertTrue("$minutes min ahead, $calls calls", calls <= 10)
            }
        }
        assertEquals("already past: now", at, callFor(at, at.plusSeconds(60)))
    }

    @Test
    fun `there is one alarm, for the next reminder, and none without one`() {
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java))
        val alarm = AndroidReminderAlarm(app)
        alarm.set(start.plusSeconds(900))
        alarm.set(start)
        val set = alarms.scheduledAlarms.single()
        assertEquals(start.toEpochMilli(), set.triggerAtMs)
        assertTrue("also to a phone lying still", set.isAllowWhileIdle)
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

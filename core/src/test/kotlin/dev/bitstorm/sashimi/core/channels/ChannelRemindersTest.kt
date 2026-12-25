package dev.bitstorm.sashimi.core.channels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class ChannelRemindersTest {
    private var time = Noon
    private var saved = emptyList<ChannelReminder>()
    private val alarms = mutableListOf<Instant?>()

    private val store =
        object : ReminderStore {
            override fun load() = saved

            override fun save(reminders: List<ChannelReminder>) {
                saved = reminders
            }
        }

    private fun reminders(account: String? = "alice") = ChannelReminders(store, { alarms += it }) { time }.also { it.useAccount(account) }

    private fun ChannelReminders.set(
        channel: String,
        inMinutes: Long,
    ) = toggle(VirtualChannel(channel, "Channel $channel"), at(channel, inMinutes))

    private fun at(
        channel: String,
        inMinutes: Long,
    ) = Noon.plusMinutes(inMinutes).let { Programme("$channel-$inMinutes", it, it.plusMinutes(30), name = "Film $channel $inMinutes") }

    private fun ChannelReminders.titles() = reminders.value.map { it.title }

    private fun ChannelReminders.dueAt(minutes: Long): String? {
        time = Noon.plusMinutes(minutes)
        tick()
        return due.value?.title
    }

    @Test
    fun `one airing is remembered, soonest first, and pressing again takes it back`() {
        val reminders = reminders()
        reminders.set("a", 90)
        reminders.set("b", 30)
        reminders.set("a", 30)
        assertEquals(listOf("Film b 30", "Film a 30", "Film a 90"), reminders.titles())
        assertEquals("still there after a restart", reminders.titles(), reminders().titles())
        reminders.set("b", 30)
        assertEquals(listOf("Film a 30", "Film a 90"), reminders.titles())
        reminders.clearAll()
        assertEquals(emptyList<ChannelReminder>(), saved)
    }

    @Test
    fun `it is due from five minutes before until five after, once`() {
        val reminders = reminders()
        reminders.set("a", 30)
        assertNull(reminders.dueAt(24))
        assertEquals("Film a 30", reminders.dueAt(25))
        assertEquals("until it is answered", "Film a 30", reminders.dueAt(28))
        reminders.dismiss()
        assertNull("once", reminders.dueAt(29))
        assertEquals("listed until then", listOf("Film a 30"), reminders.titles())
        assertNull(reminders.dueAt(35))
        assertEquals(emptyList<String>(), reminders.titles())
    }

    @Test
    fun `nobody answers, and it goes when it is too late to join`() {
        val reminders = reminders()
        reminders.set("a", 30)
        assertEquals("Film a 30", reminders.dueAt(30))
        assertEquals("Film a 30", reminders.dueAt(34))
        assertNull(reminders.dueAt(35))
        reminders.set("b", 60)
        assertNull("the app was closed all the while", reminders.dueAt(70))
        assertEquals(emptyList<ChannelReminder>(), saved)
    }

    @Test
    fun `two at once wait for each other`() {
        val reminders = reminders()
        reminders.set("b", 31)
        reminders.set("a", 30)
        assertEquals("Film a 30", reminders.dueAt(29))
        reminders.dismiss()
        assertEquals("Film b 31", reminders.dueAt(29))
    }

    @Test
    fun `the channel that is on says it by itself`() {
        val reminders = reminders()
        reminders.set("aB-1", 30)
        reminders.watches("ab1")
        assertNull(reminders.dueAt(28))
        reminders.watches(null)
        assertNull("nor afterwards", reminders.dueAt(29))
        reminders.set("c", 60)
        assertEquals("Film c 60", reminders.dueAt(56))
        reminders.watches("c")
        assertNull("gone there", reminders.due.value)
    }

    @Test
    fun `everybody has their own, and they wait for whoever set them`() {
        val reminders = reminders()
        reminders.set("a", 30)
        assertEquals("Film a 30", reminders.dueAt(26))
        reminders.useAccount("bob")
        assertNull(reminders.due.value)
        assertEquals(emptyList<String>(), reminders.titles())
        assertNull("no alarm for somebody else", alarms.last())
        reminders.set("b", 90)
        reminders.clearAll()
        reminders.useAccount(null)
        reminders.set("c", 90)
        assertEquals("nobody to remind", listOf("alice"), saved.map { it.account })
        reminders.useAccount("alice")
        assertEquals(listOf("Film a 30"), reminders.titles())
    }

    @Test
    fun `the alarm is for the next one, ten minutes ahead`() {
        val reminders = reminders()
        assertNull(alarms.last())
        reminders.set("b", 90)
        assertEquals(Noon.plusMinutes(80), alarms.last())
        reminders.set("a", 30)
        assertEquals(Noon.plusMinutes(20), alarms.last())
        time = Noon.plusMinutes(21)
        assertEquals(listOf("Film a 30"), reminders.takeForNotification().map { it.title })
        assertEquals("then the one after it", Noon.plusMinutes(80), alarms.last())
        assertEquals("once", emptyList<ChannelReminder>(), reminders.takeForNotification())
        assertNull("nor again in the app", reminders.dueAt(26))
        reminders.set("b", 90)
        assertNull(alarms.last())
    }

    @Test
    fun `while the app is there it says so itself, and when it goes the alarm is set again`() {
        val reminders = reminders()
        reminders.set("a", 30)
        reminders.isOnScreen = true
        time = Noon.plusMinutes(22)
        assertEquals(emptyList<ChannelReminder>(), reminders.takeForNotification())
        alarms.clear()
        reminders.isOnScreen = false
        assertEquals(listOf<Instant?>(Noon.plusMinutes(20)), alarms)
        assertEquals(listOf("Film a 30"), reminders.takeForNotification().map { it.title })
    }

    @Test
    fun `an alarm that comes far too late says nothing`() {
        val reminders = reminders()
        reminders.set("a", 30)
        time = Noon.plusMinutes(35)
        assertEquals(emptyList<ChannelReminder>(), reminders.takeForNotification())
        assertNull(reminders.dueAt(35))
    }
}

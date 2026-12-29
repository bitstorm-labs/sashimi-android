package dev.bitstorm.sashimi.core.channels

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class ChannelRemindersTest {
    private var time = Noon
    private var saved = emptyList<ChannelReminder>()
    private val alarms = mutableListOf<Instant?>()

    private var canNotify = true

    private val alarm =
        object : ReminderAlarm {
            override fun canNotify() = canNotify

            override fun set(at: Instant?) {
                alarms += at
            }
        }

    private val store =
        object : ReminderStore {
            override fun load() = saved

            override fun save(reminders: List<ChannelReminder>) {
                saved = reminders
            }
        }

    private val clock = ServerClock { time }

    private fun reminders(account: String? = "alice") = ChannelReminders(store, alarm, clock).also { it.useAccount(account) }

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
        reminders.leaves("ab1")
        assertNull("nor afterwards", reminders.dueAt(29))
        reminders.set("c", 60)
        assertEquals("Film c 60", reminders.dueAt(56))
        reminders.watches("c")
        assertNull("gone there", reminders.due.value)
    }

    @Test
    fun `a player that leaves late doesn't take the next one's place`() {
        val reminders = reminders()
        reminders.set("b", 30)
        reminders.watches("a")
        reminders.watches("b")
        reminders.leaves("a")
        assertNull(reminders.dueAt(28))
        reminders.set("b", 60)
        reminders.watches("b")
        reminders.leaves("b")
        assertNull("the same channel, opened again", reminders.dueAt(56))
        reminders.leaves("b")
        reminders.set("b", 90)
        assertEquals("Film b 90", reminders.dueAt(86))
    }

    @Test
    fun `over a film each gets its turn, and both are asked about after it`() {
        val reminders = reminders()
        reminders.set("a", 30)
        reminders.set("b", 30)
        assertEquals("Film a 30", reminders.dueAt(26))
        assertEquals("one at a time", "Film a 30", reminders.dueAt(27))
        reminders.passed()
        assertEquals("Film b 30", reminders.due.value?.title)
        reminders.passed()
        assertEquals("not round and round", "Film b 30", reminders.dueAt(28))
        reminders.dismiss()
        assertEquals("Film a 30", reminders.due.value?.title)
        reminders.dismiss()
        assertNull(reminders.dueAt(29))
    }

    @Test
    fun `one that waits goes with its account, its channel and its time`() {
        fun waiting() =
            reminders().also {
                it.clearAll()
                it.set("a", 30)
                it.set("b", 30)
                it.dueAt(26)
                it.passed()
            }
        waiting().run {
            useAccount("bob")
            assertNull(due.value)
        }
        waiting().run {
            watches("a")
            dismiss()
            assertNull(due.value)
        }
        waiting().run { assertNull(dueAt(35)) }
    }

    @Test
    fun `where no notification can be seen, the app still says it`() {
        val reminders = reminders()
        reminders.set("a", 30)
        reminders.set("b", 90)
        canNotify = false
        time = Noon.plusMinutes(20)
        assertEquals(emptyList<ChannelReminder>(), reminders.takeForNotification())
        assertEquals("not at once again, but for the one after it", Noon.plusMinutes(80), alarms.last())
        assertEquals("Film a 30", reminders.dueAt(26))
    }

    @Test
    fun `it can be allowed until the alarm comes`() {
        canNotify = false
        val reminders = reminders()
        reminders.set("a", 30)
        assertEquals(Noon.plusMinutes(20), alarms.last())
        canNotify = true
        time = Noon.plusMinutes(20)
        assertEquals(listOf("Film a 30"), reminders.takeForNotification().map { it.title })
    }

    @Test
    fun `an alarm that comes early is set again`() {
        val reminders = reminders()
        reminders.set("a", 90)
        alarms.clear()
        assertEquals(emptyList<ChannelReminder>(), reminders.takeForNotification())
        assertEquals(Noon.plusMinutes(80), alarms.last())
    }

    @Test
    fun `what plays in the small window needs no notification, a player left behind does`() {
        val reminders = reminders()
        reminders.set("a", 30)
        reminders.set("b", 30)
        reminders.set("a", 60)
        reminders.watches("a")
        reminders.isInSmallWindow = true
        time = Noon.plusMinutes(21)
        assertEquals(listOf("Film b 30"), reminders.takeForNotification().map { it.title })
        reminders.isInSmallWindow = false
        time = Noon.plusMinutes(51)
        assertEquals(listOf("Film a 60"), reminders.takeForNotification().map { it.title })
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
        reminders.useAccount("alice")
        assertNull("not over and over for a time already past", alarms.last())
        alarms.clear()
        reminders.isOnScreen = false
        assertEquals(listOf<Instant?>(Noon.plusMinutes(20)), alarms)
        assertEquals(listOf("Film a 30"), reminders.takeForNotification().map { it.title })
    }

    /** The device's clock is [minutes] ahead, and an answer of the server's has given that away. */
    @Test
    fun `a channel that is deleted takes its reminders along, whoever set them`() {
        reminders("alice").set("aa-1", 30)
        val reminders = reminders("bob")
        reminders.set("aa-1", 30)
        reminders.set("b", 60)
        reminders.forgetChannel("AA1")
        assertEquals(listOf("Film b 60"), reminders.titles())
        assertEquals(emptyList<String>(), reminders("alice").titles())
    }

    private fun deviceIsAhead(minutes: Long) {
        time = Noon.plusMinutes(minutes)
        clock.setBy(listOf(ChannelGuide("a", "Late Films", programmes = listOf(Programme("on", Noon, Noon.plusMinutes(9), 60.0)))))
    }

    @Test
    fun `with a clock that is ahead, what is about to start can still be asked for`() {
        deviceIsAhead(6)
        val reminders = reminders()
        reminders.set("a", 1)
        reminders.tick()
        assertEquals("Film a 1", reminders.due.value?.title)
        assertEquals(listOf("Film a 1"), reminders.titles())
    }

    @Test
    fun `it is due by the server's clock`() {
        for (ahead in listOf(-6L, 6L)) {
            deviceIsAhead(ahead)
            val reminders = reminders()
            reminders.clearAll()
            reminders.set("a", 30)
            assertNull("too early", reminders.dueAt(24 + ahead))
            assertEquals("Film a 30", reminders.dueAt(25 + ahead))
            assertNull("too late", reminders.dueAt(35 + ahead))
        }
    }

    @Test
    fun `the alarm is set by the device's clock, and again once the difference is known`() {
        val reminders = reminders()
        reminders.set("a", 30)
        assertEquals(Noon.plusMinutes(20), alarms.last())
        for (ahead in listOf(-6L, 6L)) {
            deviceIsAhead(ahead)
            reminders.clockChanged()
            assertEquals(Noon.plusMinutes(20 + ahead), alarms.last())
        }
        time = Noon.plusMinutes(26)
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

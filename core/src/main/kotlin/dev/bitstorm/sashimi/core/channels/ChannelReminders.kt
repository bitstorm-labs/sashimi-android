package dev.bitstorm.sashimi.core.channels

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.time.Duration
import java.time.Instant

/** One airing somebody wants to be told about. */
@Serializable
data class ChannelReminder(
    /** Whose it is: a channel belongs to a server, and a wish to one of its users. */
    val account: String,
    val channelId: String,
    val channelName: String,
    val title: String,
    @Serializable(with = UtcSerializer::class) val start: Instant,
    /** The viewer has been told, on screen or by a notification. */
    val isTold: Boolean = false,
) {
    /** The guide writes the start of what is on differently each time, but no reminder is set for that. */
    fun isFor(
        channelId: String,
        start: Instant,
    ) = channelKey(this.channelId) == channelKey(channelId) && this.start == start
}

interface ReminderStore {
    fun load(): List<ChannelReminder>

    fun save(reminders: List<ChannelReminder>)
}

/** Has [ChannelReminders.takeForNotification] called at [at], also when the app isn't running. Null takes that back. */
fun interface ReminderAlarm {
    fun set(at: Instant?)
}

/**
 * "Remind Me" in the channels' guide. Kept on the device: it is about the screen in front of the
 * viewer. While the app is open [due] is what to show; otherwise [alarm] leads to a notification.
 *
 * For one thread: the main one.
 */
class ChannelReminders(
    private val store: ReminderStore,
    private val alarm: ReminderAlarm = ReminderAlarm {},
    private val now: () -> Instant = Instant::now,
) {
    private var account: String? = null
    private var everybodys = store.load()

    private val _reminders = MutableStateFlow<List<ChannelReminder>>(emptyList())

    /** Of whoever is signed in, the soonest first. */
    val reminders: StateFlow<List<ChannelReminder>> = _reminders.asStateFlow()

    private val _due = MutableStateFlow<ChannelReminder?>(null)

    /** The one to show now. */
    val due: StateFlow<ChannelReminder?> = _due.asStateFlow()

    /** The channel in the player: nobody needs to be told about that one. */
    private var watching: String? = null

    /** The app is there to say it itself, so a notification isn't needed. */
    var isOnScreen = false
        set(value) {
            field = value
            // An alarm that went off while it was there has done nothing.
            if (!value) setAlarm()
        }

    /** Null: nobody is signed in. Reminders wait for their own account to come back. */
    fun useAccount(account: String?) {
        if (account != this.account) _due.value = null
        this.account = account
        changed()
    }

    fun toggle(
        channel: VirtualChannel,
        programme: Programme,
    ) {
        val owner = account ?: return
        val known = _reminders.value.firstOrNull { it.isFor(channel.id, programme.start) }
        if (known !=
            null
        ) {
            remove(known)
        } else {
            save(everybodys + ChannelReminder(owner, channel.id, channel.name, programme.title, programme.start))
        }
    }

    fun remove(reminder: ChannelReminder) {
        if (_due.value?.isFor(reminder.channelId, reminder.start) == true) _due.value = null
        save(everybodys.filterNot { it.account == reminder.account && it.isFor(reminder.channelId, reminder.start) })
    }

    fun clearAll() {
        _due.value = null
        save(everybodys.filterNot { it.account == account })
    }

    fun watches(channelId: String?) {
        watching = channelId
        if (_due.value?.let(::isWatched) == true) _due.value = null
    }

    private fun isWatched(reminder: ChannelReminder) = watching?.let { channelKey(it) == channelKey(reminder.channelId) } == true

    /** Seen, or answered. It stays in the list until its programme is well under way. */
    fun dismiss() {
        _due.value = null
    }

    /** Time has passed, with the app on screen. */
    fun tick() {
        val time = now()
        if (_due.value?.isOverAt(time) == true) _due.value = null
        if (everybodys.any { it.isOverAt(time) }) save(everybodys.filterNot { it.isOverAt(time) })
        if (_due.value != null) return
        val next = _reminders.value.firstOrNull { !it.isTold && time >= it.start - LEAD } ?: return
        told(listOf(next))
        if (!isWatched(next)) _due.value = next
    }

    /** What to say in a notification now, once. Nothing while the app is there. */
    fun takeForNotification(): List<ChannelReminder> {
        if (isOnScreen) return emptyList()
        val time = now()
        val wanted = _reminders.value.filter { !it.isTold && !it.isOverAt(time) && time >= it.start - NOTIFICATION_LEAD }
        told(wanted)
        return wanted
    }

    private fun ChannelReminder.isOverAt(time: Instant) = time >= start + GRACE

    private fun told(reminders: List<ChannelReminder>) = save(everybodys.map { if (it in reminders) it.copy(isTold = true) else it })

    private fun save(reminders: List<ChannelReminder>) {
        everybodys = reminders
        store.save(reminders)
        changed()
    }

    private fun changed() {
        _reminders.value = everybodys.filter { it.account == account }.sortedBy { it.start }
        setAlarm()
    }

    private fun setAlarm() =
        alarm.set(
            _reminders.value.firstOrNull { !it.isTold && !it.isOverAt(now()) }?.let {
                it.start -
                    NOTIFICATION_LEAD
            },
        )

    companion object {
        /** How long before the start it shows, and how long after it one can still join. */
        val LEAD: Duration = Duration.ofMinutes(5)
        val GRACE: Duration = Duration.ofMinutes(5)

        /** Android only promises to call within ten minutes. */
        val NOTIFICATION_LEAD: Duration = Duration.ofMinutes(10)
    }
}

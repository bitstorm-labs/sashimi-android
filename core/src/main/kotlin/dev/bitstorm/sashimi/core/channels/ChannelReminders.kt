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

/** The way to tell somebody while the app isn't open. */
interface ReminderAlarm {
    /** Whether a notification would be seen if it came now. */
    fun canNotify(): Boolean

    /** Has [ChannelReminders.takeForNotification] called by [at] on the device's clock, also when the app isn't running. Null takes that back. */
    fun set(at: Instant?)

    /** Where there are no notifications: only the open app tells. */
    object None : ReminderAlarm {
        override fun canNotify() = false

        override fun set(at: Instant?) = Unit
    }
}

/**
 * "Remind Me" in the channels' guide. Kept on the device: it is about the screen in front of the
 * viewer. While the app is open [due] is what to show; otherwise [alarm] leads to a notification.
 *
 * For one thread: the main one.
 */
class ChannelReminders(
    private val store: ReminderStore,
    private val alarm: ReminderAlarm = ReminderAlarm.None,
    /** The programmes' times are the server's. */
    private val clock: ServerClock = ServerClock(),
) {
    private var account: String? = null
    private var everybodys = store.load()

    private val _reminders = MutableStateFlow<List<ChannelReminder>>(emptyList())

    /** Of whoever is signed in, the soonest first. */
    val reminders: StateFlow<List<ChannelReminder>> = _reminders.asStateFlow()

    private val _due = MutableStateFlow<ChannelReminder?>(null)

    /** The one to show now. */
    val due: StateFlow<ChannelReminder?> = _due.asStateFlow()

    /** [due] has been on screen for long enough: the next may follow, and it still waits for an answer. */
    private var hasPassed = false

    /** Those that have passed, and wait behind [due]. */
    private var unanswered = emptyList<ChannelReminder>()

    /** The channels in a player, the newest last: one player can still be leaving as the next opens. */
    private val watching = mutableListOf<String>()

    /** What plays is in a small window over another app. */
    var isInSmallWindow = false

    /** The app is there to say it itself, so a notification isn't needed. */
    var isOnScreen = false
        set(value) {
            field = value
            // An alarm that went off while it was there has done nothing.
            if (!value) setAlarm()
        }

    /** Null: nobody is signed in. Reminders wait for their own account to come back. */
    fun useAccount(account: String?) {
        if (account != this.account) forget { true }
        this.account = account
        changed()
    }

    /** The server's clock turns out to differ from what the alarm was set by. */
    fun clockChanged() = setAlarm()

    fun toggle(
        channel: VirtualChannel,
        programme: Programme,
    ) {
        val owner = account ?: return
        val known = _reminders.value.firstOrNull { it.isFor(channel.id, programme.start) }
        if (known != null) {
            remove(known)
        } else {
            save(everybodys + ChannelReminder(owner, channel.id, channel.name, programme.title, programme.start))
        }
    }

    fun remove(reminder: ChannelReminder) {
        forget { it.isFor(reminder.channelId, reminder.start) }
        save(everybodys.filterNot { it.account == reminder.account && it.isFor(reminder.channelId, reminder.start) })
    }

    fun clearAll() {
        forget { true }
        save(everybodys.filterNot { it.account == account })
    }

    /** The channel is gone, for everybody. */
    fun forgetChannel(channelId: String) {
        val isOfIt = { it: ChannelReminder -> channelKey(it.channelId) == channelKey(channelId) }
        forget(isOfIt)
        save(everybodys.filterNot(isOfIt))
    }

    /** A player opens on [channelId]: nobody needs to be told about that one. */
    fun watches(channelId: String) {
        watching += channelId
        forget(::isWatched)
    }

    fun leaves(channelId: String) {
        watching -= channelId
    }

    private fun isWatched(reminder: ChannelReminder) =
        watching.lastOrNull()?.let { channelKey(it) == channelKey(reminder.channelId) } == true

    /** Seen, or answered. It stays in the list until its programme is well under way. */
    fun dismiss() = showNext()

    /** [due] was on screen for a while, but nobody could answer it there. */
    fun passed() {
        hasPassed = true
        tick()
    }

    private fun showNext() {
        _due.value = unanswered.firstOrNull()
        unanswered = unanswered.drop(1)
        hasPassed = false
    }

    private fun forget(which: (ChannelReminder) -> Boolean) {
        unanswered = unanswered.filterNot(which)
        if (_due.value?.let(which) == true) showNext()
    }

    /** Time has passed, with the app on screen. */
    fun tick() {
        val time = clock.now()
        forget { it.isOverAt(time) }
        if (everybodys.any { it.isOverAt(time) }) save(everybodys.filterNot { it.isOverAt(time) })
        val shown = _due.value
        if (shown != null && !hasPassed) return
        val next = _reminders.value.firstOrNull { !it.isTold && time >= it.start - LEAD } ?: return
        told(listOf(next))
        if (isWatched(next)) return
        unanswered = unanswered + listOfNotNull(shown)
        _due.value = next
        hasPassed = false
    }

    /** What to say in a notification now, once. Nothing while the app is there, or where it wouldn't be seen. */
    fun takeForNotification(): List<ChannelReminder> {
        if (isOnScreen) return emptyList()
        if (!alarm.canNotify()) {
            setAlarm()
            return emptyList()
        }
        val time = clock.now()
        val wanted = _reminders.value.filter { !it.isTold && !it.isOverAt(time) && time >= it.start - NOTIFICATION_LEAD }
        told(wanted)
        return wanted.filterNot { isInSmallWindow && isWatched(it) }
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

    /**
     * Also where a notification can't be seen yet, as long as that can change until then. While the app
     * is there none for a time already past: it would do nothing, and be set again and again.
     */
    private fun setAlarm() {
        val time = clock.now()
        val next =
            _reminders.value.firstOrNull {
                !it.isTold && !it.isOverAt(time) && (time < it.start - NOTIFICATION_LEAD || !isOnScreen && alarm.canNotify())
            }
        alarm.set(next?.let { clock.toDevice(it.start - NOTIFICATION_LEAD) })
    }

    companion object {
        /** How long before the start it shows, and how long after it one can still join. */
        val LEAD: Duration = Duration.ofMinutes(5)
        val GRACE: Duration = Duration.ofMinutes(5)

        /** Android calls up to ten minutes late. */
        val NOTIFICATION_LEAD: Duration = Duration.ofMinutes(10)
    }
}

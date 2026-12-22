package dev.bitstorm.sashimi.ui.util

/**
 * Keeps a switch shown at once (watched, subscribed) from being undone by an
 * answer that was asked for before it. The server may answer a load sent
 * before the tap after it has taken the tap, so whether a load may write the
 * switch depends on when it was sent, not on when it lands.
 */
internal class OptimisticToggle {
    private var taps = 0
    private var changes = 0
    private var inFlight = 0

    /** The viewer flipped the switch. Pass the result to [finished]. */
    fun tapped(): Int {
        changes += 1
        inFlight += 1
        taps += 1
        return taps
    }

    /** The server answered [tap]. False when a newer tap owns the switch: write nothing. */
    fun finished(tap: Int): Boolean {
        changes += 1
        inFlight -= 1
        return tap == taps
    }

    /** Take this as a load is sent, and ask [changedSince] before writing its answer. */
    fun mark(): Int = changes

    /** The switch was, or still is being, changed since [mark]: what is on screen stands. */
    fun changedSince(mark: Int): Boolean = inFlight > 0 || changes != mark
}

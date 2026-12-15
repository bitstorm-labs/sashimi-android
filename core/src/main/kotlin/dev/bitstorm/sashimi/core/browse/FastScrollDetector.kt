package dev.bitstorm.sashimi.core.browse

/**
 * Tells a quick scroll from browsing: fast means the first visible item moved
 * by at least a screen's worth of items within [windowMs]. The alphabet index
 * only shows up for a fast scroll, as Android's fast-scroll thumb does.
 */
class FastScrollDetector(
    private val windowMs: Long = 500,
) {
    private val samples = ArrayDeque<Pair<Long, Int>>()

    /** Record a scroll position at [timeMs]; true when the recent movement is fast. */
    fun onScroll(
        timeMs: Long,
        firstVisibleIndex: Int,
        itemsPerScreen: Int,
    ): Boolean {
        samples.addLast(timeMs to firstVisibleIndex)
        while (samples.size > 1 && timeMs - samples.first().first > windowMs) samples.removeFirst()
        val moved = kotlin.math.abs(firstVisibleIndex - samples.first().second)
        return moved >= maxOf(itemsPerScreen, 1) && samples.size > 1
    }

    fun reset() = samples.clear()
}

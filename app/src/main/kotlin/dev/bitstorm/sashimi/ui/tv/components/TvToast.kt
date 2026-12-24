package dev.bitstorm.sashimi.ui.tv.components

import android.content.Context
import android.os.SystemClock
import android.widget.Toast

/**
 * What is said in passing on a TV. Nothing of it is over a film: one that is up
 * goes when it starts, and what is said meanwhile waits until it ends, for a few minutes.
 */
internal object TvToast {
    /** Android lets an app have no more than this many waiting. */
    private const val MOST = 5

    /** Longer ago than this, nobody remembers what it is about. */
    private const val HELD_MS = 5 * 60_000L

    private class Held(
        val toast: Toast,
    ) {
        private val since = SystemClock.elapsedRealtime()
        val isStale: Boolean get() = SystemClock.elapsedRealtime() - since > HELD_MS
    }

    private val shown = ArrayDeque<Toast>()
    private val held = ArrayDeque<Held>()
    private var isPlaying = false

    fun show(
        context: Context,
        message: String,
        length: Int = Toast.LENGTH_SHORT,
    ) {
        val toast = Toast.makeText(context.applicationContext, message, length)
        if (isPlaying) held.addAtMost(Held(toast)) else show(toast)
    }

    private fun show(toast: Toast) {
        shown.addAtMost(toast)
        toast.show()
    }

    private fun <T> ArrayDeque<T>.addAtMost(toast: T) {
        if (size == MOST) removeFirst()
        addLast(toast)
    }

    fun setPlaying(isPlaying: Boolean) {
        this.isPlaying = isPlaying
        if (isPlaying) {
            shown.forEach(Toast::cancel)
            shown.clear()
        } else {
            held.filterNot { it.isStale }.forEach { show(it.toast) }
            held.clear()
        }
    }

    /** Nobody is signed in any more: what waits isn't for the next one. */
    fun forget() {
        held.clear()
        isPlaying = false
    }
}

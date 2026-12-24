package dev.bitstorm.sashimi.ui.tv.components

import android.content.Context
import android.os.SystemClock
import android.widget.Toast

/**
 * What is said in passing on a TV. Nothing of it is over a film: one that is up
 * goes when it starts, and what is said meanwhile waits until it ends. Only what went wrong
 * is still said after a few minutes: nobody would know of it otherwise.
 */
internal object TvToast {
    /** Android lets an app have no more than this many waiting. */
    private const val MOST = 5

    /** Longer ago than this, nobody remembers what it is about. */
    private const val HELD_MS = 5 * 60_000L

    private class Held(
        val toast: Toast,
        val isFailure: Boolean,
    ) {
        private val since = SystemClock.elapsedRealtime()
        val isStale: Boolean get() = !isFailure && SystemClock.elapsedRealtime() - since > HELD_MS
    }

    private val shown = ArrayDeque<Toast>()
    private val held = ArrayDeque<Held>()
    private var isPlaying = false

    /** Who is signed in: what waits is for them, and not for the next one. */
    var person: String? = null
        set(value) {
            if (value != field) held.clear()
            field = value
        }

    /** Says [message], unless [person], who asked for what it is about, has gone since. */
    fun show(
        context: Context,
        message: String,
        isFailure: Boolean = false,
        /** What went wrong is two sentences, read from the sofa. */
        length: Int = if (isFailure) Toast.LENGTH_LONG else Toast.LENGTH_SHORT,
        person: String? = this.person,
    ) {
        if (person != this.person) return
        val toast = Toast.makeText(context.applicationContext, message, length)
        if (isPlaying) hold(Held(toast, isFailure)) else show(toast)
    }

    private fun show(toast: Toast) {
        if (shown.size == MOST) shown.removeFirst()
        shown.addLast(toast)
        toast.show()
    }

    private fun hold(toast: Held) {
        if (held.size == MOST) held.remove(held.firstOrNull { !it.isFailure } ?: held.first())
        held.addLast(toast)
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
        person = null
        held.clear()
        isPlaying = false
    }
}

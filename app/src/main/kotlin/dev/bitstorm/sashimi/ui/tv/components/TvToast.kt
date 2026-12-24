package dev.bitstorm.sashimi.ui.tv.components

import android.content.Context
import android.widget.Toast

/**
 * What is said in passing on a TV. Nothing of it is over a film: one that is up
 * goes when it starts, and what is said meanwhile waits until it ends.
 */
internal object TvToast {
    /** Android lets an app have no more than this many waiting. */
    private const val MOST = 5

    private val shown = ArrayDeque<Toast>()
    private val held = ArrayDeque<Toast>()
    private var isPlaying = false

    fun show(
        context: Context,
        message: String,
        length: Int = Toast.LENGTH_SHORT,
    ) {
        val toast = Toast.makeText(context.applicationContext, message, length)
        if (isPlaying) held.addAtMost(toast) else show(toast)
    }

    private fun show(toast: Toast) {
        shown.addAtMost(toast)
        toast.show()
    }

    private fun ArrayDeque<Toast>.addAtMost(toast: Toast) {
        if (size == MOST) removeFirst()
        addLast(toast)
    }

    fun setPlaying(isPlaying: Boolean) {
        this.isPlaying = isPlaying
        if (isPlaying) {
            shown.forEach(Toast::cancel)
            shown.clear()
        } else {
            while (true) show(held.removeFirstOrNull() ?: return)
        }
    }

    /** Nobody is signed in any more: what waits isn't for the next one. */
    fun forget() {
        held.clear()
        isPlaying = false
    }
}

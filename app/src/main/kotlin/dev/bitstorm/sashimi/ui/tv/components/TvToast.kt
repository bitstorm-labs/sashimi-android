package dev.bitstorm.sashimi.ui.tv.components

import android.content.Context
import android.widget.Toast

/** What is said in passing on a TV. Nothing of it stays over a film: [hideAll] when one starts. */
internal object TvToast {
    /** Android lets an app have no more than this many waiting. */
    private const val MOST = 5

    private val shown = ArrayDeque<Toast>()

    fun show(
        context: Context,
        message: String,
        length: Int = Toast.LENGTH_SHORT,
    ) {
        val toast = Toast.makeText(context.applicationContext, message, length)
        if (shown.size == MOST) shown.removeFirst()
        shown += toast
        toast.show()
    }

    fun hideAll() {
        shown.forEach(Toast::cancel)
        shown.clear()
    }
}

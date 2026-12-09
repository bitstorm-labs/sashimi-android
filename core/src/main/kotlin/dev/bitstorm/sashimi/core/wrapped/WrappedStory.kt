package dev.bitstorm.sashimi.core.wrapped

import android.view.KeyEvent

data class StoryPosition(
    val index: Int = 0,
    val progress: Float = 0f,
)

sealed interface StoryMove {
    data class To(
        val position: StoryPosition,
    ) : StoryMove

    data object Close : StoryMove

    data object Unhandled : StoryMove
}

/** Pure story navigation arithmetic. The last card never auto-closes. */
object WrappedStory {
    const val CARD_MILLIS = 6_000L

    /**
     * The most one tick may advance. Back from the background, the first frame's delta is the whole
     * time away; unclamped, it would skip a card.
     */
    const val MAX_FRAME_MILLIS = 100L

    fun tick(
        p: StoryPosition,
        elapsedMs: Long,
        lastIndex: Int,
    ): StoryPosition {
        val progress = p.progress + elapsedMs.coerceIn(0L, MAX_FRAME_MILLIS).toFloat() / CARD_MILLIS
        if (progress < 1f) return p.copy(progress = progress)
        return if (p.index >= lastIndex) StoryPosition(lastIndex, 1f) else StoryPosition(p.index + 1, 0f)
    }

    fun next(
        p: StoryPosition,
        lastIndex: Int,
    ): StoryMove = if (p.index >= lastIndex) StoryMove.Close else StoryMove.To(StoryPosition(p.index + 1, 0f))

    fun previous(p: StoryPosition): StoryPosition = StoryPosition(maxOf(0, p.index - 1), 0f)

    fun onKey(
        keyCode: Int,
        p: StoryPosition,
        lastIndex: Int,
    ): StoryMove =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> next(p, lastIndex)
            KeyEvent.KEYCODE_DPAD_LEFT -> StoryMove.To(previous(p))
            else -> StoryMove.Unhandled
        }
}

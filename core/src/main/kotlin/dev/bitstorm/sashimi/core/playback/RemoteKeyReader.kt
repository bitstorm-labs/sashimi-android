package dev.bitstorm.sashimi.core.playback

/** The remote's keys the player acts on itself. Back comes through the system's own back handling. */
enum class RemoteKey { OK, UP, DOWN, LEFT, RIGHT, PLAY_PAUSE }

/**
 * Turns raw key events into [PlayerRemoteInput]. Left and Right wait to see
 * whether they are a press or a hold: a press counts on release, a hold on each
 * repeat, and letting go of a hold is not also a press. Every other key counts
 * once, on the way down, however long it is held.
 */
class RemoteKeyReader {
    private var arrow: RemoteKey? = null
    private var isHolding = false
    private var lastMs = 0L

    /** [atMs] is the event's own time. Null when it means nothing by itself. */
    fun read(
        key: RemoteKey,
        isDown: Boolean,
        repeatCount: Int,
        atMs: Long,
    ): PlayerRemoteInput? =
        when (key) {
            RemoteKey.LEFT, RemoteKey.RIGHT -> readArrow(key, isDown, repeatCount, atMs)
            else -> if (isDown && repeatCount == 0) key.input else null
        }

    private fun readArrow(
        key: RemoteKey,
        isDown: Boolean,
        repeatCount: Int,
        atMs: Long,
    ): PlayerRemoteInput? {
        if (isDown && repeatCount == 0) {
            arrow = key
            isHolding = false
            lastMs = atMs
            return null
        }
        // A key pressed on another screen, let go or still held on this one.
        if (arrow != key) return null
        if (isDown) {
            val hold = PlayerRemoteInput.Hold(forward = key == RemoteKey.RIGHT, elapsedMs = atMs - lastMs, isFirst = !isHolding)
            isHolding = true
            lastMs = atMs
            return hold
        }
        arrow = null
        return key.input.takeUnless { isHolding }
    }

    private val RemoteKey.input: PlayerRemoteInput
        get() =
            when (this) {
                RemoteKey.OK -> PlayerRemoteInput.Ok
                RemoteKey.UP -> PlayerRemoteInput.Up
                RemoteKey.DOWN -> PlayerRemoteInput.Down
                RemoteKey.LEFT -> PlayerRemoteInput.Left
                RemoteKey.RIGHT -> PlayerRemoteInput.Right
                RemoteKey.PLAY_PAUSE -> PlayerRemoteInput.PlayPause
            }
}

package dev.bitstorm.sashimi.core.playback

/** The buttons above the progress bar, left to right. [CHAPTERS] only for a title that has them. */
enum class PlayerMenu { INFO, CHAPTERS, SPEED, SUBTITLES, QUALITY, VIEW_MODE, AUDIO }

/** Which part of the player's controls the remote is driving. */
sealed interface PlayerControlsLevel {
    data object Hidden : PlayerControlsLevel

    data object ProgressBar : PlayerControlsLevel

    /** Choosing a place to jump to; playback itself has not moved. */
    data class Scrubbing(
        val headMs: Long,
    ) : PlayerControlsLevel

    /** The buttons row, with [open]'s menu showing when set. */
    data class Buttons(
        val open: PlayerMenu? = null,
    ) : PlayerControlsLevel
}

/**
 * One thing the viewer did. [RemoteKeyReader] makes these from raw key events. The
 * screen has three duties this state machine can't check:
 * - restart the idle timer on every key, not when the state changes;
 * - during a scrub, hand over media keys before the `MediaSession` acts on them;
 * - never map separate Play and Pause keys to [PlayPause], which toggles.
 */
sealed interface PlayerRemoteInput {
    data object Ok : PlayerRemoteInput

    data object Back : PlayerRemoteInput

    data object PlayPause : PlayerRemoteInput

    data object Up : PlayerRemoteInput

    data object Down : PlayerRemoteInput

    /**
     * A short press. The host sends it on release: on the way down it can't
     * tell a press from the start of a [Hold], and would skip and then scrub.
     */
    data object Left : PlayerRemoteInput

    data object Right : PlayerRemoteInput

    /**
     * Left or Right still held, once per key repeat. [elapsedMs] is the time
     * since the previous repeat, since remotes repeat at different rates.
     */
    data class Hold(
        val forward: Boolean,
        val elapsedMs: Long,
        /** The first repeat, whose [elapsedMs] is the long wait before repeating starts. */
        val isFirst: Boolean = false,
    ) : PlayerRemoteInput

    /** [PlayerRemoteState.idleHideDelayMs] passed with no input. */
    data object Idle : PlayerRemoteInput
}

/** What the player should do. Positions are absolute item milliseconds (see [ResumeTimeline]). */
sealed interface PlayerRemoteEffect {
    data object None : PlayerRemoteEffect

    data object TogglePlayPause : PlayerRemoteEffect

    data class SkipBy(
        val deltaMs: Long,
    ) : PlayerRemoteEffect

    data class SeekTo(
        val positionMs: Long,
    ) : PlayerRemoteEffect

    /** Play, after jumping to [positionMs] when it is set. */
    data class Resume(
        val positionMs: Long?,
    ) : PlayerRemoteEffect

    /** Press the Skip Intro / Skip Credits button. */
    data object SkipSegment : PlayerRemoteEffect

    data object Exit : PlayerRemoteEffect
}

/**
 * What each remote key does in the TV player: the port of the Apple TV app's
 * `MPVControlsState`, without its touch surface. It differs on purpose in one
 * place: OK pauses at once, where Apple TV's first press only shows the
 * controls, because Google's TV rules (TV-PC) require it.
 *
 * Pure and immutable: the screen feeds it inputs, keeps the returned state and
 * carries out the effect. Moving along the buttons row and inside a menu is
 * ordinary focus, so Left, Right, Up, Down and OK do nothing here in a menu.
 */
data class PlayerRemoteState(
    val level: PlayerControlsLevel = PlayerControlsLevel.Hidden,
    /** A Skip Intro / Skip Credits button is showing. */
    val skipOffered: Boolean = false,
) {
    data class Step(
        val state: PlayerRemoteState,
        val effect: PlayerRemoteEffect = PlayerRemoteEffect.None,
    )

    /** The skip button owns OK only while the controls are away, so it never takes focus from an open menu. */
    val skipHasFocus: Boolean get() = skipOffered && level == PlayerControlsLevel.Hidden

    /**
     * How long without input until [PlayerRemoteInput.Idle], or null to stay up:
     * a scrub and the buttons wait for the viewer. Paused or playing makes no
     * difference, as on Apple TV.
     */
    val idleHideDelayMs: Long? get() = IDLE_HIDE_MS.takeIf { level == PlayerControlsLevel.ProgressBar }

    /** [durationMs] is 0 or less when the length is unknown: there is nothing to scrub through. */
    fun handle(
        input: PlayerRemoteInput,
        positionMs: Long,
        durationMs: Long,
    ): Step =
        when (level) {
            PlayerControlsLevel.Hidden -> hidden(input)
            PlayerControlsLevel.ProgressBar -> progressBar(input, positionMs, durationMs)
            is PlayerControlsLevel.Scrubbing -> scrubbing(input, level.headMs, durationMs)
            is PlayerControlsLevel.Buttons -> buttons(input, level.open)
        }

    /** OK on a button: opens its menu, or closes it when it is the open one. A menu with no rows never opens. */
    fun selectMenu(
        menu: PlayerMenu,
        hasRows: Boolean,
    ): PlayerRemoteState {
        val open = (level as? PlayerControlsLevel.Buttons ?: return this).open
        return at(PlayerControlsLevel.Buttons(menu.takeIf { it != open && hasRows }))
    }

    /** Playback was started or stopped some other way (a media key, a phone): show where it is. */
    fun shown(): PlayerRemoteState = if (level == PlayerControlsLevel.Hidden) at(PlayerControlsLevel.ProgressBar) else this

    /** A menu row was picked: focus goes back to its button. */
    fun closeMenu(): PlayerRemoteState = if (level is PlayerControlsLevel.Buttons) at(PlayerControlsLevel.Buttons()) else this

    private fun hidden(input: PlayerRemoteInput): Step =
        when (input) {
            PlayerRemoteInput.Ok ->
                if (skipHasFocus) {
                    Step(this, PlayerRemoteEffect.SkipSegment)
                } else {
                    Step(at(PlayerControlsLevel.ProgressBar), PlayerRemoteEffect.TogglePlayPause)
                }
            PlayerRemoteInput.PlayPause -> Step(at(PlayerControlsLevel.ProgressBar), PlayerRemoteEffect.TogglePlayPause)
            PlayerRemoteInput.Left -> Step(this, PlayerRemoteEffect.SkipBy(-SKIP_MS))
            PlayerRemoteInput.Right -> Step(this, PlayerRemoteEffect.SkipBy(SKIP_MS))
            // Holding shows the bar first and scrubs from the next repeat, so the viewer sees where they are.
            PlayerRemoteInput.Up, PlayerRemoteInput.Down, is PlayerRemoteInput.Hold -> Step(at(PlayerControlsLevel.ProgressBar))
            PlayerRemoteInput.Back -> Step(this, PlayerRemoteEffect.Exit)
            PlayerRemoteInput.Idle -> Step(this)
        }

    private fun progressBar(
        input: PlayerRemoteInput,
        positionMs: Long,
        durationMs: Long,
    ): Step =
        when (input) {
            PlayerRemoteInput.Ok, PlayerRemoteInput.PlayPause -> Step(this, PlayerRemoteEffect.TogglePlayPause)
            PlayerRemoteInput.Left -> Step(this, PlayerRemoteEffect.SkipBy(-SKIP_MS))
            PlayerRemoteInput.Right -> Step(this, PlayerRemoteEffect.SkipBy(SKIP_MS))
            is PlayerRemoteInput.Hold -> scrubTo(positionMs + holdDelta(input, durationMs), durationMs)
            PlayerRemoteInput.Up -> Step(at(PlayerControlsLevel.Buttons()))
            PlayerRemoteInput.Down -> Step(this)
            PlayerRemoteInput.Back, PlayerRemoteInput.Idle -> Step(at(PlayerControlsLevel.Hidden))
        }

    private fun scrubbing(
        input: PlayerRemoteInput,
        headMs: Long,
        durationMs: Long,
    ): Step {
        // The length can go away mid-scrub (a renegotiated stream): never commit a jump then.
        val target = headMs.takeIf { durationMs > 0 }
        return when (input) {
            PlayerRemoteInput.Left -> scrubTo(headMs - SKIP_MS, durationMs)
            PlayerRemoteInput.Right -> scrubTo(headMs + SKIP_MS, durationMs)
            is PlayerRemoteInput.Hold -> scrubTo(headMs + holdDelta(input, durationMs), durationMs)
            PlayerRemoteInput.Ok ->
                Step(at(PlayerControlsLevel.ProgressBar), target?.let { PlayerRemoteEffect.SeekTo(it) } ?: PlayerRemoteEffect.None)
            PlayerRemoteInput.PlayPause -> Step(at(PlayerControlsLevel.ProgressBar), PlayerRemoteEffect.Resume(target))
            PlayerRemoteInput.Back -> Step(at(PlayerControlsLevel.ProgressBar))
            PlayerRemoteInput.Up, PlayerRemoteInput.Down, PlayerRemoteInput.Idle -> Step(this)
        }
    }

    private fun buttons(
        input: PlayerRemoteInput,
        open: PlayerMenu?,
    ): Step =
        when (input) {
            PlayerRemoteInput.PlayPause -> Step(this, PlayerRemoteEffect.TogglePlayPause)
            PlayerRemoteInput.Back ->
                Step(at(if (open == null) PlayerControlsLevel.ProgressBar else PlayerControlsLevel.Buttons()))
            PlayerRemoteInput.Down -> Step(if (open == null) at(PlayerControlsLevel.ProgressBar) else this)
            PlayerRemoteInput.Ok,
            PlayerRemoteInput.Up,
            PlayerRemoteInput.Left,
            PlayerRemoteInput.Right,
            PlayerRemoteInput.Idle,
            is PlayerRemoteInput.Hold,
            -> Step(this)
        }

    private fun scrubTo(
        headMs: Long,
        durationMs: Long,
    ): Step = if (durationMs > 0) Step(at(PlayerControlsLevel.Scrubbing(headMs.coerceIn(0, durationMs)))) else Step(this)

    private fun holdDelta(
        hold: PlayerRemoteInput.Hold,
        durationMs: Long,
    ): Long {
        val perSecond = maxOf(durationMs / HOLD_CROSSING_SECONDS, MIN_HOLD_MS_PER_SECOND)
        val longest = if (hold.isFirst) MAX_FIRST_GAP_MS else MAX_REPEAT_GAP_MS
        val delta = perSecond * hold.elapsedMs.coerceIn(0, longest) / 1_000
        return if (hold.forward) delta else -delta
    }

    private fun at(level: PlayerControlsLevel) = copy(level = level)

    companion object {
        const val IDLE_HIDE_MS = 5_000L
        const val SKIP_MS = 10_000L

        /** Holding crosses a whole title in this long, however long the title is... */
        private const val HOLD_CROSSING_SECONDS = 20L

        /** ...but never slower than this, or a short clip would crawl. */
        private const val MIN_HOLD_MS_PER_SECOND = 30_000L

        /** The wait before the first repeat must not jump the head. */
        private const val MAX_FIRST_GAP_MS = 100L

        /** Nor may a stall later on; but a remote that repeats slowly still gets its full speed. */
        private const val MAX_REPEAT_GAP_MS = 500L
    }
}

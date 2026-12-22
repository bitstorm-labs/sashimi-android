package dev.bitstorm.sashimi.core.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.bitstorm.sashimi.core.playback.PlayerControlsLevel as Level
import dev.bitstorm.sashimi.core.playback.PlayerRemoteEffect as Effect
import dev.bitstorm.sashimi.core.playback.PlayerRemoteInput as Input

private const val HOUR_MS = 3_600_000L
private const val POSITION_MS = 600_000L

/** Every cell of the plan's remote table, then the cases ported from Apple's MPVControlsStateTests. */
class PlayerRemoteTest {
    private val hidden = PlayerRemoteState()
    private val bar = PlayerRemoteState(Level.ProgressBar)
    private val scrub = PlayerRemoteState(Level.Scrubbing(700_000))
    private val row = PlayerRemoteState(Level.Buttons())
    private val menu = PlayerRemoteState(Level.Buttons(PlayerMenu.AUDIO))

    private fun PlayerRemoteState.press(
        input: Input,
        durationMs: Long = HOUR_MS,
    ) = handle(input, POSITION_MS, durationMs)

    private fun check(
        from: PlayerRemoteState,
        input: Input,
        level: Level,
        effect: Effect = Effect.None,
    ) = assertEquals("$from $input", PlayerRemoteState.Step(from.copy(level = level), effect), from.press(input))

    // MARK: - the table

    @Test
    fun `controls hidden`() {
        check(hidden, Input.Left, Level.Hidden, Effect.SkipBy(-10_000))
        check(hidden, Input.Right, Level.Hidden, Effect.SkipBy(10_000))
        check(hidden, Input.Ok, Level.ProgressBar, Effect.TogglePlayPause)
        check(hidden, Input.PlayPause, Level.ProgressBar, Effect.TogglePlayPause)
        check(hidden, Input.Up, Level.ProgressBar)
        check(hidden, Input.Down, Level.ProgressBar)
        check(hidden, Input.Back, Level.Hidden, Effect.Exit)
    }

    @Test
    fun `progress bar`() {
        check(bar, Input.Left, Level.ProgressBar, Effect.SkipBy(-10_000))
        check(bar, Input.Right, Level.ProgressBar, Effect.SkipBy(10_000))
        check(bar, Input.Ok, Level.ProgressBar, Effect.TogglePlayPause)
        check(bar, Input.PlayPause, Level.ProgressBar, Effect.TogglePlayPause)
        check(bar, Input.Up, Level.Buttons())
        check(bar, Input.Down, Level.ProgressBar)
        check(bar, Input.Back, Level.Hidden)
    }

    @Test
    fun scrubbing() {
        check(scrub, Input.Left, Level.Scrubbing(690_000))
        check(scrub, Input.Right, Level.Scrubbing(710_000))
        check(scrub, Input.Ok, Level.ProgressBar, Effect.SeekTo(700_000))
        check(scrub, Input.PlayPause, Level.ProgressBar, Effect.Resume(700_000))
        check(scrub, Input.Up, Level.Scrubbing(700_000))
        check(scrub, Input.Down, Level.Scrubbing(700_000))
        check(scrub, Input.Back, Level.ProgressBar)
    }

    @Test
    fun `buttons row`() {
        // Moving between the buttons, and OK on one, is the row's own focus.
        for (input in listOf(Input.Left, Input.Right, Input.Up, Input.Ok)) check(row, input, Level.Buttons())
        check(row, Input.Down, Level.ProgressBar)
        check(row, Input.Back, Level.ProgressBar)
        check(row, Input.PlayPause, Level.Buttons(), Effect.TogglePlayPause)
    }

    @Test
    fun `menu open`() {
        val open = Level.Buttons(PlayerMenu.AUDIO)
        for (input in listOf(Input.Left, Input.Right, Input.Up, Input.Down, Input.Ok)) check(menu, input, open)
        check(menu, Input.Back, Level.Buttons())
        check(menu, Input.PlayPause, open, Effect.TogglePlayPause)
    }

    // MARK: - leaving

    @Test
    fun `Back steps out one level at a time`() {
        var state = menu
        val levels = mutableListOf<Level>()
        while (true) {
            val step = state.press(Input.Back)
            state = step.state
            if (step.effect == Effect.Exit) break
            levels += state.level
        }
        assertEquals(listOf(Level.Buttons(), Level.ProgressBar, Level.Hidden), levels)
    }

    @Test
    fun `a cancelled scrub is forgotten`() {
        val after = scrub.press(Input.Back).state
        assertEquals(Effect.TogglePlayPause, after.press(Input.Ok).effect)
    }

    // MARK: - holding

    private fun hold(
        elapsedMs: Long = 50,
        forward: Boolean = true,
    ) = Input.Hold(forward, elapsedMs)

    @Test
    fun `holding on the bar scrubs from the playing position`() {
        // An hour in 20 s: 180 s of video a second, so 9 s per 50 ms repeat.
        check(bar, hold(), Level.Scrubbing(609_000))
        check(bar, hold(forward = false), Level.Scrubbing(591_000))
        check(scrub, hold(), Level.Scrubbing(709_000))
    }

    @Test
    fun `holding moves as far on a remote that repeats half as often`() {
        val fast = (1..4).fold(scrub) { state, _ -> state.press(hold(25)).state }
        val slow = (1..2).fold(scrub) { state, _ -> state.press(hold(50)).state }
        assertEquals(slow, fast)
    }

    @Test
    fun `holding from hidden shows the bar first, without moving anything`() {
        check(hidden, hold(), Level.ProgressBar)
    }

    @Test
    fun `the long wait before the first repeat does not jump`() {
        assertEquals(bar.press(hold(100)), bar.press(hold(500).copy(isFirst = true)))
    }

    @Test
    fun `a remote that repeats slowly still crosses a title in the same time`() {
        val fast = (1..8).fold(scrub) { state, _ -> state.press(hold(50)).state }
        val slow = (1..2).fold(scrub) { state, _ -> state.press(hold(200)).state }
        assertEquals(fast, slow)
        assertEquals("a stall doesn't jump", bar.press(hold(500)), bar.press(hold(5_000)))
    }

    @Test
    fun `a change made elsewhere shows the bar, and never closes what is open`() {
        assertEquals(bar, hidden.shown())
        for (state in listOf(bar, scrub, row, menu)) assertEquals(state, state.shown())
    }

    @Test
    fun `a short title still moves at a useful speed`() {
        val clip = PlayerRemoteState(Level.Scrubbing(10_000))
        assertEquals(Level.Scrubbing(11_500), clip.press(hold(), durationMs = 120_000).state.level)
    }

    @Test
    fun `the scrub point stops at both ends`() {
        assertEquals(Level.Scrubbing(0), PlayerRemoteState(Level.Scrubbing(4_000)).press(Input.Left).state.level)
        assertEquals(Level.Scrubbing(HOUR_MS), PlayerRemoteState(Level.Scrubbing(HOUR_MS - 4_000)).press(Input.Right).state.level)
    }

    // MARK: - unknown length

    @Test
    fun `with no length there is nothing to scrub, but skipping works`() {
        for (duration in listOf(0L, -1L)) {
            assertEquals(PlayerRemoteState.Step(bar), bar.press(hold(), duration))
            assertEquals(Effect.SkipBy(10_000), bar.press(Input.Right, duration).effect)
        }
    }

    @Test
    fun `a length lost mid-scrub never jumps`() {
        assertEquals(PlayerRemoteState.Step(scrub), scrub.press(Input.Right, 0))
        assertEquals(PlayerRemoteState.Step(bar), scrub.press(Input.Ok, 0))
        assertEquals(PlayerRemoteState.Step(bar, Effect.Resume(null)), scrub.press(Input.PlayPause, 0))
    }

    // MARK: - hiding

    @Test
    fun `only the bar hides itself, after five seconds`() {
        assertEquals(5_000L, bar.idleHideDelayMs)
        for (state in listOf(hidden, scrub, row, menu)) assertNull("$state", state.idleHideDelayMs)
        check(bar, Input.Idle, Level.Hidden)
        // A timer that fires just after the viewer moved on must not close what they moved to.
        for (state in listOf(hidden, scrub, row, menu)) check(state, Input.Idle, state.level)
    }

    // MARK: - menus

    @Test
    fun `OK on a button opens, switches and closes menus`() {
        val audio = row.selectMenu(PlayerMenu.AUDIO, hasRows = true)
        assertEquals(menu, audio)
        assertEquals(Level.Buttons(PlayerMenu.SPEED), audio.selectMenu(PlayerMenu.SPEED, hasRows = true).level)
        assertEquals(row, audio.selectMenu(PlayerMenu.AUDIO, hasRows = true))
        assertEquals(row, row.selectMenu(PlayerMenu.INFO, hasRows = false))
        assertEquals("menus belong to the buttons row", bar, bar.selectMenu(PlayerMenu.AUDIO, hasRows = true))
    }

    @Test
    fun `picking a row closes the menu and stays on the buttons`() {
        assertEquals(row, menu.closeMenu())
        assertEquals(bar, bar.closeMenu())
    }

    // MARK: - the skip button

    @Test
    fun `the skip button takes OK only while the controls are hidden`() {
        val offered = hidden.copy(skipOffered = true)
        assertTrue(offered.skipHasFocus)
        check(offered, Input.Ok, Level.Hidden, Effect.SkipSegment)
        for (state in listOf(bar, scrub, row, menu)) {
            val shown = state.copy(skipOffered = true)
            assertFalse("$state", shown.skipHasFocus)
            assertEquals(state.press(Input.Ok).effect, shown.press(Input.Ok).effect)
        }
    }

    @Test
    fun `with the skip button up, the other keys still work the player`() {
        val offered = hidden.copy(skipOffered = true)
        check(offered, Input.Down, Level.ProgressBar)
        check(offered, Input.Left, Level.Hidden, Effect.SkipBy(-10_000))
        check(offered, Input.PlayPause, Level.ProgressBar, Effect.TogglePlayPause)
        check(offered, Input.Back, Level.Hidden, Effect.Exit)
    }
}

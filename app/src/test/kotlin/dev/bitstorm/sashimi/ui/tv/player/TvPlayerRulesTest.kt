package dev.bitstorm.sashimi.ui.tv.player

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.ui.player.PlayerUiState
import dev.bitstorm.sashimi.ui.util.UiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TvPlayerRulesTest {
    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources

    private val playing = PlayerUiState(isLoading = false, showPlayButton = false)

    @Test
    fun `the screen may sleep while paused or stopped by an error, never while playing`() {
        assertTrue(keepsScreenOn(playing))
        assertTrue("switching quality", keepsScreenOn(playing.copy(isLoading = true, showPlayButton = true)))
        assertFalse(keepsScreenOn(playing.copy(showPlayButton = true)))
        assertTrue("a channel's break", keepsScreenOn(playing.copy(showPlayButton = true), isInBreak = true))
        assertFalse(keepsScreenOn(playing.copy(error = UiText.Raw("gone")), isInBreak = true))
        assertFalse(keepsScreenOn(playing.copy(error = UiText.Raw("gone"), isLoading = true)))
    }

    @Test
    fun `the end time allows for the speed`() {
        val film = BaseItemDto(id = "f", name = "Film", type = ItemType.MOVIE, productionYear = 2025)
        val now = Instant.parse("2026-12-22T20:00:00Z")

        fun facts(speed: Float) =
            tvPlayerFacts(
                resources,
                playing.copy(speed = speed, videoWidth = 1920, videoHeight = 800),
                film,
                0,
                3_600_000,
                true,
                now,
                ZoneOffset.UTC,
            )
        assertEquals("the size is said under the clock", listOf("2025", "Finishes at 21:00"), facts(1f))
        assertEquals("Finishes at 20:30", facts(2f).last())
        val unknownLength = tvPlayerFacts(resources, playing, film, 0, 0, true, now, ZoneOffset.UTC)
        assertEquals(listOf("2025"), unknownLength)
    }

    @Test
    fun `the menus tick the current choice, and one with nothing to choose stays shut`() {
        assertEquals("1×", speedRows(playing) {}.single { it.isCurrent }.label)
        assertTrue(subtitleRows(resources, playing.copy(subtitleTracks = listOf(SubtitleTrack.OFF))) {}.isEmpty())
        val quality = qualityRows(resources, playing) {}
        assertEquals("Auto", quality.single { it.isCurrent }.label)
        assertEquals("low bandwidth is its own group", 1, quality.count { it.startsGroup })
        val same = viewModeRows(resources, VideoViewMode.NORMAL, VideoViewMode.NORMAL, {}, {})
        val changed = viewModeRows(resources, VideoViewMode.ZOOM, VideoViewMode.NORMAL, {}, {})
        assertEquals("Use for All Videos", changed.last().label)
        assertEquals(same.size + 1, changed.size)
    }
}

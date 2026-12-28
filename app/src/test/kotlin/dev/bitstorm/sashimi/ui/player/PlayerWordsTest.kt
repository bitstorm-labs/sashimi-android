package dev.bitstorm.sashimi.ui.player

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.channels.ChannelCard
import dev.bitstorm.sashimi.core.channels.GuideJump
import dev.bitstorm.sashimi.core.channels.VirtualChannel
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.MediaSegmentType
import dev.bitstorm.sashimi.core.playback.AudioTrack
import dev.bitstorm.sashimi.core.playback.BitrateResolver
import dev.bitstorm.sashimi.core.playback.Chapters
import dev.bitstorm.sashimi.core.playback.PlayerChapter
import dev.bitstorm.sashimi.core.playback.QualityOption
import dev.bitstorm.sashimi.core.playback.RecoveryDecision
import dev.bitstorm.sashimi.core.playback.SubtitleTrack
import dev.bitstorm.sashimi.core.playback.VideoViewMode
import dev.bitstorm.sashimi.core.time.Ticks
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.channels.facts
import dev.bitstorm.sashimi.ui.channels.label
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/** The English of what :core hands the players as values. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerWordsTest {
    private val resources get() = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun `the quality in force`() {
        assertEquals("Auto · 4 Mbps", activeQualityText(QualityOption.AUTO, 4_000_000).english())
        assertEquals("Auto", activeQualityText(QualityOption.AUTO, BitrateResolver.NO_CAP).english())
        assertEquals("480p · 1 Mbps", activeQualityText(QualityOption.P480, 1_000_000).english())
    }

    @Test
    fun `recovery notices`() {
        assertEquals(
            "Lowering quality for your connection · 480p · 1 Mbps",
            recoveryNotice(RecoveryDecision.StepDown(QualityOption.P480))?.english(),
        )
        assertEquals("Reconnecting…", recoveryNotice(RecoveryDecision.Retry)?.english())
        assertEquals("Converting for this device…", recoveryNotice(RecoveryDecision.ForceTranscode)?.english())
        assertNull(recoveryNotice(RecoveryDecision.GiveUp))
    }

    @Test
    fun `skip labels and what is spoken`() {
        val labels =
            listOf(
                MediaSegmentType.INTRO,
                MediaSegmentType.OUTRO,
                MediaSegmentType.RECAP,
                MediaSegmentType.PREVIEW,
                MediaSegmentType.UNKNOWN,
            ).map { resources.getString(skipLabelRes(it)) }
        assertEquals(listOf("Skip Intro", "Skip Credits", "Skip Recap", "Skip Preview", "Skip"), labels)
        assertEquals("Skip Intro, 24 seconds left", skipSpoken(MediaSegmentType.INTRO, 24).english())
        assertEquals("Skip Credits, 1 second left", skipSpoken(MediaSegmentType.OUTRO, 1).english())
    }

    @Test
    fun `chapter names, a number never said twice`() {
        fun names(vararg titles: String): List<String> {
            val chapters = titles.mapIndexed { index, title -> PlayerChapter(title, index * 60_000L) }
            return chapters.indices.map { Chapters.name(chapters, it).text(resources) }
        }
        assertEquals(listOf("Chapter 1 · Opening", "Chapter 2", "Chapter 3 · The Beetles"), names("Opening", "  ", "The Beetles"))
        assertEquals(
            listOf("Chapter 1", "Part 02", "Chapter 3 · Room 237", "Chapter 4 · Chapter 7"),
            names("Chapter 1", "Part 02", "Room 237", "Chapter 7"),
        )
    }

    @Test
    fun `view modes and speeds`() {
        assertEquals(listOf("Normal", "Zoom", "Stretch"), VideoViewMode.entries.map { resources.getString(it.labelRes) })
        assertEquals(listOf("0.5×", "1×", "2.0×"), listOf(0.5f, 1f, 2f).map(::speedLabel))
    }

    @Test
    fun `a track nothing names is numbered`() {
        assertEquals("Audio 2", AudioTrack(2, "Audio 2", null, unnamedNumber = 2).shownName(resources))
        assertEquals("Commentary", AudioTrack(3, "Commentary", null).shownName(resources))
        val unnamed = SubtitleTrack(4, "Subtitle 1", null, isExternal = false, unnamedNumber = 1)
        assertEquals("Subtitle 1", unnamed.shownName(resources))
        assertEquals("Off", SubtitleTrack.OFF.shownName(resources))
    }

    @Test
    fun `places in the guide`() {
        val denver = ZoneId.of("America/Denver")
        val places = GuideJump.all(Instant.parse("2026-12-24T20:26:00Z"), denver)
        assertEquals(
            listOf("Now", "Tonight", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed"),
            places.map { it.label(resources, denver) },
        )
    }

    @Test
    fun `a channel card says its runtime in words`() {
        val film = BaseItemDto(id = "f", name = "Film", type = ItemType.MOVIE, runTimeTicks = 45 * 60 * Ticks.PER_SECOND)
        val card = ChannelCard(VirtualChannel("one", "Late Films", 7, "Films after dark", logo = "x"), item = film)
        assertEquals("45 min", card.facts(resources))
    }
}

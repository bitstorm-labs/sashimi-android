package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.BaseItemDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMemoryTest {
    private var clock = 1_000_000L
    private val memory = TrackMemory(InMemoryTrackMemoryStore()) { clock }

    private val japanese = TrackPicks(audio = AudioPick("jpn", "Japanese"))
    private val off = TrackPicks(subtitle = SubtitlePick(isOff = true))

    private fun film(id: String) = BaseItemDto(id = id, name = id)

    private fun episode(
        id: String,
        series: String = "s1",
    ) = BaseItemDto(id = id, name = id, seriesId = series)

    @Test
    fun `a title gets its own picks back`() {
        memory.remember("u", film("a"), japanese)
        assertEquals(japanese, memory.recall("u", film("a")))
        assertTrue(memory.recall("u", film("b")).isEmpty)
    }

    @Test
    fun `another episode of the series gets them too, and the latest count`() {
        memory.remember("u", episode("e1"), japanese)
        assertEquals(japanese, memory.recall("u", episode("e2")))
        clock += 1
        memory.remember("u", episode("e2"), off)
        assertEquals("changed since then, on another episode", off, memory.recall("u", episode("e1")))
        assertTrue(memory.recall("u", episode("e9", series = "s2")).isEmpty)
    }

    @Test
    fun `another user's picks are theirs`() {
        memory.remember("u", film("a"), japanese)
        assertTrue(memory.recall("v", film("a")).isEmpty)
    }

    @Test
    fun `they are forgotten after half a day`() {
        memory.remember("u", film("a"), japanese)
        clock += TrackMemory.LIFETIME_MS - 1
        assertEquals(japanese, memory.recall("u", film("a")))
        clock += 1
        assertTrue(memory.recall("u", film("a")).isEmpty)
    }

    @Test
    fun `the oldest goes first`() {
        repeat(TrackMemory.CAPACITY + 1) {
            memory.remember("u", film("f$it"), japanese)
            clock += 1
        }
        assertTrue(memory.recall("u", film("f0")).isEmpty)
        assertEquals(japanese, memory.recall("u", film("f1")))
    }

    @Test
    fun `nothing picked is nothing to remember`() {
        memory.remember("u", film("a"), japanese)
        memory.remember("u", film("a"), TrackPicks())
        assertEquals(japanese, memory.recall("u", film("a")))
    }

    private fun audio(
        index: Int,
        name: String,
        language: String?,
    ) = AudioTrack(index, name, language)

    @Test
    fun `audio is found by name, then by language, a commentary last`() {
        val tracks =
            listOf(
                audio(1, "Director's Commentary", "eng"),
                audio(2, "English 5.1", "eng"),
                audio(3, "English Stereo", "eng"),
                audio(4, "Untagged", null),
            )
        assertEquals(3, AudioPick("eng", "English Stereo").findIn(tracks)?.index)
        assertEquals(2, AudioPick("en", "English 7.1").findIn(tracks)?.index)
        assertEquals(1, AudioPick("en", "English 7.1").findIn(tracks.take(1))?.index)
        assertEquals(4, AudioPick(null, "Untagged").findIn(tracks)?.index)
        assertNull(AudioPick("jpn", "Japanese").findIn(tracks))
        assertNull("no language isn't a language", AudioPick(null, "Other").findIn(tracks))
    }

    private fun subtitle(
        index: Int,
        name: String,
        external: Boolean = false,
        delivery: SubtitleDelivery = if (external) SubtitleDelivery.EXTERNAL_FILE else SubtitleDelivery.EMBEDDED_TEXT,
    ) = SubtitleTrack(index, name, "eng", external, delivery = delivery)

    @Test
    fun `subtitles are found by name, then by language and kind`() {
        val tracks = listOf(SubtitleTrack.OFF, subtitle(3, "English"), subtitle(4, "English SDH"), subtitle(5, "English", external = true))
        assertEquals(4, SubtitlePick("eng", "English SDH").findIn(tracks)?.index)
        assertEquals(5, SubtitlePick("eng", "English", isExternal = true).findIn(tracks)?.index)
        assertEquals("a download has only files", 5, SubtitlePick("eng", "English").findIn(tracks.takeLast(1))?.index)
        assertEquals(5, SubtitlePick("eng", "Forced", isExternal = true).findIn(tracks)?.index)
        assertNull(SubtitlePick("fra", "French").findIn(tracks))
    }

    @Test
    fun `off stays off`() {
        assertEquals(SubtitleTrack.OFF, SubtitlePick(SubtitleTrack.OFF).findIn(listOf(subtitle(3, "English"))))
    }

    @Test
    fun `an image track is only for a viewer who picked one`() {
        val image = subtitle(3, "English PGS", delivery = SubtitleDelivery.BURN_IN)
        assertNull(SubtitlePick("eng", "English SDH").findIn(listOf(image)))
        assertEquals(3, SubtitlePick(image).copy(name = "Other PGS").findIn(listOf(image))?.index)
    }
}

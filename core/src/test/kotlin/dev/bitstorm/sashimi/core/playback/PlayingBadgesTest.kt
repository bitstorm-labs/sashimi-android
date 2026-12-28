package dev.bitstorm.sashimi.core.playback

import dev.bitstorm.sashimi.core.model.MediaStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayingBadgesTest {
    private val words = BadgeWords("Mono", "Stereo", { "$it surround sound" }, { "Speed $it" })
    private val everything = PictureRange.entries.toSet()

    private fun line(facts: PlayingFacts) = PlayingBadges.make(facts).text(words)

    private fun reading(
        player: PlayerReading,
        display: Set<PictureRange> = everything,
    ) = PlayingFacts(player = player, display = display)

    private fun file(
        range: String? = "HDR10",
        width: Int = 3840,
        height: Int = 2160,
    ) = MediaStream(type = "Video", codec = "hevc", width = width, height = height, videoRangeType = range)

    private fun track(
        codec: String = "eac3",
        profile: String? = "Dolby Digital Plus + Dolby Atmos",
        channels: Int = 6,
    ) = MediaStream(type = "Audio", codec = codec, profile = profile, channels = channels)

    private val dolbyVision =
        PlayerReading(
            width = 3840,
            height = 1600,
            videoMimeType = "video/dolby-vision",
            videoCodecs = "dvhe.08.06",
            transfer = PictureTransfer.PQ,
            isDolbyVisionDecoder = true,
            audioMimeType = "audio/eac3-joc",
            audioPath = AudioPath.PASSTHROUGH_ATMOS,
            channels = 6,
        )

    @Test
    fun `4K Dolby Vision with Atmos`() {
        assertEquals("4K · Dolby Vision · Atmos", line(reading(dolbyVision)))
    }

    @Test
    fun `a converted stream says what it was made into`() {
        val facts =
            PlayingFacts(
                player = PlayerReading(1280, 720, "video/avc", transfer = PictureTransfer.SDR, channels = 2),
                sourceVideo = file("DOVIWithHDR10"),
                sourceAudio = track(),
                display = everything,
                speed = 1.5f,
            )
        assertEquals("720p · Stereo · 1.5×", line(facts))
    }

    @Test
    fun `nothing known says nothing`() {
        assertNull(line(PlayingFacts()))
        assertNull(line(PlayingFacts(sourceVideo = file(), sourceAudio = track(), display = everything)))
    }

    @Test
    fun `the file speaks for an untouched stream until the player does`() {
        val facts = PlayingFacts(isUntouched = true, sourceVideo = file(), sourceAudio = track("aac", null, 2), display = everything)
        assertEquals("4K · HDR10 · Stereo", line(facts))
    }

    @Test
    fun `resolution goes by the long side`() {
        val sizes =
            listOf(3840 to 1600, 2560 to 1440, 1920 to 800, 1440 to 1080, 1280 to 536, 854 to 480, 1080 to 1920, 0 to 0)
        assertEquals(
            listOf("4K", "1440p", "1080p", "1080p", "720p", "480p", "1080p", null),
            sizes.map { PlayingBadges.resolutionName(it.first, it.second) },
        )
    }

    @Test
    fun `the range is what the screen shows`() {
        val hdr10Screen = setOf(PictureRange.HDR10)
        assertEquals(PictureRange.HDR10, PlayingBadges.make(reading(dolbyVision, hdr10Screen)).range)
        assertNull(PlayingBadges.make(reading(dolbyVision, emptySet())).range)
    }

    @Test
    fun `without a Dolby Vision decoder it is the base layer`() {
        val base = dolbyVision.copy(isDolbyVisionDecoder = false)
        assertEquals(PictureRange.HDR10, PlayingBadges.make(reading(base)).range)
        assertEquals(PictureRange.HLG, PlayingBadges.make(reading(base.copy(transfer = PictureTransfer.HLG))).range)
        assertNull("profile 5 has none", PlayingBadges.make(reading(base.copy(videoCodecs = "dvhe.05.06"))).range)
        assertNull("profile 8.2 is SDR underneath", PlayingBadges.make(reading(base.copy(transfer = PictureTransfer.SDR))).range)
        assertEquals(PictureRange.HDR10, PlayingBadges.make(reading(base.copy(videoCodecs = "dvhe.07.06", transfer = null))).range)
    }

    @Test
    fun `the file is never taken at its word for Dolby Vision`() {
        val facts = PlayingFacts(isUntouched = true, sourceVideo = file("DOVIWithHDR10"), display = everything)
        assertEquals(PictureRange.HDR10, PlayingBadges.make(facts).range)
        assertNull(PlayingBadges.make(facts.copy(sourceVideo = file("DOVI"))).range)
    }

    @Test
    fun `an SDR reading overrules an HDR file`() {
        val facts =
            PlayingFacts(PlayerReading(transfer = PictureTransfer.SDR), isUntouched = true, sourceVideo = file(), display = everything)
        assertNull(PlayingBadges.make(facts).range)
    }

    @Test
    fun `Atmos decoded here is its channels`() {
        val decoded = dolbyVision.copy(audioPath = AudioPath.DECODED, channels = 2, outputTakesAtmos = true)
        assertEquals(PlayingBadges.Sound.Channels(2), PlayingBadges.make(reading(decoded)).sound)
        assertEquals(
            PlayingBadges.Sound.Channels(6),
            PlayingBadges.make(reading(decoded.copy(audioPath = AudioPath.UNKNOWN, channels = 6))).sound,
        )
    }

    @Test
    fun `an Atmos track the player calls plain E-AC-3 counts when it is passed to an output that takes Atmos`() {
        val passed = PlayerReading(audioMimeType = "audio/eac3", audioPath = AudioPath.PASSTHROUGH, channels = 6, outputTakesAtmos = true)
        val facts = PlayingFacts(passed, isUntouched = true, sourceAudio = track())
        assertEquals(PlayingBadges.Sound.Atmos, PlayingBadges.make(facts).sound)
        val six = PlayingBadges.Sound.Channels(6)
        assertEquals(six, PlayingBadges.make(facts.copy(player = passed.copy(outputTakesAtmos = false))).sound)
        assertEquals(six, PlayingBadges.make(facts.copy(sourceAudio = track(profile = null))).sound)
        assertEquals("a converted track isn't the file's", six, PlayingBadges.make(facts.copy(isUntouched = false)).sound)
    }

    @Test
    fun `an Atmos TrueHD track is its channels`() {
        val passed =
            PlayerReading(audioMimeType = "audio/true-hd", audioPath = AudioPath.PASSTHROUGH, channels = 8, outputTakesAtmos = true)
        val facts = PlayingFacts(passed, isUntouched = true, sourceAudio = track("truehd", "Dolby TrueHD + Dolby Atmos", 8))
        assertEquals(PlayingBadges.Sound.Channels(8), PlayingBadges.make(facts).sound)
    }

    @Test
    fun `layouts without a name are left out, and speed only off 1x`() {
        assertNull(line(reading(PlayerReading(channels = 4))))
        assertNull(line(PlayingFacts(speed = 1f)))
        assertEquals("0.75×", line(PlayingFacts(speed = 0.75f)))
        assertEquals("2×", line(PlayingFacts(speed = 2f)))
    }

    @Test
    fun `short of room the sound goes first, then the range`() {
        val badges = PlayingBadges.make(reading(dolbyVision).copy(speed = 1.5f))
        assertEquals(
            listOf("4K · Dolby Vision · Atmos · 1.5×", "4K · Dolby Vision · 1.5×", "4K · 1.5×"),
            PlayingBadges.Detail.entries.map { badges.text(words, it) },
        )
    }

    @Test
    fun `it is read out in words`() {
        assertEquals("4K, Dolby Vision, Dolby Atmos, Speed 1.5", PlayingBadges.make(reading(dolbyVision).copy(speed = 1.5f)).spoken(words))
        val surround = reading(PlayerReading(1920, 1080, channels = 6))
        assertEquals("1080p, 5.1 surround sound", PlayingBadges.make(surround).spoken(words))
    }

    @Test
    fun `a screen's types become ranges`() {
        assertEquals(everything, PictureRange.ofDisplay(intArrayOf(1, 2, 3, 4)))
        assertEquals(emptySet<PictureRange>(), PictureRange.ofDisplay(intArrayOf()))
    }
}

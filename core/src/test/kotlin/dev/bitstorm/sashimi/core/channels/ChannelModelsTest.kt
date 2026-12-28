package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.lists.inlineClient
import dev.bitstorm.sashimi.core.model.EpisodeLetters
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ChannelModelsTest {
    private fun episode(
        name: String,
        season: Int?,
        number: Int?,
        series: String = "Night Desk",
    ) = Programme("e", Noon, Noon, name = name, type = "Episode", seriesName = series, season = season, episode = number)

    @Test
    fun `an episode is its show, with its number and name`() {
        val programme = episode("The Quiet Floor", 2, 5)
        assertEquals("Night Desk", programme.title)
        assertEquals("S2 E5 · The Quiet Floor", programme.detail?.words(EpisodeLetters.ENGLISH))
    }

    @Test
    fun `numbers made of a date, and a name that is the show's, say nothing`() {
        assertEquals("How to Sharpen", episode("How to Sharpen", 2025, 102_999).detail?.words(EpisodeLetters.ENGLISH))
        assertEquals("S1 E1", episode("Night Desk", 1, 1, series = "Night Desk (2019)").detail?.words(EpisodeLetters.ENGLISH))
        assertNull(episode("Night Desk", null, null).detail?.words(EpisodeLetters.ENGLISH))
    }

    @Test
    fun `a film has its year`() {
        val film = Programme("f", Noon, Noon, name = "Low Tide", type = "Movie", year = 1999)
        assertEquals("Low Tide" to "1999", film.title to film.detail?.words(EpisodeLetters.ENGLISH))
    }

    @Test
    fun `the server's dates are read with and without their zone, down to the tenth of a microsecond`() {
        fun start(text: String) =
            Json.decodeFromString<Programme>("""{"ItemId":"a","StartUtc":"$text","EndUtc":"2025-01-01T13:00:00Z"}""").start
        val exact = Instant.parse("2025-01-01T12:00:00.123456700Z")
        assertEquals(exact, start("2025-01-01T12:00:00.1234567Z"))
        assertEquals(exact, start("2025-01-01T12:00:00.1234567"))
    }

    @Test
    fun `a logo has an address of its own, and a channel without one has none`() {
        val client = inlineClient(StubServer())
        val channel = VirtualChannel("one", "One", logo = "new picture")
        val url = client.channelLogoUrl(channel, inWhite = true).orEmpty()
        assertTrue(url, "/VirtualChannels/one/Logo" in url && "style=mono" in url && "logo=" in url)
        assertNull(client.channelLogoUrl(channel.copy(logo = null)))
        assertNull(client.channelLogoUrl(channel.copy(logo = "")))
    }
}

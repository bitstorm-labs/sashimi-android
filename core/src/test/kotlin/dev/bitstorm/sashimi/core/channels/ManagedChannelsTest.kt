package dev.bitstorm.sashimi.core.channels

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.ServerFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private val Show = ManagedTitle("s1", "Lantern House", "Series", 2018)
private val Film = ManagedTitle("f1", "Low Tide", "Movie", 1999)

private fun part(
    index: Int,
    vararg added: ManagedTitle,
    rule: String? = null,
) = ManagedDaypart(index, "Part $index", added = added.toList(), ruleSummary = rule)

private fun member(
    channel: String,
    daypart: Int,
    state: String,
    rule: String? = null,
) = ChannelMembership(channel, daypart, state, rule)

class ManagedChannelsTest {
    @Test
    fun `the last title of a channel without a rule takes it off the air`() {
        val alone = ManagedChannel("c", "Late Films", dayparts = listOf(part(0, Show)))
        assertTrue(alone.goesOffAirWithout("S1", 0))
        assertFalse("another title is left", alone.copy(dayparts = listOf(part(0, Show, Film))).goesOffAirWithout("s1", 0))
        assertFalse("a genre feeds it", alone.copy(dayparts = listOf(part(0, Show, rule = "Drama"))).goesOffAirWithout("s1", 0))
        assertTrue(
            "a rule of nothing but spaces is none",
            alone.copy(dayparts = listOf(part(0, Show, rule = " "))).goesOffAirWithout("s1", 0),
        )
    }

    @Test
    fun `a series leaves the one daypart, a film all of them`() {
        val show = ManagedChannel("c", "Late Films", isScheduled = true, dayparts = listOf(part(0, Show), part(1, Show)))
        assertFalse(show.goesOffAirWithout("s1", 0))
        val film = show.copy(dayparts = listOf(part(0, Film), part(1, Film)))
        assertTrue(film.goesOffAirWithout("f1", 0))
    }

    @Test
    fun `a channel is one choice, a scheduled one a choice for each part of its day`() {
        val plain = ManagedChannel("aa-01", "Late Films", dayparts = listOf(part(0)))
        val scheduled = ManagedChannel("b", "Kitchen", isScheduled = true, dayparts = listOf(part(0), part(1, rule = "Food")))
        val (one, many) =
            ChannelChoices.of(
                listOf(plain, scheduled),
                // The server writes an id both ways.
                listOf(member("AA01", 0, "Added"), member("b", 0, "None"), member("b", 1, "ViaRule", "Food")),
            )
        assertEquals(TitleOnAir.ADDED, one.single?.onAir)
        assertEquals("taken out of where it was put", 0, one.single?.daypart)
        assertNull(many.single)
        assertEquals(listOf(TitleOnAir.NOT, TitleOnAir.BY_RULE), many.choices.map { it.onAir })
        assertEquals("Food", many.choices[1].rule)
        assertFalse(many.choices[1].canChange)
    }

    @Test
    fun `where a title goes on a plain channel is up to the server`() {
        val choice = ChannelChoices.of(listOf(ManagedChannel("a", "Late Films", dayparts = listOf(part(0)))), emptyList()).single().single
        assertEquals(TitleOnAir.NOT, choice?.onAir)
        assertNull(choice?.daypart)
    }

    @Test
    fun `an episode and a season stand for their series`() {
        val episode = BaseItemDto(id = "e", name = "Pilot", type = ItemType.EPISODE, seriesId = "s1", seriesName = "Lantern House")
        assertEquals(ChannelTitle("s1", "Lantern House"), ChannelTitle.of(episode))
        assertEquals(ChannelTitle("s1", "Lantern House"), ChannelTitle.of(episode.copy(type = ItemType.SEASON)))
        assertEquals(ChannelTitle("m", "Low Tide"), ChannelTitle.of(BaseItemDto(id = "m", name = "Low Tide", type = ItemType.MOVIE)))
        assertNull(ChannelTitle.of(BaseItemDto(id = "p", name = "Mix", type = ItemType.PLAYLIST)))
        assertNull(ChannelTitle.of(episode.copy(seriesId = null)))
    }

    @Test
    fun `why it came to nothing`() {
        fun why(
            error: Throwable,
            isLoading: Boolean = false,
        ) = ChannelTrouble.of(error, isLoading)
        assertEquals(ChannelTrouble.NotAdmin, why(JellyfinError.Forbidden))
        assertEquals(ChannelTrouble.InItsWords("No room."), why(JellyfinError.HttpError(400, "No room.")))
        assertEquals(ChannelTrouble.NotAccepted, why(JellyfinError.HttpError(400)))
        assertEquals(ChannelTrouble.Gone, why(JellyfinError.HttpError(404)))
        assertEquals(ChannelTrouble.PluginTooOld, why(JellyfinError.HttpError(404), isLoading = true))
        assertEquals(ChannelTrouble.Server(ServerFailure.UNREACHABLE), why(JellyfinError.NetworkError(IOException())))
    }

    @Test
    fun `logos are named by their key, and a channel without one by its letters`() {
        assertEquals("Cozy Autumn", logoName("cozy-autumn"))
        assertEquals("LF", channelInitials("late Films tonight"))
        assertEquals("", channelInitials(" "))
    }
}

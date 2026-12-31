package dev.bitstorm.sashimi.core.lists

import org.junit.Assert.assertEquals
import org.junit.Test

/** The All / Available rules, for Apple, Android and Roku alike. */
class WatchlistFilterTest {
    /** Capitals are on the server. */
    private fun filter(
        titles: String,
        availableOnly: Boolean,
    ) = WatchlistFilter(
        titles.map {
            WatchlistEntry(
                it.toString(),
                Watchlist.MOVIE,
                it.toString(),
                addedAt = "2026-01-01",
                itemId =
                    "i$it".takeIf { _ ->
                        it.isUpperCase()
                    },
            )
        },
        availableOnly,
    )

    private fun WatchlistFilter.titles() = shown.joinToString("") { it.title }

    @Test
    fun `Available keeps what is on the server, in the server's order`() {
        assertEquals("zAyCbB", filter("zAyCbB", availableOnly = false).titles())
        assertEquals("ACB", filter("zAyCbB", availableOnly = true).titles())
        assertEquals("BA", filter("BA", availableOnly = true).titles())
        assertEquals("", filter("ab", availableOnly = true).titles())
        assertEquals("", filter("", availableOnly = true).titles())
    }

    @Test
    fun `it is offered with both kinds of title, and while it is on`() {
        val offered = listOf("aB", "AB", "ab", "").associateWith { filter(it, false).isOffered to filter(it, true).isOffered }
        assertEquals(mapOf("aB" to (true to true), "AB" to (false to true), "ab" to (false to true), "" to (false to false)), offered)
    }

    @Test
    fun `an empty Watchlist is just empty, not filtered`() {
        val on = listOf("aB", "ab", "").associateWith { filter(it, true).run { isOn to hidesAll } }
        assertEquals(mapOf("aB" to (true to false), "ab" to (true to true), "" to (false to false)), on)
        assertEquals(false, filter("ab", availableOnly = false).hidesAll)
        assertEquals(2, filter("aB", availableOnly = true).total)
    }
}

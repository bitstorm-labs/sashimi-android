package dev.bitstorm.sashimi.ui.plex

import dev.bitstorm.sashimi.core.plex.PlexAccount
import dev.bitstorm.sashimi.core.plex.PlexServerOffer
import dev.bitstorm.sashimi.core.plex.PlexSignOutImpact
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.settings.serverRowDetail
import dev.bitstorm.sashimi.ui.tv.settings.plexAccountRow
import dev.bitstorm.sashimi.ui.tv.settings.plexSignInHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the lists of servers and the Plex account's row say. */
class PlexTextsTest {
    private val jellyfin = ServerConfig("a", "Attic", "http://attic.test", "maple", "1")
    private val own = ServerConfig("b", "Living Room", "https://one.plex.test", "birch", "2", ServerKind.PLEX, PlexServerInfo("m"))
    private val shared = own.copy(id = "c", plex = PlexServerInfo("n", isOwned = false, sharedBy = "Sam"))

    @Test
    fun `a Jellyfin server's row is as it was, and a Plex server says what it is instead of an address`() {
        assertEquals("maple · http://attic.test", serverRowDetail(jellyfin))
        assertEquals("birch · Plex", serverRowDetail(own))
        assertEquals("birch · Plex · Shared by Sam", serverRowDetail(shared))
    }

    @Test
    fun `the switcher tells the kinds apart, and says nothing while there is only Jellyfin`() {
        assertNull(jellyfin.originAmong(listOf(jellyfin, jellyfin.copy(id = "z"))))
        val both = listOf(jellyfin, own, shared)
        assertEquals(listOf("Jellyfin", "Plex", "Plex · Shared by Sam"), both.map { it.originAmong(both) })
    }

    @Test
    fun `signing out of Plex lists what goes with it`() {
        assertEquals("Signs you out of Plex on this device.", plexSignOutText(PlexSignOutImpact(0, false, false)))
        assertEquals("Removes 1 Plex server.", plexSignOutText(PlexSignOutImpact(1, false, false)))
        val all = PlexSignOutImpact(2, disconnectsWatchlist = true, signsOutOfRequests = true)
        assertEquals("Removes 2 Plex servers.\nDisconnects your Watchlist from Plex.\nSigns you out of Requests.", plexSignOutText(all))
        val kept =
            PlexSignOutImpact(
                1,
                false,
                false,
                otherServers = 2,
                staysInRequests = true,
                watchlistStaysAs = "sam",
                hasOtherWatchlists = true,
            )
        assertEquals(
            """
            Removes 1 Plex server.

            These stay as they are:
            2 Plex servers of another account.
            Your Watchlist's link to Plex, as sam.
            Any Watchlist linked to Plex on a Jellyfin server you aren't using now.
            Your sign-in to Requests.
            """.trimIndent(),
            plexSignOutText(kept),
        )
        assertTrue(
            plexSignOutText(all, hasUnfinished = false).startsWith("Removes 2 Plex servers.\nDownloads from them stay on your device."),
        )
        assertTrue(
            plexSignOutText(all, hasUnfinished = true).contains("Finished downloads stay on your device. Unfinished ones are removed."),
        )
        assertEquals(
            "nothing of it goes",
            "Signs you out of Plex on this device.",
            plexSignOutText(PlexSignOutImpact(0, false, false), true),
        )
        assertTrue(
            plexSignOutText(PlexSignOutImpact(0, false, false, isWatchlistUnknown = true))
                .endsWith("Your Watchlist's link to Plex, if it has one: its server didn't answer."),
        )
        val row = plexAccountRow(PlexAccount("2", "birch"), message = null, hasWatchlist = false, all, hasUnfinished = false) {}
        assertEquals("birch", row.value)
        assertEquals(
            "a TV has no Downloads page",
            plexSignOutText(all),
            row.confirms.values
                .single()
                .text,
        )
        val unfinished = plexAccountRow(PlexAccount("2", "birch"), message = null, hasWatchlist = false, all, hasUnfinished = true) {}
        assertTrue(
            unfinished.confirms.values
                .single()
                .text
                .contains("Unfinished ones are removed."),
        )
        assertEquals("asks first", row.choices.map { it.label }.toSet(), row.confirms.keys)
    }

    @Test
    fun `a server in the list says whose it is and how it is`() {
        val offer = PlexServerOffer("m", "Living Room", isOwned = true, sharedBy = null, isOnline = true, isAdded = false)
        assertEquals("Living Room" to "Your server", offer.title to offer.detail())
        val away = offer.copy(isOwned = false, sharedBy = "Sam", isOnline = false)
        assertEquals("Living Room (offline)" to "Shared by Sam", away.title to away.detail())
        assertEquals("Your server · Added", offer.copy(isAdded = true).detail())
        assertEquals(listOf("Add", "Add 1 server", "Add 3 servers"), listOf(0, 1, 3).map(::addPlexServersLabel))
    }

    @Test
    fun `signing in to Requests on a TV says whose Plex account it uses`() {
        assertEquals("With a code, on your phone or computer.", plexSignInHint(null))
        assertEquals("As birch, whom Sashimi is signed in to Plex as.", plexSignInHint("birch"))
    }
}

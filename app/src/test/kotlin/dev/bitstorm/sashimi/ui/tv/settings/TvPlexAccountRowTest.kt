package dev.bitstorm.sashimi.ui.tv.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.NoSeerrSettings
import dev.bitstorm.sashimi.PlexStandIn
import dev.bitstorm.sashimi.core.lists.PlexSetting
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.plex.PlexSignOut
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.ui.plex.PlexAccountViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opening Settings on a TV asks nothing of Jellyfin that it didn't before there was Plex. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TvPlexAccountRowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val plex = PlexStandIn()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val linker = WatchlistPlexLinker(WatchlistService(HeldServer().client), scope, isAdmin = { false })
    private val signOut = PlexSignOut(plex.account, plex.session, SeerrSession(NoSeerrSettings, plex.tokens), linker)

    @Test
    fun `the Watchlist is only asked about once there is a Plex account`() {
        val vm = PlexAccountViewModel(plex.account.account, signOut, scope) { plex.account.saved() }
        var asked = 0
        var row: TvSettingRow? = null
        compose.setContent {
            row =
                plexAccountRow(hasWatchlist = true, vm) {
                    asked++
                    PlexSetting.NotConnected
                }
        }
        compose.waitForIdle()
        assertNull(row)
        assertEquals(0, asked)
        runBlocking { plex.account.adopt("account-token") }
        compose.waitUntil(5_000) { row != null }
        assertEquals("moviefan", (row as TvSettingRow.Choice).value)
    }
}

package dev.bitstorm.sashimi.ui.tv.settings

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.viewModelScope
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.NoSeerrSettings
import dev.bitstorm.sashimi.PlexStandIn
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.PlexSetting
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.plex.PlexSignOut
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.plex.PlexAccountViewModel
import dev.bitstorm.sashimi.ui.settings.PlexAccountState
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private val jellyfin = HeldServer()
    private val linker =
        WatchlistPlexLinker(
            WatchlistService(jellyfin.client),
            scope,
            isAdmin = { false },
            linkedNotice = uiText(R.string.plex_watchlist_linked),
        )
    private val signOut = PlexSignOut(plex.account, plex.session, SeerrSession(NoSeerrSettings, plex.tokens), linker)

    @Test
    fun `the Watchlist is only asked about once there is a Plex account`() {
        val vm = PlexAccountViewModel(plex.account.account, signOut, scope, load = { plex.account.saved() })
        var asked = 0
        var row: TvSettingRow? = null
        compose.setContent {
            row =
                plexAccountRow(hasWatchlist = true, vm, hasUnfinished = { false }) {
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

    private val unlinks get() = jellyfin.requested.count { it == UNLINK }

    @Test
    fun `while signing out waits for the Watchlist's server it says so, and can't be asked for twice`() {
        runBlocking { plex.account.adopt("account-token") }
        jellyfin.fail(UNLINK)
        val said = mutableListOf<UiText>()
        val vm = PlexAccountViewModel(plex.account.account, signOut, scope, load = {}, sayElsewhere = { said += it })
        var row: TvSettingRow? = null
        compose.setContent {
            Column {
                row = plexAccountRow(hasWatchlist = true, vm, hasUnfinished = { false }) { PlexSetting.Connected("moviefan", false) }
                plex.account.account.value
                    ?.let { PlexAccountState(it, vm, hasWatchlist = true) {} }
            }
        }
        compose.onNodeWithText("Sign Out of Plex").assertExists()
        val held = jellyfin.hold()
        compose.runOnUiThread {
            vm.signOut("moviefan")
            vm.signOut("moviefan")
        }
        compose.waitUntil(5_000) { row is TvSettingRow.Info }
        compose.onNodeWithText("Sign Out of Plex").assertDoesNotExist()
        compose.onNodeWithText("Signing out of Plex…").assertExists()
        jellyfin.resume()
        held.release()
        compose.waitUntil(5_000) { row is TvSettingRow.Choice }
        compose.onNodeWithText("Sign Out of Plex").assertExists()
        assertEquals("asked once", 1, unlinks)
        assertTrue(
            vm.message.value
                ?.english()
                .orEmpty()
                .startsWith("Couldn't disconnect your Watchlist"),
        )
        assertTrue(said.isEmpty())
    }

    @Test
    fun `that it failed is said elsewhere once Settings has been left`() {
        runBlocking { plex.account.adopt("account-token") }
        jellyfin.fail(UNLINK)
        val said = mutableListOf<UiText>()
        val vm = PlexAccountViewModel(plex.account.account, signOut, scope, load = {}, sayElsewhere = { said += it })
        val held = jellyfin.hold()
        compose.runOnUiThread {
            vm.signOut("moviefan")
            vm.viewModelScope.cancel()
        }
        jellyfin.resume()
        held.release()
        compose.waitUntil(5_000) { said.size == 1 }
        assertTrue(said.single().english().startsWith("Couldn't disconnect your Watchlist"))
    }

    /** Signs out, and has somebody else sign in to Jellyfin while its server is slow to answer. */
    private fun PlexAccountViewModel.signOutInterrupted(meanwhile: () -> Unit = {}) {
        val held = jellyfin.hold()
        compose.runOnUiThread {
            signOut("moviefan")
            meanwhile()
        }
        jellyfin.client.configure(serverUrl = "http://stub.local", accessToken = "other-token", userId = "other")
        jellyfin.resume()
        held.release()
    }

    @Test
    fun `somebody else who has signed in meanwhile is told that it stopped, not about a Watchlist of theirs`() {
        runBlocking { plex.account.adopt("account-token") }
        val said = mutableListOf<UiText>()
        val vm = PlexAccountViewModel(plex.account.account, signOut, scope, load = {}, sayElsewhere = { said += it })
        var row: TvSettingRow? = null
        compose.setContent {
            Column {
                row = plexAccountRow(hasWatchlist = true, vm, hasUnfinished = { false }) { PlexSetting.Connected("moviefan", false) }
                plex.account.account.value
                    ?.let { PlexAccountState(it, vm, hasWatchlist = true) {} }
            }
        }
        vm.signOutInterrupted()
        compose.waitUntil(5_000) { vm.message.value != null }
        compose.waitForIdle()
        assertEquals(STOPPED, vm.message.value?.english())
        compose.onNodeWithText(STOPPED).assertExists()
        assertEquals("on a TV", STOPPED, (row as TvSettingRow.Choice).subtitle)
        assertTrue(said.isEmpty())
    }

    @Test
    fun `nor are they on another page`() {
        runBlocking { plex.account.adopt("account-token") }
        val said = mutableListOf<UiText>()
        val vm = PlexAccountViewModel(plex.account.account, signOut, scope, load = {}, sayElsewhere = { said += it })
        vm.signOutInterrupted { vm.viewModelScope.cancel() }
        compose.waitUntil(5_000) { said.isNotEmpty() }
        assertEquals(listOf(STOPPED), said.map { it.english() })
    }

    private companion object {
        const val STOPPED = "Signing out of Plex stopped because the server or user was changed. You're still signed in to Plex."
        const val UNLINK = "DELETE /SashimiLists/Watchlist/Plex"
    }
}

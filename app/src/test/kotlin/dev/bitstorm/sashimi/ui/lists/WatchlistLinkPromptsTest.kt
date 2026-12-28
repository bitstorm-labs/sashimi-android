package dev.bitstorm.sashimi.ui.lists

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What is said on the phone about a page that was left. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WatchlistLinkPromptsTest {
    @get:Rule
    val compose = createComposeRule()

    private val linker =
        WatchlistPlexLinker(WatchlistService(HeldServer().client), CoroutineScope(Dispatchers.Main), isAdmin = {
            false
        }, linkedNotice = uiText(R.string.plex_watchlist_linked))
    private var isBusy by mutableStateOf(true)
    private var account by mutableStateOf("a")

    private fun assertSaid(times: Int) {
        compose.waitForIdle()
        compose.onAllNodesWithText("Couldn't remove it.").assertCountEquals(times)
    }

    @Test
    fun `it waits for the player to close, and goes when somebody else signs in`() {
        compose.setContent { WatchlistLinkPrompts(isBusy, account, linker = linker) }
        compose.waitForIdle()
        compose.runOnIdle { linker.notice(UiText.Raw("Couldn't remove it.")) }
        assertSaid(0)
        isBusy = false
        assertSaid(1)
        account = "b"
        assertSaid(0)
    }

    @Test
    fun `one that is up goes when something plays, and the next waits`() {
        isBusy = false
        compose.setContent { WatchlistLinkPrompts(isBusy, account, linker = linker) }
        compose.waitForIdle()
        compose.runOnIdle { repeat(2) { linker.notice(UiText.Raw("Couldn't remove it.")) } }
        assertSaid(1)
        isBusy = true
        assertSaid(0)
        isBusy = false
        assertSaid(1)
    }
}

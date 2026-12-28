package dev.bitstorm.sashimi.ui.lists

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.signedOutSeerr
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The phone's page for a title the server doesn't have, when the server doesn't answer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WatchlistTitleScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = HeldServer()

    private fun show() {
        val service = WatchlistService(server.client)
        val ref = WatchlistTitleRef("Movie", "Salt and Thunder")
        val linker =
            WatchlistPlexLinker(
                service,
                CoroutineScope(Dispatchers.Main),
                isAdmin = { false },
                linkedNotice = uiText(R.string.plex_watchlist_linked),
            )
        val vm = WatchlistTitleViewModel(ref, service, signedOutSeerr(), linker)
        compose.setContent { WatchlistTitleScreen(ref, isCompact = true, {}, {}, {}, vm) }
        compose.waitForIdle()
    }

    private fun assertShown(
        text: String,
        times: Int,
    ) = compose.onAllNodesWithText(text).assertCountEquals(times)

    @Test
    fun `when nothing can be read there is one Try Again, which says what it is about`() {
        server.fail("/SashimiLists/Watchlist/Details")
        server.fail("/SashimiLists/Watchlist")
        show()
        assertShown("Try Again", 1)
        assertShown("Couldn't check your Watchlist.", 1)
    }

    @Test
    fun `details that fail alone can be asked for again beside the Watchlist's button`() {
        server.fail("/SashimiLists/Watchlist/Details")
        server.json("/SashimiLists/Watchlist", """{"entries":[]}""")
        show()
        assertShown("Try Again", 1)
        assertShown("Add to Watchlist", 1)
        assertShown("Couldn't check your Watchlist.", 0)
    }
}

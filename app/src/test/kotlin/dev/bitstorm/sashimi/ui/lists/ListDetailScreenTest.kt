package dev.bitstorm.sashimi.ui.lists

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.lists.SharedListsService
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The phone's page for one list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ListDetailScreenTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `a list that couldn't be loaded can be asked for again`() {
        val server = HeldServer()
        server.answer = { throw java.io.IOException("no connection") }
        val vm = ListDetailViewModel("a", SharedListsService(server.client), notice = {})
        compose.setContent { ListDetailScreen("a", isCompact = true, {}, {}, {}, vm) }

        fun isShown() = compose.onAllNodesWithText("Couldn't reach your server.", substring = true).fetchSemanticsNodes().isNotEmpty()
        compose.waitUntil(20_000) { isShown() }

        val asked = mutableListOf<String>()
        server.answer = {
            asked += it.url.encodedPath
            throw java.io.IOException("no connection")
        }
        compose.onNodeWithText("Try Again").performClick()
        compose.waitUntil(20_000) { asked.isNotEmpty() && isShown() }
    }
}

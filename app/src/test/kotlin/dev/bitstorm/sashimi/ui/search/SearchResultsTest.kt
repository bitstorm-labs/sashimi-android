package dev.bitstorm.sashimi.ui.search

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.person.ServerMediaGroup
import dev.bitstorm.sashimi.core.person.ServerMediaResult
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The phone's search results from other servers than the one in use. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchResultsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val den = ServerConfig(id = "b", name = "Den", url = "http://b.test", username = "Alice", userId = "2")
    private val cabin = ServerConfig(id = "c", name = "Lake Cabin", url = "http://c.test", username = "Alice", userId = "3")

    private fun title(
        name: String,
        year: Int,
        vararg on: ServerConfig,
    ) = ServerMediaGroup(
        name,
        on.map {
            ServerMediaResult(
                BaseItemDto(id = "$name on ${it.id}", name = name, type = ItemType.MOVIE, productionYear = year),
                it.id,
                it.name,
            )
        },
    )

    @Test
    fun `a title says where it is, and one on several servers asks which`() {
        val client = StubJellyfin().client()
        val images = ImageUrlBuilder { client }
        val opened = mutableListOf<String>()
        val state =
            SearchUiState(
                searchText = "mo",
                answeredQuery = "mo",
                titles = listOf(title("Moss and Iron", 2022, den, cabin), title("Slow Moth", 2023, cabin)),
                severalServers = true,
                activeServerId = "a",
                failedServers = 1,
            )
        compose.setContent {
            SashimiTheme {
                SearchResults(state, listOf(den, cabin), isCompact = true, onOpen = { opened += it.id }, images = { images })
            }
        }
        compose.onNodeWithText("2 results\n1 server couldn't be reached, so this list may be incomplete.").assertExists()
        compose.onNodeWithText("2 servers").assertExists()
        compose.onNodeWithText("Lake Cabin").assertExists()

        compose.onNodeWithText("Slow Moth").performClick()
        assertEquals("one server is no choice", listOf("c:Slow Moth on c"), opened)

        compose.onNodeWithText("Moss and Iron").performClick()
        compose.onNodeWithText("Choose a Server").assertExists()
        assertEquals("not opened yet", 1, opened.size)
        compose.onNodeWithText("Den").performClick()
        assertEquals("b:Moss and Iron on b", opened.last())
        compose.onAllNodesWithText("Choose a Server").assertCountEquals(0)
    }
}

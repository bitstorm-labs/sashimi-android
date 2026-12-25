package dev.bitstorm.sashimi.ui.edit

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.core.edit.ArtworkKind
import dev.bitstorm.sashimi.core.edit.ItemArtwork
import dev.bitstorm.sashimi.core.edit.OfferedArtwork
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h1400dp-xhdpi")
class EditArtworkScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val backdrops = List(2) { ItemArtwork("Backdrop", it, "tag$it") }
    private var state by mutableStateOf(EditArtworkState(images = listOf(ItemArtwork("Primary", tag = "p")) + backdrops))
    private val done = mutableListOf<Any>()
    private val offer = OfferedArtwork("https://pictures.test/a.jpg", null, "Pictures", 2000, 3000, "en")

    private fun show() {
        val images = ImageUrlBuilder { JellyfinClient(deviceId = "test") }
        val actions =
            ArtworkActions(
                onRetry = { done += "retry" },
                onChoose = { kind, all -> done += kind to all },
                onCloseOffers = { done += "close" },
                onUse = { done += it },
                onDelete = { done += it },
                onNoticeShown = {},
                onBack = { done += "back" },
            )
        compose.setContent {
            SashimiTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalImageUrls provides images) {
                    EditArtworkPage("f", ArtworkKind.of(ItemType.MOVIE), state, actions)
                }
            }
        }
    }

    @Test
    fun `each kind has what there is, and a way to more`() {
        show()
        compose.onAllNodesWithText("None").fetchSemanticsNodes().let { assertEquals("logo, thumbnail and banner", 3, it.size) }
        compose.onNodeWithText("Choose a Logo").performClick()
        compose.onNodeWithText("Add a Backdrop").performClick()
        assertEquals(listOf<Any>(ArtworkKind.LOGO to false, ArtworkKind.BACKDROP to false), done)
    }

    @Test
    fun `deleting asks, and takes the one that was meant`() {
        show()
        compose.onAllNodesWithContentDescription("Delete Backdrop")[1].performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<Any>(), done)
        compose.onAllNodesWithContentDescription("Delete Backdrop")[1].performClick()
        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf<Any>(backdrops[1]), done)
    }

    @Test
    fun `a picture is shown large before it is used`() {
        state = state.copy(offers = ArtworkOffers(ArtworkKind.POSTER, allLanguages = true, found = listOf(offer)))
        show()
        compose.onNodeWithText("All languages").assertIsSelected().performClick()
        compose.onNodeWithText(offer.details).performClick()
        compose.onNodeWithText("Use").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(listOf(ArtworkKind.POSTER to false, offer, "close", "close"), done)
    }

    @Test
    fun `nothing else can be started while the server is at it`() {
        state = state.copy(isBusy = true)
        show()
        compose.onNodeWithText("Choose a Poster").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Delete Poster").assertIsNotEnabled()

        fun leave() {
            compose.onNodeWithContentDescription("Back").performClick()
            compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.waitForIdle()
        }
        leave()
        state = state.copy(offers = ArtworkOffers(ArtworkKind.POSTER, found = listOf(offer)))
        leave()
        assertEquals("neither can it be left", emptyList<Any>(), done)
        assertFalse(compose.activity.isFinishing)
        state = state.copy(isBusy = false, offers = null)
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf<Any>("back"), done)
    }
}

package dev.bitstorm.sashimi.ui.lists

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.di.ServiceLocator
import dev.bitstorm.sashimi.signedOutSeerr
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.tv.paintedImages
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * All or Available on the Watchlist of a phone and a tablet.
 * A sandbox of its own: the app's own objects stay for as long as the process does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = Application::class,
    qualifiers = "w411dp-h891dp-xhdpi",
    instrumentedPackages = ["dev.bitstorm.sashimi.watchlistfilter"],
)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WatchlistFilterScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val server = HeldServer()
    private val settings = AppSettings(ApplicationProvider.getApplicationContext<Context>())
    private val titles =
        listOf("Night Desk", "The Glass Orchard", "Salt and Thunder", "Eleven Lanterns", "Juniper Road", "Half Acre", "Kestrel Point")

    @OptIn(DelicateCoilApi::class)
    @Before
    fun setUp() {
        val app: Application = ApplicationProvider.getApplicationContext()
        if (!WorkManager.isInitialized()) WorkManager.initialize(app, Configuration.Builder().build())
        ServiceLocator.init(app)
        SingletonImageLoader.setUnsafe(paintedImages())
    }

    private fun entries(
        vararg available: String,
        cardDismissed: Boolean = true,
    ) {
        fun id(name: String) = "item" + name.filter { it.isLetter() }.lowercase()
        server.json(
            "/SashimiLists/Watchlist",
            titles.joinToString(prefix = """{"cardDismissed":$cardDismissed,"entries":[""", postfix = "]}") {
                val itemId = if (it in available) ""","itemId":"${id(it)}"""" else ""
                """{"id":"$it","type":"Movie","title":"$it","year":2024,"posterUrl":"https://image.tmdb.org/t/p/w500/${id(it)}.jpg",""" +
                    """"tmdbId":"7","addedAt":"2026-01-01"$itemId}"""
            },
        )
        val items =
            available.map {
                """{"Id":"${id(it)}","Name":"$it","Type":"Movie","ProductionYear":2024,"RunTimeTicks":66000000000,""" +
                    """"Overview":"What $it is about, told in a sentence long enough to take up more than one line."}"""
            }
        server.json("/Items", StubJellyfin.items(*items.toTypedArray()))
    }

    private fun show(isCompact: Boolean = true) {
        val service = WatchlistService(server.client)
        val linker =
            WatchlistPlexLinker(
                service,
                CoroutineScope(Dispatchers.Main),
                isAdmin = { false },
                linkedNotice = uiText(R.string.plex_watchlist_linked),
            )
        val vm = WatchlistViewModel(service, signedOutSeerr(), linker, settings.watchlistAvailableOnly, settings::setWatchlistAvailableOnly)
        val page: @Composable () -> Unit = {
            SashimiTheme {
                CompositionLocalProvider(LocalImageUrls provides ImageUrlBuilder { server.client }) {
                    WatchlistScreen(isCompact, null, {}, {}, {}, {}, {}, {}, vm)
                }
            }
        }
        compose.setContent(page)
        compose.waitForIdle()
    }

    private fun picture(name: String) {
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun assertGone(text: String) = compose.onAllNodesWithText(text).assertCountEquals(0)

    /** As TalkBack reads it: one of two, and which. */
    private fun assertChosen(
        chosen: String,
        other: String,
    ) {
        val isOneOfTwo = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        compose.onNodeWithText(chosen).assertIsSelected().assert(isOneOfTwo)
        compose.onNodeWithText(other).assertIsNotSelected().assert(isOneOfTwo)
    }

    @Test
    fun `the picker changes the titles, the count and the spotlight`() {
        entries("The Glass Orchard", "Eleven Lanterns", "Half Acre")
        show()
        assertChosen("All", "Available")
        compose.onNodeWithText("WATCHLIST · 7 TITLES").assertExists()
        picture("phone-watchlist-all")

        compose.onNodeWithText("Available").performClick()
        assertChosen("Available", "All")
        compose.onNodeWithText("WATCHLIST · 3 OF 7 TITLES").assertExists()
        assertGone("Night Desk")
        compose.onNodeWithText("What The Glass Orchard is about", substring = true).assertExists()
        picture("phone-watchlist-available")
    }

    @Test
    fun `Remove a Title lists the titles that are shown`() {
        entries("The Glass Orchard", "Half Acre")
        settings.setWatchlistAvailableOnly(true)
        show()
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Remove a Title").performClick()
        compose.onAllNodesWithContentDescription("Remove").assertCountEquals(2)
        assertGone("Night Desk")
        server.json("DELETE /SashimiLists/Watchlist/Items/The%20Glass%20Orchard", "")
        compose.onAllNodesWithContentDescription("Remove").onFirst().performClick()
        assertGone("The Glass Orchard")
        compose.onNodeWithText("Half Acre").assertExists()
    }

    @Test
    fun `nothing available says so, and the picker brings the titles back`() {
        entries()
        settings.setWatchlistAvailableOnly(true)
        show()
        assertChosen("Available", "All")
        compose.onNodeWithText("Nothing on your Watchlist is on this server yet.").assertExists()
        picture("phone-watchlist-nothing")
        compose.onNodeWithText("All").performClick()
        compose.onAllNodesWithText("Night Desk").onFirst().assertExists()
        assertGone("Available")
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `a tablet has it with the list's own buttons`() {
        entries("The Glass Orchard", "Eleven Lanterns", "Half Acre", cardDismissed = false)
        show(isCompact = false)
        picture("tablet-watchlist-all")
        compose.onNodeWithText("Available").performClick()
        assertChosen("Available", "All")
        assertGone("Juniper Road")
        picture("tablet-watchlist-available")
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xhdpi")
    fun `a phone on its side has it too`() {
        entries("The Glass Orchard", cardDismissed = false)
        show(isCompact = false)
        picture("phone-landscape-watchlist-all")
        compose.onNodeWithText("Available").performClick()
        assertChosen("Available", "All")
        // The card below it is still in reach.
        compose.onNodeWithText("Not now").performScrollTo().assertIsDisplayed()
    }
}

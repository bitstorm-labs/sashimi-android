package dev.bitstorm.sashimi.ui.channels

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.decode.DataSource
import coil3.intercept.Interceptor
import coil3.request.ImageResult
import coil3.request.SuccessResult
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.channels.ChannelEditorState
import dev.bitstorm.sashimi.core.channels.ChannelTitle
import dev.bitstorm.sashimi.core.channels.ChannelTrouble
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The channels, to change them, on a phone and a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ManageChannelsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val channels = SomeChannels()
    private val done get() = channels.done

    /** A plain colour for each logo. */
    @Before
    fun paintLogos() {
        SingletonImageLoader.setUnsafe(
            ImageLoader
                .Builder(ApplicationProvider.getApplicationContext())
                .components {
                    add(
                        object : Interceptor {
                            override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                                val hue = Math.floorMod(chain.request.data.hashCode(), 360).toFloat()
                                val color = Color.HSVToColor(floatArrayOf(hue, 0.5f, 0.6f))
                                return SuccessResult(ColorImage(color, 256, 256), chain.request, DataSource.MEMORY)
                            }
                        },
                    )
                }.build(),
        )
    }

    private fun show(
        title: ChannelTitle? = null,
        textSize: Float = 1f,
    ) {
        val images = ImageUrlBuilder { HeldServer().client }
        compose.setContent {
            SashimiTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalImageUrls provides images,
                    LocalDensity provides Density(density.density, textSize),
                ) {
                    if (title == null) {
                        ManageChannels(channels.state, channels.actions, use24Hour = false, onClose = { done += "close" })
                    } else {
                        AddToChannel(title, channels.state, channels.actions, onClose = { done += "close" })
                    }
                }
            }
        }
    }

    private fun picture(name: String) {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun back() {
        compose.onNodeWithContentDescription("Back").performClick()
    }

    private fun open(name: String) {
        compose.onNode(hasText(name) and hasClickAction()).performScrollTo().performClick()
    }

    @Test
    fun `the channels are listed, and one is deleted only after a question`() {
        show()
        compose.onNodeWithText("2 titles added").assertIsDisplayed()
        compose.onNodeWithText("Scheduled · 3 dayparts · 1 title added").assertIsDisplayed()
        picture("phone-manage-channels")
        open("Late Films")
        picture("phone-manage-channel")
        open("Delete Channel")
        compose
            .onNodeWithText(
                "The channel and its guide are removed from every device. The titles stay in your library.",
            ).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), done)
        open("Delete Channel")
        compose.onAllNodes(hasText("Delete Channel") and hasClickAction()).onLast().performClick()
        assertEquals(listOf("delete late"), done)
        compose.onNodeWithText("Manage Channels").assertIsDisplayed()
        compose.onNodeWithText("Late Films").assertDoesNotExist()
        back()
        assertEquals("close", done.last())
    }

    @Test
    fun `a channel gets another logo, or none`() {
        show()
        open("Late Films")
        // Not its name: under Robolectric a dialog with a text field in it never comes to rest.
        compose.onNode(hasText("Kitchen") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Kitchen") and hasClickAction()).assertIsSelected()
        open("No logo")
        assertEquals(listOf("logo late kitchen", "logo late null"), done)
    }

    @Test
    fun `a title is taken off at once, the last of a channel after a question`() {
        show()
        open("Late Films")
        compose.onNodeWithContentDescription("Remove Low Tide").performScrollTo().performClick()
        assertEquals(listOf("remove late f1 0"), done)
        compose.onNodeWithContentDescription("Remove The Paper Regatta").performClick()
        compose.onNodeWithText("Take Late Films off air?").assertIsDisplayed()
        assertEquals(1, done.size)
        compose.onNodeWithText("Remove").performClick()
        assertEquals("remove late f2 0", done.last())
        compose.onNodeWithText("Nothing added here yet.").assertExists()
    }

    @Test
    fun `a scheduled channel shows each part of its day, and what a rule airs`() {
        show()
        open("All Day Long")
        for (words in listOf("6:00 AM – 12:00 PM", "6:00 PM – 12:00 AM", "All day · Seasonal")) {
            compose.onNodeWithText(words, substring = true).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Also airs: Drama, Comedy — edit rules in the Jellyfin dashboard.").performScrollTo()
        picture("phone-manage-scheduled")
    }

    @Test
    fun `a new channel needs a name`() {
        show()
        open("New Channel")
        compose.onNodeWithText("Create").performScrollTo().assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("Kitchen Table")
        open("Kitchen")
        picture("phone-new-channel")
        compose
            .onNodeWithText("Create")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()
        assertEquals(listOf("create Kitchen Table kitchen"), done)
        compose.onNodeWithText("Kitchen Table").assertExists()
    }

    @Test
    fun `a title is put on a channel, and a rule's can't be taken off`() {
        show(TheTitle)
        compose
            .onNodeWithText("Late Films")
            .assertIsOff()
            .performClick()
            .assertIsOn()
        compose.onNodeWithText("(via Science Fiction)").assertIsOn().assertIsNotEnabled()
        picture("phone-add-to-channel")
        assertEquals(listOf("toggle late null"), done)
        compose.onNodeWithText("Lantern Nights").performClick()
        compose
            .onNodeWithText("Lantern House is the last title on Lantern Nights and nothing else feeds it, so the channel will go off air.")
            .assertIsDisplayed()
        compose.onNodeWithText("Remove").performClick()
        assertEquals("toggle lamp 0", done.last())
    }

    @Test
    fun `on a scheduled channel the part of the day is picked`() {
        show(TheTitle)
        open("All Day Long")
        compose.onNodeWithText("Which part of the day should Lantern House air in?").assertIsDisplayed()
        compose.onNodeWithText("Morning").performClick().assertIsOn()
        picture("phone-add-to-daypart")
        assertEquals(listOf("toggle day 0"), done)
        back()
        compose.onNodeWithText("✓ Morning").assertIsDisplayed()
    }

    @Test
    fun `a new channel can begin with the title`() {
        show(TheTitle)
        open("New Channel…")
        compose.onNodeWithText("Starts with").assertExists()
        compose.onNodeWithText("Lantern House").assertExists()
        back()
        compose.onNodeWithText("Add to Channel").assertIsDisplayed()
    }

    @Test
    fun `while a change is on its way nothing else can be pressed`() {
        channels.state = channels.state.copy(isWorking = true)
        show(TheTitle)
        compose.onNodeWithContentDescription("Saving…", substring = true).assertExists()
        compose.onNodeWithText("Late Films").assertIsNotEnabled()
        compose.onNodeWithText("New Channel…").assertIsNotEnabled()
    }

    @Test
    fun `what went wrong is said`() {
        show()
        compose.runOnIdle { channels.state = channels.state.copy(failure = ChannelTrouble.InItsWords("That name is taken.")) }
        compose.onNodeWithText("Couldn't update the channel. That name is taken.").assertIsDisplayed()
    }

    @Test
    fun `without the channels there is a way to try again`() {
        channels.state = ChannelEditorState(isLoading = false, cannotLoad = ChannelTrouble.PluginTooOld)
        show()
        compose.onNodeWithText("Couldn't load channels.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("New Channel").assertDoesNotExist()
        compose.onNodeWithText("Try Again").performClick()
        assertEquals(listOf("retry"), done)
    }

    @Test
    fun `at the largest text everything can be reached`() {
        show(textSize = 2f)
        picture("phone-manage-channels-large")
        open("All Day Long")
        picture("phone-manage-channel-large")
        compose.onNodeWithText("Delete Channel").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove Night Desk").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Cozy Autumn").performScrollTo().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet the lines stay together in the middle`() {
        show()
        picture("tablet-manage-channels")
        val line = compose.onNode(hasText("Late Films") and hasClickAction()).fetchSemanticsNode().boundsInRoot
        assertTrue("$line", line.width <= 640 * 2 && line.left > 300 * 2)
        open("Late Films")
        picture("tablet-manage-channel")
        compose.onAllNodes(hasText("Delete Channel")).assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `Add to Channel on a tablet`() {
        show(TheTitle)
        picture("tablet-add-to-channel")
        compose.onNodeWithText("Late Films").assertIsDisplayed()
    }
}

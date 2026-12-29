package dev.bitstorm.sashimi.ui.channels

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.core.channels.GuideJump
import dev.bitstorm.sashimi.core.channels.GuideState
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.ui.theme.SashimiBackground
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.LocalImageUrls
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The channels' week on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuideTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(aGuide())
    private var jump by mutableStateOf<GuideJump?>(null)
    private var jumps by mutableIntStateOf(0)
    private val done = mutableListOf<String>()
    private val reminders = someReminders()

    private fun show() {
        val images = ImageUrlBuilder { HeldServer().client }
        compose.setContent {
            SashimiTheme {
                CompositionLocalProvider(LocalImageUrls provides images) {
                    Guide(
                        state = state,
                        time = Evening,
                        use24Hour = false,
                        jump = jump,
                        jumps = jumps,
                        onJump = {
                            jump = it.takeIf { place -> place.kind != GuideJump.Kind.NOW }
                            jumps++
                        },
                        onWatch = { done += it },
                        onRetry = { done += "retry" },
                        loadItem = ::aFilm,
                        onBack = {},
                        modifier = Modifier.background(SashimiBackground),
                        reminders = rememberReminderUi(reminders),
                    )
                }
            }
        }
    }

    private fun picture(name: String) {
        val image = compose.onRoot().captureToImage().asAndroidBitmap()
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun card(words: String) = compose.onAllNodes(hasContentDescription(words, substring = true)).onFirst()

    @Test
    fun `what is on is watched, what comes later is explained`() {
        show()
        picture("phone-guide")
        card("Deep Space, ").performClick()
        assertEquals(listOf("deep space"), done)
        card("8:40 PM").performClick()
        compose.onNodeWithText("Thu, Dec 24 · 8:40 PM – 9:20 PM").assertIsDisplayed()
        compose.onNodeWithText("Airs later. Tune in when it starts.").assertExists()
        assertEquals(1, done.size)
    }

    @Test
    fun `TalkBack says what kind of programme it is in words`() {
        show()
        card("Late Films, Night Desk, 1980, ").assertIsDisplayed()
    }

    @Test
    fun `a reminder is set and taken back from the sheet, and listed above the guide`() {
        show()
        compose.onNodeWithText("Reminders", substring = true).assertDoesNotExist()
        card("8:40 PM").performClick()
        picture("phone-guide-later")
        compose.onNodeWithText("Remind Me").performScrollTo().performClick()
        assertEquals(1, reminders.reminders.value.size)
        compose.onNodeWithText("Cancel Reminder").performClick()
        assertEquals(0, reminders.reminders.value.size)
        compose.onNodeWithText("Remind Me").performClick()
        compose.onNodeWithContentDescription("Close sheet").performTouchInput { click(topCenter) }
        compose.onNodeWithText("Airs later. Tune in when it starts.").assertDoesNotExist()
        compose.runOnIdle { reminders.set("Night Desk", Evening.plusSeconds(90_000), "Kitchen") }

        compose.onNodeWithText("Reminders · 2").performClick()
        compose.onNodeWithText("Thu, Dec 24 · 8:40 PM · Late Films").assertIsDisplayed()
        picture("phone-reminders")
        compose.onNodeWithContentDescription("Remove the reminder for Night Desk").performClick()
        assertEquals(1, reminders.reminders.value.size)
        compose.onNodeWithText("Clear All").performClick()
        assertEquals(0, reminders.reminders.value.size)
        compose.onNodeWithText("Reminders", substring = true).assertDoesNotExist()
    }

    @Test
    fun `a day takes every row to that evening, and Now back`() {
        show()
        compose.onNodeWithText("Fri").performClick()
        card("Late Films, ").assertExists()
        for (name in listOf("Late Films", "Deep Space")) {
            compose
                .onAllNodes(hasContentDescription(name, substring = true) and hasContentDescription("Friday 6:00 PM", substring = true))
                .onFirst()
                .assertIsDisplayed()
        }
        picture("phone-guide-friday")
        compose.onNodeWithText("Now").performClick()
        card("now, 40 minutes left").assertIsDisplayed()
    }

    @Test
    fun `a row that was out of sight goes to that evening too, and Now undoes a scroll`() {
        show()
        val channels = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        channels.performScrollToIndex(state.rows.lastIndex)
        compose.onNodeWithText("Fri").performClick()
        channels.performScrollToIndex(0)
        val first = hasContentDescription("Late Films", substring = true)
        compose.onNode(first and hasContentDescription("Friday 6:00 PM", substring = true)).assertIsDisplayed()

        compose.onNodeWithText("Now").performClick()
        compose
            .onNode(
                hasScrollToIndexAction() and hasAnyDescendant(first) and !hasAnyDescendant(hasText("LATE FILMS")),
            ).performScrollToIndex(5)
        compose.onNode(first and hasContentDescription("now, 40 minutes left", substring = true)).assertDoesNotExist()
        compose.onNodeWithText("Now").performClick()
        compose.onNode(first and hasContentDescription("now, 40 minutes left", substring = true)).assertIsDisplayed()
    }

    @Test
    fun `a server that fails says so`() {
        state = GuideState(isLoading = false, failure = ServerFailure.UNREACHABLE)
        show()
        compose.onNodeWithText("Couldn't load the guide. Check your server and try again.").assertIsDisplayed()
        compose.onNodeWithText("Try Again").performClick()
        assertEquals(listOf("retry"), done)
    }
}

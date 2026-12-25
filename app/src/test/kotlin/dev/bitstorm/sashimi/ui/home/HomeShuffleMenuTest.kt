package dev.bitstorm.sashimi.ui.home

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.ui.settings.shuffleLibraries
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeShuffleMenuTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var libraries by mutableStateOf(listOf(JellyfinLibrary("f", "Films", "movies"), JellyfinLibrary("s", "Shows", "tvshows")))
    private var chosen by mutableStateOf(emptySet<String>())
    private val shuffled = mutableListOf<String>()

    private fun show() =
        compose.setContent {
            SashimiTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Row(horizontalArrangement = Arrangement.End) { HomeShuffleMenu(libraries, chosen) { shuffled += it.name } }
                }
            }
        }

    @Test
    fun `it asks which library, or goes straight to the chosen one`() {
        show()
        compose.onNodeWithContentDescription("Shuffle").performClick()
        val menu = compose.onNode(isPopup() and hasAnyDescendant(hasText("Films")))
        val file = File("build/tv-screenshots/phone-home-shuffle.png").apply { parentFile?.mkdirs() }
        file.outputStream().use { menu.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
        compose.onNodeWithText("Shows").performClick()
        compose.onNodeWithText("Films").assertDoesNotExist()
        assertEquals(listOf("Shows"), shuffled)

        chosen = setOf("f")
        compose.onNodeWithContentDescription("Shuffle Films").performClick()
        compose.onNodeWithText("Shows").assertDoesNotExist()
        assertEquals(listOf("Shows", "Films"), shuffled)

        libraries = emptyList()
        compose.onNodeWithContentDescription("Shuffle", substring = true).assertDoesNotExist()
    }

    @Test
    fun `Settings lists the libraries, two of one name apart`() {
        val rows =
            listOf(
                HomeRowConfig.continueWatching(),
                HomeRowConfig.library("a", "Films"),
                HomeRowConfig.library("b", "Films"),
                HomeRowConfig.library("y", "YouTube"),
            )
        assertEquals(mapOf("Films" to "a", "Films (2)" to "b"), shuffleLibraries(rows))
    }
}

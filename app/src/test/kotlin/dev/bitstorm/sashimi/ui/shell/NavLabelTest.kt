package dev.bitstorm.sashimi.ui.shell

import android.app.Application
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The bottom bar with every tab on a narrow phone with large text, in every language: no label
 * is cut off, and none touches the edge of the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NavLabelTest {
    @get:Rule
    val compose = createComposeRule()

    private fun cutOff(language: String): List<String> {
        RuntimeEnvironment.setQualifiers("+$language")
        // The most Android offers; the bar itself stops at its own cap.
        RuntimeEnvironment.setFontScale(2f)
        val resources = ApplicationProvider.getApplicationContext<Application>().resources
        compose.setContent {
            SashimiTheme {
                NavigationBar {
                    Destination.entries.forEach {
                        NavigationBarItem(
                            selected = false,
                            onClick = {},
                            icon = {},
                            label = { NavLabel(stringResource(it.shortLabelRes), small = true) },
                        )
                    }
                }
            }
        }
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        return Destination.entries.map { resources.getString(it.shortLabelRes) }.filter { label ->
            val bounds = compose.onNodeWithText(label, useUnmergedTree = true).getUnclippedBoundsInRoot()
            val layouts = mutableListOf<TextLayoutResult>()
            compose
                .onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            layout.isLineEllipsized(0) ||
                layout.hasVisualOverflow ||
                bounds.left < screen.left + MARGIN ||
                bounds.right > screen.right - MARGIN
        }
    }

    private fun fits(language: String) = assertEquals(emptyList<String>(), cutOff(language))

    @Test fun english() = fits("en")

    @Test fun german() = fits("de")

    @Test fun spanish() = fits("es")

    @Test fun french() = fits("fr")

    @Test fun portuguese() = fits("pt-rBR")

    @Test fun japanese() = fits("ja")

    private companion object {
        val MARGIN = 2.dp
    }
}

package dev.bitstorm.sashimi.ui.theme

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import dev.bitstorm.sashimi.core.server.ServerKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Purple for Jellyfin exactly as before, gold for Plex, on what is on screen already. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ServerAccentTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @After
    fun backToJellyfin() {
        ServerAccent.kind = ServerKind.JELLYFIN
    }

    @Test
    fun `Jellyfin's colours are the ones the app always had`() {
        assertEquals(Color(0xFF8C5CC7), SashimiAccent)
        assertEquals(Color(0xFF8C5CC7), SashimiAccentUnderWhite)
        assertEquals(Color(0xFFBD3EED), SashimiBadge)
        assertEquals(Color.White, SashimiOnAccent)
        assertEquals(Color(0xFF5CADE6), SashimiLink)
        assertEquals(Color(0xFF475973), SashimiSelected)
    }

    @Test
    fun `a switch recolours what shows, there and back`() {
        var primary = Color.Unspecified
        var onPrimary = Color.Unspecified
        var selected = Color.Unspecified
        var label = Color.Unspecified
        compose.setContent {
            SashimiTheme {
                primary = MaterialTheme.colorScheme.primary
                onPrimary = MaterialTheme.colorScheme.onPrimary
                label = NavigationBarItemDefaults.colors().selectedTextColor
                selected = MaterialTheme.colorScheme.secondaryContainer
                Box(Modifier.size(40.dp).background(SashimiAccent))
            }
        }

        fun shown(): Int {
            compose.waitForIdle()
            return compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .getPixel(5, 5)
        }
        assertEquals(0xFF8C5CC7.toInt(), shown())
        assertEquals(Color(0xFF8C5CC7) to Color.White, primary to onPrimary)
        assertEquals("the tab's name", Color(0xFF5CADE6), label)
        assertEquals("Material's own", darkColorScheme().secondaryContainer, selected)
        ServerAccent.kind = ServerKind.PLEX
        assertEquals(0xFFE5A00D.toInt(), shown())
        assertEquals(PlexSelected, selected)
        assertEquals("the tab's name", PlexGold, label)
        assertEquals("See All", PlexGold, SashimiLink)
        assertEquals("behind the side menu", PlexSelected, SashimiSelected)
        assertEquals(Color(0xFFE5A00D), primary)
        assertEquals(OnPlexGold, onPrimary)
        ServerAccent.kind = ServerKind.JELLYFIN
        assertEquals(0xFF8C5CC7.toInt(), shown())
    }

    @Test
    fun `words can be read on the gold`() {
        ServerAccent.kind = ServerKind.PLEX

        fun contrast(
            one: Color,
            other: Color,
        ): Float {
            val (dark, light) = listOf(one.luminance(), other.luminance()).sorted()
            return (light + 0.05f) / (dark + 0.05f)
        }
        assertTrue(contrast(SashimiOnAccent, SashimiAccent) > 4.5f)
        // Bold words, and pictures.
        assertTrue(contrast(Color.White, SashimiAccentUnderWhite) > 3f)
        assertTrue(contrast(accentShade(Color.Black), SashimiCard) > 4.5f)
    }

    /** A colour kept in a `val` of a file or a class is read once, and stays when the server changes. */
    @Test
    fun `nothing keeps the accent from before a switch`() {
        val root = listOf(File("src/main/kotlin"), File("app/src/main/kotlin")).first { it.exists() }
        val sources = root.walk().filter { it.extension == "kt" }.toList()
        assertTrue(sources.size > 100)
        val kept =
            Regex(
                """^(    )?(private |internal )*val \w+(: \w+)? =.*Sashimi(Accent|OnAccent|Badge|AccentUnderWhite|Link|Selected)\b""",
                RegexOption.MULTILINE,
            )
        val inComposable = Regex("""^    val""")
        val found =
            sources.flatMap { file ->
                kept
                    .findAll(file.readText())
                    .map { it.value }
                    .filterNot { inComposable.containsMatchIn(it) }
                    .map { "${file.name}: $it" }
            }
        assertEquals(emptyList<String>(), found)
        val purples = Regex("0xFF(8C5CC7|BD3EED|475973)", RegexOption.IGNORE_CASE)
        val copies = sources.filter { it.parentFile?.name != "theme" && purples.containsMatchIn(it.readText()) }.map { it.name }
        assertEquals("a copy of a colour that follows the server", emptyList<String>(), copies)
        assertTrue(PlexGold.toArgb() != JellyfinPurple.toArgb())
    }

    @Test
    fun `white can be read on what lies under it`() {
        for (kind in ServerKind.entries) {
            ServerAccent.kind = kind
            val contrast = 1.05f / (SashimiAccentUnderWhite.luminance() + 0.05f)
            assertTrue("$kind: $contrast", contrast >= 4.5f)
        }
    }
}

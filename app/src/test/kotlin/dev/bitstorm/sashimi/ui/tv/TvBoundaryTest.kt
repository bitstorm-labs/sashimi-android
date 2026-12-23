package dev.bitstorm.sashimi.ui.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phone and TV share ViewModels and small pieces, never screens: the phone app
 * doesn't know about `ui.tv` beyond starting it on a TV, and `ui.tv` knows the
 * phone app only to start that on a phone, and doesn't draw its screens. Kept, it
 * lets the TV code move to a module of its own later.
 */
class TvBoundaryTest {
    private val sources =
        listOf("src/main/kotlin", "app/src/main/kotlin")
            .map(::File)
            .first { it.exists() }
            .walk()
            .filter { it.extension == "kt" }
            .toList()

    private fun File.isTv() = invariantSeparatorsPath.contains("/ui/tv/")

    @Test
    fun `phone code does not use the TV package`() {
        val used = Regex("""sashimi\.ui\.tv\.[\w.]+""")
        val uses = sources.filter { !it.isTv() }.flatMap { file -> used.findAll(file.readText()).map { "${file.name}: ${it.value}" } }
        assertEquals(listOf("MainActivity.kt: sashimi.ui.tv.TvActivity"), uses)
    }

    @Test
    fun `TV code does not use phone screens`() {
        val phoneScreen = Regex("""sashimi\.(?!ui\.tv\.)[\w.]*\b(MainActivity|\w+Screen)\b""")
        val tv = sources.filter { it.isTv() }
        assertTrue("found no TV sources to check", tv.isNotEmpty())
        val uses =
            tv.flatMap { file ->
                phoneScreen
                    .findAll(file.readText())
                    .map { it.groupValues[1] }
                    .filter { it !in SHARED_SCREENS }
                    .map { "${file.name}: $it" }
            }
        // Only to send a phone that ended up here back to its own app.
        assertEquals(listOf("TvActivity.kt: MainActivity"), uses)
    }

    /** TvKeyFrame sees only its own window's keys: in another one, a TV's keyboard could go on taking them. */
    @Test
    fun `TV code opens no window of its own`() {
        val window = Regex("""\b(\w*Dialog|\w*Popup\w*|\w*DropdownMenu\w*|\w*BottomSheet|TooltipBox)\s*\(""")
        val opened =
            sources.filter { it.isTv() || it.nameWithoutExtension in SHARED_SCREENS }.flatMap { file ->
                window
                    .findAll(file.readText())
                    .map { it.groupValues[1] }
                    .filter { it != "TvDialog" }
                    .map { "${file.name}: $it" }
            }
        assertEquals(emptyList<String>(), opened)
    }

    private companion object {
        /** Already built for a remote (see the plan's screen table). */
        val SHARED_SCREENS = setOf("UpNextScreen", "WrappedStoryScreen")
    }
}

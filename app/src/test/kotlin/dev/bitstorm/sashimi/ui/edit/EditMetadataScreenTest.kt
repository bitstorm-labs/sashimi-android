package dev.bitstorm.sashimi.ui.edit

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import dev.bitstorm.sashimi.core.edit.EditedPerson
import dev.bitstorm.sashimi.core.edit.ItemEdit
import dev.bitstorm.sashimi.core.edit.LockableField
import dev.bitstorm.sashimi.ui.theme.SashimiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
class EditMetadataScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val film =
        ItemEdit(
            name = "Low Tide",
            sortName = "",
            originalTitle = "Lavvann",
            overview = "The tide stops coming in one winter, and only the lighthouse keeper seems to notice.",
            tagline = "Wait for it.",
            year = "2014",
            premiereDate = "2014-05-01",
            officialRating = "PG",
            communityRating = "7.2",
            genres = listOf("Drama", "Mystery"),
            tags = listOf("sea"),
            studios = listOf("North Pier"),
            people = listOf(EditedPerson("Ida Berg", "Keeper", "Actor"), EditedPerson("Per Dal", "", "Director")),
            providerIds = mapOf("Tmdb" to "603"),
            locked = setOf("Overview"),
            isLocked = false,
        )
    private var state by mutableStateOf(EditMetadataState(film, film))
    private var saved: ItemEdit? = null
    private var closed = 0

    private fun show() =
        compose.setContent {
            SashimiTheme {
                EditMetadataPage(
                    state,
                    onChange = { how -> state = state.copy(edit = state.edit?.let(how)) },
                    onSave = { saved = state.edit },
                    onRetry = {},
                    onNoticeShown = {},
                    onClose = { closed++ },
                )
            }
        }

    private fun field(text: String) = compose.onNode(hasSetTextAction() and hasText(text))

    private fun screenshot(name: String) {
        val file = File("build/tv-screenshots/$name.png").apply { parentFile?.mkdirs() }
        file.outputStream().use {
            compose
                .onRoot()
                .captureToImage()
                .asAndroidBitmap()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun goBack() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun `a change can be saved, and one that can't be right says so`() {
        show()
        screenshot("phone-edit-metadata")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        field("Title").performTextReplacement("High Tide")
        compose.onNodeWithText("Save").assertIsEnabled()
        field("Year").performTextReplacement("20")
        compose.onNodeWithText("Four digits").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        field("Year").performTextReplacement("2015")
        compose.onNodeWithText("Save").performClick()
        assertEquals(film.copy(name = "High Tide", year = "2015"), saved)
    }

    @Test
    fun `an odd year the server had is no reason not to save, until it is changed`() {
        val odd = film.copy(year = "0", communityRating = "85.5")
        state = EditMetadataState(odd, odd)
        show()
        field("Title").performTextReplacement("High Tide")
        compose.onNodeWithText("Four digits").assertDoesNotExist()
        compose.onNodeWithText("From 0 to 10").assertDoesNotExist()
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(odd.copy(name = "High Tide"), saved)
        field("Year").performTextReplacement("1")
        compose.onNodeWithText("Four digits").assertExists()
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun `locks can be set and taken away`() {
        show()
        compose.onNodeWithContentDescription("Unlock Overview").performClick()
        compose.onNodeWithContentDescription("Lock Title").performClick()
        assertEquals(setOf(LockableField.NAME.wire), state.edit?.locked)
    }

    @Test
    fun `genres can be taken away and added, also one that Save finds half typed`() {
        show()
        compose.onNodeWithText("Drama").performScrollTo().performClick()
        field("Add a genre").performScrollTo().performTextInput("Comedy")
        field("Comedy").performImeAction()
        assertEquals(listOf("Mystery", "Comedy"), state.edit?.genres)
        field("Add a genre").performTextInput("comedy")
        field("comedy").performImeAction()
        assertEquals("only once", listOf("Mystery", "Comedy"), state.edit?.genres)
        screenshot("phone-edit-genres")

        state = EditMetadataState(film, film)
        compose.waitForIdle()
        field("Add a tag").performScrollTo().performClick()
        field("Add a tag").performTextInput("winter")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        assertEquals(listOf("sea", "winter"), saved?.tags)
    }

    @Test
    fun `people can be removed, and one that is changed keeps its place`() {
        show()
        compose.onNodeWithContentDescription("Remove Per Dal").performScrollTo().performClick()
        assertEquals(film.people.take(1), state.edit?.people)
        screenshot("phone-edit-people")
        val (ida, per) = film.people
        val eli = EditedPerson("Eli Moe", "", "Writer")
        assertEquals(listOf(eli, per), film.people.with(eli, 0))
        assertEquals(listOf(ida, per, eli), film.people.with(eli, 2))
    }

    /** Without the dialog: a text field in one never comes to rest in these tests. */
    @Test
    fun `a person has a name, a kind and a role`() {
        var person by mutableStateOf(EditedPerson("", "", "Actor"))
        compose.setContent { SashimiTheme { PersonFields(person) { person = it } } }
        field("Name").performTextInput("Eli Moe")
        field("Role").performTextInput("Script")
        compose.onNodeWithText("Actor").performClick()
        compose.onNodeWithText("Guest Star").performClick()
        assertEquals(EditedPerson("Eli Moe", "Script", "GuestStar"), person)
    }

    @Test
    fun `leaving asks only when something would be lost`() {
        show()
        goBack()
        compose.waitForIdle()
        val left = closed + if (compose.activity.isFinishing) 1 else 0
        assertTrue("nothing changed", left == 1)
    }

    @Test
    fun `leaving with changes asks first`() {
        show()
        field("Title").performTextReplacement("High Tide")
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Keep Editing").performClick()
        assertEquals(0, closed)
        goBack()
        compose.onNodeWithText("Discard").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun `it can't be left or changed while it is being saved`() {
        state = EditMetadataState(film, film.copy(name = "High Tide"), isSaving = true)
        show()
        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Discard").assertDoesNotExist()
        field("Year").performTextReplacement("2015")
        assertEquals("2014", state.edit?.year)
        assertEquals(0, closed)
    }
}

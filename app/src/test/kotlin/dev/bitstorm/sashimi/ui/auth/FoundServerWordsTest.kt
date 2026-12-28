package dev.bitstorm.sashimi.ui.auth

import android.app.Application
import dev.bitstorm.sashimi.core.server.ServerNote
import dev.bitstorm.sashimi.english
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class FoundServerWordsTest {
    @Test
    fun `what is said beside a found server`() {
        assertEquals(
            listOf(
                "Same name as your saved server at media.example.com",
                "Same name as your saved server at media.example.com, but a different server",
                "Same name and address as your saved server, but a different server",
                "Another server here has the same name",
            ),
            listOf(
                ServerNote.SavedAt("media.example.com", isDifferentServer = false),
                ServerNote.SavedAt("media.example.com", isDifferentServer = true),
                ServerNote.SavedHereButDifferent,
                ServerNote.SameNameHere,
            ).map { it.words.english() },
        )
    }
}

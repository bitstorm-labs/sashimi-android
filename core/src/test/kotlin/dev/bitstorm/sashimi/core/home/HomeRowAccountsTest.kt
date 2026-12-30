package dev.bitstorm.sashimi.core.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.session.PrefsHomeRowStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Each account (server + user) keeps its own Home order: a server switch must not cost the other server its rows (#318). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HomeRowAccountsTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private var account: String? = "server-a/user-1"

    private fun lib(
        id: String,
        name: String,
    ) = JellyfinLibrary(id = id, name = name, collectionType = "movies")

    private fun libraryIds(settings: HomeRowSettings) =
        settings.rows.value
            .filter { it.kind == HomeRowConfig.Kind.LIBRARY }
            .map { it.id }

    @Test
    fun `switching servers and back keeps the first server's library rows, order and toggles`() {
        val settings = HomeRowSettings(PrefsHomeRowStore(ctx, { account })) { account }
        settings.updateLibraries(listOf(lib("a-movies", "Movies"), lib("a-shows", "Shows")))
        settings.moveRow("a-shows", "a-movies")
        settings.toggleRow("a-movies")

        account = "server-b/user-1"
        settings.accountChanged()
        settings.updateLibraries(listOf(lib("b-films", "Films")))
        assertEquals(listOf("b-films"), libraryIds(settings))

        account = "server-a/user-1"
        settings.accountChanged()
        settings.updateLibraries(listOf(lib("a-movies", "Movies"), lib("a-shows", "Shows")))

        assertEquals(listOf("a-shows", "a-movies"), libraryIds(settings))
        assertFalse(
            settings.rows.value
                .single { it.id == "a-movies" }
                .isEnabled,
        )
    }

    @Test
    fun `a reconcile that beats the account change still edits the right account`() {
        val settings = HomeRowSettings(PrefsHomeRowStore(ctx, { account })) { account }
        settings.updateLibraries(listOf(lib("a-movies", "Movies")))

        // Server B's libraries arrive before anything called accountChanged().
        account = "server-b/user-1"
        settings.updateLibraries(listOf(lib("b-films", "Films")))

        account = "server-a/user-1"
        settings.accountChanged()
        assertEquals(listOf("a-movies"), libraryIds(settings))
    }

    @Test
    fun `an account with no order of its own starts from the one saved before per-account orders`() {
        // What earlier versions saved: one device-wide order.
        val legacy = HomeRowSettings(PrefsHomeRowStore(ctx, { null }))
        legacy.updateLibraries(listOf(lib("a-movies", "Movies"), lib("a-shows", "Shows")))
        legacy.moveRow("a-shows", "a-movies")

        val upgraded = HomeRowSettings(PrefsHomeRowStore(ctx, { account })) { account }

        assertEquals(listOf("a-shows", "a-movies"), libraryIds(upgraded))
    }
}

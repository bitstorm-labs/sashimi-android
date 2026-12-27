package dev.bitstorm.sashimi.core.session

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PrefsServerStoreTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = ctx.getSharedPreferences("sashimi_servers", Context.MODE_PRIVATE)

    @Test
    fun `an unreadable server list is kept aside before the next save replaces it`() {
        val corrupt = """[{"id":"a","name":"A","url":"https://a.example.com","username":"Al""" // truncated
        prefs.edit().putString("servers", corrupt).commit()
        val store = PrefsServerStore(ctx)

        assertTrue(store.loadServers().isEmpty())
        store.saveServers(listOf(ServerConfig("b", "B", "https://b.example.com", "Bo", "user-b")))

        assertEquals(corrupt, prefs.getString(PrefsServerStore.KEY_SERVERS_UNREADABLE, null))
        assertTrue(store.hasUnreadableServers())
        assertEquals(listOf("b"), store.loadServers().map { it.id })
    }

    @Test
    fun `a list saved before servers had a Jellyfin id is read, and written as it was`() {
        val old = """[{"id":"a","name":"A","url":"https://a.example.com","username":"Al","userId":"user-a"}]"""
        prefs.edit().putString("servers", old).commit()
        val store = PrefsServerStore(ctx)
        assertEquals(listOf(ServerConfig("a", "A", "https://a.example.com", "Al", "user-a")), store.loadServers())
        store.saveServers(store.loadServers())
        assertEquals(old, prefs.getString("servers", null))
        store.saveServers(store.loadServers().map { it.copy(jellyfinId = "j") })
        assertEquals("j", store.loadServers().single().jellyfinId)
    }

    @Test
    fun `a removal still to be finished is there after a restart, until it is done`() {
        PrefsServerStore(ctx).add("a")
        PrefsServerStore(ctx).add("b")
        assertEquals(setOf("a", "b"), PrefsServerStore(ctx).pending())

        PrefsServerStore(ctx).done("a")
        assertEquals(setOf("b"), PrefsServerStore(ctx).pending())
    }
}

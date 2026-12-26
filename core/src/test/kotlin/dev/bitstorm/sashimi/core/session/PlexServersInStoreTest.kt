package dev.bitstorm.sashimi.core.session

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.core.server.ServerKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The saved list with Plex servers in it, and how it gets along with app versions from before there were any. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlexServersInStoreTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val prefs = ctx.getSharedPreferences("sashimi_servers", Context.MODE_PRIVATE)

    private val home = ServerConfig("home", "Home", "https://home.test", "Ada", "user-ada")
    private val away = ServerConfig("away", "Away", "https://away.test", "Bo", "user-bo")
    private val plex =
        ServerConfig(
            id = "plex",
            name = "Film Club",
            url = "https://club.plex.test:32400",
            username = "Ada",
            userId = "1234",
            kind = ServerKind.PLEX,
            plex =
                PlexServerInfo(
                    machineIdentifier = "machine",
                    isOwned = false,
                    sharedBy = "Bo",
                    addresses = listOf(PlexServerAddress("https://club.plex.test:32400", isLocal = true)),
                    lastGoodUri = "https://club.plex.test:32400",
                ),
        )

    /** The entry and the reader as they were in 0.38.0-beta12. */
    @Serializable
    private data class OldServerConfig(
        val id: String,
        var name: String,
        val url: String,
        val username: String,
        val userId: String,
    )

    private val oldJson = Json { ignoreUnknownKeys = true }

    private fun oldLoad() = oldJson.decodeFromString<List<OldServerConfig>>(prefs.getString("servers", null)!!)

    private fun oldSave(servers: List<OldServerConfig>) {
        prefs.edit().putString("servers", oldJson.encodeToString(servers)).commit()
    }

    @Test
    fun `a list from an earlier version is read as it was, and saved back the same`() {
        val saved =
            """[{"id":"home","name":"Home","url":"https://home.test","username":"Ada","userId":"user-ada"},""" +
                """{"id":"away","name":"Away","url":"https://away.test","username":"Bo","userId":"user-bo"}]"""
        prefs.edit().putString("servers", saved).commit()
        val store = PrefsServerStore(ctx)
        assertEquals(listOf(home, away), store.loadServers())
        assertTrue(store.loadServers().all { it.kind == ServerKind.JELLYFIN && it.plex == null })
        store.saveServers(store.loadServers())
        assertEquals(mapOf("servers" to saved), prefs.all)
    }

    @Test
    fun `Plex servers come back whole and in their place`() {
        PrefsServerStore(ctx).saveServers(listOf(home, plex, away))
        assertEquals(listOf(home, plex, away), PrefsServerStore(ctx).loadServers())
        PrefsServerStore(ctx).saveServers(listOf(away, home))
        assertEquals(listOf(away, home), PrefsServerStore(ctx).loadServers())
        assertEquals(setOf("servers"), prefs.all.keys)
    }

    @Test
    fun `an earlier version finds its own servers and no Plex one among them`() {
        PrefsServerStore(ctx).saveServers(listOf(plex, home, away))
        assertEquals(listOf("home", "away"), oldLoad().map { it.id })
    }

    @Test
    fun `what an earlier version saves in between loses no Plex server`() {
        PrefsServerStore(ctx).saveServers(listOf(plex, home))
        oldSave(oldLoad().filter { it.id != "home" } + OldServerConfig("away", "Away", "https://away.test", "Bo", "user-bo"))
        assertEquals(listOf(plex, away), PrefsServerStore(ctx).loadServers())
    }

    @Test
    fun `a Plex list that can't be read costs no Jellyfin server, and is kept aside`() {
        PrefsServerStore(ctx).saveServers(listOf(home, plex))
        prefs.edit().putString("servers.plex", "[{").commit()
        val store = PrefsServerStore(ctx)
        assertEquals(listOf(home), store.loadServers())
        assertTrue("its token may be wanted again", store.hasUnreadableServers())
        store.saveServers(listOf(home))
        assertEquals("[{", prefs.getString(PrefsServerStore.KEY_PLEX_UNREADABLE, null))
        assertFalse("servers.plex" in prefs.all)
    }

    /** It deletes, at every start, each of these whose server isn't in its list. */
    @Test
    fun `a Plex token has none of the names an earlier version cleans up`() {
        val oldNames = listOf("accessToken.", "deviceId.")
        assertTrue(CredentialKeys.PLEX.both("plex").none { key -> oldNames.any(key::startsWith) })
        assertEquals(setOf("accessToken.home", "deviceId.home"), CredentialKeys.JELLYFIN.both("home"))
        assertEquals("plex", CredentialKeys.serverIdOf(CredentialKeys.PLEX.token("plex")))
        assertEquals(null, CredentialKeys.serverIdOf("seerr.cookie"))
    }
}

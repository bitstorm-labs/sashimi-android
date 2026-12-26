package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.session.TokenStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A store that can be locked, as a keystore is before the first unlock, or full. */
class TestTokens : TokenStore {
    val values = mutableMapOf<String, String>()
    var isLocked = false
    var isFull = false
    var reads = 0

    override fun get(key: String): String? = values[key].takeIf { !isLocked }

    override fun getAll(keys: Set<String>): Map<String, String>? {
        reads++
        return if (isLocked) null else values.filterKeys { it in keys }
    }

    override fun save(
        value: String,
        key: String,
    ): Boolean = saveAll(mapOf(key to value))

    override fun saveAll(values: Map<String, String>): Boolean {
        if (isLocked || isFull) return false
        this.values += values
        return true
    }

    override fun delete(key: String) {
        if (!isLocked) values -= key
    }

    override fun deleteAll(keys: Set<String>): Boolean {
        if (isLocked) return false
        values -= keys
        return true
    }
}

class PlexAccountStoreTest {
    @get:Rule val plex = FakePlex()

    private val tokens = TestTokens()
    private val steps = Steps()

    private fun store() =
        PlexAccountStore(tokens, steps) { token ->
            PlexTvClient(token, TEST_IDENTITY, userUrl = plex.url + "user", resourcesUrl = plex.url + "resources?includeHttps=1")
        }

    private fun signedIn(): PlexAccountStore {
        plex.fixture("/user", "user")
        return store().also { assertEquals(PlexAccountCheck.SIGNED_IN, runBlocking { it.adopt("account-token") }) }
    }

    @Test
    fun `signing in keeps the token and the name, also for the next launch`() =
        runBlocking<Unit> {
            val store = signedIn()
            assertEquals("owner", store.account.value?.username)
            assertEquals("account-token", store.token())
            val request = plex.sent.single()
            assertEquals("account-token", request.headers["X-Plex-Token"])
            assertEquals("this-device", request.headers["X-Plex-Client-Identifier"])
            assertEquals("Sashimi", request.headers["X-Plex-Product"])
            val relaunched = store()
            relaunched.saved()
            assertEquals("114c62421aeb44f1", relaunched.account.value?.uuid)
            assertEquals("account-token", relaunched.token())
        }

    @Test
    fun `a new sign-in that doesn't work leaves the old one alone`() =
        runBlocking {
            val store = signedIn()
            plex.status("/user", 401)
            assertEquals(PlexAccountCheck.REJECTED, store.adopt("other"))
            plex.status("/user", 500)
            assertEquals(PlexAccountCheck.UNREACHABLE, store.adopt("other"))
            plex.json("/user", """{"title":"no uuid"}""")
            assertEquals(PlexAccountCheck.UNREACHABLE, store.adopt("other"))
            plex.fixture("/user", "user")
            assertEquals(PlexAccountCheck.CANCELLED, store.adopt("other") { false })
            tokens.isFull = true
            assertEquals(PlexAccountCheck.NOT_SAVED, store.adopt("other"))
            assertEquals("account-token", store.token())
        }

    @Test
    fun `a saved token that plex_tv refuses is forgotten, one it can't answer for isn't`() =
        runBlocking {
            val store = signedIn()
            plex.status("/user", 503)
            assertEquals(PlexAccountCheck.UNREACHABLE, store.revalidate())
            assertEquals("account-token", store.token())
            plex.status("/user", 401)
            assertEquals(PlexAccountCheck.REJECTED, store.revalidate())
            assertNull(store.token())
            assertNull(store.account.value)
            assertTrue(tokens.values.isEmpty())
        }

    @Test
    fun `signing out while plex_tv answers stands`() =
        runBlocking {
            val store = signedIn()
            val answers = plex.web.dispatcher
            plex.web.dispatcher =
                object : okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse {
                        store.signOut()
                        return answers.dispatch(request)
                    }
                }
            assertEquals(PlexAccountCheck.CANCELLED, store.revalidate())
            assertNull(store.token())
            assertTrue(tokens.values.isEmpty())
        }

    @Test
    fun `a locked store isn't signed out, and nothing is deleted`() =
        runBlocking<Unit> {
            signedIn()
            tokens.isLocked = true
            val store = store()
            assertNull(store.token())
            assertFalse(store.isSignedOut())
            assertEquals(PlexAccountCheck.UNREACHABLE, store.revalidate())
            assertFalse(store.signOut())
            tokens.isLocked = false
            assertEquals("account-token", store.token())
            assertEquals("owner", store.account.value?.username)
        }

    @Test
    fun `half a sign-in is none`() =
        runBlocking<Unit> {
            tokens.values["plex.accountToken"] = "left over"
            val store = store()
            assertNull(store.token())
            assertTrue(store.isSignedOut())
            assertTrue(tokens.values.isEmpty())
        }

    @Test
    fun `only servers are listed, each with its own token`() =
        runBlocking {
            val store = signedIn()
            plex.fixture("/resources", "resources")
            val servers = store.servers()
            assertEquals(listOf("Home", "Movies"), servers.map { it.name })
            assertEquals(listOf(true, false), servers.map { it.isOwned })
            assertEquals(listOf(null, "friend"), servers.map { it.sourceTitle })
            assertEquals(listOf(true, false, false), servers.first().connections.map { it.isLocal })
            assertEquals(listOf(false, false, true), servers.first().connections.map { it.isRelay })
            assertTrue(servers.all { it.isOnline })
        }

    @Test
    fun `a refused list signs out, and nobody signed in is said`() =
        runBlocking<Unit> {
            val store = signedIn()
            plex.status("/resources", 401)
            thrownBy<PlexError.Unauthorized> { store.servers() }
            assertNull(store.token())
            thrownBy<PlexError.NotSignedIn> { store.servers() }
        }

    @Test
    fun `somebody without a username goes by their title`() =
        runBlocking {
            plex.json("/user", """{"uuid":"u","username":" ","title":"Kid"}""")
            val store = store()
            store.adopt("t")
            assertEquals("Kid", store.account.value?.username)
        }

    @Test
    fun `nothing printed holds a token`() {
        val choice = PlexServerChoice("id", "name", true, null, TEST_TOKEN, emptyList())
        assertFalse(TEST_TOKEN in choice.toString())
        assertFalse("REDACTED" in PlexJson.resources(PlexFixture.text("resources")).toString())
    }

    @Test
    fun `nothing is read before somebody asks`() {
        signedIn()
        tokens.reads = 0
        val store = store()
        assertEquals(0, tokens.reads)
        assertNull(store.account.value)
    }

    @Test
    fun `signing out stands whenever it comes between the steps of a check or a sign-in`() =
        runBlocking {
            for (step in 1..6) {
                for (work in listOf<suspend (PlexAccountStore) -> Unit>({ it.revalidate() }, { it.adopt("another") })) {
                    val store = signedIn()
                    var isOut = false
                    steps.before(step) { isOut = store.signOut() }
                    work(store)
                    if (isOut) assertTrue("before step $step: ${tokens.values.keys}", tokens.values.isEmpty())
                    store.signOut()
                }
            }
        }

    @Test
    fun `a sign-in that is given up right before it is saved is not saved`() =
        runBlocking {
            val store = signedIn()
            var isWanted = true
            steps.before(1) { isWanted = false }
            assertEquals(PlexAccountCheck.CANCELLED, store.adopt("another") { isWanted })
            assertEquals("account-token", store.token())
        }
}

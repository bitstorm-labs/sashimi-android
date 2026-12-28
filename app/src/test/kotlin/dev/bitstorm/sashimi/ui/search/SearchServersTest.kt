package dev.bitstorm.sashimi.ui.search

import android.app.Application
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.search.RecentSearchPersistence
import dev.bitstorm.sashimi.core.search.RecentSearchStore
import dev.bitstorm.sashimi.core.search.ServerSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.signedOutSeerr
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One search over every saved server. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SearchServersTest {
    @get:Rule val rule = ViewModelRule()

    /** One saved server, with who is signed in to it. */
    private class Saved(
        val id: String,
        val http: HeldServer = HeldServer(),
        host: String = id,
    ) {
        val config = ServerConfig(id = id, name = "Server $id", url = "http://$host.test", username = "user-$id", userId = "user-$id")
        val credential = Credential("token-$id", "device-$id")

        /** Host, user in the path, token and device id of every request. */
        val asked = mutableListOf<String>()
        var titles = ""

        init {
            http.answer = { request ->
                val header = request.header("X-Emby-Authorization") ?: request.header("Authorization").orEmpty()
                val user = request.url.encodedPath.split("/")[2]
                asked += listOf(request.url.host, user, field(header, "Token"), field(header, "DeviceId")).joinToString(" ")
                titles.ifEmpty { null }
            }
        }

        private fun field(
            header: String,
            name: String,
        ) = header.substringAfter("$name=\"").substringBefore('"')

        fun finds(vararg names: String) = findsJson(*names.map { """{"Id":"$it on $id","Name":"$it","Type":"Movie"}""" }.toTypedArray())

        fun findsJson(vararg items: String) {
            titles = StubJellyfin.items(*items)
        }

        fun fails() {
            titles = ""
        }

        /** The server answers, and won't say what it has. */
        fun refuses(status: Int = 401) {
            titles = ""
            http.fail("/Users/user-$id/Items", status)
        }
    }

    private val house = Saved("house")
    private val den = Saved("den")
    private val cabin = Saved("cabin")
    private var saved = listOf(house, den, cabin)
    private var active = house
    private var signedOut = emptySet<String>()
    private val switches = MutableSharedFlow<Unit>()

    private val shared = house.http.client.also { signIn(house) }

    private fun signIn(to: Saved) = house.http.client.configure(to.config.url, to.credential, to.config.userId)

    private fun viewModel() =
        SearchViewModel(
            ServerSearch(
                shared = shared,
                servers = { saved.map { it.config } },
                activeServerId = { active.id },
                credentialFor = { server -> saved.first { it.id == server.id }.credential.takeIf { server.id !in signedOut } },
                clientFor = { server, credential ->
                    saved
                        .first { it.id == server.id }
                        .http.client
                        .forServer(server.url, credential, server.userId)
                },
            ),
            RecentSearchStore(
                object : RecentSearchPersistence {
                    override fun load(): List<String> = emptyList()

                    override fun save(searches: List<String>) = Unit
                },
            ),
            SeerrSearch(signedOutSeerr()),
            switches,
        )

    /** Each title with the servers it is on, the one it would open on first. */
    private fun SearchViewModel.found() = state.value.titles.map { title -> title.primary.item.name + title.sources.map { it.serverId } }

    private fun TestScope.search(
        vm: SearchViewModel,
        text: String,
    ) {
        vm.onSearchTextChange(text)
        advanceTimeBy(301)
        runCurrent()
    }

    @Test
    fun `every server is asked once, as its own user with its own token`() =
        rule.test {
            saved.forEach { it.finds("Moth") }
            search(viewModel(), "mo")
            saved.forEach { assertEquals(listOf("${it.id}.test user-${it.id} token-${it.id} device-${it.id}"), it.asked) }
        }

    @Test
    fun `a title on several servers shows once, the active server's copy first`() =
        rule.test {
            house.finds("Moth", "Iron")
            den.finds("Slow", "Moth")
            cabin.finds("Moth")
            val vm = viewModel()
            search(vm, "mo")
            assertEquals(listOf("Moth[house, den, cabin]", "Iron[house]", "Slow[den]"), vm.found())
            assertEquals(
                "each copy opens as what it is there",
                listOf("Moth on house", "Moth on den", "Moth on cabin"),
                vm.state.value.titles
                    .first()
                    .sources
                    .map { it.item.id },
            )
        }

    @Test
    fun `what one server found shows before the others answer, and stays where it is`() =
        rule.test {
            den.finds("Slow", "Moth")
            house.finds("Moth", "Iron")
            cabin.finds("Lake")
            val atHouse = house.http.hold()
            val atCabin = cabin.http.hold()
            val vm = viewModel()
            search(vm, "mo")
            assertEquals(listOf("Slow[den]", "Moth[den]"), vm.found())
            assertEquals(2, vm.state.value.waitingServers)

            atHouse.release()
            runCurrent()
            assertEquals(listOf("Slow[den]", "Moth[house, den]", "Iron[house]"), vm.found())
            assertEquals(
                "1 server hasn't answered yet",
                vm.state.value.stillWaiting
                    ?.english(),
            )
            assertEquals("Found · later", withStillWaiting("Found", "later"))

            atCabin.release()
            runCurrent()
            assertEquals(listOf("Slow[den]", "Moth[house, den]", "Iron[house]", "Lake[cabin]"), vm.found())
            assertNull(vm.state.value.stillWaiting)
            assertNull(vm.state.value.missing)
        }

    @Test
    fun `what comes in late never lands under a newer search`() =
        rule.test {
            house.finds("Moth")
            den.finds("Late")
            val late = den.http.hold()
            val vm = viewModel()
            search(vm, "mo")
            den.http.resume()
            den.finds()
            house.finds("Tin")
            search(vm, "tin")
            late.release()
            den.finds("Late")
            advanceUntilIdle()
            assertEquals(listOf("Tin[house]"), vm.found())
        }

    @Test
    fun `nor for a viewer who has switched away, whose own search runs instead`() =
        rule.test {
            house.finds("Moth")
            den.finds("Slow")
            cabin.finds("Late")
            val late = cabin.http.hold()
            val vm = viewModel()
            search(vm, "mo")
            assertEquals(listOf("Moth[house]", "Slow[den]"), vm.found())

            // Signed out of the first one, so only the other two are left.
            cabin.http.resume()
            cabin.finds()
            den.finds("Tide")
            val next = den.http.hold()
            active = den
            saved = listOf(den, cabin)
            switches.emit(Unit)
            runCurrent()
            late.release()
            runCurrent()
            assertEquals("nothing of the last viewer's", emptyList<String>(), vm.found())
            next.release()
            advanceUntilIdle()
            assertEquals(listOf("Tide[den]"), vm.found())
            assertTrue(
                vm.state.value.hasMenu(
                    vm.state.value.titles
                        .single(),
                ),
            )
        }

    @Test
    fun `a silent server holds up no other, and is given up on in the end`() =
        rule.test {
            house.finds("Moth")
            den.finds("Slow")
            cabin.http.hold()
            val vm = viewModel()
            search(vm, "mo")
            assertEquals(listOf("Moth[house]", "Slow[den]"), vm.found())
            advanceTimeBy(2_000)
            assertEquals("already worth keeping", listOf("mo"), vm.recentSearches.value)

            advanceTimeBy(20_000)
            assertEquals(listOf("Moth[house]", "Slow[den]"), vm.found())
            assertFalse(vm.state.value.isSearching)
            assertNull(vm.state.value.error)
            assertEquals(
                "1 server couldn't be reached, so this list may be incomplete.",
                vm.state.value.missing
                    ?.english(),
            )
        }

    @Test
    fun `an active server that fails doesn't hide what the others have`() =
        rule.test {
            house.fails()
            den.finds("Slow")
            cabin.finds()
            val vm = viewModel()
            search(vm, "mo")
            advanceUntilIdle()
            assertEquals(listOf("Slow[den]"), vm.found())
            assertNull(vm.state.value.error)
            assertFalse(
                "a menu would act on the active server",
                vm.state.value.hasMenu(
                    vm.state.value.titles
                        .single(),
                ),
            )
        }

    @Test
    fun `a server that answers without searching isn't said to be out of reach`() =
        rule.test {
            house.finds("Moth")
            den.refuses()
            cabin.finds()
            val vm = viewModel()
            search(vm, "mo")
            assertEquals(
                "1 server couldn't be searched, so this list may be incomplete.",
                vm.state.value.missing
                    ?.english(),
            )
            cabin.refuses(500)
            vm.retry()
            advanceUntilIdle()
            assertEquals(
                "2 servers couldn't be searched, so this list may be incomplete.",
                vm.state.value.missing
                    ?.english(),
            )
        }

    @Test
    fun `there is something to show as soon as there is something to request`() {
        val searching = SearchUiState(searchText = "mo", answeredQuery = "mo", isSearching = true, waitingServers = 1)
        assertTrue(searching.isStillEmpty(hasMore = false))
        assertFalse(searching.isStillEmpty(hasMore = true))
        assertTrue("that was for other words", searching.copy(searchText = "moss").isStillEmpty(hasMore = true))
        assertFalse(searching.copy(isSearching = false).isStillEmpty(hasMore = false))
    }

    @Test
    fun `only when all of them fail is it an error`() =
        rule.test {
            house.fails()
            den.fails()
            cabin.http.hold()
            val vm = viewModel()
            search(vm, "mo")
            advanceUntilIdle()
            assertEquals(
                "Couldn't reach any of your servers. Check that they're running, then try again.",
                vm.state.value.error
                    ?.english(),
            )
            assertNull(vm.state.value.missing)
        }

    @Test
    fun `asking again keeps what a slow server had found`() =
        rule.test {
            house.finds("Moth")
            den.finds("Slow")
            cabin.finds()
            val vm = viewModel()
            search(vm, "mo")
            val again = den.http.hold()
            vm.retry()
            runCurrent()
            assertEquals(listOf("Moth[house]", "Slow[den]"), vm.found())
            assertNull("it has answered this", vm.state.value.stillWaiting)
            den.finds()
            again.release()
            runCurrent()
            assertEquals(listOf("Moth[house]"), vm.found())
        }

    @Test
    fun `a server that needs signing in again isn't asked`() =
        rule.test {
            signedOut = setOf("den")
            saved.forEach { it.finds("Moth") }
            val vm = viewModel()
            search(vm, "mo")
            assertEquals(listOf("Moth[house, cabin]"), vm.found())
            assertEquals(emptyList<String>(), den.asked)
        }

    @Test
    fun `while the shared client is still on another server, the active one is asked as its own user`() =
        rule.test {
            saved.forEach { it.finds("Moth") }
            signIn(den)
            search(viewModel(), "mo")
            assertEquals(listOf("house.test user-house token-house device-house"), house.asked)
        }

    @Test
    fun `episodes of one name in two shows stay two, and so do two copies on one server`() =
        rule.test {
            saved = listOf(house, den)
            house.findsJson(
                """{"Id":"1","Name":"Pilot","Type":"Episode","SeriesName":"Kettle","ParentIndexNumber":1,"IndexNumber":1}""",
                """{"Id":"2","Name":"Moth","Type":"Movie"}""",
                """{"Id":"3","Name":"Moth","Type":"Movie"}""",
            )
            den.findsJson(
                """{"Id":"4","Name":"Pilot","Type":"Episode","SeriesName":"Outer Post","ParentIndexNumber":1,"IndexNumber":1}""",
                """{"Id":"5","Name":"Moth","Type":"Movie"}""",
            )
            val vm = viewModel()
            search(vm, "mo")
            assertEquals(listOf("Pilot[house]", "Moth[house, den]", "Moth[house]", "Pilot[den]"), vm.found())
            val keys =
                vm.state.value.titles
                    .map { it.key }
            assertEquals("a grid needs each only once", keys.distinct(), keys)
        }
}

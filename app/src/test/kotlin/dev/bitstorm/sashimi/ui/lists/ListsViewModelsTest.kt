package dev.bitstorm.sashimi.ui.lists

import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.lists.SharedListsService
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.signedOutSeerr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The Lists page, one list, the Watchlist and its ＋ Add: what a failure, a 404 and an overtaken load leave on screen. */
@OptIn(ExperimentalCoroutinesApi::class)
class ListsViewModelsTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val me = StubJellyfin.USER
    private val prefs = "/DisplayPreferences/${SharedListsService.PREFS_ID}"

    private val service by lazy { SharedListsService(server.client) }
    private val watchlist by lazy { WatchlistService(server.client) }

    /** Lists by id, owned by [owner], each holding the movies given. */
    private fun list(
        id: String,
        owner: String = me,
        vararg movies: String,
    ) {
        server.json("/Users/$me/Items/$id", """{"Id":"$id","Name":"List $id","Type":"Playlist"}""")
        server.json("/Playlists/$id", """{"OpenAccess":false,"Shares":[{"UserId":"$owner","CanEdit":true}]}""")
        server.json(
            "/Playlists/$id/Items",
            StubJellyfin.items(*movies.map { """{"Id":"$it","Name":"$it","Type":"Movie"}""" }.toTypedArray()),
        )
    }

    private fun playlists(vararg ids: String) =
        server.json("/Items", StubJellyfin.items(*ids.map { """{"Id":"$it","Name":"List $it","Type":"Playlist"}""" }.toTypedArray()))

    private fun subscribedTo(
        id: String,
        vararg seen: String,
    ) {
        val subs = """[{\"id\":\"$id\",\"seen\":[${seen.joinToString(",") { "\\\"$it\\\"" }}]}]"""
        server.json(prefs, """{"Id":"x","CustomPrefs":{"${SharedListsService.SUBSCRIPTIONS_KEY}":"$subs"}}""")
    }

    @Before
    fun setUp() = server.json(prefs, """{"Id":"x","CustomPrefs":{}}""")

    // MARK: - Lists page

    @Test
    fun `your lists and other people's are kept apart, and a server without a Watchlist gets no card`() =
        rule.test {
            playlists("a", "b")
            list("a", me)
            list("b", "u2")
            val vm = ListsViewModel(service, watchlist)
            advanceUntilIdle()

            val state = vm.state.value
            assertEquals(listOf("a"), state.mine.map { it.id })
            assertEquals(listOf("b"), state.others.map { it.id })
            assertNull(state.watchlist)
            assertFalse(state.isLoading)
        }

    @Test
    fun `a Watchlist that fails keeps its card, saying so`() =
        rule.test {
            playlists()
            server.fail("/SashimiLists/Watchlist", 400)
            val vm = ListsViewModel(service, watchlist)
            advanceUntilIdle()

            assertEquals(WatchlistSlot.Failed, vm.state.value.watchlist)
        }

    @Test
    fun `a failed reload keeps the lists on screen and says so`() =
        rule.test {
            playlists("a")
            list("a", me)
            val vm = ListsViewModel(service, watchlist)
            advanceUntilIdle()

            server.fail("/Items")
            vm.load()
            advanceUntilIdle()

            assertNotNull(vm.state.value.error)
            assertEquals(
                listOf("a"),
                vm.state.value.mine
                    .map { it.id },
            )
        }

    // MARK: - One list

    private fun detail(id: String = "a") = ListDetailViewModel(id, service)

    @Test
    fun `opening a subscribed list marks what was added since, then records it as seen`() =
        rule.test {
            list("a", "u2", "m1", "m2")
            subscribedTo("a", "m1")
            server.json("POST $prefs", "")
            val vm = detail()
            advanceUntilIdle()

            assertTrue(vm.state.value.subscribed)
            assertEquals(setOf("m2"), vm.state.value.newIds)
            // Recorded on the app's own scope (it must outlive the page), so not on virtual time.
            withContext(Dispatchers.Default) {
                withTimeout(10_000) { while (server.asked("POST $prefs") == 0) delay(5) }
            }
        }

    @Test
    fun `a list that is gone says so, and one that failed to load does not claim to be gone`() =
        rule.test {
            server.fail("/Users/$me/Items/a", 400)
            val vm = detail()
            advanceUntilIdle()
            assertFalse(vm.state.value.gone)
            assertNotNull(vm.state.value.error)

            server.fail("/Users/$me/Items/a", 404)
            val gone = detail()
            advanceUntilIdle()
            assertTrue(gone.state.value.gone)
        }

    @Test
    fun `a subscribe the server refuses goes back to not subscribed and says so`() =
        rule.test {
            list("a", "u2", "m1")
            val vm = detail()
            advanceUntilIdle()
            val messages = mutableListOf<String>()
            backgroundScope.launch { vm.messages.collect(messages::add) }
            runCurrent()

            server.fail("POST $prefs")
            vm.toggleSubscribe()
            assertTrue(vm.state.value.subscribed)
            advanceUntilIdle()
            runCurrent() // the collector above, which advanceUntilIdle does not wait for

            assertFalse(vm.state.value.subscribed)
            assertEquals(1, messages.size)
        }

    // MARK: - Watchlist

    private fun entries(vararg titles: String) =
        server.json(
            "/SashimiLists/Watchlist",
            titles.joinToString(prefix = """{"entries":[""", postfix = "]}") {
                """{"id":"$it","type":"Movie","title":"$it","addedAt":"2026-11-08T10:00:00Z"}"""
            },
        )

    private fun watchlistViewModel() =
        WatchlistViewModel(watchlist, signedOutSeerr(), WatchlistPlexLinker(watchlist, rule.appScope) { false })

    private fun WatchlistViewModel.titles() =
        state.value.view
            ?.entries
            ?.map { it.title }

    @Test
    fun `an older Watchlist load that answers last does not overwrite a newer one`() =
        rule.test {
            entries("new")
            val slow = server.hold()
            val vm = watchlistViewModel()
            runCurrent()
            assertTrue(slow.count > 0)
            server.resume()
            vm.load()
            advanceUntilIdle()
            assertEquals(listOf("new"), vm.titles())

            entries("old")
            slow.release()
            advanceUntilIdle()
            assertEquals(listOf("new"), vm.titles())
        }

    @Test
    fun `a failed Watchlist reload keeps the titles, and a 404 means there is none`() =
        rule.test {
            entries("a")
            val vm = watchlistViewModel()
            advanceUntilIdle()

            server.fail("/SashimiLists/Watchlist", 400)
            vm.load()
            advanceUntilIdle()
            assertEquals(listOf("a"), vm.titles())
            assertNotNull(vm.state.value.error)
            assertFalse(vm.state.value.gone)

            server.fail("/SashimiLists/Watchlist", 404)
            vm.load()
            advanceUntilIdle()
            assertTrue(vm.state.value.gone)
        }

    @Test
    fun `a removed title goes at once and comes back in its place when the server refuses`() =
        rule.test {
            entries("a", "b", "c")
            val vm = watchlistViewModel()
            advanceUntilIdle()
            server.fail("DELETE /SashimiLists/Watchlist/Items/b")

            vm.remove(
                vm.state.value.view!!
                    .entries[1],
            )
            assertEquals(listOf("a", "c"), vm.titles())
            advanceUntilIdle()

            assertEquals(listOf("a", "b", "c"), vm.titles())
        }

    // MARK: - Add to Watchlist

    @Test
    fun `Add searches once typing pauses, and an old server without search says it is unavailable`() =
        rule.test {
            val search = "GET /SashimiLists/Watchlist/Search"
            val vm = WatchlistAddViewModel(watchlist)
            vm.onTextChange("ali")
            advanceTimeBy(300)
            vm.onTextChange("alien")
            advanceTimeBy(300)
            assertEquals(0, server.asked(search))

            advanceUntilIdle()

            assertEquals(1, server.asked(search))
            assertTrue(vm.state.value.unavailable)
            assertFalse(vm.state.value.isSearching)
        }

    @Test
    fun `an Add search that fails is an error, and clearing the box clears it`() =
        rule.test {
            server.fail("/SashimiLists/Watchlist/Search", 400)
            val vm = WatchlistAddViewModel(watchlist)
            vm.onTextChange("alien")
            advanceUntilIdle()
            assertNotNull(vm.state.value.error)
            assertFalse(vm.state.value.unavailable)

            vm.onTextChange("")
            assertNull(vm.state.value.error)
        }
}

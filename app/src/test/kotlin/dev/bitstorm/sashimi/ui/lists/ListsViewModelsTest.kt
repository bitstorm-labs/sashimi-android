package dev.bitstorm.sashimi.ui.lists

import android.app.Application
import android.content.Context
import androidx.compose.material3.SnackbarHostState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.lists.AddToListTarget
import dev.bitstorm.sashimi.core.lists.SharedListsService
import dev.bitstorm.sashimi.core.lists.SpotlightDetails
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistSearchHit
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.lists.WatchlistTitleRef
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinError
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.settings.AppSettings
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.signedOutSeerr
import dev.bitstorm.sashimi.ui.util.UiText
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** The Lists page, one list, the Watchlist and its ＋ Add: what a failure, a 404 and an overtaken load leave on screen. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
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

    // MARK: - Out of reach

    @Test
    fun `a list that doesn't load says why, and opens when it is asked for again`() =
        rule.test {
            playlists("a")
            list("a", me, "alien")
            server.fail("/Users/$me/Items/a", 503)
            val vm = detail()
            advanceUntilIdle()
            assertEquals(ServerFailure.UNREACHABLE, vm.state.value.failure)

            list("a", me, "alien")
            val held = server.hold()
            vm.retry()
            runCurrent()
            assertTrue("it is trying", vm.state.value.isLoading)
            assertEquals("and still says what is wrong", ServerFailure.UNREACHABLE, vm.state.value.failure)
            server.resume()
            held.release()
            advanceUntilIdle()
            assertEquals(
                "List a",
                vm.state.value.list
                    ?.name,
            )
        }

    @Test
    fun `a list that wasn't found opens when it is asked for again and is there`() =
        rule.test {
            playlists("a")
            list("a", me, "alien")
            server.fail("/Users/$me/Items/a", 404)
            val vm = detail()
            advanceUntilIdle()
            assertTrue(vm.state.value.gone)

            list("a", me, "alien")
            vm.retry()
            assertTrue("it is trying", vm.state.value.isLoading)
            advanceUntilIdle()
            assertFalse(vm.state.value.gone)
            assertEquals(
                1,
                vm.state.value.list
                    ?.count,
            )
        }

    @Test
    fun `Add to List that can't read the lists keeps saying so while it tries again, and starts clean when it is opened again`() =
        rule.test {
            server.fail("/Items", 503)
            val vm =
                AddToListViewModel(
                    AddToListTarget.Library(BaseItemDto(id = "m", name = "Alien", type = ItemType.MOVIE)),
                    service,
                    watchlist,
                )
            vm.load()
            advanceUntilIdle()
            assertEquals(ServerFailure.UNREACHABLE, vm.state.value.failure)

            val held = server.hold()
            vm.retry()
            runCurrent()
            assertTrue(vm.state.value.isLoading)
            assertEquals(ServerFailure.UNREACHABLE, vm.state.value.failure)
            vm.load()
            runCurrent()
            assertNull("opened again", vm.state.value.failure)
            playlists()
            server.resume()
            held.release()
            advanceUntilIdle()
            assertNull(vm.state.value.failure)
            assertFalse(vm.state.value.isLoading)
        }

    @Test
    fun `a server that answers with an error is not said to be out of reach`() {
        val said = listOf(500, 503).associateWith { listErrorMessage(JellyfinError.HttpError(it)).english() }
        assertEquals(mapOf(500 to "Your server had a problem. Try again.", 503 to "Couldn't reach your server. Try again."), said)
    }

    /** As some proxies answer for a server that is down. */
    @Test
    fun `a 404 for all the lists is a server out of reach, not a list that is gone`() =
        rule.test {
            server.fail("/Items", 404)
            val picker = picker()
            picker.load()
            val lists = ListsViewModel(service, watchlist)
            advanceUntilIdle()
            assertEquals(ServerFailure.UNREACHABLE, picker.state.value.failure)
            val pickerError =
                picker.state.value.error
                    ?.words
            val said = listOf(pickerError, lists.state.value.error).map { it?.english() }
            assertEquals(List(2) { "Couldn't reach your server. Try again." }, said)
        }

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

    private fun detail(id: String = "a") = ListDetailViewModel(id, service, notice = {})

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
            val messages = mutableListOf<UiText>()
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

    @Test
    fun `leaving the page at once still makes and renames a list, and doesn't open it over the next page`() =
        rule.test {
            playlists()
            list("a", me)
            server.json("POST /Playlists", """{"Id":"new"}""")
            server.json("POST /Playlists/new/Users/$me", "")
            server.json("POST /Playlists/a", "")
            val lists = ListsViewModel(service, watchlist)
            val page = detail()
            advanceUntilIdle()
            val opened = mutableListOf<String>()
            val held = server.hold()
            lists.create("Rainy Days", isPublic = false, opened::add)
            page.rename("Wet Days")
            runCurrent()
            leaving(lists)
            leaving(page)
            server.resume()
            held.release()
            advanceUntilIdle()

            assertEquals(1, server.asked("POST /Playlists/new/Users/$me"))
            assertEquals(1, server.asked("POST /Playlists/a"))
            assertEquals(emptyList<String>(), opened)
        }

    @Test
    fun `a change isn't finished in the name of the next person, who hears nothing of it`() =
        rule.test {
            entries("a", "b")
            list("l", "u2", "m1")
            val page = detail("l")
            val titles = watchlistViewModel()
            advanceUntilIdle()
            val notices = mutableListOf<UiText>()
            backgroundScope.launch { linker.notices().collect(notices::add) }
            server.fail("DELETE /SashimiLists/Watchlist/Items/b", 400)
            val held = server.hold()
            page.toggleSubscribe()
            titles.remove(
                titles.state.value.view!!
                    .entries[1],
            )
            runCurrent()
            assertEquals(2, held.count)
            leaving(page)
            leaving(titles)
            server.client.configure("http://next.local", "their token", "u9")
            server.resume()
            held.release()
            advanceUntilIdle()
            runCurrent()

            assertEquals(0, server.asked("POST $prefs"))
            assertEquals(emptyList<String>(), notices.map { it.english() })
        }

    @Test
    fun `a list that opens after somebody else signed in is neither shown nor recorded as seen`() =
        rule.test {
            list("a", "u2", "m1", "m2")
            subscribedTo("a", "m1")
            val held = server.hold()
            val vm = detail()
            runCurrent()
            server.resume()
            held.release()
            launch { server.client.configure("http://stub.local", "bobs", "bob") }
            advanceUntilIdle()

            assertNull(vm.state.value.list)
            assertEquals(emptySet<String>(), vm.state.value.newIds)
            assertEquals(0, server.asked("POST $prefs"))
        }

    private fun ListDetailViewModel.card(id: String) =
        state.value.list!!
            .items
            .first { it.item.id == id }

    @Test
    fun `a title moves on from where it is by then, whichever menu it was pressed in`() =
        rule.test {
            list("a", me, "m1", "m2", "m3", "m4")
            (0..3).forEach { server.json("POST /Playlists/a/Items/m1/Move/$it", "") }
            val vm = detail()
            advanceUntilIdle()
            val asOpened = vm.card("m1")
            vm.move(asOpened, 1)
            list("a", me, "m2", "m1", "m3", "m4")
            advanceUntilIdle()
            vm.move(asOpened, 1)
            list("a", me, "m2", "m3", "m1", "m4")
            advanceUntilIdle()
            assertEquals(listOf(1, 1, 0), (1..3).map { server.asked("POST /Playlists/a/Items/m1/Move/$it") })
            assertEquals(0, server.asked("POST /Playlists/a/Items/m1/Move/0"))
        }

    @Test
    fun `a second move waits for the first and goes on from there`() =
        rule.test {
            list("a", me, "m1", "m2", "m3")
            (0..2).forEach { server.json("POST /Playlists/a/Items/m1/Move/$it", "") }
            val vm = detail()
            advanceUntilIdle()
            val held = server.hold()
            vm.move(vm.card("m1"), 1)
            vm.move(vm.card("m1"), 1)
            runCurrent()
            server.resume()
            held.release()
            advanceUntilIdle()
            assertEquals(
                listOf("POST /Playlists/a/Items/m1/Move/1", "POST /Playlists/a/Items/m1/Move/2"),
                server.requested.filter { "/Move/" in it },
            )
        }

    @Test
    fun `a move that was made though its answer was lost shows, and the one waiting goes on from there`() =
        rule.test {
            list("a", me, "m1", "m2", "m3")
            server.fail("POST /Playlists/a/Items/m1/Move/1", 500)
            server.json("POST /Playlists/a/Items/m1/Move/2", "")
            val vm = detail()
            advanceUntilIdle()
            val held = server.hold()
            vm.move(vm.card("m1"), 1)
            vm.move(vm.card("m1"), 1)
            runCurrent()
            list("a", me, "m2", "m1", "m3")
            server.resume()
            held.release()
            advanceUntilIdle()
            assertEquals(
                listOf("POST /Playlists/a/Items/m1/Move/1", "POST /Playlists/a/Items/m1/Move/2"),
                server.requested.filter { "/Move/" in it },
            )
        }

    @Test
    fun `a move that fails leaves the order the server has`() =
        rule.test {
            list("a", me, "m1", "m2")
            server.fail("POST /Playlists/a/Items/m1/Move/1", 500)
            val vm = detail()
            advanceUntilIdle()
            vm.move(vm.card("m1"), 1)
            list("a", me, "m2", "m1")
            advanceUntilIdle()
            assertEquals(
                listOf("m2", "m1"),
                vm.state.value.list
                    ?.displayIds,
            )
        }

    @Test
    fun `a move that fails says so at once, and shows nothing more to whoever signs in next`() =
        rule.test {
            list("a", me, "m1", "m2")
            server.fail("POST /Playlists/a/Items/m1/Move/1", 500)
            val vm = detail()
            advanceUntilIdle()
            val messages = mutableListOf<UiText>()
            backgroundScope.launch { vm.messages.collect(messages::add) }
            lateinit var reload: HeldServer.Held
            // From the answer to the move on.
            server.answer = {
                if ("/Move/" in it.url.encodedPath) reload = server.hold()
                null
            }
            vm.move(vm.card("m1"), 1)
            runCurrent()
            assertTrue("it loads the list again", reload.count > 0)
            assertEquals("said before the list is there", 1, messages.size)

            server.client.configure("http://stub.local", "their token", "u9")
            list("a", me, "m2", "m1")
            server.resume()
            reload.release()
            advanceUntilIdle()
            runCurrent()
            assertEquals(1, messages.size)
            assertEquals(
                listOf("m1", "m2"),
                vm.state.value.list
                    ?.displayIds,
            )
        }

    @Test
    fun `a list the server keeps public says so, also after the page was left`() =
        rule.test {
            list("a", me, "m1")
            server.json("/Playlists/a", """{"OpenAccess":true,"Shares":[{"UserId":"$me","CanEdit":true}]}""")
            server.json("POST /Playlists/a", "")
            val notices = mutableListOf<UiText>()
            val vm = ListDetailViewModel("a", service, notices::add)
            advanceUntilIdle()
            vm.setPublic(false)
            runCurrent()
            leaving(vm)
            advanceUntilIdle()
            assertEquals(listOf("The server kept “List a” public. Try again."), notices.map { it.english() })
        }

    @Test
    fun `a title marked as watched from its menu shows it`() =
        rule.test {
            list("a", me, "m1")
            val vm = detail()
            advanceUntilIdle()
            server.json(
                "/Playlists/a/Items",
                StubJellyfin.items("""{"Id":"m1","Name":"m1","Type":"Movie","UserData":{"Played":true}}"""),
            )
            vm.onItemChanged(vm.card("m1").item)
            advanceUntilIdle()
            assertEquals(
                true,
                vm
                    .card("m1")
                    .item.userData
                    ?.played,
            )
        }

    // MARK: - Add to List

    private fun picker() =
        AddToListViewModel(
            AddToListTarget.Library(BaseItemDto(id = "m9", name = "Half Acre", type = ItemType.MOVIE)),
            service,
            watchlist,
        )

    @Test
    fun `a list that was made without the title says so`() =
        rule.test {
            playlists()
            server.json("POST /Playlists", """{"Id":"new"}""")
            server.json("POST /Playlists/new/Users/$me", "")
            server.fail("POST /Playlists/new/Items", 500)
            val vm = picker()
            val said = mutableListOf<UiText>()
            vm.createAndAdd("Sundays", isPublic = false) { message, isFailure -> if (isFailure) said += message }
            advanceUntilIdle()
            assertEquals(listOf("“Sundays” was made, but this title couldn't be added to it."), said.map { it.english() })
        }

    @Test
    fun `opened again while a title is being added, it still takes nothing else, and then shows the change`() =
        rule.test {
            val add = "POST /Playlists/a/Items"
            playlists("a")
            list("a", me, "m1")
            server.json(add, "")
            val vm = picker()
            vm.load()
            advanceUntilIdle()
            val row =
                vm.state.value.rows
                    .single()
            val said = mutableListOf<UiText>()
            val held = server.hold()
            vm.add(row.list) { message, isFailure -> if (!isFailure) said += message }
            runCurrent()
            server.resume()
            vm.load()
            advanceUntilIdle()
            assertTrue(vm.state.value.busy)
            assertEquals(1, vm.state.value.rows.size)
            vm.add(row.list) { message, isFailure -> if (!isFailure) said += message }
            advanceUntilIdle()
            assertEquals(0, server.asked(add))

            // Answered from before the change; what is asked from here on has it.
            held.release()
            list("a", me, "m1", "m9")
            advanceUntilIdle()
            assertEquals(listOf("Added to List a"), said.map { it.english() })
            assertFalse(vm.state.value.busy)
            assertTrue(
                vm.state.value.rows
                    .single()
                    .alreadyOn,
            )
        }

    @Test
    fun `what became of an add is shown on its page, or elsewhere once that was left`() =
        rule.test {
            val elsewhere = mutableListOf<UiText>()
            val snackbar = SnackbarHostState()
            val page = CoroutineScope(rule.main + Job())
            val resources = ApplicationProvider.getApplicationContext<Context>().resources
            page.sayOn(snackbar, UiText.Raw("first"), resources, elsewhere::add)
            runCurrent()
            assertEquals(
                "first",
                snackbar.currentSnackbarData
                    ?.visuals
                    ?.message,
            )
            page.cancel()
            page.sayOn(snackbar, UiText.Raw("second"), resources, elsewhere::add)
            assertEquals(listOf("second"), elsewhere.map { it.english() })
        }

    // MARK: - Watchlist

    private fun entries(vararg titles: String) =
        server.json(
            "/SashimiLists/Watchlist",
            titles.joinToString(prefix = """{"entries":[""", postfix = "]}") {
                """{"id":"$it","type":"Movie","title":"$it","tmdbId":"t$it","addedAt":"2026-11-08T10:00:00Z"}"""
            },
        )

    private val linker by lazy { WatchlistPlexLinker(watchlist, rule.appScope, { false }, uiText(R.string.plex_watchlist_linked)) }

    private val settings by lazy { AppSettings(ApplicationProvider.getApplicationContext()) }

    private fun watchlistViewModel() =
        WatchlistViewModel(
            watchlist,
            signedOutSeerr(),
            linker,
            settings.watchlistAvailableOnly,
            settings::setWatchlistAvailableOnly,
        )

    /** As when the viewer goes Back: the ViewModel is cleared. */
    private fun leaving(vm: ViewModel) = ViewModelStore().apply { put("page", vm) }.clear()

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

    @Test
    fun `leaving the page at once still removes the title, and says so when it can't`() =
        rule.test {
            entries("a", "b")
            val vm = watchlistViewModel()
            advanceUntilIdle()
            val notices = mutableListOf<UiText>()
            backgroundScope.launch { linker.notices().collect(notices::add) }
            // Tried again after a while, by which time nobody is on the page.
            server.fail("DELETE /SashimiLists/Watchlist/Items/b", 503)
            vm.remove(
                vm.state.value.view!!
                    .entries[1],
            )
            runCurrent()
            leaving(vm)
            advanceUntilIdle()
            runCurrent()

            assertTrue("tried again", server.asked("DELETE /SashimiLists/Watchlist/Items/b") > 1)
            assertEquals(listOf("Couldn't remove “b” from your Watchlist. Try again."), notices.map { it.english() })
        }

    @Test
    fun `a Watchlist change the server doesn't allow isn't blamed on somebody else's list`() =
        rule.test {
            entries("a", "b")
            val vm = watchlistViewModel()
            advanceUntilIdle()
            val notices = mutableListOf<UiText>()
            backgroundScope.launch { linker.notices().collect(notices::add) }
            val messages = mutableListOf<UiText>()
            val page = backgroundScope.launch { vm.messages.collect(messages::add) }
            runCurrent()
            server.fail("DELETE /SashimiLists/Watchlist/Items/b", 403)

            fun remove() =
                vm.remove(
                    vm.state.value.view!!
                        .entries
                        .first { it.id == "b" },
                )
            remove()
            advanceUntilIdle()
            runCurrent()
            assertEquals(listOf("Your server doesn't allow it."), messages.map { it.english() })

            page.cancel()
            runCurrent()
            remove()
            advanceUntilIdle()
            runCurrent()
            assertEquals(listOf("Couldn't remove “b” from your Watchlist. Your server doesn't allow it."), notices.map { it.english() })
        }

    @Test
    fun `a removal that failed is kept from whoever signs in before it would be tried again`() =
        rule.test {
            val removal = "DELETE /SashimiLists/Watchlist/Items/b"
            for (isLost in listOf(false, true)) {
                server.client.configure("http://stub.local", "token", me)
                server.requested.clear()
                entries("a", "b")
                val vm = watchlistViewModel()
                advanceUntilIdle()
                val notices = mutableListOf<UiText>()
                val listening = backgroundScope.launch { linker.notices().collect(notices::add) }
                server.fail(removal, 503)
                server.answer = { if (isLost && it.method == "DELETE") throw IOException("no connection") else null }
                // Held first: a call that fails while it is being made is reported from another thread.
                val held = server.hold()
                vm.remove(
                    vm.state.value.view!!
                        .entries[1],
                )
                runCurrent()
                server.resume()
                held.release()
                runCurrent()
                leaving(vm)
                assertEquals("answered, and waiting to try again", 1, server.asked(removal))
                server.client.configure("http://stub.local", "their token", "u9")
                advanceUntilIdle()
                runCurrent()
                assertEquals(1, server.asked(removal))
                assertEquals("lost: $isLost", emptyList<String>(), notices.map { it.english() })
                listening.cancel()
            }
        }

    @Test
    fun `a failure isn't told to whoever signs in just as it arrives`() =
        rule.test {
            entries("a", "b")
            val vm = watchlistViewModel()
            advanceUntilIdle()
            val notices = mutableListOf<UiText>()
            backgroundScope.launch { linker.notices().collect(notices::add) }
            server.fail("DELETE /SashimiLists/Watchlist/Items/b", 400)
            // As the title goes back on the page they left, before anything is said.
            backgroundScope.launch {
                vm.state.drop(1).first { it.view?.entries?.size == 2 }
                server.client.configure("http://stub.local", "their token", "u9")
            }
            runCurrent()
            vm.remove(
                vm.state.value.view!!
                    .entries[1],
            )
            leaving(vm)
            advanceUntilIdle()
            runCurrent()

            assertEquals(1, server.asked("DELETE /SashimiLists/Watchlist/Items/b"))
            assertEquals(emptyList<String>(), notices.map { it.english() })
        }

    @Test
    fun `leaving at once still adds a title, from the search and from its own page`() =
        rule.test {
            val add = "POST /SashimiLists/Watchlist/Items"
            entries()
            val ref = WatchlistTitleRef("Movie", "Alien", 1979, null, tmdbId = "348")
            val page = WatchlistTitleViewModel(ref, watchlist, signedOutSeerr(), linker)
            val search = WatchlistAddViewModel(watchlist, linker)
            advanceUntilIdle()
            val notices = mutableListOf<UiText>()
            backgroundScope.launch { linker.notices().collect(notices::add) }
            server.fail(add, 500)
            val held = server.hold()
            page.toggleWatchlist()
            search.add(WatchlistSearchHit(type = "Movie", title = "Alien", year = 1979, tmdbId = "348"))
            runCurrent()
            leaving(page)
            leaving(search)
            // One after the other: the second is only sent once the first is answered.
            assertEquals(1, held.count)
            server.resume()
            held.release()
            advanceUntilIdle()
            runCurrent()

            assertEquals(2, server.asked(add))
            assertEquals(List(2) { "Couldn't add “Alien” to your Watchlist. Try again." }, notices.map { it.english() })
        }

    @Test
    fun `details are asked for where the viewer stays, not for every title passed`() =
        rule.test {
            val details = "GET /SashimiLists/Watchlist/Details"
            entries("a", "b", "c", "d")
            val vm = watchlistViewModel()
            advanceUntilIdle()
            assertEquals("the first title's", 1, server.asked(details))
            val entries =
                vm.state.value.view!!
                    .entries
            entries.drop(1).forEach {
                vm.select(it, afterMillis = 250)
                assertEquals(it.id, vm.spotlight.selected.value)
                advanceTimeBy(100)
            }
            assertEquals(1, server.asked(details))
            advanceUntilIdle()
            assertEquals(2, server.asked(details))
        }

    @Test
    fun `a library title passed by isn't asked for, and an answer on its way isn't dropped`() =
        rule.test {
            val asked = mutableListOf<String>()
            val spotlight =
                SpotlightController(
                    this,
                    SpotlightDetails {
                        asked += it
                        delay(1_000)
                        BaseItemDto(id = it, name = it)
                    },
                )
            spotlight.select("a", "a", afterMillis = 250)
            advanceTimeBy(100)
            spotlight.select("b", "b", afterMillis = 250)
            advanceTimeBy(300)
            spotlight.select("c", "c", afterMillis = 250)
            advanceUntilIdle()
            assertEquals(listOf("b", "c"), asked)
            assertEquals(setOf("b", "c"), spotlight.loaded.value.keys)
        }

    @Test
    fun `a title taken off on another page leaves the spotlight on the one that took its place`() =
        rule.test {
            entries("a", "b", "c")
            val vm = watchlistViewModel()
            advanceUntilIdle()
            vm.select(
                vm.state.value.view!!
                    .entries[1],
            )
            entries("a", "c")
            vm.load()
            advanceUntilIdle()
            assertEquals("c", vm.spotlight.selected.value)
        }

    @Test
    fun `a title's page that can't check the Watchlist says so, and can ask again`() =
        rule.test {
            server.fail("/SashimiLists/Watchlist", 400)
            val ref = WatchlistTitleRef("Movie", "Alien", 1979, null, tmdbId = "348")
            val vm = WatchlistTitleViewModel(ref, watchlist, signedOutSeerr(), linker)
            advanceUntilIdle()
            assertEquals(TitleDetailsState.Unavailable, vm.state.value.details)
            assertTrue(vm.state.value.watchlistFailed)

            entries()
            vm.load()
            assertFalse(vm.state.value.watchlistFailed)
            advanceUntilIdle()
            assertTrue(vm.state.value.watchlistKnown)
        }

    @Test
    fun `a title added back waits for the removal that is still being tried`() =
        rule.test {
            val remove = "DELETE /SashimiLists/Watchlist/Items/b"
            val add = "POST /SashimiLists/Watchlist/Items"
            entries("a", "b")
            server.json(add, """{"entry":{"id":"b","type":"Movie","title":"b"},"added":true}""")
            val page = watchlistViewModel()
            page.onScreenResumed()
            val search = WatchlistAddViewModel(watchlist, linker)
            advanceUntilIdle()
            server.fail(remove, 503)
            page.remove(
                page.state.value.view!!
                    .entries[1],
            )
            runCurrent()
            search.add(WatchlistSearchHit(type = "Movie", title = "b"))
            runCurrent()
            assertEquals("not before the removal", 0, server.asked(add))
            server.json(remove, "")
            advanceUntilIdle()
            runCurrent()

            assertEquals(1, server.asked(add))
            assertTrue(server.requested.lastIndexOf(remove) < server.requested.indexOf(add))
            // Even when the server gives it the place it had.
            assertEquals(listOf("a", "b"), page.titles())
        }

    @Test
    fun `the Watchlist and the Lists page follow a change that finishes after its page was left`() =
        rule.test {
            entries("a", "b")
            playlists()
            server.json("DELETE /SashimiLists/Watchlist/Items/b", "")
            val list = watchlistViewModel()
            val lists = ListsViewModel(service, watchlist)
            list.onScreenResumed()
            lists.onScreenResumed()
            val ref = WatchlistTitleRef("Movie", "b", tmdbId = "tb")
            val page = WatchlistTitleViewModel(ref, watchlist, signedOutSeerr(), linker)
            advanceUntilIdle()
            assertEquals(listOf("a", "b"), list.titles())
            val held = server.hold()
            page.toggleWatchlist()
            runCurrent()
            leaving(page)
            server.resume()
            // The page behind has read it again by now, too early.
            list.load()
            advanceUntilIdle()
            assertEquals(listOf("a", "b"), list.titles())

            entries("a")
            held.release()
            advanceUntilIdle()
            runCurrent()
            assertEquals(listOf("a"), list.titles())
            assertEquals(1, (lists.state.value.watchlist as WatchlistSlot.Ready).view.entries.size)
        }

    @Test
    fun `a page nobody sees reads a change when they come back to it, once`() =
        rule.test {
            val read = "GET /SashimiLists/Watchlist"
            entries("a", "b")
            playlists()
            server.json("DELETE /SashimiLists/Watchlist/Items/b", "")
            server.json("DELETE /SashimiLists/Watchlist/Plex", "")
            val list = watchlistViewModel()
            val lists = ListsViewModel(service, watchlist)
            advanceUntilIdle()
            list.onScreenResumed()
            lists.onScreenResumed()
            list.onScreenPaused()
            lists.onScreenPaused()
            val before = server.asked(read)

            entries("a")
            watchlist.remove("b")
            linker.disconnect()
            advanceUntilIdle()
            assertEquals("neither is on screen", before, server.asked(read))
            assertEquals(listOf("a", "b"), list.titles())

            list.onScreenResumed()
            advanceUntilIdle()
            assertEquals(listOf("a"), list.titles())
            assertEquals(before + 1, server.asked(read))
        }

    @Test
    fun `a rename that lands after the viewer went back shows on the Lists page`() =
        rule.test {
            playlists("a")
            list("a", me)
            server.json("POST /Playlists/a", "")
            val lists = ListsViewModel(service, watchlist)
            val page = detail("a")
            advanceUntilIdle()
            val held = server.hold()
            page.rename("Rainy Days")
            runCurrent()
            leaving(page)
            server.resume()
            lists.onScreenResumed()
            advanceUntilIdle()

            fun name() =
                lists.state.value.mine
                    .single()
                    .name
            assertEquals("read too early", "List a", name())
            server.json("/Users/$me/Items/a", """{"Id":"a","Name":"Rainy Days","Type":"Playlist"}""")
            server.json("/Items", StubJellyfin.items("""{"Id":"a","Name":"Rainy Days","Type":"Playlist"}"""))
            held.release()
            advanceUntilIdle()
            assertEquals("Rainy Days", name())
        }

    @Test
    fun `Not Now stays said when an older load answers, and comes back only if it failed`() =
        rule.test {
            entries("a")
            val dismiss = "POST /SashimiLists/Watchlist/DismissCard"
            val before = server.routes.getValue("/SashimiLists/Watchlist").second
            val vm = watchlistViewModel()
            advanceUntilIdle()

            fun isHidden() =
                vm.state.value.view!!
                    .cardDismissed
            server.json(dismiss, "")
            val sent = server.hold()
            vm.dismissCard()
            runCurrent()
            server.resume()
            vm.load()
            advanceUntilIdle()
            assertTrue("a load answered while it was on its way", isHidden())

            val older = server.hold()
            vm.load()
            runCurrent()
            server.resume()
            server.json("/SashimiLists/Watchlist", before.replaceFirst("{", """{"cardDismissed":true,"""))
            sent.release()
            runCurrent()
            server.json("/SashimiLists/Watchlist", before)
            older.release()
            advanceUntilIdle()
            assertTrue("a load from before it answered after it", isHidden())

            server.fail(dismiss)
            vm.dismissCard()
            advanceUntilIdle()
            vm.load()
            advanceUntilIdle()
            assertFalse("the server didn't take it", isHidden())
        }

    @Test
    fun `leaving at once still says Not Now and disconnects Plex, and a failure is told`() =
        rule.test {
            entries("a")
            val vm = watchlistViewModel()
            advanceUntilIdle()
            val notices = mutableListOf<UiText>()
            backgroundScope.launch { linker.notices().collect(notices::add) }
            server.json("POST /SashimiLists/Watchlist/DismissCard", "")
            server.fail("DELETE /SashimiLists/Watchlist/Plex", 503)
            vm.dismissCard()
            vm.disconnect()
            leaving(vm)
            advanceUntilIdle()
            runCurrent()

            assertEquals(1, server.asked("POST /SashimiLists/Watchlist/DismissCard"))
            assertTrue(server.asked("DELETE /SashimiLists/Watchlist/Plex") > 1)
            assertEquals(listOf("Couldn't disconnect Plex from your Watchlist. Try again."), notices.map { it.english() })
        }

    @Test
    fun `a server that doesn't answer gets a Try Again after a while, and its answer still counts`() =
        rule.test {
            entries("a")
            val held = server.hold()
            val vm = WatchlistTitleViewModel(WatchlistTitleRef("Movie", "a", tmdbId = "ta"), watchlist, signedOutSeerr(), linker)
            advanceTimeBy(PATIENCE_MILLIS)
            assertFalse(vm.state.value.watchlistFailed)
            assertEquals(TitleDetailsState.Loading, vm.state.value.details)
            advanceTimeBy(1_000)
            assertTrue(vm.state.value.watchlistFailed)
            assertEquals(TitleDetailsState.Failed(uiText(R.string.lists_details_load_failed)), vm.state.value.details)
            assertEquals("Couldn't load the details.", uiText(R.string.lists_details_load_failed).english())
            server.resume()
            held.release()
            advanceUntilIdle()
            assertTrue(vm.state.value.watchlistKnown)
            assertFalse(vm.state.value.watchlistFailed)
            assertTrue(vm.state.value.details !is TitleDetailsState.Failed)
            assertNotNull(vm.state.value.entryId)
        }

    @Test
    fun `a change that takes too long is given up on by the page, not by the app`() =
        rule.test {
            entries("a")
            server.json("DELETE /SashimiLists/Watchlist/Items/a", "")
            val vm = WatchlistTitleViewModel(WatchlistTitleRef("Movie", "a", tmdbId = "ta"), watchlist, signedOutSeerr(), linker)
            advanceUntilIdle()
            val held = server.hold()
            vm.toggleWatchlist()
            advanceTimeBy(PATIENCE_MILLIS)
            assertTrue(vm.state.value.saving)
            advanceTimeBy(1_000)
            assertFalse(vm.state.value.saving)
            assertTrue(vm.state.value.watchlistFailed)
            assertFalse("nothing is claimed", vm.state.value.watchlistKnown)

            server.resume()
            // Read before the change has landed: still on it.
            vm.load()
            advanceUntilIdle()
            assertNotNull(vm.state.value.entryId)
            entries()
            held.release()
            advanceUntilIdle()
            assertTrue(vm.state.value.watchlistKnown)
            assertNull(vm.state.value.entryId)
        }

    @Test
    fun `asking for the details again doesn't end the wait for a change that hangs`() =
        rule.test {
            entries("a")
            server.fail("/SashimiLists/Watchlist/Details", 400)
            server.json("DELETE /SashimiLists/Watchlist/Items/a", "")
            val vm = WatchlistTitleViewModel(WatchlistTitleRef("Movie", "a", tmdbId = "ta"), watchlist, signedOutSeerr(), linker)
            advanceUntilIdle()
            assertTrue(vm.state.value.details is TitleDetailsState.Failed)
            server.hold()
            vm.toggleWatchlist()
            runCurrent()
            server.resume()
            vm.load()
            advanceTimeBy(PATIENCE_MILLIS + 1_000)
            assertFalse(vm.state.value.saving)
            assertTrue(vm.state.value.canCheckAgain)
        }

    @Test
    fun `a page that gave up on a change follows it once it has finished`() =
        rule.test {
            entries("a")
            server.json("DELETE /SashimiLists/Watchlist/Items/a", "")
            val vm = WatchlistTitleViewModel(WatchlistTitleRef("Movie", "a", tmdbId = "ta"), watchlist, signedOutSeerr(), linker)
            advanceUntilIdle()
            val held = server.hold()
            vm.toggleWatchlist()
            advanceTimeBy(PATIENCE_MILLIS + 1_000)
            assertTrue(vm.state.value.watchlistFailed)

            entries()
            server.resume()
            held.release()
            advanceUntilIdle()
            assertTrue(vm.state.value.watchlistKnown)
            assertFalse(vm.state.value.watchlistFailed)
            assertNull(vm.state.value.entryId)
        }

    // MARK: - All or Available

    /** A title is on the server when its name is in [onServer]. */
    private fun mixed(
        titles: String,
        onServer: String,
    ) = server.json(
        "/SashimiLists/Watchlist",
        titles.toList().joinToString(prefix = """{"entries":[""", postfix = "]}") {
            val itemId = if (it in onServer) ""","itemId":"item$it"""" else ""
            """{"id":"$it","type":"Movie","title":"$it","tmdbId":"t$it","addedAt":"2026-11-08T10:00:00Z"$itemId}"""
        },
    )

    private fun WatchlistViewModel.shown() =
        state.value.filter.shown
            .joinToString("") { it.id }

    @Test
    fun `Available shows what is on the server without asking it again, and the spotlight is on one of those`() =
        rule.test {
            mixed("abcd", onServer = "bd")
            val vm = watchlistViewModel()
            advanceUntilIdle()
            val read = server.asked("GET /SashimiLists/Watchlist")
            assertEquals("abcd", vm.shown())

            vm.select(
                vm.state.value.filter.shown[2],
            )
            vm.setAvailableOnly(true)
            advanceUntilIdle()
            assertEquals("bd", vm.shown())
            assertEquals("not the next one, d", "b", vm.spotlight.selected.value)

            vm.select(
                vm.state.value.filter.shown[1],
            )
            vm.setAvailableOnly(false)
            advanceUntilIdle()
            assertEquals("abcd", vm.shown())
            assertEquals("still there, so it stays", "d", vm.spotlight.selected.value)
            assertEquals(read, server.asked("GET /SashimiLists/Watchlist"))
        }

    @Test
    fun `the choice stays through a reload, a removal, a Watchlist that was gone, and the next visit`() =
        rule.test {
            mixed("abc", onServer = "b")
            server.json("DELETE /SashimiLists/Watchlist/Items/b", "")
            val vm = watchlistViewModel()
            advanceUntilIdle()
            vm.setAvailableOnly(true)
            mixed("abc", onServer = "bc")
            vm.load()
            advanceUntilIdle()
            assertEquals("c has arrived on the server", "bc", vm.shown())

            vm.remove(
                vm.state.value.filter.shown[0],
            )
            assertEquals("c", vm.shown())
            assertEquals("c", vm.spotlight.selected.value)
            advanceUntilIdle()
            assertEquals("the one shown, not the first on the list", 1, server.asked("DELETE /SashimiLists/Watchlist/Items/b"))

            server.fail("/SashimiLists/Watchlist", 404)
            vm.load()
            advanceUntilIdle()
            assertTrue(vm.state.value.gone)
            mixed("ac", onServer = "c")
            vm.load()
            advanceUntilIdle()
            assertEquals("c", vm.shown())

            leaving(vm)
            val next = watchlistViewModel()
            advanceUntilIdle()
            assertEquals("c", next.shown())
            assertEquals("c", next.spotlight.selected.value)
        }

    @Test
    fun `with nothing available the spotlight is empty, and Show All fills it again`() =
        rule.test {
            mixed("ab", onServer = "")
            settings.setWatchlistAvailableOnly(true)
            val vm = watchlistViewModel()
            advanceUntilIdle()
            assertEquals("", vm.shown())
            assertTrue(vm.state.value.filter.hidesAll)
            assertNull(vm.spotlight.selected.value)

            vm.setAvailableOnly(false)
            advanceUntilIdle()
            assertEquals("a", vm.spotlight.selected.value)
        }

    @Test
    fun `the only available title is in the spotlight again when it couldn't be removed`() =
        rule.test {
            mixed("ab", onServer = "b")
            server.fail("DELETE /SashimiLists/Watchlist/Items/b")
            settings.setWatchlistAvailableOnly(true)
            val vm = watchlistViewModel()
            advanceUntilIdle()
            vm.remove(
                vm.state.value.filter.shown
                    .single(),
            )
            assertNull(vm.spotlight.selected.value)
            advanceUntilIdle()
            assertEquals("b", vm.shown())
            assertEquals("b", vm.spotlight.selected.value)
        }

    @Test
    fun `two open Watchlists show the same choice`() =
        rule.test {
            mixed("ab", onServer = "b")
            val tab = watchlistViewModel()
            val fromLists = watchlistViewModel()
            advanceUntilIdle()
            fromLists.setAvailableOnly(true)
            advanceUntilIdle()
            assertEquals("b", tab.shown())
            assertEquals("b", tab.spotlight.selected.value)
        }

    // MARK: - Add to Watchlist

    @Test
    fun `Add searches once typing pauses, and an old server without search says it is unavailable`() =
        rule.test {
            val search = "GET /SashimiLists/Watchlist/Search"
            val vm = WatchlistAddViewModel(watchlist, linker)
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
            val vm = WatchlistAddViewModel(watchlist, linker)
            vm.onTextChange("alien")
            advanceUntilIdle()
            assertNotNull(vm.state.value.error)
            assertFalse(vm.state.value.unavailable)

            vm.onTextChange("")
            assertNull(vm.state.value.error)
        }
}

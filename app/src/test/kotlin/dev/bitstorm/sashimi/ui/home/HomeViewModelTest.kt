package dev.bitstorm.sashimi.ui.home

import android.app.Application
import dev.bitstorm.sashimi.HeldServer
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.home.HomeRowStore
import dev.bitstorm.sashimi.core.home.InMemoryHiddenSeriesStore
import dev.bitstorm.sashimi.core.lists.SharedListsService
import dev.bitstorm.sashimi.core.model.JellyfinLibrary
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.session.SessionIdentity
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.util.UiText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext

/** Home: outage or empty account, newest load wins (#316), refresh on return, session and network changes, removals. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HomeViewModelTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val sessionChanges = MutableSharedFlow<SessionIdentity>()
    private val online = MutableStateFlow(true)

    private val hides = ContinueWatchingHides(InMemoryHiddenSeriesStore())

    private val saidElsewhere = mutableListOf<UiText>()

    /** Whose rows are in use, and everyone's as stored. */
    private var account = "alice"
    private val savedRows = mutableMapOf<String, List<HomeRowConfig>>()

    /** Whose libraries were saved as whose, each time. */
    private val everSaved = mutableListOf<Pair<String, List<String>>>()

    /** As the app does it: the client changes hands first, and the screens hear of it a moment later. */
    private fun bobSignsIn() {
        server.client.configure(serverUrl = "http://stub.local", accessToken = "bobs", userId = "bob")
        account = "bob"
    }

    private suspend fun homeHears() = sessionChanges.emit(SessionIdentity("a", "bob"))

    private val viewsPath = "/Users/${StubJellyfin.USER}/Views"
    private val itemsPath = "/Users/${StubJellyfin.USER}/Items"
    private val latestPath = "$itemsPath/Latest"

    private fun viewModel(appScope: CoroutineScope = rule.appScope) =
        HomeViewModel(
            server.client,
            HomeRowSettings(
                object : HomeRowStore {
                    override fun load(): List<HomeRowConfig>? = savedRows[account]

                    override fun save(rows: List<HomeRowConfig>) {
                        savedRows[account] = rows
                        everSaved += account to rows.mapNotNull { it.libraryId }
                    }
                },
                account = { account },
            ),
            hides,
            appScope,
            sessionChanges = sessionChanges,
            isOnline = online,
            sharedLists = { SharedListsService(server.client) },
            elsewhere = saidElsewhere::add,
        )

    private fun views(vararg libs: Pair<String, String>) =
        libs.joinToString(prefix = """{"Items":[""", postfix = "]}") { (id, type) ->
            """{"Id":"$id","Name":"$id","CollectionType":"$type"}"""
        }

    private fun movie(id: String) = """{"Id":"$id","Name":"$id","Type":"Movie","UserData":{"PlaybackPositionTicks":500}}"""

    /** One movie library; [continueWatching] in the row. */
    private fun home(
        library: String = "movies",
        vararg continueWatching: String,
        user: String = StubJellyfin.USER,
    ) {
        server.json("/Users/$user/Views", views(library to "movies"))
        server.json("/ContinueWatching", StubJellyfin.items(*continueWatching.map(::movie).toTypedArray()))
        server.json("/Users/$user/Items", StubJellyfin.items())
    }

    private fun TestScope.loaded(): HomeViewModel =
        viewModel().also {
            it.loadContent()
            advanceUntilIdle()
        }

    private fun HomeViewModel.continueWatching() = state.value.continueWatching.map { it.id }

    private fun HomeViewModel.libraries() = state.value.libraries.map { it.id }

    @Test
    fun `Home starts out loading, so the empty-account message never flashes`() =
        rule.test { assertTrue(viewModel().state.value.isLoading) }

    @Test
    fun `a server that does not answer is an error, and an account with nothing in it is not`() =
        rule.test {
            server.fail(viewsPath, 503)
            val vm = loaded()
            assertEquals(ServerFailure.UNREACHABLE, vm.state.value.failure)
            assertNotNull(vm.state.value.error)
            assertFalse(vm.state.value.isLoading)

            home()
            vm.loadContent()
            advanceUntilIdle()

            assertNull(vm.state.value.error)
            assertEquals(emptyList<String>(), vm.continueWatching())
            assertEquals(listOf("movies"), vm.libraries())
        }

    private fun HomeViewModel.shownLibraries() = shownRows.value.mapNotNull { it.libraryId }

    @Test
    fun `without a server, a library that has nothing to show yet has no row, until it answers`() =
        rule.test {
            savedRows[account] = listOf(HomeRowConfig(HomeRowConfig.Kind.LIBRARY, libraryId = "films", libraryName = "films"))
            val vm = viewModel()
            runCurrent()
            assertEquals("still loading: its placeholders", listOf("films"), vm.shownLibraries())

            server.fail(viewsPath, 503)
            vm.loadContent()
            advanceUntilIdle()
            assertEquals(emptyList<String>(), vm.shownLibraries())
            assertEquals("and nothing is asked for it", 0, server.asked("GET $latestPath"))

            home("films")
            vm.loadContent()
            advanceUntilIdle()
            assertEquals(listOf("films"), vm.shownLibraries())
        }

    @Test
    fun `a library already on screen keeps its row when the server goes away`() =
        rule.test {
            home("films")
            val vm = loaded()
            assertTrue("films" in vm.recentlyAdded.value)

            server.fail(viewsPath, 503)
            vm.loadContent()
            advanceUntilIdle()

            assertNotNull(vm.state.value.error)
            assertEquals(listOf("films"), vm.shownLibraries())
        }

    @Test
    fun `a server that answers with an error is not said to be out of reach`() =
        rule.test {
            server.fail(viewsPath, 500)
            val vm = loaded()
            assertEquals(ServerFailure.ERROR, vm.state.value.failure)
            assertEquals(
                "Couldn't load your library. Your server had a problem. Try again later.",
                vm.state.value.error
                    ?.english(),
            )
        }

    /** As some proxies answer for a server that is down. */
    @Test
    fun `a 404 for the libraries is a server out of reach, not a library that is gone`() =
        rule.test {
            server.fail(viewsPath, 404)
            val vm = loaded()
            assertEquals(ServerFailure.UNREACHABLE, vm.state.value.failure)
            assertEquals(
                "Couldn't reach your server. Check that it's running, then try again.",
                vm.state.value.error
                    ?.english(),
            )
        }

    @Test
    fun `Continue Watching failing on a reload keeps the row and says so`() =
        rule.test {
            home(continueWatching = arrayOf("m1"))
            val vm = loaded()

            server.fail("/ContinueWatching")
            server.fail(itemsPath)
            vm.loadContent()
            advanceUntilIdle()

            assertEquals(listOf("m1"), vm.continueWatching())
            assertNotNull(vm.state.value.error)
        }

    @Test
    fun `an older reload that answers last does not overwrite a newer one`() =
        rule.test {
            home("old")
            val vm = viewModel()
            val slow = server.hold()
            vm.loadContent()
            runCurrent()
            assertTrue(slow.count > 0)

            server.resume()
            home("new")
            // Not loadContent, which cancels the older load outright: a refresh runs beside it.
            launch { vm.refresh() }
            advanceUntilIdle()
            assertEquals(listOf("new"), vm.libraries())

            home("old")
            slow.release()
            advanceUntilIdle()

            assertEquals(listOf("new"), vm.libraries())
            assertNull(vm.state.value.error)
        }

    @Test
    fun `returning to Home refreshes Recently Added and its new-episode badges`() =
        rule.test {
            fun series(id: String) = """{"Id":"$id","Name":"$id","Type":"Series","UserData":{"UnplayedItemCount":2}}"""

            fun latest(vararg ids: String) {
                val json = ids.map(::series).toTypedArray()
                server.json(itemsPath, StubJellyfin.items(*json))
                server.json(latestPath, json.joinToString(prefix = "[", postfix = "]"))
                ids.forEach { server.json("$itemsPath/$it", series(it)) }
            }
            home()
            server.json(viewsPath, views("tv" to "tvshows"))
            latest("s1")
            val vm = loaded()
            assertEquals(
                listOf("s1"),
                vm.recentlyAdded.value["tv"]
                    ?.items
                    ?.map { it.id },
            )

            latest("s2", "s1")
            vm.onScreenResumed() // the first resume is the initial load's
            vm.onScreenResumed() // back from playback
            advanceUntilIdle()

            assertEquals(mapOf("s2" to 2, "s1" to 2), vm.recentlyAdded.value["tv"]!!.badgeCounts)
        }

    @Test
    fun `a failed refresh on return keeps the Recently Added row on screen`() =
        rule.test {
            home()
            server.json(itemsPath, StubJellyfin.items(movie("m1")))
            server.json(latestPath, "[${movie("m1")}]")
            val vm = loaded()

            fun row() = vm.recentlyAdded.value["movies"]
            assertEquals(listOf("m1"), row()?.items?.map { it.id })

            server.fail(itemsPath)
            server.fail(latestPath)
            val before = server.requested.size
            vm.loadContent()
            advanceUntilIdle()

            assertTrue("the row was asked for again", server.requested.drop(before).any { it.startsWith("GET $itemsPath") })
            assertEquals(listOf("m1"), row()?.items?.map { it.id })
            assertEquals(false, row()?.failed)
        }

    @Test
    fun `badge counts and library names are looked up a few at a time, not one by one`() =
        rule.test {
            val series = List(4) { "s$it" }
            home()
            server.json(viewsPath, views("tv" to "tvshows"))
            val episodes = series.map { """{"Id":"e-$it","Name":"e","Type":"Episode","SeriesId":"$it"}""" }
            server.json("/ContinueWatching", StubJellyfin.items(*episodes.toTypedArray()))
            series.forEach { server.json("/Items/$it/Ancestors", """[{"Id":"tv","Name":"TV","Type":"CollectionFolder"}]""") }
            val vm = viewModel()
            var peak = 0
            // Answer in rounds: what is asked before any of a round is answered was in flight together.
            var round = server.hold()
            vm.loadContent()
            runCurrent()
            while (round.count > 0) {
                val next = server.hold()
                val before = server.requested.size
                round.release()
                peak = maxOf(peak, server.requested.drop(before).count { it.endsWith("/Ancestors") })
                runCurrent()
                round = next
            }
            server.resume()

            assertTrue("lookups in flight together: $peak", peak > 1)
            assertEquals(series.associate { "e-$it" to "TV" }, vm.state.value.continueWatchingLibraryNames)
        }

    @Test
    fun `switching server drops the old server's rows before the new ones arrive`() =
        rule.test {
            home("old", "m1")
            val vm = loaded()
            assertEquals(listOf("m1"), vm.continueWatching())
            assertEquals(setOf("old"), vm.recentlyAdded.value.keys)

            home("new", "m2")
            val answers = server.hold()
            sessionChanges.emit(SessionIdentity("b", "u2"))
            runCurrent()
            assertEquals(emptyList<String>(), vm.continueWatching())
            assertEquals(emptySet<String>(), vm.recentlyAdded.value.keys)
            assertTrue(vm.state.value.isLoading)

            server.resume()
            answers.release()
            advanceUntilIdle()
            assertEquals(listOf("m2"), vm.continueWatching())
            assertEquals(setOf("new"), vm.recentlyAdded.value.keys)
        }

    @Test
    fun `Home reloads when the network comes back, not when it goes`() =
        rule.test {
            home(continueWatching = arrayOf("m1"))
            val vm = loaded()
            val asked = server.asked("GET $viewsPath")

            online.value = false
            advanceUntilIdle()
            assertEquals(asked, server.asked("GET $viewsPath"))

            home(continueWatching = arrayOf("m2"))
            online.value = true
            advanceUntilIdle()
            assertEquals(listOf("m2"), vm.continueWatching())
        }

    @Test
    fun `a removed card goes at once and a load already on its way does not bring it back`() =
        rule.test {
            home(continueWatching = arrayOf("m1", "m2"))
            server.json("POST /UserItems/m1/UserData", "{}")
            val vm = loaded()
            val notices = mutableListOf<RemovalNotice>()
            backgroundScope.launch { vm.removals.collect(notices::add) }
            runCurrent()

            val held = server.hold()
            vm.removeFromContinueWatching(
                vm.state.value.continueWatching
                    .first(),
            )
            assertEquals(listOf("m2"), vm.continueWatching())
            vm.loadContent()
            runCurrent()
            server.resume()
            // The row is answered as it was before the removal reached the server.
            held.release()
            runCurrent()
            assertEquals(listOf("m2"), vm.continueWatching())

            home(continueWatching = arrayOf("m2"))
            advanceUntilIdle()
            assertEquals(listOf("m2"), vm.continueWatching())
            assertTrue(notices.single() is RemovalNotice.Removed)
        }

    @Test
    fun `a removal and its Undo run on the main thread, where accounts are switched`() =
        rule.test {
            home(continueWatching = arrayOf("m1"))
            server.json("POST /UserItems/m1/UserData", "{}")
            var elsewhere = 0
            val background =
                object : CoroutineDispatcher() {
                    override fun dispatch(
                        context: CoroutineContext,
                        block: Runnable,
                    ) {
                        elsewhere++
                        rule.main.dispatch(context, block)
                    }
                }
            val vm = viewModel(CoroutineScope(SupervisorJob() + background))
            vm.loadContent()
            val notices = mutableListOf<RemovalNotice>()
            backgroundScope.launch { vm.removals.collect(notices::add) }
            advanceUntilIdle()

            vm.removeFromContinueWatching(
                vm.state.value.continueWatching
                    .single(),
            )
            advanceUntilIdle()
            vm.undoRemoval((notices.single() as RemovalNotice.Removed).receipt)
            advanceUntilIdle()

            assertEquals(2, server.requested.count { it == "POST /UserItems/m1/UserData" })
            assertEquals(0, elsewhere)
        }

    @Test
    fun `a removal the server refuses puts the card back and says so`() =
        rule.test {
            home(continueWatching = arrayOf("m1", "m2"))
            val vm = loaded()
            val notices = mutableListOf<RemovalNotice>()
            backgroundScope.launch { vm.removals.collect(notices::add) }
            runCurrent()

            // Unrouted, so the server answers 404 to the position change.
            vm.removeFromContinueWatching(
                vm.state.value.continueWatching
                    .first(),
            )
            advanceUntilIdle()

            assertEquals(listOf("m1", "m2"), vm.continueWatching())
            assertEquals(listOf<RemovalNotice>(RemovalNotice.Failed), notices)
            assertEquals("once is enough", emptyList<String>(), saidElsewhere)
        }

    @Test
    fun `a removal refused once a film has started is said elsewhere, by name`() =
        rule.test {
            home(continueWatching = arrayOf("m1", "m2"))
            val vm = loaded()
            val onHome = backgroundScope.launch { vm.removals.collect {} }
            runCurrent()
            val held = server.hold()
            vm.removeFromContinueWatching(
                vm.state.value.continueWatching
                    .first(),
            )
            runCurrent()
            onHome.cancel()
            runCurrent()
            server.resume()
            held.release()
            advanceUntilIdle()

            assertEquals(listOf("Couldn't remove “m1” from Continue Watching. Try again."), saidElsewhere.map { it.english() })
        }

    @Test
    fun `an Undo refused once a film has started is said elsewhere, by name`() =
        rule.test {
            home(continueWatching = arrayOf("m1"))
            val vm = loaded()
            val item =
                vm.state.value.continueWatching
                    .single()
            // Unrouted, so the server answers 404 to the position change.
            vm.undoRemoval(ContinueWatchingHides.Receipt(item, 500, null, ContinueWatchingHides.scopeKey(server.client)))
            advanceUntilIdle()

            assertEquals(listOf("Couldn't put “m1” back in Continue Watching. Try again."), saidElsewhere.map { it.english() })
        }

    private fun HomeViewModel.lists() = listRows.value.keys

    private fun listRowsOf(person: String) = savedRows[person].orEmpty().mapNotNull { it.listId }

    private fun libraryRowsOf(person: String) = savedRows[person].orEmpty().mapNotNull { it.libraryId }

    /** Alice follows a list, and Home is waiting for the last answers it needs to show it. */
    private fun TestScope.waitingForAlicesList(vm: HomeViewModel): HeldServer.Held {
        home("films", "m1")
        server.json(
            "/DisplayPreferences/sashimi-lists",
            """{"CustomPrefs":{"subscriptions":"[{\"id\":\"xmas\",\"seen\":[]}]"}}""",
        )
        server.json("/SashimiLists/Owners", """{"xmas":{"OwnerUserId":"u9","OwnerName":"Marge"}}""")
        server.json("$itemsPath/xmas", """{"Id":"xmas","Name":"Christmas","Type":"Playlist"}""")
        server.json("/Playlists/xmas", """{"OpenAccess":true,"Shares":[]}""")
        server.json("/Playlists/xmas/Items", StubJellyfin.items())
        val answers = server.hold()
        vm.loadContent()
        runCurrent()
        while ("GET $itemsPath/xmas" !in server.requested) {
            answers.release()
            runCurrent()
        }
        assertTrue(answers.count > 0)
        return answers
    }

    @Test
    fun `a followed list is a row, and is kept in the settings`() =
        rule.test {
            val vm = viewModel()
            waitingForAlicesList(vm).release()
            server.resume()
            advanceUntilIdle()

            assertEquals(setOf("xmas"), vm.lists())
            assertEquals(listOf("xmas"), listRowsOf("alice"))
        }

    @Test
    fun `a list that answers after a switch is no row for the next account, on Home or in its settings`() =
        rule.test {
            val vm = viewModel()
            val late = waitingForAlicesList(vm)
            home("shows", "m2", user = "bob")
            server.routes.remove("/DisplayPreferences/sashimi-lists")
            val bobs = server.hold()
            bobSignsIn()
            homeHears()
            runCurrent()

            // Before anything of Bob's has answered.
            late.release()
            runCurrent()
            assertEquals(emptySet<String>(), vm.lists())
            assertEquals(emptyList<String>(), listRowsOf("bob"))

            server.resume()
            bobs.release()
            advanceUntilIdle()
            assertEquals(listOf("m2"), vm.continueWatching())
            assertEquals(emptySet<String>(), vm.lists())
            assertEquals(emptyList<String>(), listRowsOf("bob"))
            assertEquals(listOf("shows"), libraryRowsOf("bob"))
        }

    @Test
    fun `a list that answered just before a switch goes nowhere either`() =
        rule.test {
            val vm = viewModel()
            val late = waitingForAlicesList(vm)
            server.resume()
            late.release()
            launch { bobSignsIn() }
            runCurrent()

            assertEquals(emptySet<String>(), vm.lists())
            assertEquals(emptyList<String>(), listRowsOf("bob"))
        }

    @Test
    fun `libraries that answered just before a switch are not the next account's, whose own load follows`() =
        rule.test {
            home("films", "m1")
            home("shows", "m2", user = "bob")
            val vm = viewModel()
            val late = server.hold()
            vm.loadContent()
            runCurrent()
            server.resume()
            late.release()
            launch { bobSignsIn() }
            advanceUntilIdle()

            assertEquals(listOf("bob" to listOf("shows")), everSaved.distinct())
            assertEquals(listOf("shows"), vm.libraries())
        }

    @Test
    fun `a removal that ends after a switch is not announced to the next account`() =
        rule.test {
            home("films", "m1")
            home("films", "m1", user = "bob")
            server.json("POST /UserItems/m1/UserData", "{}")
            val vm = loaded()
            val notices = mutableListOf<RemovalNotice>()
            backgroundScope.launch { vm.removals.collect(notices::add) }
            runCurrent()

            val late = server.hold()
            vm.removeFromContinueWatching(
                vm.state.value.continueWatching
                    .single(),
            )
            runCurrent()
            server.resume()
            bobSignsIn()
            homeHears()
            advanceUntilIdle()
            late.release()
            advanceUntilIdle()

            assertEquals(emptyList<RemovalNotice>(), notices)
            assertEquals(listOf("m1"), vm.continueWatching())
        }

    private val films = JellyfinLibrary("films", "Films", "movies")

    @Test
    fun `Shuffle finds one title, however often it is pressed`() =
        rule.test {
            home("films")
            val vm = loaded()
            server.json(itemsPath, StubJellyfin.items(movie("m1")))
            val late = server.hold()
            val found = mutableListOf<String?>()
            repeat(2) { launch { found += vm.shuffleItem(films, TvShuffleMode.DEFAULT) {}?.id } }
            runCurrent()
            assertEquals("the second press", listOf(null), found)
            server.resume()
            late.release()
            advanceUntilIdle()
            assertEquals(listOf(null, "m1"), found)
            assertEquals("and again", "m1", vm.shuffleItem(films, TvShuffleMode.DEFAULT) {}?.id)
        }

    @Test
    fun `Shuffle says why there is nothing, and works again after`() =
        rule.test {
            home("films")
            val vm = loaded()
            val said = mutableListOf<UiText>()
            assertNull(vm.shuffleItem(films, TvShuffleMode.DEFAULT, said::add))
            server.fail(itemsPath, 503)
            assertNull(vm.shuffleItem(films, TvShuffleMode.DEFAULT, said::add))
            assertEquals("There's nothing to shuffle here.", said.first().english())
            assertTrue(said.last().english(), said.last().english().startsWith("Couldn't start Shuffle."))
        }

    @Test
    fun `a title found for somebody else isn't opened`() =
        rule.test {
            home("films")
            val vm = loaded()
            server.json(itemsPath, StubJellyfin.items(movie("m1")))
            val late = server.hold()
            val found = mutableListOf<String?>()
            launch { found += vm.shuffleItem(films, TvShuffleMode.DEFAULT) {}?.id }
            runCurrent()
            server.resume()
            bobSignsIn()
            late.release()
            advanceUntilIdle()
            assertEquals(emptyList<String>(), found)
        }

    @Test
    fun `after a switch the next one can shuffle at once`() =
        rule.test {
            home("films")
            home("films", user = "bob")
            val vm = loaded()
            server.json("/Users/bob/Items", StubJellyfin.items(movie("m2")))
            val late = server.hold()
            val old = launch { vm.shuffleItem(films, TvShuffleMode.DEFAULT) {} }
            runCurrent()
            server.resume()
            bobSignsIn()
            homeHears()
            runCurrent()
            assertEquals("m2", vm.shuffleItem(films, TvShuffleMode.DEFAULT) {}?.id)
            assertTrue("the first has no answer yet", old.isActive)
            val again = server.hold()
            val found = mutableListOf<String?>()
            launch { found += vm.shuffleItem(films, TvShuffleMode.DEFAULT) {}?.id }
            runCurrent()
            late.release()
            runCurrent()
            assertNull("the old one's end doesn't free it", vm.shuffleItem(films, TvShuffleMode.DEFAULT) {})
            server.resume()
            again.release()
            advanceUntilIdle()
            assertEquals(listOf<String?>("m2"), found)
        }
}

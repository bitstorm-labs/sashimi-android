package dev.bitstorm.sashimi

import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.home.HomeRowStore
import dev.bitstorm.sashimi.core.home.InMemoryHiddenSeriesStore
import dev.bitstorm.sashimi.core.lists.SharedListsService
import dev.bitstorm.sashimi.core.lists.WatchlistPlexLinker
import dev.bitstorm.sashimi.core.lists.WatchlistService
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.seerr.SeerrSession
import dev.bitstorm.sashimi.core.seerr.SeerrSettingsStore
import dev.bitstorm.sashimi.core.session.TokenStore
import dev.bitstorm.sashimi.ui.detail.DetailViewModel
import dev.bitstorm.sashimi.ui.home.HomeViewModel
import dev.bitstorm.sashimi.ui.home.RemovalNotice
import dev.bitstorm.sashimi.ui.lists.ListDetailViewModel
import dev.bitstorm.sashimi.ui.lists.ListsViewModel
import dev.bitstorm.sashimi.ui.lists.WatchlistViewModel
import dev.bitstorm.sashimi.ui.util.uiText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

/**
 * A screen that loads twice (opened, then returned to; changed while it still
 * loads) gets two answers, and the server may give the older one last. What
 * the viewer did, or a newer answer, must not be painted over by it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LateAnswersTest {
    private val main = StandardTestDispatcher()
    private val stub = StubJellyfin()
    private val me = StubJellyfin.USER

    /** While set, requests are sent but not answered; running them answers them. */
    private var held: MutableList<Runnable>? = null

    /** Answers on the test's own thread, so the test picks the order. */
    private val inline =
        object : AbstractExecutorService() {
            override fun execute(command: Runnable) {
                held?.add(command) ?: command.run()
            }

            override fun shutdown() = Unit

            override fun shutdownNow(): List<Runnable> = emptyList()

            override fun isShutdown() = false

            override fun isTerminated() = false

            override fun awaitTermination(
                timeout: Long,
                unit: TimeUnit,
            ) = true
        }

    private val client =
        JellyfinClient(
            deviceId = "test",
            httpClient =
                OkHttpClient
                    .Builder()
                    .dispatcher(Dispatcher(inline).apply { maxRequestsPerHost = maxRequests })
                    .addInterceptor(stub)
                    .build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = me) }

    @Before fun setUp() = Dispatchers.setMain(main)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun json(
        route: String,
        body: String,
    ) {
        stub.routes[route] = 200 to body
    }

    /** Runs [block] with its requests left unanswered, and returns them. */
    private fun TestScope.unanswered(block: () -> Unit): List<Runnable> {
        val requests = mutableListOf<Runnable>()
        held = requests
        block()
        runCurrent()
        held = null
        assertTrue("something was asked", requests.isNotEmpty())
        return requests
    }

    private fun TestScope.answer(requests: List<Runnable>) {
        requests.forEach(Runnable::run)
        advanceUntilIdle()
    }

    // MARK: - Detail

    private fun movie(
        played: Boolean,
        position: Long = 0,
    ) = json(
        "/Users/$me/Items/m1",
        """{"Id":"m1","Name":"Movie","Type":"Movie","RunTimeTicks":1000,""" +
            """"UserData":{"Played":$played,"PlaybackPositionTicks":$position,"PlayedPercentage":${position / 10}}}""",
    )

    private fun detail() = DetailViewModel(client, MutableStateFlow(emptyList()), "m1", serverId = "A")

    @Test
    fun `a page refreshed while it still loads keeps the newer answer`() =
        runTest(main) {
            lateinit var vm: DetailViewModel
            val first = unanswered { vm = detail() }
            movie(played = true)
            vm.reload()
            advanceUntilIdle()
            assertTrue(vm.state.value.isWatched)

            movie(played = false)
            answer(first)

            assertTrue(vm.state.value.isWatched)
        }

    @Test
    fun `marking watched stands when a refresh from before the tap answers after it`() =
        runTest(main) {
            movie(played = false)
            json("POST /Users/$me/PlayedItems/m1", "{}")
            val vm = detail()
            advanceUntilIdle()

            val refresh = unanswered { vm.reload() }
            val mark = unanswered { vm.toggleWatched() }
            answer(refresh)
            answer(mark)

            assertTrue(vm.state.value.isWatched)
        }

    @Test
    fun `marking watched stands when the server takes it before answering an older refresh`() =
        runTest(main) {
            movie(played = false)
            json("POST /Users/$me/PlayedItems/m1", "{}")
            val vm = detail()
            advanceUntilIdle()

            val refresh = unanswered { vm.reload() }
            vm.toggleWatched()
            advanceUntilIdle()
            answer(refresh)

            assertTrue(vm.state.value.isWatched)
            assertFalse(vm.state.value.hasProgress)

            // A refresh sent after the mark is the server's word again.
            vm.reload()
            advanceUntilIdle()
            assertFalse(vm.state.value.isWatched)
        }

    @Test
    fun `a refresh sent while the mark is on its way does not undo it either`() =
        runTest(main) {
            movie(played = false)
            json("POST /Users/$me/PlayedItems/m1", "{}")
            val vm = detail()
            advanceUntilIdle()

            val mark = unanswered { vm.toggleWatched() }
            val refresh = unanswered { vm.reload() }
            answer(mark)
            answer(refresh)

            assertTrue(vm.state.value.isWatched)
        }

    private fun show() {
        json("/Users/$me/Items/m1", """{"Id":"m1","Name":"Show","Type":"Series"}""")
        json("/Shows/NextUp", StubJellyfin.items())
        val seasons = listOf(1, 2).map { """{"Id":"se$it","Name":"Season $it","Type":"Season","IndexNumber":$it}""" }
        json("/Shows/m1/Seasons", StubJellyfin.items(*seasons.toTypedArray()))
        json("/Shows/m1/Episodes", StubJellyfin.items("""{"Id":"e1","Name":"Pilot","Type":"Episode","SeasonId":"se1"}"""))
        json("/Items/m1/Similar", StubJellyfin.items("""{"Id":"other","Name":"Other","Type":"Series"}"""))
    }

    @Test
    fun `a failed refresh that replaced the first load still fills the page in`() =
        runTest(main) {
            show()
            lateinit var vm: DetailViewModel
            val item = unanswered { vm = detail() }
            // The item is in; its seasons and the rest are asked for and held.
            val content = unanswered { item.forEach(Runnable::run) }
            assertEquals(
                "Show",
                vm.state.value.item
                    ?.name,
            )

            stub.routes["/Users/$me/Items/m1"] = 404 to ""
            vm.reload()
            advanceUntilIdle()
            answer(content)

            val state = vm.state.value
            assertEquals(listOf("se1", "se2"), state.seasons.map { it.id })
            assertEquals(listOf("e1"), state.episodes.map { it.id })
            assertEquals(listOf("other"), state.similar.map { it.id })
            assertFalse(state.isLoadingEpisodes)
        }

    @Test
    fun `a failed refresh that cancelled a season's fetch loads that season`() =
        runTest(main) {
            show()
            val vm = detail()
            advanceUntilIdle()
            json("/Shows/m1/Episodes", StubJellyfin.items("""{"Id":"e2","Name":"Two","Type":"Episode","SeasonId":"se2"}"""))
            val season = unanswered { vm.selectSeason("se2") }

            stub.routes["/Users/$me/Items/m1"] = 404 to ""
            vm.reload()
            advanceUntilIdle()
            answer(season)

            assertEquals("se2", vm.state.value.selectedSeasonId)
            assertEquals(
                listOf("e2"),
                vm.state.value.episodes
                    .map { it.id },
            )
            assertFalse(vm.state.value.isLoadingEpisodes)
        }

    @Test
    fun `a server that goes away during a season's fetch costs the page only that season's list`() =
        runTest(main) {
            show()
            json("/Shows/NextUp", StubJellyfin.items("""{"Id":"e1","Name":"Pilot","Type":"Episode","SeriesId":"m1","SeasonId":"se1"}"""))
            val vm = detail()
            advanceUntilIdle()
            assertEquals("e1", vm.playTargetId())
            val before = vm.state.value
            assertEquals(listOf("other"), before.similar.map { it.id })
            val season = unanswered { vm.selectSeason("se2") }

            stub.routes.clear()
            vm.reload()
            advanceUntilIdle()
            answer(season)

            val after = vm.state.value
            assertEquals("e1", vm.playTargetId())
            assertEquals(before.similar, after.similar)
            assertEquals(before.seasons, after.seasons)
            assertEquals("se2", after.selectedSeasonId)
            assertFalse(after.isLoadingEpisodes)
        }

    @Test
    fun `a season tapped while a refresh runs is fetched once, though the refresh fails`() =
        runTest(main) {
            show()
            val vm = detail()
            advanceUntilIdle()
            stub.routes["/Users/$me/Items/m1"] = 404 to ""
            val before = stub.requested.size
            val refresh = unanswered { vm.reload() }
            val season = unanswered { vm.selectSeason("se2") }
            answer(refresh)
            answer(season)

            assertEquals(1, stub.requested.drop(before).count { it == "GET /Shows/m1/Episodes" })
            assertFalse(vm.state.value.isLoadingEpisodes)
        }

    @Test
    fun `marking the show stands when an earlier season mark's refresh answers after it`() =
        runTest(main) {
            show()
            json("/Users/$me/Items/m1", """{"Id":"m1","Name":"Show","Type":"Series","UserData":{"Played":false}}""")
            json("POST /Users/$me/PlayedItems/se1", "{}")
            json("POST /Users/$me/PlayedItems/m1", "{}")
            val vm = detail()
            advanceUntilIdle()

            val seasonMark = unanswered { vm.setSeasonPlayed("se1", played = true) }
            val refresh = unanswered { seasonMark.forEach(Runnable::run) }
            vm.toggleWatched()
            advanceUntilIdle()
            answer(refresh)

            assertTrue(vm.state.value.isWatched)
        }

    @Test
    fun `a failed refresh of a whole page asks for nothing more`() =
        runTest(main) {
            show()
            val vm = detail()
            advanceUntilIdle()
            stub.routes["/Users/$me/Items/m1"] = 404 to ""
            val before = stub.requested.size
            vm.reload()
            advanceUntilIdle()

            assertEquals(listOf("GET /Users/$me/Items/m1"), stub.requested.drop(before))
        }

    @Test
    fun `a refused mark-watched gives the Resume button back`() =
        runTest(main) {
            movie(played = false, position = 500)
            stub.routes["POST /Users/$me/PlayedItems/m1"] = 403 to ""
            val vm = detail()
            advanceUntilIdle()
            assertTrue(vm.state.value.hasProgress)

            vm.toggleWatched()
            assertFalse(vm.state.value.hasProgress)
            advanceUntilIdle()

            assertFalse(vm.state.value.isWatched)
            assertTrue(vm.state.value.hasProgress)
        }

    // MARK: - Home

    private fun continueWatching(vararg ids: String) =
        json(
            "/ContinueWatching",
            StubJellyfin.items(
                *ids.map { """{"Id":"$it","Name":"$it","Type":"Movie","UserData":{"PlaybackPositionTicks":500}}""" }.toTypedArray(),
            ),
        )

    @Test
    fun `undoing a removal brings the card back while the removal's reload is still running`() =
        runTest(main) {
            json("/Users/$me/Views", """{"Items":[]}""")
            json("POST /UserItems/m1/UserData", "{}")
            continueWatching("m1", "m2")
            val vm =
                HomeViewModel(
                    client,
                    HomeRowSettings(
                        object : HomeRowStore {
                            override fun load(): List<HomeRowConfig>? = null

                            override fun save(rows: List<HomeRowConfig>) = Unit
                        },
                    ),
                    ContinueWatchingHides(InMemoryHiddenSeriesStore()),
                    CoroutineScope(SupervisorJob() + main),
                    sessionChanges = emptyFlow(),
                    isOnline = MutableStateFlow(true),
                    sharedLists = { SharedListsService(client) },
                )
            vm.loadContent()
            advanceUntilIdle()
            var removed: RemovalNotice.Removed? = null
            backgroundScope.launch { vm.removals.collect { removed = it as RemovalNotice.Removed } }
            runCurrent()

            // The removal itself goes through; the reload after it hangs.
            val removal =
                unanswered {
                    vm.removeFromContinueWatching(
                        vm.state.value.continueWatching
                            .first(),
                    )
                }
            val reload = unanswered { removal.forEach(Runnable::run) }
            assertEquals(
                listOf("m2"),
                vm.state.value.continueWatching
                    .map { it.id },
            )

            vm.undoRemoval(removed!!.receipt)
            advanceUntilIdle()

            assertEquals(
                listOf("m1", "m2"),
                vm.state.value.continueWatching
                    .map { it.id },
            )
            answer(reload)
            assertEquals(
                listOf("m1", "m2"),
                vm.state.value.continueWatching
                    .map { it.id },
            )
        }

    // MARK: - Lists

    private val prefs = "/DisplayPreferences/${SharedListsService.PREFS_ID}"

    private fun playlists(vararg ids: String) {
        json(prefs, """{"Id":"x","CustomPrefs":{}}""")
        json("/Items", StubJellyfin.items(*ids.map { """{"Id":"$it","Name":"$it","Type":"Playlist"}""" }.toTypedArray()))
        ids.forEach { playlist(it) }
    }

    private fun playlist(
        id: String,
        name: String = id,
    ) {
        json("/Users/$me/Items/$id", """{"Id":"$id","Name":"$name","Type":"Playlist"}""")
        json("/Playlists/$id", """{"OpenAccess":false,"Shares":[{"UserId":"$me","CanEdit":true}]}""")
        json("/Playlists/$id/Items", StubJellyfin.items("""{"Id":"m1","Name":"m1","Type":"Movie"}"""))
    }

    @Test
    fun `a list made while the page still loads is not hidden by the first load`() =
        runTest(main) {
            lateinit var vm: ListsViewModel
            val first = unanswered { vm = ListsViewModel(SharedListsService(client), WatchlistService(client)) }
            playlists("old", "made")
            vm.load()
            advanceUntilIdle()

            playlists("old")
            answer(first)

            assertEquals(
                listOf("old", "made"),
                vm.state.value.mine
                    .map { it.id },
            )
        }

    @Test
    fun `a renamed list keeps its new name when an older load answers last`() =
        runTest(main) {
            playlists("a")
            val vm = ListDetailViewModel("a", SharedListsService(client))
            advanceUntilIdle()
            vm.onScreenResumed() // the first resume is the opening load's
            val refresh = unanswered { vm.onScreenResumed() }

            json("POST /Playlists/a", "")
            playlist("a", name = "renamed")
            vm.rename("renamed")
            advanceUntilIdle()
            assertEquals(
                "renamed",
                vm.state.value.list
                    ?.name,
            )

            playlist("a", name = "a")
            answer(refresh)

            assertEquals(
                "renamed",
                vm.state.value.list
                    ?.name,
            )
        }

    @Test
    fun `subscribing stands when an older load answers after it`() =
        runTest(main) {
            playlists("a")
            json("POST $prefs", "")
            val vm = ListDetailViewModel("a", SharedListsService(client))
            advanceUntilIdle()
            vm.onScreenResumed() // the first resume is the opening load's
            val refresh = unanswered { vm.onScreenResumed() }

            vm.toggleSubscribe()
            advanceUntilIdle()
            answer(refresh)

            assertTrue(vm.state.value.subscribed)
        }

    @Test
    fun `a title removed while the Watchlist loads does not come back with that load`() =
        runTest(main) {
            fun titles(vararg ids: String) =
                json(
                    "/SashimiLists/Watchlist",
                    ids.joinToString(prefix = """{"entries":[""", postfix = "]}") {
                        """{"id":"$it","type":"Movie","title":"$it","addedAt":"2026-11-08T10:00:00Z"}"""
                    },
                )
            titles("a", "b")
            json("DELETE /SashimiLists/Watchlist/Items/a", "")
            val service = WatchlistService(client)
            val vm =
                WatchlistViewModel(
                    service,
                    noSeerr(),
                    WatchlistPlexLinker(service, backgroundScope, { false }, uiText(R.string.plex_watchlist_linked)),
                    MutableStateFlow(false),
                )
            advanceUntilIdle()
            vm.onScreenResumed()

            val refresh = unanswered { vm.load() }
            titles("b")
            vm.remove(
                vm.state.value.view!!
                    .entries
                    .first(),
            )
            advanceUntilIdle()
            // It was read before the removal.
            titles("a", "b")
            answer(refresh)

            assertEquals(
                listOf("b"),
                vm.state.value.view!!
                    .entries
                    .map { it.id },
            )
        }

    private fun noSeerr() =
        SeerrSession(
            object : SeerrSettingsStore {
                override fun getString(key: String): String? = null

                override fun getInt(key: String): Int? = null

                override fun putString(
                    key: String,
                    value: String?,
                ) = Unit

                override fun putInt(
                    key: String,
                    value: Int?,
                ) = Unit
            },
            object : TokenStore {
                override fun get(key: String): String? = null

                override fun save(
                    value: String,
                    key: String,
                ) = true

                override fun delete(key: String) = Unit
            },
        )
}

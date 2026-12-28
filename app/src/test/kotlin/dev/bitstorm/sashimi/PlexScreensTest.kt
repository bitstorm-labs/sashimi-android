package dev.bitstorm.sashimi

import android.app.Application
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import coil3.request.SuccessResult
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibraryKey
import dev.bitstorm.sashimi.core.browse.LibraryLookStore
import dev.bitstorm.sashimi.core.browse.LibrarySortPersistence
import dev.bitstorm.sashimi.core.browse.LibrarySortStore
import dev.bitstorm.sashimi.core.channels.HomeChannels
import dev.bitstorm.sashimi.core.home.ContinueWatchingHides
import dev.bitstorm.sashimi.core.home.HomeRowConfig
import dev.bitstorm.sashimi.core.home.HomeRowSettings
import dev.bitstorm.sashimi.core.home.HomeRowStore
import dev.bitstorm.sashimi.core.home.InMemoryHiddenSeriesStore
import dev.bitstorm.sashimi.core.home.SideMenuItem
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.UserDto
import dev.bitstorm.sashimi.core.network.Credential
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.core.seerr.SeerrAuthState
import dev.bitstorm.sashimi.core.seerr.SeerrUser
import dev.bitstorm.sashimi.core.server.ActiveServerClient
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.ServerCapabilities
import dev.bitstorm.sashimi.core.server.ServerKind
import dev.bitstorm.sashimi.core.session.PlexServerInfo
import dev.bitstorm.sashimi.core.session.ServerConfig
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.core.trickplay.TrickplayMath
import dev.bitstorm.sashimi.ui.detail.DetailViewModel
import dev.bitstorm.sashimi.ui.home.HomeViewModel
import dev.bitstorm.sashimi.ui.library.LibraryBrowseViewModel
import dev.bitstorm.sashimi.ui.library.SavedLooks
import dev.bitstorm.sashimi.ui.player.trickplayRequest
import dev.bitstorm.sashimi.ui.player.trickplaySheetRequest
import dev.bitstorm.sashimi.ui.shell.SideMenuViewModel
import dev.bitstorm.sashimi.ui.tv.components.tvItemMenuRows
import dev.bitstorm.sashimi.ui.tv.detail.tvMoreRows
import dev.bitstorm.sashimi.ui.util.ImageUrlBuilder
import dev.bitstorm.sashimi.ui.util.imageLoaderFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.mockwebserver.MockResponse
import okio.Buffer
import org.junit.After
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
import java.util.Base64

/** The app's pages on a Plex server: the view models phone and TV share, the menus of both, and the pictures. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlexScreensTest {
    @get:Rule val plex = PlexHouse()

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val store = ViewModelStore()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @After
    fun tearDown() {
        store.clear()
        scope.cancel()
    }

    private val rows =
        object : HomeRowStore {
            var saved: List<HomeRowConfig>? = null

            override fun load() = saved

            override fun save(rows: List<HomeRowConfig>) {
                saved = rows
            }
        }

    private fun home() =
        HomeViewModel(
            plex.client,
            HomeRowSettings(rows),
            ContinueWatchingHides(InMemoryHiddenSeriesStore()),
            scope,
            sessionChanges = emptyFlow(),
            isOnline = MutableStateFlow(true),
            sharedLists = { error("Plex has no shared lists") },
            elsewhere = {},
        ).also {
            store.put("home", it)
            it.loadContent()
            untilOnMain("Home loaded") { !it.state.value.isLoading }
        }

    private fun libraries() {
        plex.fixture("/library/sections", "sections")
        plex.fixture("/hubs/continueWatching/items", "hub-continue-watching")
        plex.fixture("/library/onDeck", "ondeck")
    }

    @Test
    fun `Home has the server's libraries and what was being watched`() {
        libraries()
        val state = home().state.value
        assertNull(state.error)
        assertEquals(listOf("Movies", "TV Shows", "YouTube"), state.libraries.map { it.name })
        assertTrue("46326" in state.continueWatching.map { it.id })
        assertEquals(
            "and nothing went anywhere without the token",
            emptyList<String>(),
            plex.asked.filter { it.token == null }.map { it.path },
        )
    }

    @Test
    fun `a server that is away is said as for any server, and the page loads when it is back`() {
        plex.status("/library/sections", 503)
        val vm = home()
        assertEquals(ServerFailure.UNREACHABLE, vm.state.value.failure)
        libraries()
        vm.loadContent()
        untilOnMain("it is back") {
            vm.state.value.libraries
                .isNotEmpty()
        }
        assertNull(vm.state.value.error)
    }

    private fun page(id: String) =
        DetailViewModel(plex.client, MutableStateFlow(emptyList()), id, serverId = "club").also {
            store.put(id, it)
            untilOnMain("the page loaded") { !it.state.value.isLoading }
        }

    @Test
    fun `a film's page has its details, and one that is gone says so`() {
        plex.fixture("/library/metadata/${PlexHouse.FILM}", "metadata-movie")
        assertEquals(
            "Title 6",
            page(PlexHouse.FILM)
                .state.value.item
                ?.name,
        )
        assertEquals(ServerFailure.GONE, page("404").state.value.failure)
    }

    @Test
    fun `watched is a mark on the server`() {
        plex.fixture("/library/metadata/${PlexHouse.FILM}", "metadata-movie") { it.replace("\"viewCount\": 1,", "") }
        plex.json("/:/scrobble", "")
        val vm = page(PlexHouse.FILM)
        vm.toggleWatched()
        untilOnMain("it is told") { plex.asked("/:/scrobble").isNotEmpty() }
        assertEquals(PlexHouse.FILM, plex.asked("/:/scrobble").single().query("key"))
    }

    private fun film(): BaseItemDto {
        plex.fixture("/library/metadata/${PlexHouse.FILM}", "metadata-movie") {
            it.replace("\"container\": \"mkv\",", "\"container\": \"mkv\", \"indexes\": \"sd\",")
        }
        return runBlocking { plex.client.getItem(PlexHouse.FILM) }
    }

    @Test
    fun `the TV's menus leave out what Plex can't do, for its owner too`() {
        val film = film()
        val card =
            tvItemMenuRows(
                ApplicationProvider.getApplicationContext<android.content.Context>().resources,
                film,
                isAdmin = true,
                onRemove = null,
                capabilities = plex.client.capabilities,
            ) {
            }.map { it.label }
        assertEquals(
            emptyList<String>(),
            card.filter { label ->
                listOf("Favorite", "List", "Delete", "Refresh", "Download").any {
                    it in
                        label
                }
            },
        )
        assertTrue(card.isNotEmpty())
        val more =
            tvMoreRows(
                ApplicationProvider.getApplicationContext<android.content.Context>().resources,
                film,
                isAdmin = true,
                onRequestMissing = null,
                capabilities = plex.client.capabilities,
            ) {
            }.map { it.label }
        assertEquals("only the file's own details", 1, more.size)
        val jellyfin =
            tvMoreRows(
                ApplicationProvider.getApplicationContext<android.content.Context>().resources,
                film,
                isAdmin = true,
                onRequestMissing = null,
                capabilities = ServerCapabilities.JELLYFIN,
            ) {
            }
        assertTrue("and Jellyfin's owner still has the rest: ${jellyfin.map { it.label }}", jellyfin.size > 2)
    }

    private fun library(client: MediaServerClient = plex.client) =
        LibraryBrowseViewModel(
            client,
            LibraryKey("club", MOVIES),
            "movies",
            LibrarySortStore(
                object : LibrarySortPersistence {
                    override fun load(key: String): String? = null

                    override fun save(
                        key: String,
                        value: String,
                    ) = Unit
                },
            ),
            LibraryLookStore(SavedLooks()),
            tvShuffleMode = { TvShuffleMode.entries.first() },
        ).also { store.put("library", it) }

    @Test
    fun `every filter and sort of a library is one Plex has`() {
        plex.fixture("/library/sections/1/all", "section-movies-all")
        val vm = library()
        val sorts = vm.state.value.sortOptions
        for (sort in sorts) {
            vm.setSort(sort)
            untilOnMain("sorted by $sort") { !vm.state.value.isLoading }
            assertNull("$sort", vm.state.value.failure)
        }
        for (filter in LibraryFilter.entries) {
            vm.setFilter(filter)
            untilOnMain("filtered by $filter") { !vm.state.value.isLoading }
            assertNull("$filter", vm.state.value.failure)
        }
        assertEquals("the last one Plex has", LibraryFilter.WATCHED, vm.state.value.filter)
    }

    @Test
    fun `Favorites chosen on Jellyfin is gone on Plex`() {
        plex.fixture("/library/sections/1/all", "section-movies-all")
        val jellyfin = JellyfinClient(deviceId = "this-device", clientVersion = "1.2.3")
        val active = ActiveServerClient(jellyfin) { _, _, _ -> plex.client }
        val vm = library(active)
        vm.setFilter(LibraryFilter.FAVORITES)
        untilOnMain("nobody is signed in there") { !vm.state.value.isLoading }
        assertEquals(LibraryFilter.FAVORITES, vm.state.value.filter)
        val club = ServerConfig("club", "Club", "http://club.test", "Ada", "account", ServerKind.PLEX, PlexServerInfo("machine"))
        active.activatePlex(club, Credential("t", "this-device")) {}
        vm.retry()
        untilOnMain("it loaded") { !vm.state.value.isLoading }
        assertNull(vm.state.value.failure)
        assertEquals(LibraryFilter.ALL, vm.state.value.filter)
        assertTrue(
            vm.state.value.items
                .isNotEmpty(),
        )
    }

    @Test
    fun `the side menu has the libraries, and none of the pages Plex has nothing for`() {
        libraries()
        val vm =
            SideMenuViewModel(
                rowSettings = HomeRowSettings(rows),
                activeServerId = MutableStateFlow("club"),
                currentUser = MutableStateFlow(UserDto(id = "ada", name = "Ada")),
                isOnline = MutableStateFlow(true),
                showLists = MutableStateFlow(true),
                seerrState = MutableStateFlow(SeerrAuthState.SignedIn(SeerrUser(id = 1))),
                isAdmin = MutableStateFlow(true),
                client = plex.client,
                channels = HomeChannels(StubJellyfin().client()),
                hasDownloads = flowOf(false),
            ).also { store.put("menu", it) }
        untilOnMain("the libraries are in it") { vm.items.value.any { it is SideMenuItem.Library } }
        val pages = vm.items.value.filterNot { it is SideMenuItem.Library }
        assertEquals(
            emptyList<SideMenuItem>(),
            pages.filter {
                it is SideMenuItem.Lists ||
                    it is SideMenuItem.Dashboard ||
                    it is SideMenuItem.Watchlist ||
                    it is SideMenuItem.Channels
            },
        )
        assertTrue("Requests are a server of their own", SideMenuItem.Requests in pages)
    }

    @Test
    fun `pictures are fetched with the token in a header, never in the address`() {
        val film = film()
        val poster = checkNotNull(ImageUrlBuilder { plex.client }.primary(film, 300))
        assertFalse(PlexHouse.TOKEN in poster)
        assertTrue("whose picture it is, so one account's isn't shown to another", '#' in poster)
        val track = checkNotNull(TrickplayMath.select(film.id, film.trickplay, preferredMediaSourceId = PlexHouse.PART))
        val scrub = checkNotNull(trickplayRequest(app, plex.client, track, 0))
        val picture = { MockResponse().setHeader("Content-Type", "image/png").setBody(Buffer().write(PNG_1X1)) }
        plex.asked.clear()
        for (path in listOf(poster, scrub.data.toString())) {
            plex.answer(
                path.toHttpUrl().encodedPath,
                picture,
            )
        }
        val loader = imageLoaderFor(app, { false }) { listOf(plex.client.credential) }
        runBlocking {
            // Asked for as the scrubbing pictures are: Robolectric has no decoder for the usual way.
            val shown = loader.execute(trickplaySheetRequest(app, poster, authorization = null))
            assertTrue("$shown", shown is SuccessResult)
            assertTrue(loader.execute(scrub) is SuccessResult)
        }
        assertEquals(listOf(PlexHouse.TOKEN, PlexHouse.TOKEN), plex.asked.map { it.token })
        assertNotNull(loader.memoryCache)
    }

    private companion object {
        const val MOVIES = "plex-section-1"
        val PNG_1X1: ByteArray =
            Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==",
            )
    }
}

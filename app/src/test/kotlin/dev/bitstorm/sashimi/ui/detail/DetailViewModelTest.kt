package dev.bitstorm.sashimi.ui.detail

import android.app.Application
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.downloads.DownloadStatus
import dev.bitstorm.sashimi.core.downloads.DownloadedItemEntity
import dev.bitstorm.sashimi.core.network.JellyfinClient
import dev.bitstorm.sashimi.core.network.ServerFailure
import dev.bitstorm.sashimi.english
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import okhttp3.Interceptor
import okhttp3.OkHttpClient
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
import java.io.IOException

/**
 * The detail page: failures shown as failures and never as another server's
 * download, the season the viewer picked staying picked, and optimistic
 * changes taken back when the server refuses them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DetailViewModelTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val user = StubJellyfin.USER

    private fun download(
        server: String,
        itemId: String = "m1",
        season: Int? = null,
        episode: Int? = null,
        positionTicks: Long = 0,
    ) = DownloadedItemEntity(
        itemId = itemId,
        name = if (season == null) "Downloaded Movie" else "Episode $episode",
        itemType = if (season == null) "Movie" else "Episode",
        seriesId = "s1".takeIf { season != null },
        seriesName = "Show".takeIf { season != null },
        seasonNumber = season,
        episodeNumber = episode,
        localPositionTicks = positionTicks,
        status = DownloadStatus.COMPLETED.wireName,
        serverId = server,
    )

    private fun viewModel(
        itemId: String,
        downloads: List<DownloadedItemEntity> = emptyList(),
        client: JellyfinClient = server.client,
    ) = DetailViewModel(client, MutableStateFlow(downloads), itemId, serverId = "A")

    /** A page for [itemId] with everything the server had to say already on it. */
    private fun TestScope.loaded(
        itemId: String,
        downloads: List<DownloadedItemEntity> = emptyList(),
        client: JellyfinClient = server.client,
    ) = viewModel(itemId, downloads, client).also { advanceUntilIdle() }

    /** A show with seasons 1 and 2, one episode in each ("se1-e1", "se2-e1"). */
    private fun show() {
        server.json("/Users/$user/Items/s1", """{"Id":"s1","Name":"Show","Type":"Series"}""")
        server.json("/Shows/NextUp", StubJellyfin.items())
        server.json("/Shows/s1/Seasons", StubJellyfin.items(season(1), season(2)))
        server.answer = { request ->
            val season = request.url.queryParameter("SeasonId") ?: request.url.queryParameter("seasonId")
            if (request.url.encodedPath == "/Shows/s1/Episodes" && season != null) StubJellyfin.items(episode(season)) else null
        }
        server.json("/Shows/s1/Episodes", StubJellyfin.items(episode("se1"), episode("se2")))
    }

    private fun season(n: Int) = """{"Id":"se$n","Name":"Season $n","Type":"Season","IndexNumber":$n}"""

    private fun episode(season: String) =
        """{"Id":"$season-e1","Name":"Pilot","Type":"Episode","SeasonId":"$season","SeriesId":"s1",""" +
            """"IndexNumber":1,"ParentIndexNumber":${season.last()}}"""

    private fun movie(userData: String = "{}") =
        server.json("/Users/$user/Items/m1", """{"Id":"m1","Name":"Movie","Type":"Movie","RunTimeTicks":1000,"UserData":$userData}""")

    private fun DetailViewModel.episodes() = state.value.episodes.map { it.id }

    // MARK: - Failures

    @Test
    fun `a title that doesn't load says why, and says so while it is asked for again`() =
        rule.test {
            val item = "/Users/$user/Items/m1"
            val failures =
                listOf(503, 404, 400).map { status ->
                    server.fail(item, status)
                    val state = loaded("m1").state.value
                    assertFalse(state.isLoading)
                    state.failure to state.error?.english()
                }
            assertEquals(
                listOf(
                    ServerFailure.UNREACHABLE to "Couldn't reach your server. Check that it's running, then try again.",
                    ServerFailure.GONE to "Couldn't load this title. It's no longer on your server.",
                    ServerFailure.ERROR to "Couldn't load this title. Your server had a problem. Try again later.",
                ),
                failures,
            )

            server.fail(item, 503)
            val vm = loaded("m1")
            movie()
            val held = server.hold()
            vm.retryContent()
            runCurrent()
            assertTrue("it is trying", vm.state.value.isLoading)
            assertEquals("and still says what is wrong", ServerFailure.UNREACHABLE, vm.state.value.failure)
            server.resume()
            held.release()
            advanceUntilIdle()
            assertEquals(
                "Movie",
                vm.state.value.item
                    ?.name,
            )
        }

    @Test
    fun `Trailer and Shuffle that can't start say so`() =
        rule.test {
            show()
            val vm = loaded("s1")

            suspend fun says(press: suspend () -> Any?): String? {
                vm.consumeError()
                assertNull(press())
                return vm.state.value.error
                    ?.english()
            }
            server.fail("/Users/$user/Items/s1/LocalTrailers")
            server.fail("/Items", 503)
            server.fail("/Users/$user/Items", 503)
            assertEquals("Couldn't play the trailer. Your server had a problem. Try again later.", says(vm::firstLocalTrailerId))
            assertEquals("Couldn't start Shuffle. Check your server and try again.", says(vm::randomEpisode))
        }

    @Test
    fun `seasons that do not load are an error with a retry, not an empty show`() =
        rule.test {
            show()
            server.fail("/Shows/s1/Seasons")
            val vm = loaded("s1")
            assertEquals(
                "Couldn't load the seasons. Your server had a problem. Try again later.",
                vm.state.value.contentError
                    ?.english(),
            )
            assertEquals(emptyList<Any>(), vm.state.value.seasons)

            show()
            vm.retryContent()
            advanceUntilIdle()

            assertNull(vm.state.value.contentError)
            assertEquals(listOf("se1-e1"), vm.episodes())
        }

    @Test
    fun `episodes that do not load are an error, not an empty season`() =
        rule.test {
            show()
            server.answer = { null }
            server.fail("/Shows/s1/Episodes", 403)
            val vm = loaded("s1")

            assertEquals(
                "Couldn't load the episodes. Your account isn't allowed to see it.",
                vm.state.value.contentError
                    ?.english(),
            )
            assertEquals(emptyList<Any>(), vm.state.value.episodes)
            assertFalse(vm.state.value.isLoadingEpisodes)

            server.fail("/Shows/s1/Episodes", 404)
            vm.retryContent()
            advanceUntilIdle()
            assertEquals(
                "Couldn't load the episodes. It's no longer on your server.",
                vm.state.value.contentError
                    ?.english(),
            )
        }

    @Test
    fun `Play on a show with nothing next starts its first episode over`() =
        rule.test {
            show()
            val watched = StubJellyfin.items(episode("se1").replace("\"IndexNumber\"", "\"UserData\":{\"Played\":true},\"IndexNumber\""))
            server.answer = { null }
            server.json("/Shows/s1/Episodes", watched)
            val vm = loaded("s1")
            assertNull("a watched show has no next episode", vm.playTargetId())

            val target = vm.playTarget()
            assertEquals("se1-e1", target?.itemId)
            assertEquals(true, target?.fromBeginning)
        }

    @Test
    fun `Play that finds no episode says so`() =
        rule.test {
            show()
            server.answer = { null }
            server.fail("/Shows/s1/Episodes")
            val vm = loaded("s1")
            assertNull(vm.playTarget())
            assertNotNull(vm.state.value.error)
        }

    @Test
    fun `a failed favorite toggle says so`() =
        rule.test {
            movie()
            server.fail("POST /Users/$user/FavoriteItems/m1", 500)
            val vm = loaded("m1")

            vm.toggleFavorite()
            advanceUntilIdle()

            assertNotNull(vm.state.value.error)
        }

    @Test
    fun `a delete the server refuses keeps the page and says so`() =
        rule.test {
            movie()
            server.fail("DELETE /Items/m1", 403)
            val vm = loaded("m1")
            vm.deleteItem()
            advanceUntilIdle()
            assertFalse(vm.state.value.deleted)
            assertNotNull(vm.state.value.error)

            server.json("DELETE /Items/m1", "")
            vm.deleteItem()
            advanceUntilIdle()
            assertTrue(vm.state.value.deleted)
        }

    @Test
    fun `a server error on first load is not answered with the download's offline page`() =
        rule.test {
            // A 404 is an answer: the server is there. The download must not stand in.
            val vm = loaded("m1", downloads = listOf(download("A")))

            assertNull(vm.state.value.item)
            assertNotNull(vm.state.value.error)
        }

    @Test
    fun `a failed refresh keeps the page without an error`() =
        rule.test {
            movie()
            val vm = loaded("m1", downloads = listOf(download("A")))
            val before = server.requested.size

            server.fail("/Users/$user/Items/m1", 404)
            vm.reload()
            advanceUntilIdle()

            assertEquals("GET /Users/$user/Items/m1", server.requested[before])
            assertEquals(
                "Movie",
                vm.state.value.item
                    ?.name,
            )
            assertNull(vm.state.value.error)
        }

    // MARK: - Offline

    /** No connection at all: what the offline fallback is for. */
    private fun unreachable() =
        JellyfinClient(
            deviceId = "test",
            httpClient = OkHttpClient.Builder().addInterceptor(Interceptor { throw IOException("no route") }).build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = user) }

    @Test
    fun `offline, the page is rebuilt from this server's download only`() =
        rule.test {
            // Another server's download of the same item id is a different title.
            val other = viewModel("m1", downloads = listOf(download("B")), client = unreachable())
            assertNull(other.settled().item)

            val own = viewModel("m1", downloads = listOf(download("A")), client = unreachable())
            assertEquals("Downloaded Movie", own.settled().item?.name)
        }

    /** [unreachable] fails on OkHttp's own threads, so this waits for the result itself. */
    private suspend fun DetailViewModel.settled(): DetailUiState {
        while (state.value.isLoading) kotlinx.coroutines.delay(10)
        return state.value
    }

    @Test
    fun `a proxy's 503 for a stopped server counts as unreachable`() =
        rule.test {
            server.fail("/Users/$user/Items/m1", 503)
            val vm = loaded("m1", downloads = listOf(download("A")))

            assertEquals(
                "Downloaded Movie",
                vm.state.value.item
                    ?.name,
            )
        }

    @Test
    fun `a downloaded show offline plays on from the episode with a saved position and changes season`() =
        rule.test {
            server.fail("/Users/$user/Items/s1", 502)
            val downloads =
                listOf(
                    download("A", "e1", season = 1, episode = 1),
                    download("A", "e2", season = 1, episode = 2, positionTicks = 50),
                    download("A", "e3", season = 2, episode = 1),
                )
            val vm = loaded("s1", downloads)

            assertEquals("e2", vm.playTargetId())
            assertEquals(listOf("e1", "e2"), vm.episodes())
            assertEquals(2, vm.state.value.seasons.size)

            vm.selectSeason(
                vm.state.value.seasons
                    .last()
                    .id,
            )
            assertEquals(listOf("e3"), vm.episodes())
        }

    // MARK: - Seasons

    @Test
    fun `a season picked while the page still loads is not swapped for the default one`() =
        rule.test {
            show()
            val vm = viewModel("s1")
            // Let the item and its seasons in, and hold the Next Up lookup that follows.
            var next = server.hold()
            while (vm.state.value.seasons
                    .isEmpty()
            ) {
                runCurrent()
                val round = next
                next = server.hold()
                round.release()
                runCurrent()
            }
            vm.selectSeason("se2")
            runCurrent()

            server.resume()
            next.release()
            advanceUntilIdle()

            assertEquals("se2", vm.state.value.selectedSeasonId)
            assertEquals(listOf("se2-e1"), vm.episodes())
        }

    @Test
    fun `the last season tapped wins, whichever answers last`() =
        rule.test {
            show()
            val vm = loaded("s1")
            val slow = server.hold()
            vm.selectSeason("se2")
            runCurrent()
            server.resume()
            vm.selectSeason("se1")
            advanceUntilIdle()
            slow.release()
            advanceUntilIdle()

            assertEquals("se1", vm.state.value.selectedSeasonId)
            assertEquals(listOf("se1-e1"), vm.episodes())
        }

    @Test
    fun `coming back to the page refreshes it on the season it was left on`() =
        rule.test {
            show()
            val vm = loaded("s1")
            vm.selectSeason("se2")
            advanceUntilIdle()

            vm.onScreenResumed() // the first resume is the initial load's
            val before = server.asked("GET /Shows/s1/Episodes")
            vm.onScreenResumed()
            advanceUntilIdle()

            assertTrue("the episodes were asked for again", server.asked("GET /Shows/s1/Episodes") > before)
            assertEquals("se2", vm.state.value.selectedSeasonId)
            assertEquals(listOf("se2-e1"), vm.episodes())
        }

    // MARK: - Watched

    @Test
    fun `marking watched shows at once, and goes back when the server refuses`() =
        rule.test {
            movie("""{"Played":false}""")
            server.fail("POST /Users/$user/PlayedItems/m1", 403)
            val vm = loaded("m1")

            vm.toggleWatched()
            assertTrue(vm.state.value.isWatched)
            advanceUntilIdle()
            assertFalse(vm.state.value.isWatched)
            assertEquals(
                "Couldn't mark it as watched. Your account isn't allowed to do that.",
                vm.state.value.error
                    ?.english(),
            )

            server.json("POST /Users/$user/PlayedItems/m1", "{}")
            vm.toggleWatched()
            advanceUntilIdle()
            assertTrue(vm.state.value.isWatched)
        }

    @Test
    fun `marking a season watched is one call, and the page follows the server`() =
        rule.test {
            show()
            server.json("POST /Users/$user/PlayedItems/se1", "{}")
            val vm = loaded("s1")
            server.json("/Users/$user/Items/s1", """{"Id":"s1","Name":"Show","Type":"Series","UserData":{"Played":true}}""")

            vm.setSeasonPlayed("se1", played = true)
            advanceUntilIdle()

            assertEquals(1, server.requested.count { it.startsWith("POST ") })
            assertTrue(vm.state.value.isWatched)
            assertNull(vm.state.value.error)
        }
}

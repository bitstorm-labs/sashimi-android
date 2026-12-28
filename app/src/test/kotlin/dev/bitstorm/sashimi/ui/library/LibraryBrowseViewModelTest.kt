package dev.bitstorm.sashimi.ui.library

import android.app.Application
import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibraryGrouping
import dev.bitstorm.sashimi.core.browse.LibraryKey
import dev.bitstorm.sashimi.core.browse.LibraryLook
import dev.bitstorm.sashimi.core.browse.LibraryLookStore
import dev.bitstorm.sashimi.core.browse.LibraryPictureSize
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.browse.LibrarySortPersistence
import dev.bitstorm.sashimi.core.browse.LibrarySortStore
import dev.bitstorm.sashimi.core.browse.LibraryViewMode
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
import dev.bitstorm.sashimi.english
import dev.bitstorm.sashimi.ui.util.UiText
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import okhttp3.HttpUrl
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

/**
 * Browsing a library: failures shown, the sort kept and applied, a superseded
 * load's pages dropped, and a long-press action (#316) that refreshes its
 * poster and not the library (no spinner, no re-paging, so the scroll stays).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibraryBrowseViewModelTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val itemsPath = "/Users/${StubJellyfin.USER}/Items"
    private val names = List(250) { "film %03d".format(it) }
    private var played = emptySet<String>()
    private val savedSorts = mutableMapOf<String, String>()

    /** Gone from the server since. */
    private var deleted = emptySet<String>()

    /** What each item page was asked for. */
    private val pages = mutableListOf<HttpUrl>()

    /** Whether the server answers a page starting at this index. */
    private var answersPage: (startIndex: Int) -> Boolean = { true }

    /** The films with this rating are the last ten. */
    private var ratedPg = names.takeLast(10).toSet()

    private fun item(name: String) =
        """{"Id":"$name","Name":"$name","SortName":"$name","Type":"Movie","OfficialRating":"${if (name in ratedPg) "PG" else "G"}","UserData":{"Played":${name in played}}}"""

    @Before
    fun setUp() {
        server.answer = { request ->
            val url = request.url
            if (url.encodedPath != itemsPath) {
                // getItem: the single-item refetch. No SortName, as the real call.
                url.pathSegments
                    .last()
                    .takeIf { url.encodedPath.startsWith("$itemsPath/") }
                    ?.takeIf { it !in deleted }
                    ?.let { """{"Id":"$it","Name":"$it","Type":"Movie","UserData":{"Played":${it in played}}}""" }
            } else {
                pages += url
                val start = url.queryParameter("StartIndex")?.toInt() ?: 0
                val left = names.filter { it !in deleted }
                val all = if (url.queryParameter("SortOrder") == "Descending") left.reversed() else left
                val page = all.drop(start).take(url.queryParameter("Limit")?.toInt() ?: 0)
                page
                    .joinToString(prefix = """{"Items":[""", postfix = """],"TotalRecordCount":${left.size}}""") { item(it) }
                    .takeIf { answersPage(start) }
            }
        }
        // 400: a refusal, not retried.
        server.fail(itemsPath)
    }

    private val savedLooks = SavedLooks()

    private fun viewModel(serverId: String = "server") =
        LibraryBrowseViewModel(
            server.client,
            LibraryKey(serverId, "lib1"),
            "movies",
            sortStore =
                LibrarySortStore(
                    object : LibrarySortPersistence {
                        override fun load(key: String): String? = savedSorts[key]

                        override fun save(
                            key: String,
                            value: String,
                        ) {
                            savedSorts[key] = value
                        }
                    },
                ),
            lookStore = LibraryLookStore(savedLooks),
            tvShuffleMode = { TvShuffleMode.entries.first() },
        )

    private fun TestScope.loaded() = viewModel().also { advanceUntilIdle() }

    private fun LibraryBrowseViewModel.ids() = state.value.items.map { it.id }

    @Test
    fun `the same library id on another server has its own sort and layout`() =
        rule.test {
            val rows = LibraryLook(LibraryViewMode.LIST, LibraryPictureSize.LARGE, LibraryGrouping.GENRE)
            loaded().run {
                setSort(LibrarySort.CRITICS_RATING)
                setLook(rows)
            }
            advanceUntilIdle()
            val other = viewModel("other").also { advanceUntilIdle() }.state.value
            assertEquals(LibrarySort.NAME to LibraryLook(), other.sort to other.look)
            val again = loaded().state.value
            assertEquals(LibrarySort.CRITICS_RATING to rows, again.sort to again.look)
        }

    @Test
    fun `a failed load is an error with a retry, and the retry loads the items`() =
        rule.test {
            answersPage = { false }
            val vm = loaded()
            assertEquals(
                "Couldn't load this library. Your server had a problem. Try again later.",
                vm.state.value.error
                    ?.english(),
            )
            assertEquals(emptyList<Any>(), vm.state.value.items)
            assertFalse(vm.state.value.isLoading)

            answersPage = { true }
            vm.retry()
            advanceUntilIdle()

            assertNull(vm.state.value.error)
            assertEquals(names, vm.ids())
        }

    @Test
    fun `another layout keeps the titles, and is there the next time`() =
        rule.test {
            val vm = loaded()
            assertEquals(LibraryLook(), vm.state.value.look)
            val before = pages.size
            val look = LibraryLook(LibraryViewMode.THUMBNAILS, LibraryPictureSize.LARGE)
            vm.setLook(look)
            advanceUntilIdle()
            assertEquals(look, vm.state.value.look)
            assertEquals(names, vm.ids())
            assertEquals("nothing is asked for again", before, pages.size)
            assertEquals(look, loaded().state.value.look)
        }

    @Test
    fun `groups wait for the last page, and an open one holds its own titles`() =
        rule.test {
            answersPage = { start -> start == 0 }
            val vm = loaded()
            vm.setLook(LibraryLook(grouping = LibraryGrouping.PARENTAL_RATING))
            assertTrue(vm.state.value.showsGroups)
            assertEquals(
                "what loaded, once no more is coming",
                listOf("G"),
                vm.state.value.groups
                    .map { it.name },
            )

            answersPage = { true }
            vm.retry()
            assertTrue(vm.state.value.awaitsGroups)
            advanceUntilIdle()
            assertFalse(vm.state.value.awaitsGroups)
            assertEquals(
                listOf("G" to 240, "PG" to 10),
                vm.state.value.groups
                    .map { it.name to it.items.size },
            )
            vm.openGroup("PG")
            assertFalse(vm.state.value.showsGroups)
            assertEquals(
                names.takeLast(10),
                vm.state.value.displayedItems
                    .map { it.id },
            )
            assertTrue("Shuffle stays in the group", vm.shuffleItem {}?.id in ratedPg)
            vm.setSearchText("249")
            assertEquals(
                listOf("film 249"),
                vm.state.value.displayedItems
                    .map { it.id },
            )
            vm.setSearchText("")

            vm.toggleDirection()
            assertTrue("until the first of its titles is there", vm.state.value.awaitsGroups)
            advanceUntilIdle()
            assertEquals(
                "still open",
                names.takeLast(10).reversed(),
                vm.state.value.displayedItems
                    .map { it.id },
            )
        }

    @Test
    fun `leaving a group that was searched goes back to the groups`() =
        rule.test {
            val vm = loaded()
            val byRating = LibraryLook(grouping = LibraryGrouping.PARENTAL_RATING)
            val leave =
                mapOf<String, () -> Unit>(
                    "Back" to { vm.openGroup(null) },
                    "another grouping" to { vm.setLook(byRating.copy(grouping = LibraryGrouping.DECADE)) },
                    "a filter that leaves nothing of it" to {
                        ratedPg = emptySet()
                        vm.setFilter(LibraryFilter.UNWATCHED)
                    },
                )
            for ((how, act) in leave) {
                vm.setLook(byRating)
                vm.openGroup("PG")
                vm.setSearchText("249")
                act()
                advanceUntilIdle()
                assertTrue(how, vm.state.value.showsGroups)
            }
        }

    @Test
    fun `a group closes when its only title turns out to belong to another`() =
        rule.test {
            ratedPg = setOf("film 249")
            val vm = loaded()
            vm.setLook(LibraryLook(grouping = LibraryGrouping.PARENTAL_RATING))
            vm.openGroup("PG")
            // Its own page gives no rating.
            vm.refreshAfterAction(
                vm.state.value.displayedItems
                    .single(),
            )
            advanceUntilIdle()
            assertTrue(vm.state.value.showsGroups)
            assertEquals(
                setOf("G" to 249, "Not rated" to 1),
                vm.state.value.groups
                    .map { it.name to it.items.size }
                    .toSet(),
            )
        }

    @Test
    fun `a search goes over the titles, not the groups`() =
        rule.test {
            val vm = loaded()
            vm.setLook(LibraryLook(grouping = LibraryGrouping.PARENTAL_RATING))
            vm.setSearchText("007")
            assertFalse(vm.state.value.showsGroups)
            assertEquals(
                listOf("film 007"),
                vm.state.value.displayedItems
                    .map { it.id },
            )
        }

    @Test
    fun `an open group that a reload leaves empty closes, and so does one gathered by something else`() =
        rule.test {
            val vm = loaded()
            vm.setLook(LibraryLook(grouping = LibraryGrouping.PARENTAL_RATING))
            vm.openGroup("PG")
            vm.setLook(LibraryLook(LibraryViewMode.LIST, grouping = LibraryGrouping.PARENTAL_RATING))
            assertEquals("another layout leaves it open", "PG", vm.state.value.openGroup)
            ratedPg = emptySet()
            vm.setFilter(LibraryFilter.UNWATCHED)
            advanceUntilIdle()
            assertTrue(vm.state.value.showsGroups)
            assertEquals(
                listOf("G"),
                vm.state.value.groups
                    .map { it.name },
            )

            vm.openGroup("G")
            vm.setLook(LibraryLook(grouping = LibraryGrouping.DECADE))
            assertTrue(vm.state.value.showsGroups)
            vm.openGroup("No year")
            vm.setLook(LibraryLook())
            assertEquals(
                names,
                vm.state.value.displayedItems
                    .map { it.id },
            )
        }

    @Test
    fun `Shuffle and a letter that the server doesn't answer say so`() =
        rule.test {
            val vm = loaded()
            val said = mutableListOf<UiText>()
            answersPage = { false }
            assertNull(vm.shuffleItem(said::add))
            assertEquals(1, said.size)
            assertTrue(said.single().english(), said.single().english().startsWith("Couldn't start Shuffle. "))

            said.clear()
            answersPage = { start -> start == 0 }
            val cutShort = loaded()
            assertNull("found, and not loaded", cutShort.indexForLetter('Z', said::add))
            answersPage = { false }
            assertNull("not found", cutShort.indexForLetter('Z', said::add))
            assertEquals(2, said.size)
            assertTrue("$said", said.all { it.english().startsWith("Couldn't jump to that letter. ") })
        }

    @Test
    fun `paging that fails part way says the library is incomplete`() =
        rule.test {
            answersPage = { start -> start == 0 }
            val vm = loaded()

            assertEquals(names.take(100), vm.ids())
            assertNotNull("the cut-short library says so", vm.state.value.incompleteNotice)
        }

    @Test
    fun `Try Again after paging failed goes on from there`() =
        rule.test {
            answersPage = { start -> start == 0 }
            val vm = loaded()
            pages.clear()
            answersPage = { true }
            vm.retry()
            runCurrent()
            assertEquals("what was loaded stays on screen", names.take(100), vm.ids().take(100))
            advanceUntilIdle()
            assertEquals(names, vm.ids())
            assertEquals("from there, joined to what is shown", listOf("80", "180"), pages.map { it.queryParameter("StartIndex") })
            assertNull(vm.state.value.error)
        }

    @Test
    fun `coming back from a title shows what changed on it, and asks for nothing else`() =
        rule.test {
            val vm = loaded()
            val asked = pages.size
            vm.onOpened(names[3])
            played = setOf(names[3])
            vm.onScreenResumed()
            advanceUntilIdle()
            assertEquals(
                true,
                vm.state.value.items[3]
                    .userData
                    ?.played,
            )
            assertEquals(asked, pages.size)
        }

    @Test
    fun `a title deleted on its page leaves the grid, and later pages don't bring it back`() =
        rule.test {
            var held = server.hold()
            val vm = viewModel()
            runCurrent()
            val first = held
            held = server.hold()
            first.release()
            runCurrent()
            assertEquals(100, vm.state.value.items.size)

            server.resume()
            vm.onOpened(names[3])
            deleted = setOf(names[3])
            server.fail("$itemsPath/${names[3]}", 404)
            vm.onScreenResumed()
            runCurrent()
            assertFalse(names[3] in vm.ids())
            assertEquals(names.size - 1, vm.state.value.totalCount)

            held.release()
            advanceUntilIdle()
            assertEquals("all the others, and no more", names - names[3], vm.ids())
            assertEquals(names.size - 1, vm.state.value.totalCount)
        }

    @Test
    fun `a title deleted before Try Again doesn't cost the one after it`() =
        rule.test {
            answersPage = { start -> start == 0 }
            val vm = loaded()
            vm.onOpened(names[3])
            deleted = setOf(names[3])
            server.fail("$itemsPath/${names[3]}", 404)
            vm.onScreenResumed()
            advanceUntilIdle()

            answersPage = { true }
            vm.retry()
            advanceUntilIdle()
            assertEquals(names - names[3], vm.ids())
        }

    @Test
    fun `marking one item watched updates that card without reloading the library`() =
        rule.test {
            val vm = loaded()
            val pagesBefore = pages.size
            val target = vm.state.value.items[200]

            played = setOf(target.id)
            vm.refreshAfterAction(target)
            assertFalse("the grid must not fall back to the spinner", vm.state.value.isLoading)
            advanceUntilIdle()

            val after = vm.state.value
            assertEquals(true, after.items[200].userData?.played)
            assertEquals(names, vm.ids())
            assertEquals(pagesBefore, pages.size)
            // Kept from the list item: the alphabet index reads it.
            assertEquals(target.sortName, after.items[200].sortName)
        }

    @Test
    fun `a card marked watched while later pages load stays marked`() =
        rule.test {
            var held = server.hold()
            val vm = viewModel()
            runCurrent()
            // The first page in, the next one asked for and held.
            val first = held
            held = server.hold()
            first.release()
            runCurrent()
            assertEquals(100, vm.state.value.items.size)
            assertTrue(held.count > 0)

            server.resume()
            val target = vm.state.value.items[0]
            played = setOf(target.id)
            vm.refreshAfterAction(target)
            runCurrent()
            // Pages of this load were fetched before the change.
            played = emptySet()
            held.release()
            advanceUntilIdle()

            assertEquals(names.size, vm.state.value.items.size)
            assertEquals(
                true,
                vm.state.value.items[0]
                    .userData
                    ?.played,
            )
        }

    @Test
    fun `a new sort reloads from the top, is remembered, and drops the old sort's late pages`() =
        rule.test {
            val old = server.hold()
            val vm = viewModel()
            runCurrent()
            server.resume()

            vm.toggleDirection()
            advanceUntilIdle()
            assertEquals(names.reversed(), vm.ids())

            old.release()
            advanceUntilIdle()
            assertEquals(names.reversed(), vm.ids())
            assertEquals(names.reversed(), loaded().ids())
        }

    @Test
    fun `filters and genres are asked of the server, and picking the same one again is not a reload`() =
        rule.test {
            val vm = loaded()
            vm.setFilter(LibraryFilter.entries.first { it.isPlayed == false })
            advanceUntilIdle()
            assertEquals("false", pages.last().queryParameter("IsPlayed"))
            vm.setGenre("Drama")
            advanceUntilIdle()
            assertEquals("Drama", pages.last().queryParameter("Genres"))

            val asked = pages.size
            vm.setGenre("Drama")
            vm.setSort(LibrarySort.NAME)
            advanceUntilIdle()
            assertEquals(asked, pages.size)
        }

    @Test
    fun `searching the page narrows what is shown and asks nothing`() =
        rule.test {
            val vm = loaded()
            val asked = pages.size
            vm.setSearchText("FILM 24")
            advanceUntilIdle()

            assertEquals(
                names.filter { it.startsWith("film 24") },
                vm.state.value.displayedItems
                    .map { it.id },
            )
            assertEquals(asked, pages.size)
        }
}

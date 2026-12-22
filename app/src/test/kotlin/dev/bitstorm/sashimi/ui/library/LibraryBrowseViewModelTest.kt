package dev.bitstorm.sashimi.ui.library

import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.browse.LibraryFilter
import dev.bitstorm.sashimi.core.browse.LibrarySort
import dev.bitstorm.sashimi.core.browse.LibrarySortPersistence
import dev.bitstorm.sashimi.core.browse.LibrarySortStore
import dev.bitstorm.sashimi.core.shuffle.TvShuffleMode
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

/**
 * Browsing a library: failures shown, the sort kept and applied, a superseded
 * load's pages dropped, and a long-press action (#316) that refreshes its
 * poster and not the library (no spinner, no re-paging, so the scroll stays).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryBrowseViewModelTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val itemsPath = "/Users/${StubJellyfin.USER}/Items"
    private val names = List(250) { "film %03d".format(it) }
    private var played = emptySet<String>()
    private val savedSorts = mutableMapOf<String, String>()

    /** What each item page was asked for. */
    private val pages = mutableListOf<HttpUrl>()

    /** Whether the server answers a page starting at this index. */
    private var answersPage: (startIndex: Int) -> Boolean = { true }

    private fun item(name: String) =
        """{"Id":"$name","Name":"$name","SortName":"$name","Type":"Movie","UserData":{"Played":${name in played}}}"""

    @Before
    fun setUp() {
        server.answer = { request ->
            val url = request.url
            if (url.encodedPath != itemsPath) {
                // getItem: the single-item refetch. No SortName, as the real call.
                url.pathSegments
                    .last()
                    .takeIf { url.encodedPath.startsWith("$itemsPath/") }
                    ?.let { """{"Id":"$it","Name":"$it","Type":"Movie","UserData":{"Played":${it in played}}}""" }
            } else {
                pages += url
                val start = url.queryParameter("StartIndex")!!.toInt()
                val all = if (url.queryParameter("SortOrder") == "Descending") names.reversed() else names
                val page = all.drop(start).take(url.queryParameter("Limit")!!.toInt())
                page
                    .joinToString(prefix = """{"Items":[""", postfix = """],"TotalRecordCount":${names.size}}""") { item(it) }
                    .takeIf { answersPage(start) }
            }
        }
        // 400: a refusal, not retried.
        server.fail(itemsPath)
    }

    private fun viewModel() =
        LibraryBrowseViewModel(
            server.client,
            "lib1",
            "movies",
            sortStore =
                LibrarySortStore(
                    object : LibrarySortPersistence {
                        override fun load(libraryId: String): String? = savedSorts[libraryId]

                        override fun save(
                            libraryId: String,
                            value: String,
                        ) {
                            savedSorts[libraryId] = value
                        }
                    },
                ),
            tvShuffleMode = { TvShuffleMode.entries.first() },
        )

    private fun TestScope.loaded() = viewModel().also { advanceUntilIdle() }

    private fun LibraryBrowseViewModel.ids() = state.value.items.map { it.id }

    @Test
    fun `a failed load is an error with a retry, and the retry loads the items`() =
        rule.test {
            answersPage = { false }
            val vm = loaded()
            assertNotNull("the failure is shown", vm.state.value.error)
            assertEquals(emptyList<Any>(), vm.state.value.items)
            assertFalse(vm.state.value.isLoading)

            answersPage = { true }
            vm.retry()
            advanceUntilIdle()

            assertNull(vm.state.value.error)
            assertEquals(names, vm.ids())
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

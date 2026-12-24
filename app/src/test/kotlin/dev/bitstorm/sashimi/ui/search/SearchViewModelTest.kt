package dev.bitstorm.sashimi.ui.search

import dev.bitstorm.sashimi.StubJellyfin
import dev.bitstorm.sashimi.ViewModelRule
import dev.bitstorm.sashimi.core.search.RecentSearchPersistence
import dev.bitstorm.sashimi.core.search.RecentSearchStore
import dev.bitstorm.sashimi.core.search.ServerSearch
import dev.bitstorm.sashimi.core.seerr.SeerrSearch
import dev.bitstorm.sashimi.signedOutSeerr
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Search: error or empty, one search per pause in typing, the answer for the text in the box, and the history. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    @get:Rule val rule = ViewModelRule()

    private val server get() = rule.server
    private val itemsPath = "/Users/${StubJellyfin.USER}/Items"
    private val searches = "GET $itemsPath"

    private fun viewModel() =
        SearchViewModel(
            ServerSearch(server.client),
            RecentSearchStore(
                object : RecentSearchPersistence {
                    override fun load(): List<String> = emptyList()

                    override fun save(searches: List<String>) = Unit
                },
            ),
            SeerrSearch(signedOutSeerr()),
        )

    private fun finds(vararg ids: String) =
        server.json(itemsPath, StubJellyfin.items(*ids.map { """{"Id":"$it","Name":"$it","Type":"Movie"}""" }.toTypedArray()))

    private fun SearchViewModel.found() = state.value.titles.map { it.primary.item.id }

    @Test
    fun `a search the server does not answer is an error, and one that finds nothing is not`() =
        rule.test {
            val vm = viewModel()
            server.fail(itemsPath, 503)
            vm.onSearchTextChange("alien")
            advanceUntilIdle()
            assertNotNull(vm.state.value.error)
            assertFalse(vm.state.value.isSearching)

            finds()
            vm.retry()
            advanceUntilIdle()

            assertNull(vm.state.value.error)
            assertEquals(emptyList<String>(), vm.found())
            assertFalse(vm.state.value.isSearching)
        }

    @Test
    fun `a failed search does not leave the last query's results under the new text`() =
        rule.test {
            val vm = viewModel()
            finds("alien")
            vm.onSearchTextChange("alien")
            advanceUntilIdle()
            assertEquals(listOf("alien"), vm.found())

            server.fail(itemsPath)
            vm.onSearchTextChange("heat")
            advanceUntilIdle()

            assertEquals(emptyList<String>(), vm.found())
            assertNotNull(vm.state.value.error)
        }

    @Test
    fun `typing a word searches once, when the typing pauses`() =
        rule.test {
            val vm = viewModel()
            finds("alien")
            for (text in listOf("a", "al", "ali", "alie", "alien")) {
                vm.onSearchTextChange(text)
                advanceTimeBy(200)
            }
            assertEquals(0, server.asked(searches))

            advanceTimeBy(101)
            runCurrent()

            assertEquals(1, server.asked(searches))
            assertEquals(listOf("alien"), vm.found())
        }

    @Test
    fun `a search that hasn't been answered yet is pending from the first key`() =
        rule.test {
            val vm = viewModel()
            assertFalse(vm.state.value.isPending)
            finds()
            vm.onSearchTextChange("a")
            assertTrue("before the search has even started", vm.state.value.isPending)
            advanceUntilIdle()
            assertFalse(vm.state.value.isPending)
            vm.onSearchTextChange("al")
            assertTrue(vm.state.value.isPending)
            advanceUntilIdle()
            vm.onSearchTextChange("")
            assertFalse(vm.state.value.isPending)
        }

    @Test
    fun `an answer for text since replaced is dropped`() =
        rule.test {
            val vm = viewModel()
            val slow = server.hold()
            vm.onSearchTextChange("alien")
            advanceTimeBy(301)
            assertEquals(1, slow.count)
            server.resume()
            vm.onSearchTextChange("heat")
            finds("alien")
            slow.release()
            runCurrent()
            assertEquals(emptyList<String>(), vm.found())

            finds("heat")
            advanceUntilIdle()
            assertEquals(listOf("heat"), vm.found())
        }

    @Test
    fun `clearing the box clears the results without asking the server`() =
        rule.test {
            val vm = viewModel()
            finds("alien")
            vm.onSearchTextChange("alien")
            advanceUntilIdle()

            vm.onSearchTextChange("")
            advanceUntilIdle()

            assertEquals(emptyList<String>(), vm.found())
            assertEquals(1, server.asked(searches))
        }

    @Test
    fun `the history keeps a query that found something and was left standing`() =
        rule.test {
            val vm = viewModel()
            finds("alien")
            vm.onSearchTextChange("ali")
            advanceTimeBy(1_000)
            vm.onSearchTextChange("alien")
            advanceUntilIdle()
            assertEquals(listOf("alien"), vm.recentSearches.value)

            finds()
            vm.onSearchTextChange("zzz")
            advanceUntilIdle()
            assertEquals(listOf("alien"), vm.recentSearches.value)

            vm.clearRecentSearches()
            assertTrue(vm.recentSearches.value.isEmpty())
        }
}

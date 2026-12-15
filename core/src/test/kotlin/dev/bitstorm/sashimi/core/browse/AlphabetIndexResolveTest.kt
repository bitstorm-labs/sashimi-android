package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.lists.StubServer
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlphabetIndexResolveTest {
    private val user = "u1"
    private val stub = StubServer()
    private val itemsPath = "GET /Users/$user/Items"

    private fun client() =
        JellyfinClient(
            deviceId = "test",
            httpClient = OkHttpClient.Builder().addInterceptor(stub).build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = user) }

    private fun countAnswer(count: Int) {
        stub.routes[itemsPath] = 200 to """{"Items":[],"TotalRecordCount":$count}"""
    }

    private fun lastQuery(): HttpUrl = "http://stub.local${stub.calls(itemsPath).last().call.removePrefix("GET ")}".toHttpUrl()

    private suspend fun resolve(
        letter: Char,
        direction: SortDirection = SortDirection.ASCENDING,
        filter: LibraryFilter = LibraryFilter.ALL,
        genre: String? = null,
        total: Int = 300,
    ) = AlphabetIndex.resolve(
        client = client(),
        letter = letter,
        query =
            LibraryQuery(
                parentId = "lib1",
                includeTypes = listOf(ItemType.MOVIE),
                sort = LibrarySort.NAME,
                direction = direction,
                filter = filter,
                genre = genre,
            ),
        totalCount = total,
    )

    @Test
    fun `a letter resolves to the count of items before it, asked with Limit 0`() =
        runTest {
            countAnswer(120)

            assertEquals(120, resolve('M'))

            val q = lastQuery()
            assertEquals("m", q.queryParameter("NameLessThan"))
            assertEquals("0", q.queryParameter("Limit"))
            assertEquals("SortName", q.queryParameter("SortBy"))
            assertEquals("lib1", q.queryParameter("ParentId"))
            assertEquals("Movie", q.queryParameter("IncludeItemTypes"))
            assertEquals("true", q.queryParameter("Recursive"))
        }

    @Test
    fun `hash ascending is the top and needs no request`() =
        runTest {
            assertEquals(0, resolve('#'))
            assertTrue(stub.calls(itemsPath).isEmpty())
        }

    @Test
    fun `descending counts from the bottom using the next letter`() =
        runTest {
            countAnswer(130)

            assertEquals(170, resolve('M', SortDirection.DESCENDING))
            assertEquals("n", lastQuery().queryParameter("NameLessThan"))
        }

    @Test
    fun `hash descending lands after every lettered item`() =
        runTest {
            countAnswer(12)

            assertEquals(288, resolve('#', SortDirection.DESCENDING))
            assertEquals("a", lastQuery().queryParameter("NameLessThan"))
        }

    @Test
    fun `a letter with no items lands on the next one`() =
        runTest {
            // No Q titles: the count before "q" equals the count before "r",
            // so both resolve to the first R.
            countAnswer(200)
            assertEquals(200, resolve('Q'))
        }

    @Test
    fun `a letter after the last item lands on the last item`() =
        runTest {
            countAnswer(300)
            assertEquals(299, resolve('X'))
        }

    @Test
    fun `the watched filter is passed through`() =
        runTest {
            countAnswer(10)
            resolve('M', filter = LibraryFilter.UNWATCHED)
            val q = lastQuery()
            assertEquals("false", q.queryParameter("IsPlayed"))
            assertNull(q.queryParameter("IsFavorite"))
        }

    @Test
    fun `the favorites filter is passed through`() =
        runTest {
            countAnswer(10)
            resolve('M', filter = LibraryFilter.FAVORITES)
            val q = lastQuery()
            assertEquals("true", q.queryParameter("IsFavorite"))
            assertNull(q.queryParameter("IsPlayed"))
        }

    @Test
    fun `the genre filter is passed through`() =
        runTest {
            countAnswer(10)
            resolve('M', genre = "Science Fiction")
            assertEquals("Science Fiction", lastQuery().queryParameter("Genres"))
        }

    @Test
    fun `no genre is sent when the grid has none`() =
        runTest {
            countAnswer(10)
            resolve('M')
            assertNull(lastQuery().queryParameter("Genres"))
        }

    @Test
    fun `no name filter is sent by an ordinary page load`() =
        runTest {
            countAnswer(0)
            client().getItems(parentId = "lib1")
            assertNull(lastQuery().queryParameter("NameLessThan"))
            assertTrue("SortName" in lastQuery().queryParameter("Fields").orEmpty())
        }
}

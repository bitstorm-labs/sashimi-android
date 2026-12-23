package dev.bitstorm.sashimi.core.browse

import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

/** Answers every request with [handler] and records the URLs asked for. */
private class FakeServer(
    val handler: (HttpUrl) -> String,
) : Interceptor {
    val requested: MutableList<HttpUrl> = Collections.synchronizedList(mutableListOf())

    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        requested += url
        return Response
            .Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("stub")
            .body(handler(url).toResponseBody("application/json".toMediaType()))
            .build()
    }
}

private fun itemsJson(
    ids: List<String>,
    total: Int = ids.size,
): String =
    ids.joinToString(prefix = """{"Items":[""", postfix = """],"TotalRecordCount":$total}""") {
        """{"Id":"$it","Name":"$it","Type":"Movie"}"""
    }

class LibraryItemPagerTest {
    private val user = "u1"
    private val library = (0 until 250).map { "i%03d".format(it) }

    private fun client(server: FakeServer) =
        JellyfinClient(
            deviceId = "test",
            httpClient = OkHttpClient.Builder().addInterceptor(server).build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = user) }

    /** Like Jellyfin: SortBy=Random is a fresh ORDER BY RANDOM() on every call, StartIndex or not. */
    private fun reshufflingServer(): FakeServer {
        var draw = 0L
        return FakeServer { url ->
            val ids = url.queryParameter("Ids")
            when {
                ids != null -> itemsJson(ids.split(",").sorted()) // server re-sorts by name
                url.queryParameter("SortBy") == "Random" -> {
                    val order = library.shuffled(java.util.Random(++draw))
                    val start = url.queryParameter("StartIndex")?.toInt() ?: 0
                    val limit = url.queryParameter("Limit")?.toInt() ?: order.size
                    itemsJson(order.drop(start).take(limit), order.size)
                }
                else -> {
                    val start = url.queryParameter("StartIndex")!!.toInt()
                    val limit = url.queryParameter("Limit")!!.toInt()
                    itemsJson(library.drop(start).take(limit), library.size)
                }
            }
        }
    }

    private fun query(
        sort: LibrarySort,
        direction: SortDirection = SortDirection.ASCENDING,
        filter: LibraryFilter = LibraryFilter.ALL,
        genre: String? = null,
    ) = LibraryQuery(
        parentId = "lib",
        includeTypes = listOf(ItemType.MOVIE),
        sort = sort,
        direction = direction,
        filter = filter,
        genre = genre,
    )

    @Test
    fun `Random draws the order once and pages through it without repeats or gaps`() =
        runTest {
            val server = reshufflingServer()
            val pages = LibraryItemPager(client(server), pageSize = 100).load(query(LibrarySort.RANDOM)).toList()

            val final = pages.last().items.map { it.id }
            val firstDraw = library.shuffled(java.util.Random(1))
            assertEquals("every item exactly once, in the first draw's order", firstDraw, final)
            assertEquals(250, pages.last().totalCount)
            assertEquals(1, server.requested.count { it.queryParameter("SortBy") == "Random" })
            assertTrue("the first page shows before the rest load", pages.first().items.size <= 100)
            assertEquals(firstDraw.take(100), pages.first().items.map { it.id })
        }

    @Test
    fun `Random applies the filter and genre to the draw`() =
        runTest {
            val server = reshufflingServer()
            LibraryItemPager(client(server), pageSize = 100)
                .load(query(LibrarySort.RANDOM, filter = LibraryFilter.UNWATCHED, genre = "Science Fiction"))
                .toList()

            val draw = server.requested.single { it.queryParameter("SortBy") == "Random" }
            assertEquals("false", draw.queryParameter("IsPlayed"))
            assertEquals("Science Fiction", draw.queryParameter("Genres"))
            assertEquals("lib", draw.queryParameter("ParentId"))
            assertEquals("Movie", draw.queryParameter("IncludeItemTypes"))
        }

    @Test
    fun `Random over an empty library emits one empty page`() =
        runTest {
            val server = FakeServer { itemsJson(emptyList()) }
            val pages = LibraryItemPager(client(server), pageSize = 100).load(query(LibrarySort.RANDOM)).toList()
            assertEquals(listOf(LibraryPage(emptyList(), 0)), pages)
        }

    @Test
    fun `other sorts page by StartIndex with the sort, direction and genre`() =
        runTest {
            val server = reshufflingServer()
            val pages =
                LibraryItemPager(client(server), pageSize = 100)
                    .load(query(LibrarySort.CRITICS_RATING, SortDirection.DESCENDING, genre = "Drama"))
                    .toList()

            assertEquals(library, pages.last().items.map { it.id })
            // Each starts 20 before the last one ended.
            assertEquals(listOf("0", "80", "180"), server.requested.map { it.queryParameter("StartIndex") })
            server.requested.forEach {
                assertEquals("CriticRating", it.queryParameter("SortBy"))
                assertEquals("Descending", it.queryParameter("SortOrder"))
                assertEquals("Drama", it.queryParameter("Genres"))
            }
        }

    @Test
    fun `a title added mid-load never appears twice`() =
        runTest {
            var lib = library
            val server =
                FakeServer { url ->
                    val start = url.queryParameter("StartIndex")!!.toInt()
                    val limit = url.queryParameter("Limit")!!.toInt()
                    val page = itemsJson(lib.drop(start).take(limit), lib.size)
                    // A scan adds a title at the front after the first page went out.
                    if (start == 0) lib = listOf("a-new") + library
                    page
                }
            val final = LibraryItemPager(client(server), pageSize = 100).load(query(LibrarySort.NAME)).toList().last()
            val ids = final.items.map { it.id }
            assertEquals("unique ids, or the grid's keys collide", ids.distinct(), ids)
            assertTrue(ids.containsAll(library))
        }

    /** Titles leave the list, marked or deleted: [marked] of them once the first page is out. */
    private fun shrinkingServer(marked: List<String>): FakeServer {
        var unwatched = library
        return FakeServer { url ->
            val start = url.queryParameter("StartIndex")!!.toInt()
            val limit = url.queryParameter("Limit")!!.toInt()
            val page = itemsJson(unwatched.drop(start).take(limit), unwatched.size)
            unwatched = unwatched - marked.toSet()
            page
        }
    }

    @Test
    fun `titles marked while a filtered library loads don't make the next page skip any`() =
        runTest {
            val marked = library.take(10)
            val pages =
                LibraryItemPager(client(shrinkingServer(marked)), pageSize = 100)
                    .load(query(LibrarySort.NAME, filter = LibraryFilter.UNWATCHED))
                    .toList()
            val ids = pages.last().items.map { it.id }
            assertEquals("every title, once", library, ids)
        }

    @Test
    fun `a total higher than what the server returns doesn't keep it asking`() =
        runTest {
            var asked = 0
            val server =
                FakeServer { url ->
                    check(++asked <= 10) { "still asking" }
                    val start = url.queryParameter("StartIndex")!!.toInt()
                    itemsJson(library.drop(start).take(url.queryParameter("Limit")!!.toInt()), library.size + 1)
                }
            for (filter in listOf(LibraryFilter.UNWATCHED, LibraryFilter.ALL)) {
                asked = 0
                val pages = LibraryItemPager(client(server), pageSize = 100).load(query(LibrarySort.NAME, filter = filter)).toList()
                assertEquals(library, pages.last().items.map { it.id })
            }
        }

    @Test
    fun `a title deleted while the whole library loads doesn't make the next page skip one`() =
        runTest {
            val pages = LibraryItemPager(client(shrinkingServer(library.take(1))), pageSize = 100).load(query(LibrarySort.NAME)).toList()
            assertEquals(library, pages.last().items.map { it.id })
        }

    @Test
    fun `a filtered library that changed too much to join is read again from the top`() =
        runTest {
            val marked = library.take(80)
            val pages =
                LibraryItemPager(client(shrinkingServer(marked)), pageSize = 100)
                    .load(query(LibrarySort.NAME, filter = LibraryFilter.UNWATCHED))
                    .toList()
            val ids = pages.last().items.map { it.id }
            assertEquals(ids.distinct(), ids)
            assertTrue("nothing left unwatched is missing", ids.containsAll(library - marked.toSet()))
            assertTrue("the grid never shrinks to a first page on the way", pages.all { it.items.size >= 100 })
        }

    @Test
    fun `no genre means no Genres param`() =
        runTest {
            val server = reshufflingServer()
            LibraryItemPager(client(server), pageSize = 100).load(query(LibrarySort.NAME)).toList()
            server.requested.forEach { assertNull(it.queryParameter("Genres")) }
        }

    @Test
    fun `genres for a library come from the Genres endpoint`() =
        runTest {
            val server =
                FakeServer { url ->
                    if (url.encodedPath == "/Genres") itemsJson(listOf("Action", "Drama")) else itemsJson(emptyList())
                }
            val genres = client(server).getGenres(parentId = "lib", includeTypes = listOf(ItemType.MOVIE))

            assertEquals(listOf("Action", "Drama"), genres)
            val url = server.requested.single()
            assertEquals("lib", url.queryParameter("ParentId"))
            assertEquals(user, url.queryParameter("UserId"))
            assertEquals("Movie", url.queryParameter("IncludeItemTypes"))
        }

    @Test
    fun `a reach past the loaded pages stretches the next request to cover it`() =
        runTest {
            val server = reshufflingServer()
            var reach = 0
            val pages =
                LibraryItemPager(client(server), pageSize = 100)
                    .load(query(LibrarySort.NAME)) { reach }
                    .toList()
            // Without a reach: 100 new ones a page and the overlap, every item once, in order.
            assertEquals(library, pages.last().items.map { it.id })
            assertEquals(listOf("100", "120", "120"), server.requested.map { it.queryParameter("Limit") })

            val jumped = reshufflingServer()
            val emitted =
                LibraryItemPager(client(jumped), pageSize = 100)
                    .load(query(LibrarySort.NAME)) { reach }
                    .toList { if (it.items.size == 100) reach = 180 }
            // The second request covers item 180 plus a page; nothing repeated or skipped.
            assertEquals(listOf(0, 80), jumped.requested.map { it.queryParameter("StartIndex")!!.toInt() })
            assertEquals(listOf(100, 200), jumped.requested.map { it.queryParameter("Limit")!!.toInt() })
            assertEquals(library, emitted.last().items.map { it.id })
        }

    @Test
    fun `page limit is a page, or the gap to the reach plus a page`() {
        assertEquals(100, LibraryItemPager.pageLimit(loaded = 300, reach = 120, pageSize = 100))
        assertEquals(100, LibraryItemPager.pageLimit(loaded = 300, reach = 0, pageSize = 100))
        assertEquals(1300, LibraryItemPager.pageLimit(loaded = 300, reach = 1500, pageSize = 100))
        assertEquals(100, LibraryItemPager.pageLimit(loaded = 300, reach = 300, pageSize = 100))
    }
}

private suspend fun <T> kotlinx.coroutines.flow.Flow<T>.toList(onEach: (T) -> Unit): List<T> {
    val out = mutableListOf<T>()
    collect {
        out += it
        onEach(it)
    }
    return out
}

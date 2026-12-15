package dev.bitstorm.sashimi.core.detail

import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** The "More Like This" row (#253), driven through the real JellyfinClient request path. */
class SimilarTitlesTest {
    private val requests = mutableListOf<HttpUrl>()

    private fun client(respond: (HttpUrl) -> Pair<Int, String>): JellyfinClient {
        val http =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    val url = chain.request().url
                    synchronized(requests) { requests += url }
                    val (code, body) = respond(url)
                    Response
                        .Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(code)
                        .message("x")
                        .body(body.toResponseBody("application/json".toMediaType()))
                        .build()
                }.build()
        return JellyfinClient("dev", httpClient = http).also { it.configure("https://a.example", "tok", "user") }
    }

    private fun body(vararg items: Pair<String, String>) =
        """{"Items":[${items.joinToString(",") { (id, type) ->
            """{"Id":"$id","Name":"$id","Type":"$type","ImageTags":{"Primary":"t-$id"}}"""
        }}],"TotalRecordCount":${items.size}}"""

    private val movie = BaseItemDto(id = "m0", name = "Movie", type = ItemType.MOVIE)
    private val series = BaseItemDto(id = "s0", name = "Show", type = ItemType.SERIES)

    @Test
    fun `client asks the similar endpoint for this user with a limit and poster fields`() =
        runBlocking {
            val c = client { 200 to body("m1" to "Movie", "m2" to "Movie") }
            val items = c.getSimilarItems("m0", limit = 12)

            assertEquals(listOf("m1", "m2"), items.map { it.id })
            assertEquals("t-m1", items.first().imageTags?.get("Primary"))
            val url = requests.single()
            assertEquals("/Items/m0/Similar", url.encodedPath)
            assertEquals("user", url.queryParameter("userId"))
            assertEquals("12", url.queryParameter("limit"))
            val fields = url.queryParameter("fields").orEmpty().split(",")
            assertTrue(fields.containsAll(listOf("PrimaryImageAspectRatio", "CommunityRating", "MediaStreams")))
        }

    @Test
    fun `movie and series pages load their similar titles`() =
        runBlocking {
            val c = client { 200 to body("x1" to "Movie", "x2" to "Series") }
            assertEquals(listOf("x1", "x2"), SimilarTitles.load(c, movie).map { it.id })
            assertEquals(listOf("x1", "x2"), SimilarTitles.load(c, series).map { it.id })
            assertEquals(listOf("/Items/m0/Similar", "/Items/s0/Similar"), requests.map { it.encodedPath })
        }

    @Test
    fun `episode and season pages have no row and make no request`() =
        runBlocking {
            val c = client { 200 to body("x1" to "Movie") }
            val episode = BaseItemDto(id = "e1", name = "Ep", type = ItemType.EPISODE, seriesId = "s0")
            val season = BaseItemDto(id = "se1", name = "Season 1", type = ItemType.SEASON, seriesId = "s0")
            assertTrue(SimilarTitles.load(c, episode).isEmpty())
            assertTrue(SimilarTitles.load(c, season).isEmpty())
            assertTrue(requests.isEmpty())
        }

    @Test
    fun `empty response hides the row`() =
        runBlocking {
            val c = client { 200 to """{"Items":[],"TotalRecordCount":0}""" }
            assertTrue(SimilarTitles.load(c, movie).isEmpty())
        }

    @Test
    fun `server error hides the row instead of failing the page`() =
        runBlocking {
            val c = client { 500 to "boom" }
            assertTrue(SimilarTitles.load(c, movie).isEmpty())
        }

    @Test
    fun `network failure hides the row`() =
        runBlocking {
            val http =
                OkHttpClient.Builder().addInterceptor { throw IOException("offline") }.build()
            val c = JellyfinClient("dev", httpClient = http).also { it.configure("https://a.example", "tok", "user") }
            assertTrue(SimilarTitles.load(c, movie).isEmpty())
        }

    @Test
    fun `only openable movies and series are kept, never the title itself`() =
        runBlocking {
            val c =
                client {
                    200 to body("m0" to "Movie", "t1" to "Trailer", "m1" to "Movie", "b1" to "BoxSet", "s1" to "Series")
                }
            assertEquals(listOf("m1", "s1"), SimilarTitles.load(c, movie).map { it.id })
        }
}

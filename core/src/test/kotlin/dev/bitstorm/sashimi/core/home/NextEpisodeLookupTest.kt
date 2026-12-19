package dev.bitstorm.sashimi.core.home

import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Collections

class NextEpisodeLookupTest {
    private val requested: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val routes = mutableMapOf<String, String>()

    private val client =
        JellyfinClient(
            deviceId = "test",
            httpClient =
                OkHttpClient
                    .Builder()
                    .addInterceptor(
                        Interceptor { chain ->
                            val url = chain.request().url
                            requested += url.encodedPath + (url.queryParameter("SeasonId")?.let { "?season=$it" } ?: "")
                            val body = routes[url.encodedPath]
                            Response
                                .Builder()
                                .request(chain.request())
                                .protocol(Protocol.HTTP_1_1)
                                .code(if (body == null) 404 else 200)
                                .message("stub")
                                .body((body ?: "").toResponseBody("application/json".toMediaType()))
                                .build()
                        },
                    ).build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = "u1") }

    private fun episode(
        id: String,
        season: Int,
        played: Boolean,
    ) = """{"Id":"$id","Name":"$id","Type":"Episode","SeriesId":"show","ParentIndexNumber":$season,"UserData":{"Played":$played}}"""

    private fun items(vararg json: String) =
        json.joinToString(prefix = """{"Items":[""", postfix = """],"TotalRecordCount":${json.size}}""")

    @Test
    fun `the server's Next Up for this series is asked for directly`() =
        runTest {
            routes["/Shows/NextUp"] = items(episode("s2e3", 2, false))
            assertEquals("s2e3", NextEpisodeLookup.find(client, "show")?.id)
            assertEquals(listOf("/Shows/NextUp"), requested)
        }

    @Test
    fun `on a miss one episode list replaces a request per season, specials last`() =
        runTest {
            routes["/Shows/NextUp"] = items()
            routes["/Shows/show/Episodes"] =
                items(
                    episode("sp1", 0, false),
                    episode("s1e1", 1, true),
                    episode("s1e2", 1, false),
                    episode("s2e1", 2, false),
                )
            assertEquals("s1e2", NextEpisodeLookup.find(client, "show")?.id)
            assertEquals(listOf("/Shows/NextUp", "/Shows/show/Episodes"), requested)
        }

    @Test
    fun `a fully watched show falls back to an unwatched special, else nothing`() =
        runTest {
            routes["/Shows/NextUp"] = items()
            routes["/Shows/show/Episodes"] = items(episode("sp1", 0, false), episode("s1e1", 1, true))
            assertEquals("sp1", NextEpisodeLookup.find(client, "show")?.id)
            routes["/Shows/show/Episodes"] = items(episode("sp1", 0, true), episode("s1e1", 1, true))
            assertNull(NextEpisodeLookup.find(client, "show"))
        }
}

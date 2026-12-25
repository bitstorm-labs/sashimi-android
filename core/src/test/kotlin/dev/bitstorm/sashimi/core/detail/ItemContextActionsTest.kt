package dev.bitstorm.sashimi.core.detail

import dev.bitstorm.sashimi.core.detail.ItemContextAction.ADD_FAVORITE
import dev.bitstorm.sashimi.core.detail.ItemContextAction.DOWNLOAD
import dev.bitstorm.sashimi.core.detail.ItemContextAction.EDIT_ARTWORK
import dev.bitstorm.sashimi.core.detail.ItemContextAction.EDIT_METADATA
import dev.bitstorm.sashimi.core.detail.ItemContextAction.MARK_UNWATCHED
import dev.bitstorm.sashimi.core.detail.ItemContextAction.MARK_WATCHED
import dev.bitstorm.sashimi.core.detail.ItemContextAction.PLAY
import dev.bitstorm.sashimi.core.detail.ItemContextAction.REFRESH_METADATA
import dev.bitstorm.sashimi.core.detail.ItemContextAction.REMOVE_FAVORITE
import dev.bitstorm.sashimi.core.detail.ItemContextAction.RESET_PROGRESS
import dev.bitstorm.sashimi.core.model.BaseItemDto
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.model.UserItemDataDto
import dev.bitstorm.sashimi.core.network.JellyfinClient
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.util.Collections

/** Answers "METHOD /path" from a table (unlisted = 404) and records each call, its query and body. */
private class RecordingServer : Interceptor {
    val routes = mutableMapOf<String, Pair<Int, String>>()
    val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val queries = mutableMapOf<String, Map<String, String?>>()
    val bodies = mutableMapOf<String, String>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val key = "${request.method} ${request.url.encodedPath}"
        calls += key
        queries[key] = request.url.queryParameterNames.associateWith { request.url.queryParameter(it) }
        request.body?.let { body -> bodies[key] = Buffer().also(body::writeTo).readUtf8() }
        val (status, body) = routes[key] ?: (404 to "")
        return Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("stub")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }
}

private fun item(
    type: ItemType,
    id: String = "i1",
    positionTicks: Long = 0,
    played: Boolean = false,
    favorite: Boolean = false,
    seriesId: String? = null,
) = BaseItemDto(
    id = id,
    name = id,
    type = type,
    seriesId = seriesId,
    userData = UserItemDataDto(playbackPositionTicks = positionTicks, played = played, isFavorite = favorite),
)

private fun episodesJson(vararg eps: Triple<String, Int, Boolean>): String =
    eps.joinToString(prefix = """{"Items":[""", postfix = """],"TotalRecordCount":${eps.size}}""") { (id, season, played) ->
        """{"Id":"$id","Name":"$id","Type":"Episode","SeriesId":"s1","ParentIndexNumber":$season,""" +
            """"UserData":{"PlaybackPositionTicks":0,"Played":$played}}"""
    }

class ItemContextActionsTest {
    private val user = "u1"
    private val server = RecordingServer()

    private fun client() =
        JellyfinClient(
            deviceId = "test",
            httpClient = OkHttpClient.Builder().addInterceptor(server).build(),
        ).also { it.configure(serverUrl = "http://stub.local", accessToken = "token", userId = user) }

    // MARK: - Which entries, in which order

    @Test
    fun `a resumed movie offers play, watched, reset, favorite and download, in groups`() {
        val actions =
            ItemContextActions.available(
                item(ItemType.MOVIE, positionTicks = 9_000),
                online = true,
                isAdmin = false,
                hasDownload = false,
            )

        assertEquals(listOf(PLAY, MARK_WATCHED, RESET_PROGRESS, ADD_FAVORITE, DOWNLOAD), actions)
    }

    @Test
    fun `reset progress only shows when there is a resume position`() {
        val actions = ItemContextActions.available(item(ItemType.MOVIE), online = true, isAdmin = false, hasDownload = false)

        assertFalse(RESET_PROGRESS in actions)
    }

    @Test
    fun `watched and favorite flip with the item's state`() {
        val actions =
            ItemContextActions.available(
                item(ItemType.EPISODE, played = true, favorite = true, seriesId = "s1"),
                online = true,
                isAdmin = false,
                hasDownload = false,
            )

        assertTrue(MARK_UNWATCHED in actions && REMOVE_FAVORITE in actions)
        assertFalse(MARK_WATCHED in actions || ADD_FAVORITE in actions)
    }

    @Test
    fun `admins get refresh metadata, last`() {
        val actions = ItemContextActions.available(item(ItemType.SERIES), online = true, isAdmin = true, hasDownload = false)

        assertEquals(REFRESH_METADATA, actions.last())
        assertFalse(REFRESH_METADATA in ItemContextActions.available(item(ItemType.SERIES), true, false, false))
    }

    @Test
    fun `admins get the editor before it, where there is one`() {
        fun actions(
            type: ItemType = ItemType.SERIES,
            isAdmin: Boolean = true,
            hasEditor: Boolean = true,
            online: Boolean = true,
        ) = ItemContextActions.available(item(type), online, isAdmin, hasDownload = false, hasEditor = hasEditor)
        assertEquals(listOf(EDIT_METADATA, EDIT_ARTWORK, REFRESH_METADATA), actions().takeLast(3))
        assertFalse(EDIT_METADATA in actions(isAdmin = false))
        assertFalse("a TV", EDIT_METADATA in actions(hasEditor = false))
        assertFalse(EDIT_METADATA in actions(online = false))
        assertFalse(EDIT_METADATA in actions(ItemType.COLLECTION_FOLDER))
    }

    @Test
    fun `only movies and episodes not yet downloaded offer download`() {
        assertFalse(DOWNLOAD in ItemContextActions.available(item(ItemType.SERIES), true, false, false))
        assertFalse(DOWNLOAD in ItemContextActions.available(item(ItemType.SEASON), true, false, false))
        assertFalse(DOWNLOAD in ItemContextActions.available(item(ItemType.MOVIE), true, false, hasDownload = true))
        assertTrue(DOWNLOAD in ItemContextActions.available(item(ItemType.EPISODE), true, false, false))
    }

    @Test
    fun `folders and box sets have nothing to play`() {
        assertFalse(PLAY in ItemContextActions.available(item(ItemType.BOX_SET), true, false, false))
        assertFalse(PLAY in ItemContextActions.available(item(ItemType.FOLDER), true, false, false))
        assertTrue(PLAY in ItemContextActions.available(item(ItemType.SEASON), true, false, false))
    }

    @Test
    fun `offline only a downloaded item plays and no server-only entries show`() {
        val resumed = item(ItemType.MOVIE, positionTicks = 9_000)

        val notDownloaded = ItemContextActions.available(resumed, online = false, isAdmin = true, hasDownload = false)
        val downloaded = ItemContextActions.available(resumed, online = false, isAdmin = true, hasDownload = true)

        assertFalse(PLAY in notDownloaded)
        assertTrue(PLAY in downloaded)
        listOf(RESET_PROGRESS, DOWNLOAD, REFRESH_METADATA).forEach { assertFalse(it in downloaded) }
    }

    @Test
    fun `each group is contiguous and admin comes last`() {
        val actions =
            ItemContextActions.available(
                item(ItemType.MOVIE, positionTicks = 9_000),
                online = true,
                isAdmin = true,
                hasDownload = false,
            )

        val groups = actions.map { it.group }
        assertEquals(groups.sorted(), groups)
        assertEquals(ItemContextAction.Group.ADMIN, groups.last())
    }

    // MARK: - Server calls

    @Test
    fun `reset progress posts a zero position and leaves played state alone`() =
        runTest {
            server.routes["POST /UserItems/m1/UserData"] = 200 to "{}"

            ItemContextActions.resetProgress(client(), item(ItemType.MOVIE, id = "m1", positionTicks = 9_000, played = false))

            assertEquals("""{"PlaybackPositionTicks":0}""", server.bodies["POST /UserItems/m1/UserData"])
            assertEquals(user, server.queries["POST /UserItems/m1/UserData"]?.get("userId"))
            assertFalse(server.calls.any { it.contains("PlayedItems") })
        }

    @Test
    fun `refresh metadata asks for a full recursive refresh without replacing images`() =
        runTest {
            server.routes["POST /Items/m1/Refresh"] = 204 to ""

            ItemContextActions.refreshMetadata(client(), item(ItemType.MOVIE, id = "m1"))

            val query = server.queries["POST /Items/m1/Refresh"]!!
            assertEquals("true", query["Recursive"])
            assertEquals("FullRefresh", query["MetadataRefreshMode"])
            assertEquals("FullRefresh", query["ImageRefreshMode"])
            assertNull(query["ReplaceAllImages"])
        }

    // MARK: - Play target

    /** What Play says when there is nothing to start. */
    private val said = mutableListOf<String>()

    @Test
    fun `a movie or episode plays itself without a server call`() =
        runTest {
            val target = ItemContextActions.playTarget(client(), item(ItemType.MOVIE, id = "m1"), said::add)

            assertEquals(ItemContextActions.PlayTarget("m1", fromBeginning = false), target)
            assertTrue(server.calls.isEmpty())
        }

    @Test
    fun `a series plays its next up episode`() =
        runTest {
            server.routes["GET /Shows/NextUp"] = 200 to episodesJson(Triple("e5", 1, false))

            val target = ItemContextActions.playTarget(client(), item(ItemType.SERIES, id = "s1"), said::add)

            assertEquals("e5", target?.itemId)
            assertEquals("s1", server.queries["GET /Shows/NextUp"]?.get("SeriesId"))
        }

    @Test
    fun `a series with no next up plays its first unwatched regular episode`() =
        runTest {
            server.routes["GET /Shows/NextUp"] = 200 to episodesJson()
            server.routes["GET /Shows/s1/Episodes"] =
                200 to episodesJson(Triple("sp1", 0, false), Triple("e1", 1, true), Triple("e2", 1, false))

            val target = ItemContextActions.playTarget(client(), item(ItemType.SERIES, id = "s1"), said::add)

            assertEquals("e2", target?.itemId)
        }

    @Test
    fun `a fully watched season starts its first episode from the beginning`() =
        runTest {
            server.routes["GET /Shows/s1/Episodes"] = 200 to episodesJson(Triple("e1", 1, true), Triple("e2", 1, true))

            val target = ItemContextActions.playTarget(client(), item(ItemType.SEASON, id = "season1", seriesId = "s1"), said::add)

            assertEquals(ItemContextActions.PlayTarget("e1", fromBeginning = true), target)
            assertEquals("season1", server.queries["GET /Shows/s1/Episodes"]?.get("SeasonId"))
        }

    @Test
    fun `a series the server can't answer for has nothing to play`() =
        runTest {
            assertNull(ItemContextActions.playTarget(client(), item(ItemType.SERIES, id = "s1"), said::add))
        }

    @Test
    fun `Play says why nothing starts`() =
        runTest {
            val show = item(ItemType.SERIES, id = "s1")
            ItemContextActions.playTarget(client(), show, said::add)
            server.routes["GET /Shows/s1/Episodes"] = 400 to ""
            ItemContextActions.playTarget(client(), show, said::add)
            server.routes["GET /Shows/s1/Episodes"] = 200 to episodesJson()
            ItemContextActions.playTarget(client(), show, said::add)

            assertEquals(
                listOf(
                    "Couldn't start playing. It's no longer on your server.",
                    "Couldn't start playing. Your server had a problem. Try again later.",
                    "Couldn't find an episode to play.",
                ),
                said,
            )
        }

    @Test
    fun `a series on a server out of reach isn't asked for twice`() =
        runTest {
            val asked = mutableSetOf<String>()
            val http =
                OkHttpClient
                    .Builder()
                    .addInterceptor {
                        asked += it.request().url.encodedPath
                        throw SocketTimeoutException("no connection")
                    }.build()
            val client = JellyfinClient("test", httpClient = http).apply { configure("http://stub.local", "token", user) }

            assertNull(ItemContextActions.playTarget(client, item(ItemType.SERIES, id = "s1"), said::add))
            assertEquals(setOf("/Shows/NextUp"), asked)
            assertEquals(listOf("Couldn't start playing. Check your server and try again."), said)
        }

    @Test
    fun `a server action that fails says what did not happen`() =
        runTest {
            server.routes["POST /Users/$user/PlayedItems/i1"] = 500 to ""

            val message = ItemContextActions.perform(client(), MARK_WATCHED, item(ItemType.MOVIE))

            assertEquals("Couldn't mark i1 as watched. Your server had a problem. Try again later.", message)
        }

    @Test
    fun `a server action that succeeds has nothing to say`() =
        runTest {
            server.routes["POST /Users/$user/FavoriteItems/i1"] = 200 to "{}"

            assertNull(ItemContextActions.perform(client(), ADD_FAVORITE, item(ItemType.MOVIE)))
            assertTrue("POST /Users/$user/FavoriteItems/i1" in server.calls)
        }
}

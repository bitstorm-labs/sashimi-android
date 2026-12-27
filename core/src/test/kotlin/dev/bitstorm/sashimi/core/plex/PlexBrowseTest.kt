package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.ItemType
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PlexBrowseTest {
    @get:Rule val plex = FakePlex()

    private val client by lazy { plex.client() }
    private val films = "plex-section-1"
    private val shows = "plex-section-2"
    private val all = "/library/sections/1/all"
    private val allShows = "/library/sections/2/all"
    private val movies = listOf(ItemType.MOVIE)

    private fun items(vararg items: String) = """{"MediaContainer":{"size":${items.size},"Metadata":[${items.joinToString(",")}]}}"""

    private fun episode(
        id: Int,
        season: Int,
        viewCount: Int = 0,
    ) = """{"ratingKey":"$id","type":"episode","index":$id,"parentIndex":$season,"viewCount":$viewCount}"""

    // Libraries

    @Test
    fun `a page of a library`() =
        runBlocking {
            plex.fixture(all, "section-movies-all")
            val page = client.getItems(parentId = films, includeTypes = movies, limit = 3, startIndex = 60)
            assertEquals(307, page.totalRecordCount)
            assertEquals(listOf("46147", "45513", "40705"), page.items.map { it.id })
            assertEquals("a list names its library once, for all", films, page.items.first().parentId)
            val request = plex.sent.single()
            assertEquals("type=1&sort=titleSort", request.rawQuery)
            assertEquals("60", request.headers["X-Plex-Container-Start"])
            assertEquals("3", request.headers["X-Plex-Container-Size"])
        }

    @Test
    fun `sorts by Plex's names`() {
        fun sort(
            jellyfin: String,
            order: String = "Ascending",
        ) = PlexBrowse.sort(jellyfin, order, isSection = true)
        assertEquals("addedAt:desc", sort("DateCreated", "Descending"))
        assertEquals("originallyAvailableAt", sort("PremiereDate"))
        assertEquals("originallyAvailableAt", sort("ProductionYear"))
        assertEquals("audienceRating", sort("CommunityRating"))
        assertEquals("rating", sort("CriticRating"))
        assertEquals("lastViewedAt", sort("DatePlayed"))
        assertEquals("duration", sort("Runtime"))
        assertEquals("random", sort("Random", "Descending"))
        assertEquals("titleSort", sort("SomethingNew"))
        assertNull(sort("ParentIndexNumber,IndexNumber"))
        assertNull("Season 10 would come before Season 2", PlexBrowse.sort("SortName", "Ascending", isSection = false))
    }

    @Test
    fun `watched and unwatched, for films and for shows`() =
        runBlocking {
            plex.fixture(all, "section-movies-all")
            plex.fixture(allShows, "section-movies-all")
            client.getItems(films, movies, isPlayed = false)
            client.getItems(films, movies, isPlayed = true)
            client.getItems(shows, listOf(ItemType.SERIES), isPlayed = true)
            assertEquals(
                listOf(
                    "type=1&unwatched=1&sort=titleSort",
                    "type=1&viewCount%3E%3E=0&sort=titleSort",
                    "type=2&unwatchedLeaves=0&sort=titleSort",
                ),
                plex.sent.map { it.rawQuery },
            )
        }

    @Test
    fun `what Plex can't filter by is refused, not ignored`() {
        thrownBy<PlexError.Unsupported> { client.getItems(films, isFavorite = true) }
        thrownBy<PlexError.Unsupported> { client.getItems(films, isResumable = true) }
        thrownBy<PlexError.Unsupported> { client.getItems(films, personIds = "5") }
        thrownBy<PlexError.Unsupported> { client.getItemIds(films, movies, "Random", isFavorite = true) }
        thrownBy<PlexError.Unsupported> { client.getItems() }
        thrownBy<PlexError.Unsupported> { client.getItem(films) }
        thrownBy<PlexError.Unsupported> { client.markPlayed("../1") }
        assertTrue(plex.sent.isEmpty())
    }

    private val genres =
        """{"MediaContainer":{"Directory":[
        {"key":"/library/sections/1/all?genre=186","title":"Action"},
        {"key":"883","fastKey":"/library/sections/1/all?type=1&genre=883","title":"Science, Fiction"}]}}"""

    @Test
    fun `genres go by name here and by number there`() =
        runBlocking {
            plex.json("/library/sections/1/genre", genres)
            plex.fixture(all, "section-movies-all")
            assertEquals(listOf("Action", "Science, Fiction"), client.getGenres(films, movies))
            client.getItems(films, movies, genres = listOf("Action", "Science, Fiction"))
            assertEquals("186,883", plex.sent(all).single().query("genre"))
            assertEquals("one lookup serves both", 1, plex.sent("/library/sections/1/genre").size)
            plex.forget()
            assertEquals(0, client.getItems(films, movies, genres = listOf("No such")).totalRecordCount)
            assertTrue("everything would be the wrong answer", plex.sent(all).isEmpty())
        }

    @Test
    fun `a random order is drawn once, and then read by ids in that order`() =
        runBlocking {
            plex.fixture(all, "section-movies-all")
            val inOrder = listOf("46147", "45513", "40705")
            assertEquals(inOrder, client.getItemIds(films, movies, "SortName"))
            val drawn = (1..20).map { client.getItemIds(films, movies, "Random") }
            assertTrue(drawn.all { it.sorted() == inOrder.sorted() })
            assertTrue(drawn.distinct().size > 1)
            assertNull("Plex would draw each part apart", plex.sent.last().query("sort"))
            plex.fixture("/library/metadata/40705,9,46147", "section-movies-all")
            val page = client.getItems(ids = listOf("40705", "9", "46147"), limit = 3)
            assertEquals(listOf("40705", "46147"), page.items.map { it.id })
            plex.status("/library/metadata/9", 404)
            assertTrue(client.getItems(ids = listOf("9")).items.isEmpty())
        }

    @Test
    fun `a server that gives less at a time than asked for still gives all of the ids`() =
        runBlocking {
            fun part(ids: List<String>) =
                MockResponse().setBody(
                    """{"MediaContainer":{"totalSize":250,"Metadata":[${ids.joinToString { """{"ratingKey":"$it"}""" }}]}}""",
                )
            val ids = (1..250).map { "$it" }
            plex.answer(all, *ids.chunked(100).map(::part).toTypedArray())
            assertEquals(ids, client.getItemIds(films, movies, "SortName"))
            assertEquals(listOf("0", "100", "200"), plex.sent(all).map { it.headers["X-Plex-Container-Start"] })
        }

    @Test
    fun `all of a big library's ids are read in parts`() =
        runBlocking {
            fun ids(range: IntRange) = MockResponse().setBody(items(*range.map { """{"ratingKey":"$it"}""" }.toTypedArray()))
            plex.answer(all, ids(1..1_000), ids(1_001..1_500))
            assertEquals((1..1_500).map { "$it" }, client.getItemIds(films, movies, "SortName"))
            assertEquals(listOf("0", "1000"), plex.sent(all).map { it.headers["X-Plex-Container-Start"] })
            plex.answer(all, ids(1..1_000))
            assertEquals("one that always starts over", 1_000, client.getItemIds(films, movies, "SortName").size)
        }

    @Test
    fun `the letters beside a library are counted by Plex`() =
        runBlocking {
            plex.json(
                "/library/sections/1/firstCharacter",
                """{"MediaContainer":{"Directory":[{"key":"%23","title":"#","size":4},{"title":"A","size":10},
                {"title":"M","size":"7"},{"title":"Z","size":2},{"title":"Ж","size":1}]}}""",
            )

            suspend fun before(bound: String) =
                client.getItems(films, movies, limit = 0, nameLessThan = bound, isPlayed = false).totalRecordCount
            assertEquals(4, before("a"))
            assertEquals(14, before("m"))
            assertEquals(21, before("n"))
            assertEquals(23, before("{"))
            assertEquals("type=1&unwatched=1", plex.sent.first().rawQuery)
        }

    // Under a show

    @Test
    fun `episodes under a show and under a season are in different places`() =
        runBlocking {
            plex.fixture("/library/metadata/47781", "metadata-show")
            plex.fixture("/library/metadata/47781/allLeaves", "children-episodes")
            plex.json("/library/metadata/47782", items("""{"ratingKey":"47782","type":"season"}"""))
            plex.fixture("/library/metadata/47782/children", "children-episodes")
            repeat(
                2,
            ) { assertEquals(6, client.getItems("47781", listOf(ItemType.EPISODE), sortBy = "ParentIndexNumber,IndexNumber").items.size) }
            assertEquals(6, client.getItems("47782", listOf(ItemType.EPISODE)).items.size)
            assertEquals("asked once what it is", 1, plex.sent("/library/metadata/47781").size)
            assertTrue(plex.sent("/library/metadata/47781/allLeaves").all { it.rawQuery.isEmpty() })
        }

    @Test
    fun `watched episodes are picked out here, and paged after`() =
        runBlocking {
            plex.json("/library/metadata/9", items("""{"ratingKey":"9","type":"show"}"""))
            plex.json("/library/metadata/9/allLeaves", items(episode(1, 1, 1), episode(2, 1), episode(3, 1, 2), episode(4, 2, 1)))
            val page = client.getItems("9", listOf(ItemType.EPISODE), isPlayed = true, startIndex = 1, limit = 1)
            assertEquals(listOf("3"), page.items.map { it.id })
            assertEquals(3, page.totalRecordCount)
            assertNull(plex.sent.last().headers["X-Plex-Container-Size"])
        }

    @Test
    fun `seasons and episodes`() =
        runBlocking {
            plex.json(
                "/library/metadata/47781/children",
                items("""{"title":"All episodes","leafCount":6}""", """{"ratingKey":"47782","type":"season","index":1}"""),
            )
            plex.fixture("/library/metadata/47782/children", "children-episodes")
            plex.fixture("/library/metadata/47781/allLeaves", "children-episodes")
            assertEquals(listOf("47782"), client.getSeasons("47781").map { it.id })
            val episodes = client.getEpisodes("47781", "47782")
            assertEquals((1..6).toList(), episodes.map { it.indexNumber })
            assertEquals("47781", episodes.first().seriesId)
            assertEquals(6, client.getEpisodes("47781").size)
        }

    @Test
    fun `next up of a show skips the specials`() =
        runBlocking {
            plex.json("/library/metadata/9/allLeaves", items(episode(1, 0), episode(2, 1), episode(3, 1)))
            assertEquals(listOf("2"), client.getNextUp(1, "9").map { it.id })
            assertEquals("unwatched=1", plex.sent.single().rawQuery)
            plex.json("/library/metadata/9/allLeaves", items(episode(1, 0)))
            assertTrue(client.getNextUp(1, "9").isEmpty())
        }

    // Home

    @Test
    fun `on deck, and what was started`() =
        runBlocking {
            plex.fixture("/library/onDeck", "ondeck")
            plex.json(
                "/hubs/continueWatching/items",
                items("""{"ratingKey":"1","type":"movie","viewOffset":60000}""", """{"ratingKey":"2","type":"episode"}"""),
            )
            assertEquals(listOf("46326", "43650", "46064"), client.getNextUp(20).map { it.id })
            assertEquals("20", plex.sent.single().headers["X-Plex-Container-Size"])
            assertEquals(listOf("1"), client.getResumeItems().map { it.id })
            assertNull(client.getContinueWatching())
        }

    @Test
    fun `a new season is its show, once`() =
        runBlocking {
            plex.fixture("/library/sections/2/recentlyAdded", "recently-added")
            val latest = client.getLatestMedia(shows, 30, includeWatched = true, collectionType = "tvshows")
            assertEquals(ItemType.SERIES, latest.first().type)
            assertEquals("49039", latest.first().id)
            assertEquals(ItemType.MOVIE, latest[1].type)
            assertEquals(latest.size, latest.distinctBy { it.id }.size)
            assertEquals("", plex.sent.single().rawQuery)
            client.getLatestMedia(shows)
            assertEquals("unwatched=1", plex.sent.last().rawQuery)
        }

    @Test
    fun `new episodes themselves, when asked for`() =
        runBlocking {
            plex.fixture(allShows, "children-episodes")
            val latest = client.getLatestMedia(shows, 5, collectionType = "tvshows", groupItems = false)
            assertEquals(ItemType.EPISODE, latest.first().type)
            assertEquals("type=4&sort=addedAt%3Adesc&unwatched=1", plex.sent.single().rawQuery)
        }

    @Test
    fun `search finds films and shows, up to the limit for all`() =
        runBlocking {
            plex.fixture("/hubs/search", "hubs-search")
            assertEquals(listOf("47781", "7714", "44606", "363"), client.search("a+b & c").map { it.id })
            assertEquals("a+b & c", plex.sent.single().query("query"))
            assertEquals("query=a%2Bb%20%26%20c&limit=50", plex.sent.single().rawQuery)
            assertEquals(3, client.search("x", 3).size)
        }

    @Test
    fun `something at random`() =
        runBlocking {
            plex.fixture(all, "section-movies-all")
            assertEquals("46147", client.getRandomItem(films, movies)?.id)
            assertEquals("sort=random&type=1", plex.sent.single().rawQuery)
            assertEquals("1", plex.sent.single().headers["X-Plex-Container-Size"])
            plex.json("/library/metadata/9", items("""{"ratingKey":"9","type":"show"}"""))
            plex.json("/library/metadata/9/allLeaves", items(episode(1, 1), episode(2, 1), episode(3, 1)))
            val drawn = (1..30).mapNotNull { client.getRandomItem("9", listOf(ItemType.EPISODE))?.id }
            assertEquals(setOf("1", "2", "3"), drawn.toSet())
            plex.json("/library/metadata/9/allLeaves", items())
            assertNull(client.getRandomItem("9", listOf(ItemType.EPISODE)))
        }

    // A title

    @Test
    fun `a title with everything that comes with it`() =
        runBlocking {
            plex.fixture("/library/metadata/47673", "metadata-movie")
            assertEquals("Title 6", client.getItem("47673").name)
            assertEquals("includeMarkers=1&includeChapters=1&includeGuids=1&includeExtras=1", plex.sent.single().rawQuery)
            assertEquals(2, client.getMediaSegments("47673").size)
            assertEquals(listOf("83566"), client.getPlaybackInfo("47673").mediaSources!!.map { it.id })
        }

    @Test
    fun `a title that is gone`() {
        plex.json("/library/metadata/1", items())
        assertEquals(404, thrownBy<PlexError.HttpStatus> { client.getItem("1") }.code)
    }

    @Test
    fun `what is like it, and its trailers`() =
        runBlocking {
            plex.fixture("/library/metadata/1/similar", "section-movies-all")
            assertEquals(2, client.getSimilarItems("1", 2).size)
            assertEquals("count=2", plex.sent.single().rawQuery)
            val extra = """{"ratingKey":"7","type":"clip","subtype":"behindTheScenes"}"""
            val trailer = """{"ratingKey":"8","type":"clip","subtype":"trailer","title":"T"}"""
            plex.json("/library/metadata/1/extras", items(extra, trailer))
            val found = client.getLocalTrailers("1").single()
            assertEquals("8", found.id)
            assertEquals(ItemType.VIDEO, found.type)
            assertEquals("Video", found.mediaType)
        }

    @Test
    fun `above an episode are its show and its library`() =
        runBlocking {
            plex.fixture("/library/metadata/47783", "metadata-episode-dv")
            plex.fixture("/library/metadata/47781", "metadata-show")
            val above = client.getItemAncestors("47783")
            assertEquals(listOf("47781", shows), above.map { it.id })
            assertEquals(listOf(ItemType.SERIES, ItemType.COLLECTION_FOLDER), above.map { it.type })
            assertEquals(listOf(shows), client.getItemAncestors("47781").map { it.id })
        }

    @Test
    fun `a theme is a path, with the token for the player`() =
        runBlocking {
            plex.json(
                "/library/metadata/1",
                items("""{"ratingKey":"1","type":"episode","grandparentTheme":"/library/metadata/9/theme/5"}"""),
            )
            val id = client.getThemeSongItemId("1")!!
            assertEquals("${plex.url}library/metadata/9/theme/5?X-Plex-Token=$TEST_TOKEN", client.themeAudioStreamUrl(id))
            plex.json("/library/metadata/1", items("""{"ratingKey":"1","theme":"https://elsewhere.test/a.mp3"}"""))
            assertNull("the token stays with the server", client.getThemeSongItemId("1"))
            assertNull(client.themeAudioStreamUrl("https://elsewhere.test/a.mp3"))
        }

    // The link

    @Test
    fun `the link is measured on a film's own file`() =
        runBlocking {
            plex.fixture("/library/sections", "sections")
            plex.json(
                all,
                items(
                    """{"Media":[{"Part":[{"key":"/library/parts/1/1/file.mkv","size":1000}]}]}""",
                    """{"Media":[{"Part":[{"key":"/library/parts/2/1/file.mkv","size":90000000}]}]}""",
                ),
            )
            val file = "/library/parts/2/1/file.mkv"
            plex.answer(
                file,
                MockResponse()
                    .setResponseCode(
                        206,
                    ).setBody("x".repeat(3_000_000))
                    .throttleBody(1_000_000, 100, java.util.concurrent.TimeUnit.MILLISECONDS),
            )
            val measured = client.measureBandwidth()
            assertTrue("$measured", measured != null && measured > 0)
            assertEquals("bytes=0-49999999", plex.sent(file).single().headers["Range"])
            assertEquals(TEST_TOKEN, plex.sent(file).single().headers["X-Plex-Token"])
        }

    @Test
    fun `with only small files the biggest is read, and with none nothing is`() =
        runBlocking {
            plex.fixture("/library/sections", "sections")
            plex.status(all, 500)
            plex.json(allShows, items("""{"Media":[{"Part":[{"key":"/a","size":10},{"key":"/b","size":3000},{"key":"/c"}]}]}"""))
            val server = PlexServer("machine", plex.url, "t", PlexHttp(TEST_IDENTITY), emptyList())
            assertEquals("/b", PlexBandwidth(server).findPart()?.key)
            assertEquals("4", plex.sent(allShows).single().query("type"))
            plex.json(allShows, items())
            assertNull(PlexBandwidth(server).findPart())
            assertNull(client.measureBandwidth())
            assertEquals("bytes=0-2999", PlexBandwidth.range(3000))
        }
}

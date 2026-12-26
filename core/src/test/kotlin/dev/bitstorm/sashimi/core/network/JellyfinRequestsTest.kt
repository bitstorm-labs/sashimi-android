package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.model.ImageRef
import dev.bitstorm.sashimi.core.model.ItemType
import dev.bitstorm.sashimi.core.playback.DeviceProfileBuilder
import dev.bitstorm.sashimi.core.playback.FixedCodecCapabilities
import dev.bitstorm.sashimi.core.server.ActiveServerClient
import dev.bitstorm.sashimi.core.server.MediaServerClient
import dev.bitstorm.sashimi.core.server.requireJellyfin
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URLDecoder
import java.util.Collections

/**
 * What Jellyfin is sent by every call the screens and shared services make: method, path, query,
 * token and body, written out in `jellyfin-requests.txt`. The file was made before those screens
 * could be given another kind of server, and only changes when a request to Jellyfin is meant to.
 */
class JellyfinRequestsTest {
    private val sent: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** Paths the server doesn't have. */
    private val missing = mutableSetOf<String>()

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                sent += written(request)
                val path = request.url.encodedPath
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (missing.any(path::contains)) 404 else 200)
                    .message("OK")
                    .body(answer(path).toResponseBody())
                    .build()
            }.build()

    private fun written(request: Request): String {
        val query =
            request.url.encodedQuery
                ?.let { "?" + URLDecoder.decode(it, "UTF-8") }
                .orEmpty()
        val token = Regex("Token=\"([^\"]*)\"").find(request.header("Authorization").orEmpty())?.groupValues?.get(1)
        val body = request.body?.let { Buffer().also(it::writeTo).readUtf8() }.orEmpty()
        return "${request.method} ${request.url.host}${request.url.encodedPath}$query [$token] $body".trim()
    }

    private fun answer(path: String): String =
        when {
            path.endsWith("/Latest") || path.endsWith("/LocalTrailers") || path.endsWith("/Ancestors") -> "[]"
            // A special, which has the client look for a regular episode instead.
            path.endsWith("/NextUp") -> """{"Items":[${episode("special", season = 0)}],"TotalRecordCount":1}"""
            path.endsWith("/Episodes") -> """{"Items":[${episode("special", season = 0)},${episode("first", season = 1)}]}"""
            path.endsWith("IntroSkipperSegments") -> "{}"
            else -> """{"Id":"x","Name":"X","Type":"Movie","Items":[],"TotalRecordCount":0,"MediaSources":[]}"""
        }

    private fun episode(
        id: String,
        season: Int,
    ) = """{"Id":"$id","Name":"$id","Type":"Episode","SeriesId":"show","ParentIndexNumber":$season,"IndexNumber":1}"""

    private suspend fun ask(
        what: String,
        call: suspend () -> Any?,
    ) {
        sent += "# $what"
        val answer = runCatching { call() }
        answer.exceptionOrNull()?.let { sent += "failed: ${it::class.simpleName}" }
        (answer.getOrNull() as? String)?.let { sent += "= $it" }
    }

    private suspend fun askAll(client: MediaServerClient) {
        browse(client)
        open(client)
        change(client)
        play(client)
        address(client)
    }

    private suspend fun browse(client: MediaServerClient) {
        val movies = listOf(ItemType.MOVIE)
        val genres = listOf("Drama", "Sci-Fi & Fantasy")
        ask("libraries") { client.getUserViews() }
        ask("resume") { client.getResumeItems() }
        ask("resume, 5") { client.getResumeItems(limit = 5) }
        ask("continue watching") { client.getContinueWatching() }
        ask("continue watching, 5") { client.getContinueWatching(limit = 5) }
        ask("recently played") { client.getRecentlyPlayedEpisodes() }
        ask("recently played, 5") { client.getRecentlyPlayedEpisodes(limit = 5) }
        ask("next up") { client.getNextUp() }
        ask("next up of a show") { client.getNextUp(limit = 1, seriesId = "show") }
        ask("latest") { client.getLatestMedia() }
        ask("latest, ungrouped") { client.getLatestMedia(parentId = "library", limit = 20, groupItems = false) }
        ask("latest shows, watched too") {
            client.getLatestMedia(parentId = "library", includeWatched = true, collectionType = "tvshows")
        }
        ask("latest films, watched too") {
            client.getLatestMedia(parentId = "library", limit = 9, includeWatched = true, collectionType = "movies")
        }
        ask("latest videos, watched too") {
            client.getLatestMedia(includeWatched = true, collectionType = "tvshows", isYouTubeLibrary = true)
        }
        ask("items") { client.getItems() }
        ask("items, everything said") {
            client.getItems(
                parentId = "library",
                includeTypes = listOf(ItemType.MOVIE, ItemType.SERIES),
                sortBy = "DateCreated",
                sortOrder = "Descending",
                limit = 40,
                startIndex = 80,
                isPlayed = false,
                isFavorite = true,
                isResumable = true,
                personIds = "person",
                genres = genres,
                ids = listOf("a", "b"),
                nameLessThan = "M",
            )
        }
        ask("ids") { client.getItemIds("library", movies, "Random") }
        ask("ids, everything said") { client.getItemIds("library", movies, "SortName", "Descending", true, true, genres) }
        ask("genres") { client.getGenres("library", movies) }
        ask("search") { client.search("alien & co") }
        ask("search, 20") { client.search("alien", limit = 20) }
        ask("random") { client.getRandomItem("library", movies) }
    }

    private suspend fun open(client: MediaServerClient) {
        ask("title") { client.getItem("film") }
        ask("similar") { client.getSimilarItems("film") }
        ask("similar, 4") { client.getSimilarItems("film", limit = 4) }
        ask("seasons") { client.getSeasons("show") }
        ask("episodes") { client.getEpisodes("show") }
        ask("episodes of a season") { client.getEpisodes("show", seasonId = "season") }
        ask("ancestors") { client.getItemAncestors("film") }
        ask("trailers") { client.getLocalTrailers("film") }
        ask("theme song") { client.getThemeSongItemId("show") }
        ask("file") { client.getPlaybackInfo("film") }
        ask("segments") { client.getMediaSegments("episode") }
    }

    private suspend fun change(client: MediaServerClient) {
        ask("watched") { client.markPlayed("film") }
        ask("unwatched") { client.markUnplayed("film") }
        ask("favorite") { client.requireJellyfin().markFavorite("film") }
        ask("no favorite") { client.requireJellyfin().removeFavorite("film") }
        ask("position") { client.setPlaybackPosition("film", 70) }
        missing += "/UserItems/"
        ask("position, older server") { client.setPlaybackPosition("film", 70) }
        ask("hide") { client.hideFromContinueWatching("episode") }
        ask("unhide") { client.unhideFromContinueWatching("episode") }
        ask("refresh") { client.requireJellyfin().refreshMetadata("film") }
        ask("refresh, pictures too") { client.requireJellyfin().refreshMetadata("film", replaceImages = true) }
        ask("delete") { client.requireJellyfin().deleteItem("film") }
    }

    private suspend fun play(client: MediaServerClient) {
        val profile = DeviceProfileBuilder(FixedCodecCapabilities(emptySet())).build(8_000_000, 1920)
        ask("negotiate") { client.postPlaybackInfo("film", profile, 8_000_000) }
        ask("negotiate, everything said") {
            client.postPlaybackInfo(
                itemId = "film",
                deviceProfile = profile,
                maxStreamingBitrate = 4_000_000,
                startTimeTicks = 900,
                audioStreamIndex = 1,
                subtitleStreamIndex = -1,
                forceDirectPlay = true,
                forceTranscode = true,
                mediaSourceId = "source",
                allowVideoStreamCopy = false,
            )
        }
        ask("bandwidth") { client.measureBandwidth() }
        ask("subtitles") { client.fetchSubtitleVtt("film", 2, "source") }
        ask("end an encode") { client.stopActiveEncoding("play-1") }
        ask("started") { client.reportPlaybackStart("film") }
        ask("started, everything said") { client.reportPlaybackStart("film", 5, "play-1", "DirectPlay") }
        ask("progress") { client.reportPlaybackProgress("film", 6, isPaused = false) }
        ask("progress, paused") { client.reportPlaybackProgress("film", 6, isPaused = true, playSessionId = "play-1") }
        ask("stopped") { client.reportPlaybackStopped("film", 7) }
        ask("stopped, a session") { client.reportPlaybackStopped("film", 7, playSessionId = "play-1") }
    }

    private suspend fun address(client: MediaServerClient) {
        ask("server") { client.currentServerUrl }
        ask("user") { client.currentUserId }
        ask("address") { client.buildURL("/videos/film/master.m3u8?a=b") }
        ask("address without a slash") { client.buildURL("videos/film") }
        ask("picture") { client.imageURL("film") }
        ask("picture, everything said") { client.imageURL("film", "Backdrop", 1280, "tag") }
        ask("picture by reference") { client.imageURL(ImageRef("film", "Logo", "tag"), 300) }
        ask("face") { client.personImageURL("person") }
        ask("face, everything said") { client.personImageURL("person", 80, "tag") }
        ask("file address") { client.getPlaybackURL("film", "source") }
        ask("file address of a container") { client.getPlaybackURL("film", "source", "mov,mp4") }
        ask("subtitle address") { client.subtitleStreamUrl("film", 2) }
        ask("subtitle address of a source") { client.subtitleStreamUrl("film", 2, "source") }
        ask("theme address") { client.themeAudioStreamUrl("song") }
        val connection = client.connection()
        ask("sheet") { connection?.trickplayTileURL("film", 320, 4, "source") }
        ask("download server") { connection?.serverUrl }
        ask("download device") { connection?.deviceId }
    }

    private fun jellyfin() =
        JellyfinClient(deviceId = "install", httpClient = http)
            .also { it.configure("http://jellyfin.test/base", Credential("token", "device"), "ada") }

    private fun expected(): List<String> =
        checkNotNull(javaClass.classLoader?.getResource("jellyfin-requests.txt")).readText().trim().lines()

    @Test
    fun `Jellyfin is asked what it always was`() =
        runBlocking {
            askAll(jellyfin())
            assertEquals(expected().joinToString("\n"), sent.joinToString("\n"))
        }

    @Test
    fun `and the same by the client the screens hold`() =
        runBlocking {
            askAll(ActiveServerClient(jellyfin()))
            assertEquals(expected().joinToString("\n"), sent.joinToString("\n"))
        }
}

package dev.bitstorm.sashimi.core.network

import dev.bitstorm.sashimi.core.downloads.DownloadQuality
import dev.bitstorm.sashimi.core.downloads.DownloadUrlBuilder
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Collections

/** What the client says about itself in every kind of request: where it goes, whose token, which device id. */
class RecordedRequestsTest {
    private val sent: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val http =
        OkHttpClient
            .Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                sent += "${request.method} ${request.url} ${said(request.header("Authorization"))}"
                Response
                    .Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(ANSWER.toResponseBody())
                    .build()
            }.build()

    private fun said(authorization: String?): String {
        val header = authorization ?: return "says nothing"
        val parts = Regex("(\\w+)=\"([^\"]*)\"").findAll(header).associate { it.groupValues[1] to it.groupValues[2] }
        return "id=${parts["DeviceId"]} token=${parts["Token"]}"
    }

    private fun install() = JellyfinClient(deviceId = "install", httpClient = http)

    /** Everything that goes to the server for [client]'s account. */
    private suspend fun askAll(client: JellyfinClient) {
        client.getCurrentUser()
        client.reportCapabilities()
        client.stopActiveEncoding("play-1")
        client.measureBandwidth()
        client.fetchSubtitleVtt("film", 2, "source")
        client.remoteTarget()?.let { sent += "SOCKET ${it.socketUrl} ${said(it.authorization)}" }
        for (quality in listOf(DownloadQuality.ORIGINAL, DownloadQuality.entries.first { it.encode != null })) {
            DownloadUrlBuilder.requestFor(client, "film", quality)?.let {
                // The encode's own numbers are not what this is about.
                sent += "DOWNLOAD ${it.url.replace(Regex("&(Video|Audio|Max|Container)[^&]*"), "")} ${said(it.authorization)}"
            }
        }
        client.connection()?.let { sent += "SHEET ${it.trickplayTileURL("film", 320, 4, "source")} ${said(it.authorization)}" }
        sent += "PLAYER ${client.getPlaybackURL("film", "source", "mkv")}"
        sent += "PLAYER ${client.subtitleStreamUrl("film", 2, "source")}"
        sent += "PLAYER ${client.themeAudioStreamUrl("song")}"
    }

    private fun expected(
        server: String,
        id: String,
        token: String,
    ) = listOf(
        "GET $server/Users/Me id=$id token=$token",
        "POST $server/Sessions/Capabilities/Full id=$id token=$token",
        "DELETE $server/Videos/ActiveEncodings?deviceId=$id&playSessionId=play-1 id=$id token=$token",
        "GET $server/Playback/BitrateTest?Size=16777216 id=$id token=$token",
        "GET $server/Videos/film/film/Subtitles/2/Stream.vtt?MediaSourceId=source id=$id token=$token",
        "SOCKET $server/socket?deviceId=$id id=$id token=$token",
        "DOWNLOAD $server/Items/film/Download id=$id token=$token",
        "DOWNLOAD $server/Videos/film/stream.mp4?MediaSourceId=film&DeviceId=$id id=$id token=$token",
        "SHEET $server/Videos/film/Trickplay/320/4.jpg?MediaSourceId=source id=$id token=$token",
        "PLAYER $server/Videos/film/stream.mkv?Static=true&MediaSourceId=source&Container=mkv&api_key=$token&DeviceId=$id",
        "PLAYER $server/Videos/film/film/Subtitles/2/Stream.vtt?api_key=$token&MediaSourceId=source",
        "PLAYER ${ThemeMediaUrlBuilder.audioStreamUrl(server, "song", token)}",
    )

    @Test
    fun `an entry from an earlier version goes on with the install's id`() =
        runBlocking {
            val client = install().also { it.configure(serverUrl = HOME, accessToken = "home-token", userId = "u1") }
            askAll(client)
            assertEquals(expected(HOME, "install", "home-token"), sent)
        }

    @Test
    fun `an entry with an id of its own says that one everywhere`() =
        runBlocking {
            val client = install().also { it.configure(HOME, Credential("home-token", "home-id"), "u1") }
            askAll(client)
            assertEquals(expected(HOME, "home-id", "home-token"), sent)
        }

    @Test
    fun `two entries of one server keep their own ids and tokens apart`() =
        runBlocking {
            val shared = install().also { it.configure(HOME, Credential("first-token", "first-id"), "u1") }
            val second = shared.forServer(HOME, Credential("second-token", "second-id"), "u2")
            askAll(second)
            assertEquals(expected(HOME, "second-id", "second-token"), sent)
            sent.clear()
            askAll(shared)
            assertEquals(expected(HOME, "first-id", "first-token"), sent)
        }

    @Test
    fun `signing in says the id it was given, and signing out the one the token belongs to`() =
        runBlocking {
            val shared = install().also { it.configure(HOME, Credential("home-token", "home-id"), "u1") }
            shared.forSignIn(AWAY, "away-id").getPublicSystemInfo()
            shared.endSession(AWAY, Credential("away-token", "away-id"))
            assertEquals(
                listOf(
                    "GET $AWAY/System/Info/Public id=away-id token=null",
                    "POST $AWAY/Sessions/Logout id=away-id token=away-token",
                ),
                sent,
            )
        }

    @Test
    fun `asking a server that isn't signed in to says the install's id and no token`() =
        runBlocking {
            val client = install().also { it.configure(serverUrl = HOME, accessToken = "home-token", userId = "u1") }
            client.forProbe(AWAY).getPublicSystemInfo()
            assertEquals(listOf("GET $AWAY/System/Info/Public id=install token=null"), sent)
        }

    private companion object {
        const val HOME = "http://home.test"
        const val AWAY = "http://away.test"

        /** Enough for each of the answers that are read. */
        const val ANSWER = """{"Id":"u1","Name":"Ada","ServerName":"Home"}"""
    }
}

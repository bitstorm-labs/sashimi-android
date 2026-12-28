package dev.bitstorm.sashimi.core.cast

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RelayPlaylistTest {
    private val asked = mutableListOf<Pair<String, RelayKind>>()

    private fun rewrite(text: String) =
        RelayPlaylist.rewrite(text, "https://media.example/base/videos/1/master.m3u8?ApiKey=secret".toHttpUrl()) { url, kind ->
            asked += url.toString() to kind
            "${asked.lastIndex}.x"
        }

    @Test
    fun `a byte order mark in front of the list is not part of it`() {
        assertEquals("#EXTM3U\n", rewrite("\uFEFF#EXTM3U"))
    }

    @Test
    fun `a list of streams keeps what the TV chooses by`() {
        val text =
            """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English, SDH",DEFAULT=YES,LANGUAGE="en",URI="subs/3.m3u8?ApiKey=secret"
            #EXT-X-STREAM-INF:PROGRAM-ID=1,BANDWIDTH=4000000,CODECS="avc1.640028,mp4a.40.2",RESOLUTION=1920x1080,SUBTITLES="subs"
            main.m3u8?ApiKey=secret&a=b
            """.trimIndent()

        assertEquals(
            """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="English, SDH",DEFAULT=YES,LANGUAGE="en",URI="0.x"
            #EXT-X-STREAM-INF:BANDWIDTH=4000000,CODECS="avc1.640028,mp4a.40.2",RESOLUTION=1920x1080,SUBTITLES="subs"
            1.x

            """.trimIndent(),
            rewrite(text),
        )
        assertEquals(
            listOf(
                "https://media.example/base/videos/1/subs/3.m3u8?ApiKey=secret" to RelayKind.PLAYLIST,
                "https://media.example/base/videos/1/main.m3u8?ApiKey=secret&a=b" to RelayKind.PLAYLIST,
            ),
            asked,
        )
    }

    @Test
    fun `a list of pieces keeps its times, and every kind of address in it is replaced`() {
        val text =
            """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:0
            #EXT-X-KEY:METHOD=AES-128,URI="/keys/1",IV=0x01
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.006000, nodesc
            0.ts?ApiKey=secret
            #EXTINF:4,https://media.example
            https://media.example/base/videos/1/1.ts
            #EXT-X-ENDLIST
            """.trimIndent()

        assertEquals(
            """
            #EXTM3U
            #EXT-X-PLAYLIST-TYPE:VOD
            #EXT-X-TARGETDURATION:6
            #EXT-X-MEDIA-SEQUENCE:0
            #EXT-X-KEY:METHOD=AES-128,URI="0.x",IV=0x01
            #EXT-X-MAP:URI="1.x"
            #EXTINF:6.006000,
            2.x
            #EXTINF:4,
            3.x
            #EXT-X-ENDLIST

            """.trimIndent(),
            rewrite(text),
        )
        assertEquals("https://media.example/keys/1" to RelayKind.MEDIA, asked.first())
        assertEquals(listOf(RelayKind.MEDIA), asked.map { it.second }.distinct())
    }

    @Test
    fun `what the relay does not know is left out`() {
        val text =
            """
            #EXTM3U
            # made for sam by https://media.example?ApiKey=secret
            #EXT-X-SESSION-DATA:DATA-ID="server",VALUE="https://media.example"
            #EXT-X-IMAGE-STREAM-INF:BANDWIDTH=1,URI="tiles.m3u8?ApiKey=secret"
            #EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=1,URI="iframes.m3u8?ApiKey=secret"
            #EXT-X-PROGRAM-DATE-TIME:https://media.example
            https://media.example/alone?ApiKey=secret
            #EXT-X-STREAM-INF:BANDWIDTH=1,X-SERVER="https://media.example"
            main.m3u8
            """.trimIndent()

        assertEquals("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\n0.x\n", rewrite(text))
    }

    @Test
    fun `an address that isn't one, or a page, is no playlist`() {
        for (text in listOf(
            "",
            "<html>https://media.example</html>",
            "#EXTM3U8",
            "#EXTM3U\n#EXTINF:4,\ndata:text/plain,x",
            "#EXTM3U\n#EXTINF:4,\nfile:///etc/hosts",
            "#EXTM3U\n#EXTINF:long,\n0.ts",
            "#EXTM3U\n#EXT-X-KEY:METHOD=SAMPLE-AES,URI=\"skd://key\"",
            "#EXTM3U\n#EXT-X-MAP:URI=\"init.mp4",
        )) {
            assertThrows(text, UnusablePlaylist::class.java) { rewrite(text) }
        }
    }
}

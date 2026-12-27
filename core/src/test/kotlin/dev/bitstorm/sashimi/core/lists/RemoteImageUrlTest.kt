package dev.bitstorm.sashimi.core.lists

import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Picture URLs from the Lists plugin are fetched as given, so only safe ones are kept. */
class RemoteImageUrlTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun entry(url: String) =
        json.decodeFromString<WatchlistEntry>(
            """{"id":"1","type":"Movie","title":"T","addedAt":"2026-01-01","posterUrl":${Json.encodeToString(String.serializer(), url)}}""",
        )

    @Test
    fun `https pictures are kept as sent`() {
        val url = "https://image.tmdb.org/t/p/w500/x.jpg"
        assertEquals(url, entry(url).posterUrl)
        val details =
            json.decodeFromString<WatchlistTitleDetails>(
                """{"type":"Movie","title":"T","posterUrl":"$url","backdropUrl":"$url"}""",
            )
        assertEquals(url, details.posterUrl)
        assertEquals(url, details.backdropUrl)
        assertEquals(url, json.decodeFromString<WatchlistSearchHit>("""{"type":"Movie","title":"T","posterUrl":"$url"}""").posterUrl)
    }

    @Test
    fun `plain http, user info and other schemes are dropped`() {
        for (bad in listOf(
            "http://192.168.1.1/router.cgi",
            "http://image.tmdb.org/t/p/w500/x.jpg",
            "https://user:pw@image.example/p.jpg",
            "https://192.168.1.1/router.cgi",
            "https://nas.local./p.jpg",
            "https://localhost/p.jpg",
            "https://[::1]/p.jpg",
            "file:///data/data/x",
            "content://x/y",
            "javascript:alert(1)",
            "https://image.example/a b.jpg",
            "/relative.jpg",
            "",
        )) {
            assertNull(bad, entry(bad).posterUrl)
            val details =
                json.decodeFromString<WatchlistTitleDetails>(
                    """{"type":"Movie","title":"T","posterUrl":${Json.encodeToString(
                        String.serializer(),
                        bad,
                    )},"backdropUrl":${Json.encodeToString(String.serializer(), bad)}}""",
                )
            assertNull(bad, details.posterUrl)
            assertNull(bad, details.backdropUrl)
        }
    }

    @Test
    fun `a missing picture stays missing`() {
        assertNull(
            json.decodeFromString<WatchlistEntry>("""{"id":"1","type":"Movie","title":"T","addedAt":"x","posterUrl":null}""").posterUrl,
        )
        assertNull(json.decodeFromString<WatchlistEntry>("""{"id":"1","type":"Movie","title":"T","addedAt":"x"}""").posterUrl)
    }
}

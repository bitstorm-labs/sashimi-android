package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.lists.RemoteImageUrl
import dev.bitstorm.sashimi.core.model.ItemImages
import dev.bitstorm.sashimi.core.seerr.SeerrRequestUser
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

/** A picture from the internet, by way of redirects: every name here is one server, with a certificate for all of them. */
class PictureRedirectTest {
    @get:Rule val web = MockWebServer()

    private val asked = CopyOnWriteArrayList<String>()

    private val signedIn = CopyOnWriteArrayList<String>()

    @Volatile private var leadsTo = emptyList<String>()

    private val certificate =
        HeldCertificate
            .Builder()
            .apply {
                listOf(
                    "pictures.test",
                    "cdn.test",
                    "saved.test",
                    "requests.test",
                    "plex.test",
                    "nas.local",
                ).forEach(::addSubjectAlternativeName)
            }.build()

    private val plex = PlexClient("machine", "account", "https://plex.test:32400", TEST_TOKEN, TEST_IDENTITY)

    private val images =
        OkHttpClient
            .Builder()
            .dns(
                object : Dns {
                    override fun lookup(hostname: String) = listOf(InetAddress.getLoopbackAddress())
                },
            ).apply {
                val trusted = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
                sslSocketFactory(trusted.sslSocketFactory(), trusted.trustManager)
            }.addPlexPictures(isSavedServer = { it == "saved.test" || it == "requests.test" }) { listOf(plex.credential) }
            .build()

    @Before
    fun setUp() {
        val held = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        web.useHttps(held.sslSocketFactory(), false)
        web.protocols = listOf(Protocol.HTTP_1_1)
        web.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val step =
                        request.requestUrl!!
                            .pathSegments
                            .first()
                            .toInt()
                    asked += request.getHeader("Host")!!.substringBefore(':')
                    if (request.headers.any { (name, _) -> name.equals("X-Plex-Token", true) || name.equals("Authorization", true) }) {
                        signedIn += request.path.orEmpty()
                    }
                    val next = leadsTo.getOrNull(step) ?: return MockResponse().setBody("picture")
                    return MockResponse().setResponseCode(302).setHeader("Location", next)
                }
            }
    }

    private fun at(
        host: String,
        step: Int,
    ) = "https://$host:${web.port}/$step"

    /** What comes of a picture at [first] that leads to each of [hops] in turn. */
    private fun load(
        first: String,
        vararg hops: String,
    ): Int {
        asked.clear()
        signedIn.clear()
        leadsTo = hops.mapIndexed { i, host -> if ("://" in host) host else at(host, i + 1) }
        return images.newCall(Request.Builder().url(first).build()).execute().use { it.code }
    }

    /** The address the app has for the picture of somebody in a Plex server's cast. */
    private fun person(host: String) = checkNotNull(plex.imageURL("1", ItemImages.PRIMARY, 100, at(host, 0)))

    /** The address the app has for the poster of a title on a list, as the server sent [address]. */
    private fun poster(address: String) = checkNotNull(RemoteImageUrl.sanitized(address))

    @Test
    fun `it may be moved elsewhere on the internet`() {
        for (first in listOf(person("pictures.test"), poster(at("pictures.test", 0)))) {
            assertEquals(200, load(first, "cdn.test", "pictures.test"))
            assertEquals(listOf("pictures.test", "cdn.test", "pictures.test"), asked)
        }
    }

    @Test
    fun `it is no picture once it leads home, to a server of the person's or away from https`() {
        // Whatever is written behind the address, also where somebody forgot to take it off.
        val marks = listOf("", "#saved.test", "#${plex.credential.mark}")
        val firsts = listOf(person("pictures.test")) + marks.map { at("pictures.test", 0) + it }.flatMap { listOf(poster(it), it) }
        for (first in firsts) {
            for (bad in listOf(
                "nas.local",
                "127.0.0.1",
                "saved.test",
                "requests.test",
                "plex.test",
                "http://pictures.test:${web.port}/1",
                "https://a@cdn.test/1",
            )) {
                assertEquals("$first to $bad", 302, load(first, bad))
                assertEquals("nobody there hears of it", listOf("pictures.test"), asked)
                assertEquals("nor two steps on", 302, load(first, "cdn.test", bad.replace("/1", "/2")))
                assertEquals(listOf("pictures.test", "cdn.test"), asked)
            }
        }
    }

    @Test
    fun `the person's own servers send theirs where they like, and nobody there gets a sign-in`() {
        val avatar = SeerrRequestUser(1, avatar = "/0").avatarUrl("https://requests.test:${web.port}")!!
        for (first in listOf(at("saved.test", 0), at("plex.test", 0), avatar)) {
            for (home in listOf("saved.test", "plex.test", "nas.local")) {
                assertEquals("$first to $home", 200, load(first, "cdn.test", home))
                assertEquals(home, asked.last())
                assertEquals(emptyList<String>(), signedIn)
            }
            // Nothing answers there; that it was tried is enough.
            assertThrows(IOException::class.java) { load(first, "http://nas.local:1/1") }
        }
    }
}

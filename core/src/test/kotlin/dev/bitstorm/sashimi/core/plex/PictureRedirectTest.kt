package dev.bitstorm.sashimi.core.plex

import dev.bitstorm.sashimi.core.model.ItemImages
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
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
            .apply { listOf("pictures.test", "cdn.test", "saved.test", "plex.test", "nas.local").forEach(::addSubjectAlternativeName) }
            .build()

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
            }.addPlexPictures(isSavedServer = { it == "saved.test" }) { listOf(plex.credential) }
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

    @Test
    fun `it may be moved elsewhere on the internet`() {
        assertEquals(200, load(person("pictures.test"), "cdn.test", "pictures.test"))
        assertEquals(listOf("pictures.test", "cdn.test", "pictures.test"), asked)
    }

    @Test
    fun `it is no picture once it leads home, to a saved server or away from https`() {
        for (bad in listOf(
            "nas.local",
            "127.0.0.1",
            "saved.test",
            "plex.test",
            "http://pictures.test:${web.port}/1",
            "https://a@cdn.test/1",
        )) {
            assertEquals(bad, 302, load(person("pictures.test"), bad))
            assertEquals("nobody there hears of it", listOf("pictures.test"), asked)
            assertEquals("nor two steps on", 302, load(person("pictures.test"), "cdn.test", bad.replace("/1", "/2")))
            assertEquals(listOf("pictures.test", "cdn.test"), asked)
        }
    }

    @Test
    fun `a saved server's own pictures go where it says`() {
        assertEquals(200, load(at("saved.test", 0), "nas.local"))
        assertEquals(listOf("saved.test", "nas.local"), asked)
    }

    @Test
    fun `any other picture goes where it always went, and nobody there gets a sign-in`() {
        // Somebody's picture on a request server that has it from the media server's own address.
        for (home in listOf("saved.test", "plex.test", "nas.local")) {
            assertEquals(home, 200, load(at("pictures.test", 0), "cdn.test", home))
            assertEquals(listOf("pictures.test", "cdn.test", home), asked)
            assertEquals(emptyList<String>(), signedIn)
        }
    }
}

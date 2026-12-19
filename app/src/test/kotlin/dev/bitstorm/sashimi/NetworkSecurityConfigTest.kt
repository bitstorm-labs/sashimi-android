package dev.bitstorm.sashimi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The network security config: cleartext stays allowed for the servers people
 * add (LAN Jellyfin on http), and the fixed third-party hosts are https only.
 */
class NetworkSecurityConfigTest {
    private val root: Element =
        DocumentBuilderFactory
            .newInstance()
            .newDocumentBuilder()
            .parse(File("src/main/res/xml/network_security_config.xml"))
            .documentElement

    private fun elements(name: String): List<Element> =
        root.getElementsByTagName(name).let { list ->
            (0 until list.length).map {
                list.item(it) as Element
            }
        }

    @Test
    fun `user-added http servers keep working`() {
        assertEquals("true", elements("base-config").single().getAttribute("cleartextTrafficPermitted"))
    }

    @Test
    fun `plex and tmdb are https only, subdomains included`() {
        val httpsOnly =
            elements("domain-config")
                .filter { it.getAttribute("cleartextTrafficPermitted") == "false" }
                .flatMap { config ->
                    val domains = config.getElementsByTagName("domain")
                    (0 until domains.length).map { domains.item(it) as Element }
                }.filter { it.getAttribute("includeSubdomains") == "true" }
                .map { it.textContent.trim() }
        for (host in listOf("plex.tv", "tmdb.org", "themoviedb.org")) {
            assertTrue("$host must be https only", host in httpsOnly)
        }
    }
}

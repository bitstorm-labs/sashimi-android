package dev.bitstorm.sashimi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pins what the manifest and the backup rule files promise: only MainActivity
 * and the TV's own are reachable from outside, and the files whose comments say "kept out of
 * backup" really are excluded, in both rule formats.
 */
class ManifestContractTest {
    private fun parse(
        relative: String,
        sourceSet: String = "main",
    ): Document {
        val file = listOf("src/$sourceSet/$relative", "app/src/$sourceSet/$relative").map(::File).first { it.exists() }
        return DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(file)
    }

    private fun Document.elements(tag: String): List<Element> =
        getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

    private fun Element.name(): String = getAttributeNS(ANDROID_NS, "name")

    private fun Element.under(tag: String): List<Element> =
        getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }

    @Test
    fun `only the two apps, on a phone and on a TV, are exported`() {
        val doc = parse("AndroidManifest.xml")
        val exported =
            listOf("activity", "activity-alias", "service", "receiver", "provider")
                .flatMap { doc.elements(it) }
                .filter { it.getAttributeNS(ANDROID_NS, "exported") == "true" }
                .map { it.name() }
        assertEquals(listOf(".MainActivity", ".ui.tv.TvActivity"), exported)
    }

    @Test
    fun `a phone starts MainActivity, a TV TvActivity, and only MainActivity takes links`() {
        val filters =
            parse("AndroidManifest.xml").elements("activity").associate { activity ->
                activity.name() to
                    activity.under("intent-filter").map { filter ->
                        (
                            filter.under("category").map { it.name().substringAfterLast('.') } +
                                filter.under("data").map { it.getAttributeNS(ANDROID_NS, "host") }
                        ).joinToString(" ")
                    }
            }
        assertEquals(
            mapOf(
                ".MainActivity" to listOf("LAUNCHER", "DEFAULT BROWSABLE item", "DEFAULT play"),
                ".ui.tv.TvActivity" to listOf("LEANBACK_LAUNCHER"),
            ),
            filters,
        )
    }

    @Test
    fun `a TV needs no touchscreen and a phone no TV, and a TV's home screen has a banner`() {
        val doc = parse("AndroidManifest.xml")
        assertEquals(
            mapOf("android.software.leanback" to "false", "android.hardware.touchscreen" to "false"),
            doc.elements("uses-feature").associate { it.name() to it.getAttributeNS(ANDROID_NS, "required") },
        )
        assertEquals("@drawable/tv_banner", doc.elements("application").single().getAttributeNS(ANDROID_NS, "banner"))
    }

    @Test
    fun `a release is used on a TV before anything is published, and that check has no keys`() {
        val workflow =
            listOf(".github/workflows/ci.yml", "../.github/workflows/ci.yml")
                .map(::File)
                .first { it.exists() }
                .readText()
        val jobs =
            Regex("(?m)^  (\\w[\\w-]*):\n((?:(?:    .*)?\n)+)")
                .findAll(workflow.substringAfter("\njobs:\n") + "\n")
                .associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals(setOf("build", "release", "tv-check", "publish"), jobs.keys)
        val check = jobs.getValue("tv-check")
        val publish = jobs.getValue("publish")
        assertTrue("on the very APK", "needs: release\n" in check && "uses: ./.github/tv-check" in check)
        assertFalse("without keys", "secrets." in check || "environment:" in check)
        assertTrue("before publishing", "needs: [release, tv-check]\n" in publish)
        val publishes = Regex("action-gh-release|fastlane internal|contents: write")
        assertEquals(listOf("publish"), jobs.filterValues { publishes.containsMatchIn(it) }.keys.toList())
        assertEquals("what was built is what is published", 1, Regex("sha256sum -c").findAll(publish).count())
        assertFalse("and nothing is built anew", "gradlew" in publish)
    }

    /** Finding and reaching a server at home needs no question to the person, until the target SDK says otherwise. */
    @Test
    fun `the local network needs no permission below a target SDK of 37, and one from then on`() {
        val build = listOf("build.gradle.kts", "app/build.gradle.kts").map(::File).first { "targetSdk" in it.readText() }.readText()
        val target = Regex("targetSdk = (\\d+)").find(build)!!.groupValues[1].toInt()
        val asked = parse("AndroidManifest.xml").elements("uses-permission").map { it.name().substringAfterLast('.') }
        assertEquals("ACCESS_LOCAL_NETWORK, with a question on the sign-in pages", target >= 37, "ACCESS_LOCAL_NETWORK" in asked)
        val unneeded = setOf("NEARBY_WIFI_DEVICES", "CHANGE_WIFI_MULTICAST_STATE", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION")
        assertEquals(emptySet<String>(), unneeded intersect asked.toSet())
    }

    @Test
    fun `components with an intent filter declare exported explicitly`() {
        val doc = parse("AndroidManifest.xml")
        val missing =
            listOf("activity", "service", "receiver")
                .flatMap { doc.elements(it) }
                .filter { it.getElementsByTagName("intent-filter").length > 0 && !it.hasAttributeNS(ANDROID_NS, "exported") }
        assertTrue("android:exported missing on $missing", missing.isEmpty())
    }

    @Test
    fun `secrets, downloads and the device id are excluded from every backup path`() {
        val required =
            setOf(
                "sharedpref" to "sashimi_tokens.xml",
                "file" to "downloads/",
                "database" to "sashimi_downloads.db",
                "database" to "sashimi_downloads.db-wal",
                "database" to "sashimi_downloads.db-shm",
                "sharedpref" to "download_tier_encodes.xml",
                "sharedpref" to "sashimi_download_folds.xml",
                "sharedpref" to "sashimi_device.xml",
                "sharedpref" to "sashimi_plex_subtitles.xml",
                "sharedpref" to "sashimi_plex_downloads.xml",
                "sharedpref" to "sashimi_cast.xml",
                "sharedpref" to "sashimi_server_clock.xml",
            )

        fun excluded(parent: Element) =
            (0 until parent.childNodes.length)
                .map { parent.childNodes.item(it) }
                .filterIsInstance<Element>()
                .filter { it.tagName == "exclude" }
                .map { it.getAttribute("domain") to it.getAttribute("path") }
                .toSet()

        val extraction = parse("res/xml/data_extraction_rules.xml")
        assertEquals(required, excluded(extraction.elements("cloud-backup").single()))
        assertEquals(required, excluded(extraction.elements("device-transfer").single()))
        assertEquals(required, excluded(parse("res/xml/full_backup_content.xml").documentElement))
    }

    private companion object {
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}

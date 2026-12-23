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
 * is reachable from outside, and the files whose comments say "kept out of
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

    @Test
    fun `only MainActivity is exported`() {
        val doc = parse("AndroidManifest.xml")
        val exported =
            listOf("activity", "activity-alias", "service", "receiver", "provider")
                .flatMap { doc.elements(it) }
                .filter { it.getAttributeNS(ANDROID_NS, "exported") == "true" }
                .map { it.getAttributeNS(ANDROID_NS, "name") }
        assertEquals(listOf(".MainActivity"), exported)
    }

    /** Remove when the TV app ships (#164, the plan's PR 17). */
    @Test
    fun `the TV app is declared in debug and tester builds only`() {
        fun Document.leanbackLaunchers() = elements("category").filter { it.getAttributeNS(ANDROID_NS, "name") == LEANBACK_LAUNCHER }

        fun Document.names(tag: String) = elements(tag).map { it.getAttributeNS(ANDROID_NS, "name") }

        val main = parse("AndroidManifest.xml")
        assertTrue(main.leanbackLaunchers().isEmpty())
        assertEquals(emptyList<String>(), main.names("uses-feature"))
        assertEquals(listOf(".MainActivity"), main.names("activity"))

        for (sourceSet in listOf("debug", "tvTester")) {
            val launcher =
                parse("AndroidManifest.xml", sourceSet)
                    .leanbackLaunchers()
                    .single()
                    .parentNode.parentNode as Element
            assertEquals(".ui.tv.TvActivity", launcher.getAttributeNS(ANDROID_NS, "name"))
        }
        // A required one would keep the build off a device without it.
        val features = parse("AndroidManifest.xml", sourceSet = "tvTester").elements("uses-feature")
        assertEquals(listOf("false", "false"), features.map { it.getAttributeNS(ANDROID_NS, "required") })
    }

    @Test
    fun `the tester build is made by hand only, by the one workflow`() {
        val workflows =
            listOf(".github/workflows", "../.github/workflows")
                .map(::File)
                .first { it.exists() }
                .listFiles()
                .orEmpty()
        assertEquals(listOf("tv-tester.yml"), workflows.filter { "assembleTvTester" in it.readText() }.map { it.name })
        val tester = File(workflows.first().parentFile, "tv-tester.yml").readText()
        assertEquals("  workflow_dispatch:", tester.substringAfter("\non:\n").substringBefore("\n\n"))
        assertTrue("only on a release tag", "if: startsWith(github.ref, 'refs/tags/v')" in tester)
        assertTrue("which is on main", "merge-base --is-ancestor" in tester)
        assertEquals(
            "it may change nothing on GitHub",
            listOf("contents: read"),
            Regex("""\w+: (read|write)\b""")
                .findAll(tester)
                .map {
                    it.value
                }.toList(),
        )
        val check = tester.substringAfter("\n  check:\n")
        assertTrue("it is used on a TV before anyone gets it", "uses: ./.github/tv-check" in check)
        assertTrue("under the name to hand over only after that", "name: sashimi-tv-tester\n" in check.substringAfter("/tv-check\n"))
        assertFalse("and not before", "name: sashimi-tv-tester\n" in tester.substringBefore("uses: ./.github/tv-check"))
        assertFalse("which needs no keys", "secrets." in check || "environment:" in check)
        assertFalse("nor on Play", Regex("fastlane|gh release|publish").containsMatchIn(tester))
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
                "sharedpref" to "sashimi_device.xml",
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
        const val LEANBACK_LAUNCHER = "android.intent.category.LEANBACK_LAUNCHER"
        const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }
}

package dev.bitstorm.sashimi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * What Auto Backup and device transfer must leave behind: the encrypted tokens
 * (their key never travels), the downloaded media and the list describing it
 * (a list without its files shows downloads that cannot play), and this
 * install's Jellyfin DeviceId (two phones with one id look like one device).
 */
class BackupRulesTest {
    private val required =
        setOf(
            "sharedpref:sashimi_tokens.xml",
            "file:downloads/",
            "database:sashimi_downloads.db",
            "database:sashimi_downloads.db-wal",
            "database:sashimi_downloads.db-shm",
            "sharedpref:download_tier_encodes.xml",
            "sharedpref:sashimi_download_folds.xml",
            "sharedpref:sashimi_device.xml",
            "sharedpref:sashimi_plex_subtitles.xml",
            "sharedpref:sashimi_plex_downloads.xml",
        )

    private fun excludes(
        file: String,
        section: String? = null,
    ): Set<String> {
        val root =
            DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(File("src/main/res/xml/$file"))
                .documentElement
        val scope = section?.let { root.getElementsByTagName(it).item(0) as Element } ?: root
        val list = scope.getElementsByTagName("exclude")
        return (0 until list.length)
            .map { list.item(it) as Element }
            .map { "${it.getAttribute("domain")}:${it.getAttribute("path")}" }
            .toSet()
    }

    @Test
    fun `cloud backup leaves out tokens, downloads, the download list and the device id`() {
        val excluded = excludes("data_extraction_rules.xml", "cloud-backup")
        assertTrue((required - excluded).toString(), excluded.containsAll(required))
    }

    @Test
    fun `device transfer leaves out the same`() {
        val excluded = excludes("data_extraction_rules.xml", "device-transfer")
        assertTrue((required - excluded).toString(), excluded.containsAll(required))
    }

    @Test
    fun `the pre-Android 12 rules match the newer ones`() {
        assertEquals(excludes("data_extraction_rules.xml", "cloud-backup"), excludes("full_backup_content.xml"))
    }
}

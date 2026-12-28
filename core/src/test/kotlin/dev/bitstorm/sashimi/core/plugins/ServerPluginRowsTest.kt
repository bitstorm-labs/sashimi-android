package dev.bitstorm.sashimi.core.plugins

import dev.bitstorm.sashimi.core.badgeEn
import dev.bitstorm.sashimi.core.detailEn
import dev.bitstorm.sashimi.core.summary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServerPluginRowsTest {
    private val listsId = "d95b448462cb487392c566a65b86b420"
    private val introSkipper = plugin("Intro Skipper", "12.0.6.0", "Active", "c83d86bba1e04c35a113e2101cf4ee6b")
    private val theIntroDb = plugin("TheIntroDB", "1.3.0.0", "Active", "c9e41b95-63e4-45e2-9db6-b83df21ae5e7")

    private fun plugin(
        name: String,
        version: String,
        status: String,
        id: String,
    ) = InstalledPlugin(name, version, id, JsonPrimitive(status))

    private fun row(
        plugin: SashimiPlugin,
        vararg installed: InstalledPlugin,
    ) = ServerPluginRows.forAdmin(installed.toList()).single { it.plugin == plugin }

    private fun report(
        rows: List<ServerPluginRow>,
        isAdmin: Boolean = true,
        version: String? = "12.4.0",
    ) = ServerPluginsReport(isAdmin, "Fable House", version, rows)

    @Test
    fun `each status Jellyfin has is read by name or number`() {
        val names = listOf("Active", "Restart", "Disabled", "NotSupported", "Malfunctioned", "Superceded", "Deleted")
        val numbers = listOf(0, 1, -1, -2, -3, -4, -5)
        val expected =
            listOf(
                PluginStatus.ACTIVE,
                PluginStatus.RESTART,
                PluginStatus.DISABLED,
                PluginStatus.NOT_SUPPORTED,
                PluginStatus.MALFUNCTIONED,
                PluginStatus.SUPERSEDED,
                PluginStatus.DELETED,
            )
        val byName = names.joinToString(",", "[", "]") { """{"Name":"A","Status":"$it"}""" }
        val byNumber = numbers.joinToString(",", "[", "]") { """{"Name":"A","Status":$it}""" }
        assertEquals(expected, Json.decodeFromString<List<InstalledPlugin>>(byName).map { it.status })
        assertEquals(expected, Json.decodeFromString<List<InstalledPlugin>>(byNumber).map { it.status })
    }

    @Test
    fun `a status says what it means and what the app loses`() {
        val lost = "Shared lists won't show who owns them, and there's no Watchlist or Wrapped"
        val works = "Shared lists, list owners, the Watchlist and Wrapped"
        val expected =
            mapOf(
                "Active" to Triple("Active", PluginMark.WORKS, works),
                "Restart" to Triple("Restart needed", PluginMark.WARNING, "$lost until Jellyfin restarts"),
                "Deleted" to Triple("Removed on restart", PluginMark.WARNING, "$lost after the next restart"),
                "Disabled" to Triple("Disabled", PluginMark.WARNING, "$lost while it's disabled"),
                "NotSupported" to Triple("Not supported", PluginMark.FAILED, "$lost: it doesn't support this Jellyfin version"),
                "Malfunctioned" to Triple("Failed to load", PluginMark.FAILED, "$lost: Jellyfin couldn't load it"),
                "Superceded" to Triple("Superseded", PluginMark.UNCLEAR, works),
                "Sideways" to Triple("Sideways", PluginMark.UNCLEAR, works),
                "" to Triple("Unknown", PluginMark.UNCLEAR, works),
            )
        expected.forEach { (status, shown) ->
            val row = row(SashimiPlugin.LISTS, plugin("Sashimi Lists", "0.4.0.0", status, listsId))
            assertEquals(shown, Triple(row.badgeEn, row.mark, row.detailEn))
            assertEquals("0.4.0", row.version)
        }
        val missing = row(SashimiPlugin.LISTS)
        assertEquals("Not installed", missing.badgeEn)
        assertEquals(PluginMark.MISSING, missing.mark)
        assertEquals("$lost until this is installed", missing.detailEn)
        assertNull(missing.version)
    }

    @Test
    fun `a plugin is known by its GUID however it is written, and by its name when none matches`() {
        listOf(listsId, "D95B4484-62CB-4873-92C5-66A65B86B420", "{d95b4484-62cb-4873-92c5-66a65b86b420}").forEach {
            assertEquals(it, "Active", row(SashimiPlugin.LISTS, plugin("Renamed", "1.0", "Active", it)).badgeEn)
        }
        val namedLike = plugin("sashimi-lists", "9.9.9", "Active", "ffffffffffffffffffffffffffffffff")
        assertEquals("9.9.9", row(SashimiPlugin.LISTS, namedLike).version)
        assertEquals("1.0.4", row(SashimiPlugin.LISTS, namedLike, plugin("Other", "1.0.4", "Restart", listsId)).version)
    }

    @Test
    fun `an updated plugin shows its new version, not the one waiting to go`() {
        val row =
            row(
                SashimiPlugin.LISTS,
                plugin("Sashimi Lists", "0.3.0.0", "Superceded", listsId),
                plugin("Sashimi Lists", "0.4.0.0", "Restart", listsId),
            )
        assertEquals("0.4.0" to "Restart needed", row.version to row.badgeEn)
    }

    @Test
    fun `a version loses only a last part that says nothing`() {
        val shown = listOf("0.11.0.0", "1.2.3.4", "1.2.0", "", null).map(ServerPluginRows::shownVersion)
        assertEquals(listOf("0.11.0", "1.2.3.4", "1.2.0", null, null), shown)
    }

    @Test
    fun `any provider is enough for skip segments, and each is named`() {
        val both = row(SashimiPlugin.SKIP_SEGMENTS, theIntroDb, introSkipper)
        assertEquals("2 providers", both.badgeEn)
        assertEquals("Intro Skipper 12.0.6 · TheIntroDB 1.3.0", both.providers)
        assertEquals("Skip Intro / Skip Credits buttons", both.detailEn)
        assertNull(both.version)
        val one = row(SashimiPlugin.SKIP_SEGMENTS, introSkipper, theIntroDb.copy(id = null, name = "Else"))
        assertEquals("1 provider" to PluginMark.WORKS, one.badgeEn to one.mark)
    }

    @Test
    fun `without a provider that works, skip segments says what the best of them needs`() {
        val row =
            row(
                SashimiPlugin.SKIP_SEGMENTS,
                plugin("Intro Skipper", "12.0.6.0", "Malfunctioned", "c83d86bba1e04c35a113e2101cf4ee6b"),
                plugin("TheIntroDB", "1.3.0.0", "Restart", "c9e41b9563e445e29db6b83df21ae5e7"),
            )
        assertEquals("Restart needed" to PluginMark.WARNING, row.badgeEn to row.mark)
        assertEquals("Skip Intro and Skip Credits won't appear until Jellyfin restarts", row.detailEn)
        assertEquals("Not installed", row(SashimiPlugin.SKIP_SEGMENTS).badgeEn)
    }

    @Test
    fun `the summary counts what was found and what needs attention`() {
        val all =
            SashimiPlugin.entries.map {
                ServerPluginRow(it, badge = PluginBadge.Detected, mark = PluginMark.WORKS, detail = PluginDetail.Purpose)
            }
        assertEquals("5 of 5 found on Fable House", report(all).summary)
        val restart = all.first().copy(mark = PluginMark.WARNING)
        val failed = all.first().copy(mark = PluginMark.FAILED)
        val missing = all.first().copy(mark = PluginMark.MISSING)
        assertEquals("4 of 5 found on Fable House · 1 needs attention", report(listOf(restart, missing) + all.drop(2)).summary)
        assertEquals("5 of 5 found on Fable House · 2 need attention", report(listOf(restart, failed) + all.drop(2)).summary)
        assertEquals("Fable House · Jellyfin 12.4.0", report(all).serverLine)
        assertEquals("Fable House", report(all, version = null).serverLine)
    }

    @Test
    fun `everybody else hears about what could be checked, and that the rest could not`() {
        val rows =
            ServerPluginRows.forUser(
                mapOf(SashimiPlugin.LISTS to true, SashimiPlugin.CONTINUE_WATCHING to false, SashimiPlugin.CHANNELS to true),
            )
        assertEquals(
            listOf("Detected", "Not detected", "Detected", "Only an admin can check this", "Only an admin can check this"),
            rows.map { it.badgeEn },
        )
        assertEquals("Continue Watching falls back to the app's own order until this is installed", rows[1].detailEn)
        assertEquals("SashimiTV channels and the guide", rows[2].detailEn)
        assertEquals("Theme music on show pages", rows[3].detailEn)
        assertEquals("2 of 3 detected on Fable House", report(rows, isAdmin = false).summary)
    }
}

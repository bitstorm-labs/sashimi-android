package dev.bitstorm.sashimi.ui.plugins

import android.app.Application
import dev.bitstorm.sashimi.core.plugins.PluginBadge
import dev.bitstorm.sashimi.core.plugins.PluginDetail
import dev.bitstorm.sashimi.core.plugins.PluginMark
import dev.bitstorm.sashimi.core.plugins.PluginStatus
import dev.bitstorm.sashimi.core.plugins.SashimiPlugin
import dev.bitstorm.sashimi.core.plugins.ServerPluginRow
import dev.bitstorm.sashimi.core.plugins.ServerPluginsReport
import dev.bitstorm.sashimi.english
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Server Plugins in English: :core only says what there is to say. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PluginWordsTest {
    private fun row(
        plugin: SashimiPlugin,
        detail: PluginDetail = PluginDetail.Purpose,
        badge: PluginBadge = PluginBadge.Detected,
        mark: PluginMark = PluginMark.WORKS,
    ) = ServerPluginRow(plugin, badge = badge, mark = mark, detail = detail)

    @Test
    fun `every plugin says what it is for, and what is lost without it`() {
        val expected =
            mapOf(
                SashimiPlugin.LISTS to
                    listOf(
                        "Sashimi Lists",
                        "Shared lists, list owners, the Watchlist and Wrapped",
                        "Shared lists won't show who owns them, and there's no Watchlist or Wrapped",
                    ),
                SashimiPlugin.CONTINUE_WATCHING to
                    listOf(
                        "Continue Watching",
                        "Server-ranked Continue Watching, Remove from row",
                        "Continue Watching falls back to the app's own order",
                    ),
                SashimiPlugin.CHANNELS to
                    listOf("Channels", "SashimiTV channels and the guide", "SashimiTV channels won't appear"),
                SashimiPlugin.THEME_SONGS to listOf("Theme Songs", "Theme music on show pages", "Show pages stay silent"),
                SashimiPlugin.SKIP_SEGMENTS to
                    listOf(
                        "Skip segments",
                        "Skip Intro / Skip Credits buttons",
                        "Skip Intro and Skip Credits won't appear",
                    ),
            )
        assertEquals(SashimiPlugin.entries.toSet(), expected.keys)
        expected.forEach { (plugin, english) ->
            val (title, purpose, loss) = english
            assertEquals(title, plugin.titleWords.english())
            assertEquals(purpose, row(plugin).detailWords.english())
            assertEquals("$loss until this is installed", row(plugin, PluginDetail.LostUntilInstalled).detailWords.english())
            mapOf(
                PluginStatus.RESTART to " until Jellyfin restarts",
                PluginStatus.DISABLED to " while it's disabled",
                PluginStatus.NOT_SUPPORTED to ": it doesn't support this Jellyfin version",
                PluginStatus.MALFUNCTIONED to ": Jellyfin couldn't load it",
                PluginStatus.DELETED to " after the next restart",
            ).forEach { (status, why) ->
                assertEquals(loss + why, row(plugin, PluginDetail.LostWhile(status)).detailWords.english())
            }
        }
    }

    @Test
    fun `every badge reads as it did`() {
        val statuses =
            listOf(
                "Active",
                "Restart needed",
                "Disabled",
                "Not supported",
                "Failed to load",
                "Removed on restart",
                "Unknown",
                "Superseded",
            )
        val badges =
            PluginStatus.entries.map(PluginBadge::Status) +
                listOf(
                    PluginBadge.ServerStatus("Sideways"),
                    PluginBadge.Providers(1),
                    PluginBadge.Providers(2),
                    PluginBadge.Detected,
                    PluginBadge.NotDetected,
                    PluginBadge.OnlyAdminCanCheck,
                    PluginBadge.NotInstalled,
                )
        assertEquals(
            statuses +
                listOf(
                    "Sideways",
                    "1 provider",
                    "2 providers",
                    "Detected",
                    "Not detected",
                    "Only an admin can check this",
                    "Not installed",
                ),
            badges.map { row(SashimiPlugin.LISTS, badge = it).badgeWords.english() },
        )
    }

    @Test
    fun `the summary counts what was found and what needs attention`() {
        fun summary(
            isAdmin: Boolean,
            vararg marks: PluginMark,
        ) = ServerPluginsReport(isAdmin, "Fable House", null, marks.map { row(SashimiPlugin.LISTS, mark = it) })
            .summaryWords
            .english()
        assertEquals("1 of 2 found on Fable House", summary(true, PluginMark.WORKS, PluginMark.MISSING))
        assertEquals("1 of 1 detected on Fable House", summary(false, PluginMark.WORKS, PluginMark.UNCHECKED))
        assertEquals("1 of 1 found on Fable House · 1 needs attention", summary(true, PluginMark.WARNING))
        assertEquals("2 of 2 found on Fable House · 2 need attention", summary(true, PluginMark.WARNING, PluginMark.FAILED))
    }
}

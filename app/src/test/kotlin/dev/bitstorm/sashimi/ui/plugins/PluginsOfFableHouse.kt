package dev.bitstorm.sashimi.ui.plugins

import dev.bitstorm.sashimi.core.plugins.InstalledPlugin
import dev.bitstorm.sashimi.core.plugins.SashimiPlugin
import dev.bitstorm.sashimi.core.plugins.ServerPluginRows
import dev.bitstorm.sashimi.core.plugins.ServerPluginsReport
import dev.bitstorm.sashimi.core.plugins.ServerPluginsState
import kotlinx.serialization.json.JsonPrimitive

/** A made-up server with a plugin in most of the states there are. */
internal object PluginsOfFableHouse {
    private fun plugin(
        name: String,
        version: String,
        status: String = "Active",
    ) = InstalledPlugin(name, version, rawStatus = JsonPrimitive(status))

    val forAdmin =
        report(
            isAdmin = true,
            ServerPluginRows.forAdmin(
                listOf(
                    plugin("Sashimi Lists", "0.4.0.0"),
                    plugin("Continue Watching", "0.2.0.0", "Restart"),
                    plugin("Intro Skipper", "12.0.6.0"),
                    plugin("TheIntroDB", "1.3.0.0"),
                ),
            ),
        )

    val forUser =
        report(
            isAdmin = false,
            ServerPluginRows.forUser(
                mapOf(SashimiPlugin.LISTS to true, SashimiPlugin.CONTINUE_WATCHING to false, SashimiPlugin.CHANNELS to true),
            ),
        )

    private fun report(
        isAdmin: Boolean,
        rows: List<dev.bitstorm.sashimi.core.plugins.ServerPluginRow>,
    ) = ServerPluginsReport(isAdmin, "Fable House", "12.4.0", rows)

    fun ui(
        state: ServerPluginsState,
        onRefresh: () -> Unit = {},
    ) = ServerPluginsUi(state, "Attic", onRefresh)
}

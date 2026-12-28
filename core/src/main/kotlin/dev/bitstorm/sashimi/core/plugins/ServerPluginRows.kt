package dev.bitstorm.sashimi.core.plugins

/** What the server said, as rows: the same rules as in Sashimi for Apple. */
object ServerPluginRows {
    private const val VERSION_PARTS = 4

    /** From the server's own list of plugins. */
    fun forAdmin(installed: List<InstalledPlugin>): List<ServerPluginRow> =
        SashimiPlugin.entries.map { plugin ->
            val found = plugin.providers.mapNotNull { provider -> find(provider, installed)?.let { provider to it } }
            val best = found.map { it.second }.minByOrNull { it.status }
            if (best == null) {
                missing(plugin, PluginBadge.NotInstalled)
            } else if (plugin.providers.size == 1) {
                installed(plugin, best).copy(version = shownVersion(best.version))
            } else {
                val active = found.count { it.second.status == PluginStatus.ACTIVE }
                val row = installed(plugin, best)
                row.copy(
                    badge =
                        when (active) {
                            0 -> row.badge
                            else -> PluginBadge.Providers(active)
                        },
                    providers =
                        found.joinToString(" · ") { (provider, info) ->
                            listOfNotNull(provider.name, shownVersion(info.version)).joinToString(" ")
                        },
                )
            }
        }

    /** From whether each plugin's own route is there; one without a route can't be checked. */
    fun forUser(isThere: Map<SashimiPlugin, Boolean>): List<ServerPluginRow> =
        SashimiPlugin.entries.map { plugin ->
            when (isThere[plugin]) {
                true -> ServerPluginRow(plugin, badge = PluginBadge.Detected, mark = PluginMark.WORKS, detail = PluginDetail.Purpose)
                false -> missing(plugin, PluginBadge.NotDetected)
                null ->
                    ServerPluginRow(
                        plugin,
                        badge = PluginBadge.OnlyAdminCanCheck,
                        mark = PluginMark.UNCHECKED,
                        detail = PluginDetail.Purpose,
                    )
            }
        }

    private fun missing(
        plugin: SashimiPlugin,
        badge: PluginBadge,
    ) = ServerPluginRow(plugin, badge = badge, mark = PluginMark.MISSING, detail = PluginDetail.LostUntilInstalled)

    private fun installed(
        plugin: SashimiPlugin,
        info: InstalledPlugin,
    ): ServerPluginRow {
        val status = info.status
        return ServerPluginRow(
            plugin,
            // A status that is new to the app is still worth showing.
            badge =
                info.statusText
                    .takeIf { status == PluginStatus.UNKNOWN && it.isNotEmpty() }
                    ?.let { PluginBadge.ServerStatus(it) } ?: PluginBadge.Status(status),
            mark = status.mark,
            detail = if (status.losesPlugin) PluginDetail.LostWhile(status) else PluginDetail.Purpose,
        )
    }

    /** By GUID, else by name. An updated plugin is listed twice until the restart: the better one counts. */
    private fun find(
        provider: PluginProvider,
        installed: List<InstalledPlugin>,
    ): InstalledPlugin? =
        installed
            .filter { it.id?.let(::plainGuid) == provider.guid }
            .ifEmpty { installed.filter { it.name?.let(::plainName) == plainName(provider.name) } }
            .minByOrNull { it.status }

    private fun plainGuid(guid: String) = guid.lowercase().filter { it in '0'..'9' || it in 'a'..'f' }

    private fun plainName(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

    /** Jellyfin writes 0.11.0 as 0.11.0.0; a fourth part that says something stays. */
    internal fun shownVersion(version: String?): String? {
        val parts = version.orEmpty().split('.')
        return if (parts.size == VERSION_PARTS && parts.last() == "0") {
            parts.dropLast(1).joinToString(".")
        } else {
            version?.ifEmpty { null }
        }
    }
}

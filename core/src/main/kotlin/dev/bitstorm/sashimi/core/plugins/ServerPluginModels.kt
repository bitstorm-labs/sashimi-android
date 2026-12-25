package dev.bitstorm.sashimi.core.plugins

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One entry of Jellyfin's `GET /Plugins`, which only an administrator can read. */
@Serializable
data class InstalledPlugin(
    @SerialName("Name") val name: String? = null,
    @SerialName("Version") val version: String? = null,
    /** With or without dashes, depending on the server. */
    @SerialName("Id") val id: String? = null,
    /** The name of the status, or its number from a server that writes enums that way. */
    @SerialName("Status") private val rawStatus: JsonElement? = null,
) {
    val statusText: String get() = (rawStatus as? JsonPrimitive)?.contentOrNull.orEmpty()
    val status: PluginStatus get() = PluginStatus.of(statusText)
}

/** What is drawn beside a badge, and what it counts as. */
enum class PluginMark(
    /** It is on the server, in whatever state. */
    val isPresent: Boolean,
    /** Somebody should do something about it. */
    val needsAttention: Boolean = false,
) {
    WORKS(isPresent = true),
    WARNING(isPresent = true, needsAttention = true),
    FAILED(isPresent = true, needsAttention = true),
    UNCLEAR(isPresent = true),
    MISSING(isPresent = false),
    UNCHECKED(isPresent = false),
}

/** Jellyfin's `PluginStatus`. When a plugin is listed twice, the first of these is the one to show. */
enum class PluginStatus(
    val label: String,
    val mark: PluginMark,
    /** Ends the sentence about what the app loses; null when it loses nothing. */
    val because: String? = null,
) {
    ACTIVE("Active", PluginMark.WORKS),
    RESTART("Restart needed", PluginMark.WARNING, " until Jellyfin restarts"),
    DISABLED("Disabled", PluginMark.WARNING, " while it's disabled"),
    NOT_SUPPORTED("Not supported", PluginMark.FAILED, ": it doesn't support this Jellyfin version"),
    MALFUNCTIONED("Failed to load", PluginMark.FAILED, ": Jellyfin couldn't load it"),
    DELETED("Removed on restart", PluginMark.WARNING, " after the next restart"),
    UNKNOWN("Unknown", PluginMark.UNCLEAR),

    /** The old version of an updated plugin, listed until the next restart. */
    SUPERSEDED("Superseded", PluginMark.UNCLEAR),
    ;

    companion object {
        fun of(text: String): PluginStatus =
            when (text.lowercase()) {
                "active", "0" -> ACTIVE
                "restart", "1" -> RESTART
                "disabled", "-1" -> DISABLED
                "notsupported", "-2" -> NOT_SUPPORTED
                "malfunctioned", "-3" -> MALFUNCTIONED
                // The first is Jellyfin's spelling.
                "superceded", "superseded", "-4" -> SUPERSEDED
                "deleted", "-5" -> DELETED
                else -> UNKNOWN
            }
    }
}

/** A plugin by its install GUID, without dashes, and its name for when no GUID matches. */
data class PluginProvider(
    val name: String,
    val guid: String,
)

/** A question any signed-in user may ask, which only the plugin itself answers. */
data class PluginRoute(
    val path: String,
    val query: List<Pair<String, String>> = emptyList(),
)

/** A server plugin Sashimi uses. Each is optional: the app has a way to do without. */
enum class SashimiPlugin(
    val title: String,
    /** What it is for, shown while it works. */
    val purpose: String,
    /** What the app loses without it. */
    val loss: String,
    /** What can provide it: one is enough. */
    val providers: List<PluginProvider>,
    /** Null when only an administrator can find out. */
    val route: PluginRoute? = null,
) {
    LISTS(
        "Sashimi Lists",
        "Shared lists, list owners, the Watchlist and Wrapped",
        "Shared lists won't show who owns them, and there's no Watchlist or Wrapped",
        listOf(PluginProvider("Sashimi Lists", "d95b448462cb487392c566a65b86b420")),
        PluginRoute("/SashimiLists/Owners"),
    ),
    CONTINUE_WATCHING(
        "Continue Watching",
        "Server-ranked Continue Watching, Remove from row",
        "Continue Watching falls back to the app's own order",
        listOf(PluginProvider("Continue Watching", "a286cbd2ce2246adad0fd49491cce52a")),
        PluginRoute("/ContinueWatching", listOf("limit" to "1")),
    ),
    CHANNELS(
        "Channels",
        "SashimiTV channels and the guide",
        "SashimiTV channels won't appear",
        listOf(PluginProvider("Channels", "7a3f1c925d644b089f216c8e5b0a4d73")),
        PluginRoute("/VirtualChannels"),
    ),
    THEME_SONGS(
        "Theme Songs",
        "Theme music on show and movie pages",
        "Show and movie pages stay silent",
        listOf(PluginProvider("Theme Songs", "d8d1d1a14d9e4d559a2e0a0a1f5b7c31")),
    ),
    SKIP_SEGMENTS(
        "Skip segments",
        "Skip Intro / Skip Credits buttons",
        "Skip Intro and Skip Credits won't appear",
        listOf(
            PluginProvider("Intro Skipper", "c83d86bba1e04c35a113e2101cf4ee6b"),
            PluginProvider("TheIntroDB", "c9e41b9563e445e29db6b83df21ae5e7"),
            PluginProvider("Segment Editor", "ace21d44a4e54a85ae75acd2e24a9574"),
        ),
    ),
}

/** One plugin as Settings › Server Plugins shows it. */
data class ServerPluginRow(
    val plugin: SashimiPlugin,
    /** Only an administrator gets one. */
    val version: String? = null,
    val badge: String,
    val mark: PluginMark,
    /** What it is for or, when it doesn't work, what is lost and why. */
    val detail: String,
    /** "Intro Skipper 12.0.6 · TheIntroDB 1.3.0" */
    val providers: String? = null,
)

/** Everything Settings › Server Plugins shows for one server. */
data class ServerPluginsReport(
    val isAdmin: Boolean,
    val serverName: String,
    val serverVersion: String?,
    val rows: List<ServerPluginRow>,
) {
    /** "Fable House · Jellyfin 12.4.0" */
    val serverLine: String get() = listOfNotNull(serverName, serverVersion?.let { "Jellyfin $it" }).joinToString(" · ")

    /** "3 of 4 found on Fable House · 1 needs attention", of those that could be checked. */
    val summary: String
        get() {
            val checked = rows.filter { it.mark != PluginMark.UNCHECKED }
            val found = checked.count { it.mark.isPresent }
            val attention = rows.count { it.mark.needsAttention }
            return "$found of ${checked.size} ${if (isAdmin) "found" else "detected"} on $serverName" +
                when (attention) {
                    0 -> ""
                    1 -> " · 1 needs attention"
                    else -> " · $attention need attention"
                }
        }
}

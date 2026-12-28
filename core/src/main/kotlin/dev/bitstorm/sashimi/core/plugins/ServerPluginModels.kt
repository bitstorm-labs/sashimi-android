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
    val mark: PluginMark,
    /** Whether the app goes without the plugin while it is in this state. */
    val losesPlugin: Boolean = false,
) {
    ACTIVE(PluginMark.WORKS),
    RESTART(PluginMark.WARNING, losesPlugin = true),
    DISABLED(PluginMark.WARNING, losesPlugin = true),
    NOT_SUPPORTED(PluginMark.FAILED, losesPlugin = true),
    MALFUNCTIONED(PluginMark.FAILED, losesPlugin = true),
    DELETED(PluginMark.WARNING, losesPlugin = true),
    UNKNOWN(PluginMark.UNCLEAR),

    /** The old version of an updated plugin, listed until the next restart. */
    SUPERSEDED(PluginMark.UNCLEAR),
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
    /** What can provide it: one is enough. */
    val providers: List<PluginProvider>,
    /** Null when only an administrator can find out. */
    val route: PluginRoute? = null,
) {
    LISTS(
        listOf(PluginProvider("Sashimi Lists", "d95b448462cb487392c566a65b86b420")),
        PluginRoute("/SashimiLists/Owners"),
    ),
    CONTINUE_WATCHING(
        listOf(PluginProvider("Continue Watching", "a286cbd2ce2246adad0fd49491cce52a")),
        PluginRoute("/ContinueWatching", listOf("limit" to "1")),
    ),
    CHANNELS(
        listOf(PluginProvider("Channels", "7a3f1c925d644b089f216c8e5b0a4d73")),
        PluginRoute("/VirtualChannels"),
    ),
    THEME_SONGS(
        listOf(PluginProvider("Theme Songs", "d8d1d1a14d9e4d559a2e0a0a1f5b7c31")),
    ),
    SKIP_SEGMENTS(
        listOf(
            PluginProvider("Intro Skipper", "c83d86bba1e04c35a113e2101cf4ee6b"),
            PluginProvider("TheIntroDB", "c9e41b9563e445e29db6b83df21ae5e7"),
            PluginProvider("Segment Editor", "ace21d44a4e54a85ae75acd2e24a9574"),
        ),
    ),
}

/** What a plugin's badge says. */
sealed interface PluginBadge {
    data class Status(
        val status: PluginStatus,
    ) : PluginBadge

    /** A status that is new to the app, in the server's own word. */
    data class ServerStatus(
        val text: String,
    ) : PluginBadge

    /** How many of several providers are active. */
    data class Providers(
        val active: Int,
    ) : PluginBadge

    data object Detected : PluginBadge

    data object NotDetected : PluginBadge

    data object OnlyAdminCanCheck : PluginBadge

    data object NotInstalled : PluginBadge
}

/** The line under a plugin: what it is for or, when it doesn't work, what is lost and why. */
sealed interface PluginDetail {
    data object Purpose : PluginDetail

    data object LostUntilInstalled : PluginDetail

    data class LostWhile(
        val status: PluginStatus,
    ) : PluginDetail
}

/** One plugin as Settings › Server Plugins shows it. */
data class ServerPluginRow(
    val plugin: SashimiPlugin,
    /** Only an administrator gets one. */
    val version: String? = null,
    val badge: PluginBadge,
    val mark: PluginMark,
    val detail: PluginDetail,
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

    /** How many could be checked: the others say nothing either way. */
    val checked: Int get() = rows.count { it.mark != PluginMark.UNCHECKED }

    val found: Int get() = rows.count { it.mark != PluginMark.UNCHECKED && it.mark.isPresent }

    val needingAttention: Int get() = rows.count { it.mark.needsAttention }
}
